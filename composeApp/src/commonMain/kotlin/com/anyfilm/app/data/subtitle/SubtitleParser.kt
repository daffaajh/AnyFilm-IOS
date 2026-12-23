package com.anyfilm.app.data.subtitle

/** One timed subtitle line. Times are milliseconds from the start of the video. */
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

// Compiled once: these used to be rebuilt for every block/cue while parsing.
private val BLANK_LINE_RUN = Regex("\n{2,}")
private val HTML_TAG = Regex("<[^>]+>")
private val ASS_OVERRIDE_BLOCK = Regex("\\{\\\\[^}]*}")
private val ASS_BRACE_BLOCK = Regex("\\{[^}]*}")
private val FORCED_LINE_BREAK = Regex("\\\\N", RegexOption.IGNORE_CASE)
private val HARD_SPACE = Regex("\\\\h", RegexOption.IGNORE_CASE)
private val HORIZONTAL_SPACE_RUN = Regex("[ \t]+")

/**
 * Parses SRT, WebVTT, ASS and SSA text into cues. SRT and WebVTT share the
 * `start --> end` timing line, while ASS/SSA `Dialogue:` lines are read from
 * `[Events]` (override tags such as `{\i1}` are dropped and `\N` becomes a
 * newline). Cues carrying the same text that overlap in time are merged, and
 * cues with an empty duration are skipped.
 */
fun parseSubtitleCues(raw: String): List<SubtitleCue> {
    val text = normalizeSubtitleText(raw)
    return mergeCues(parseAssCues(text) + parseTimedCues(text))
}

/**
 * Parses subtitle bytes into cues. A UTF-8, UTF-16LE or UTF-16BE BOM selects the
 * encoding; otherwise the bytes are decoded as UTF-8 and, when they are not
 * valid UTF-8, as Latin-1.
 */
fun parseSubtitleCues(raw: ByteArray): List<SubtitleCue> =
    parseSubtitleCues(decodeSubtitleText(raw))

/** The cue visible at [positionMs], if any. */
fun List<SubtitleCue>.cueAt(positionMs: Long): SubtitleCue? =
    firstOrNull { positionMs >= it.startMs && positionMs < it.endMs }

private fun normalizeSubtitleText(raw: String): String {
    var text = raw
    // UTF-16 text read through a single-byte charset keeps its BOM and NUL bytes.
    // When every char still fits in a byte, rebuild the original bytes and decode.
    if (('\u0000' in text || text.startsWith("\u00FF\u00FE") || text.startsWith("\u00FE\u00FF")) &&
        text.all { it.code <= 0xFF }
    ) {
        text = decodeSubtitleText(ByteArray(text.length) { text[it].code.toByte() })
    }
    if ('\u0000' in text) text = text.replace("\u0000", "")
    return text
        .removePrefix("\uFEFF")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
}

private fun parseAssCues(text: String): List<SubtitleCue> {
    val cues = mutableListOf<SubtitleCue>()
    var inEvents = false
    var startIndex = 1
    var endIndex = 2
    var textIndex = 9
    var fieldCount = 10
    for (rawLine in text.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("[") && line.endsWith("]")) {
            inEvents = line.equals("[Events]", ignoreCase = true)
            continue
        }
        if (inEvents && line.startsWith("Format:", ignoreCase = true)) {
            val fields = line.substringAfter(':').split(',').map { it.trim().lowercase() }
            if (fields.isNotEmpty()) fieldCount = fields.size
            fields.indexOf("start").takeIf { it >= 0 }?.let { startIndex = it }
            fields.indexOf("end").takeIf { it >= 0 }?.let { endIndex = it }
            fields.indexOf("text").takeIf { it >= 0 }?.let { textIndex = it }
            continue
        }
        if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
        val fields = line.substringAfter(':').split(',', limit = maxOf(fieldCount, textIndex + 1))
        val start = parseTime(fields.getOrNull(startIndex).orEmpty())
        val end = parseTime(fields.getOrNull(endIndex).orEmpty())
        val body = cleanAssText(fields.getOrNull(textIndex).orEmpty())
        if (start < 0 || end <= start || body.isEmpty()) continue
        cues.add(SubtitleCue(start, end, body))
    }
    return cues
}

private fun parseTimedCues(text: String): List<SubtitleCue> {
    val cues = mutableListOf<SubtitleCue>()
    for (block in text.split(BLANK_LINE_RUN)) {
        val lines = block.trim('\n').lines()
        if (lines.isEmpty()) continue
        val first = lines.first().trim()
        if (first.startsWith("WEBVTT") || first.startsWith("NOTE") || first.startsWith("STYLE") ||
            first.startsWith("REGION") || first.startsWith("[")
        ) continue
        if (lines.any { it.trimStart().startsWith("Dialogue:", ignoreCase = true) }) continue
        val timingIndex = if (lines.first().contains("-->")) 0 else 1
        if (timingIndex >= lines.size) continue
        val timing = lines[timingIndex]
        val arrow = timing.indexOf("-->")
        if (arrow < 0) continue
        val start = parseTime(timing.substring(0, arrow).trim())
        val end = parseTime(timing.substring(arrow + 3).trim().substringBefore(' ').trim())
        val body = lines.drop(timingIndex + 1).joinToString("\n").trim()
        if (start < 0 || end <= start || body.isEmpty()) continue
        cues.add(SubtitleCue(start, end, cleanCueText(body)))
    }
    return cues
}

