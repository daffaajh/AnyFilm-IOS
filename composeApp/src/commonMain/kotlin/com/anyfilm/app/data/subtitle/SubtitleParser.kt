package com.anyfilm.app.data.subtitle

/** One timed subtitle line. Times are milliseconds from the start of the video. */
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Parses SRT and WebVTT into cues. Both formats share the `start --> end` timing line,
 * so one parser handles them; VTT headers/metadata blocks are skipped.
 */
fun parseSubtitleCues(raw: String): List<SubtitleCue> {
    val text = raw
        .removePrefix("\uFEFF")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
    val cues = mutableListOf<SubtitleCue>()
    for (block in text.split(Regex("\n{2,}"))) {
        val lines = block.trim('\n').lines().filter { it.isNotBlank() || it.isEmpty() }
        if (lines.isEmpty()) continue
        val first = lines.first().trim()
        if (first.startsWith("WEBVTT") || first.startsWith("NOTE") || first.startsWith("STYLE")) continue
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
    return cues.sortedBy { it.startMs }
}

/** The cue visible at [positionMs], if any. */
fun List<SubtitleCue>.cueAt(positionMs: Long): SubtitleCue? =
    firstOrNull { positionMs >= it.startMs && positionMs < it.endMs }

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
    .replace(Regex("<[^>]+>"), "")
    .replace(Regex("\\{\\\\[^}]*}"), "")
    .replace(Regex("\\\\N", RegexOption.IGNORE_CASE), "\n")
    .replace(Regex("[ \t]+"), " ")
    .trim()