/** Sorts by start time and merges overlapping cues that show exactly the same text. */
private fun mergeCues(cues: List<SubtitleCue>): List<SubtitleCue> {
    val merged = mutableListOf<SubtitleCue>()
    for (cue in cues.sortedBy { it.startMs }) {
        val last = merged.lastOrNull()
        if (last != null && last.text == cue.text && cue.startMs <= last.endMs) {
            if (cue.endMs > last.endMs) merged[merged.lastIndex] = last.copy(endMs = cue.endMs)
        } else {
            merged.add(cue)
        }
    }
    return merged
}

internal fun parseTime(value: String): Long {
    val clean = value.trim().replace(',', '.')
    if (clean.isEmpty()) return -1
    val parts = clean.split(':')
    if (parts.size > 3) return -1
    var total = 0.0
    for (part in parts) {
        val number = part.toDoubleOrNull() ?: return -1
        total = total * 60 + number
    }
    return (total * 1000).toLong().takeIf { it >= 0 } ?: -1
}

private fun cleanCueText(text: String): String = text
    .replace(HTML_TAG, "")
    .replace(ASS_OVERRIDE_BLOCK, "")
    .replace(FORCED_LINE_BREAK, "\n")
    .replace(HARD_SPACE, " ")
    .replace(HORIZONTAL_SPACE_RUN, " ")
    .trim()

private fun cleanAssText(text: String): String = text
    .replace(ASS_BRACE_BLOCK, "")
    .replace(FORCED_LINE_BREAK, "\n")
    .replace(HARD_SPACE, " ")
    .replace(HORIZONTAL_SPACE_RUN, " ")
    .trim()

private fun decodeSubtitleText(bytes: ByteArray): String = when {
    bytes.hasPrefix(0xEF, 0xBB, 0xBF) -> decodeUtf8OrLatin1(bytes, 3)
    bytes.hasPrefix(0xFF, 0xFE) -> decodeUtf16(bytes, 2, littleEndian = true)
    bytes.hasPrefix(0xFE, 0xFF) -> decodeUtf16(bytes, 2, littleEndian = false)
    else -> decodeUtf8OrLatin1(bytes, 0)
}

private fun ByteArray.hasPrefix(vararg prefix: Int): Boolean {
    if (size < prefix.size) return false
    for (i in prefix.indices) {
        if ((this[i].toInt() and 0xFF) != prefix[i]) return false
    }
    return true
}

private fun decodeUtf8OrLatin1(bytes: ByteArray, offset: Int): String =
    decodeUtf8OrNull(bytes, offset) ?: decodeLatin1(bytes, offset)

/** Decodes strict UTF-8, or returns null when the bytes are malformed. */
private fun decodeUtf8OrNull(bytes: ByteArray, offset: Int): String? {
    var i = offset
    while (i < bytes.size) {
        val lead = bytes[i].toInt() and 0xFF
        val extra = when {
            lead <= 0x7F -> 0
            lead in 0xC2..0xDF -> 1
            lead in 0xE0..0xEF -> 2
            lead in 0xF0..0xF4 -> 3
            else -> return null
        }
        if (i + extra >= bytes.size) return null
        if (extra >= 1) {
            val next = bytes[i + 1].toInt() and 0xFF
            if ((next and 0xC0) != 0x80) return null
            if (extra == 2 && ((lead == 0xE0 && next < 0xA0) || (lead == 0xED && next >= 0xA0))) return null
            if (extra == 3 && ((lead == 0xF0 && next < 0x90) || (lead == 0xF4 && next >= 0x90))) return null
        }
        for (j in 2..extra) {
            if ((bytes[i + j].toInt() and 0xC0) != 0x80) return null
        }
        i += extra + 1
    }
    return bytes.decodeToString(offset, bytes.size)
}

private fun decodeLatin1(bytes: ByteArray, offset: Int): String =
    buildString(bytes.size - offset) {
        for (i in offset until bytes.size) append((bytes[i].toInt() and 0xFF).toChar())
    }

private fun decodeUtf16(bytes: ByteArray, offset: Int, littleEndian: Boolean): String {
    val text = StringBuilder((bytes.size - offset) / 2)
    var i = offset
    while (i + 1 < bytes.size) {
        val first = bytes[i].toInt() and 0xFF
        val second = bytes[i + 1].toInt() and 0xFF
        val codeUnit = if (littleEndian) first or (second shl 8) else (first shl 8) or second
        text.append(codeUnit.toChar())
        i += 2
    }
    return text.toString()
}
