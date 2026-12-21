package com.anyfilm.app.data

import androidx.compose.runtime.mutableStateListOf
import com.anyfilm.app.data.download.PlatformFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** One playback position, keyed by title/season/episode. */
@Serializable
data class WatchEntry(
    val key: String,
    val title: String,
    val subjectId: String = "",
    val resourceId: String? = null,
    val se: Int = 1,
    val ep: Int = 1,
    val isSeries: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val posterUrl: String = "",
    val streamUrl: String = "",
    val cookie: String = "",
    val updatedAt: Long = 0L,
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val episodeLabel: String
        get() = if (isSeries) "S${se}E$ep" else "Film"

    val positionLabel: String
        get() {
            val minutes = positionMs / 60_000
            val seconds = (positionMs % 60_000) / 1000
            return "$minutes:${seconds.toString().padStart(2, '0')}"
        }
}

/** Continue-watching / history store persisted next to the offline library. */
@OptIn(ExperimentalTime::class)
object WatchHistory {
    private const val FILE = "watch-history.json"
    private const val MAX_ENTRIES = 100
    private const val MIN_SAVED_POSITION_MS = 1_000L
    private const val MIN_RESUME_MS = 5_000L

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    val entries = mutableStateListOf<WatchEntry>()

    private var loaded = false

    fun keyOf(mediaId: String, se: Int, ep: Int): String = "$mediaId:$se:$ep"

    fun load() {
        if (loaded) return
        loaded = true
        val raw = PlatformFiles.readText(FILE) ?: return
        runCatching { json.decodeFromString<List<WatchEntry>>(raw) }
            .getOrNull()
            ?.sortedByDescending { it.updatedAt }
            ?.let { entries.addAll(it.take(MAX_ENTRIES)) }
    }

    fun resumeFor(mediaId: String, se: Int, ep: Int): WatchEntry? =
        entries.firstOrNull { it.key == keyOf(mediaId, se, ep) && it.positionMs >= MIN_RESUME_MS }

    /** Upserts a position; finished titles (>=95%) are dropped instead of resumed. */
    fun save(entry: WatchEntry) {
        entries.removeAll { it.key == entry.key }
        val finished = entry.durationMs > 0 && entry.positionMs >= entry.durationMs * 95 / 100
        if (!finished && entry.positionMs >= MIN_SAVED_POSITION_MS) {
            entries.add(
                0,
                entry.copy(updatedAt = Clock.System.now().toEpochMilliseconds()),
            )
        }
        while (entries.size > MAX_ENTRIES) entries.removeAt(entries.lastIndex)
        persist()
    }

    fun remove(key: String) {
        entries.removeAll { it.key == key }
        persist()
    }

    fun clear() {
        entries.clear()
        persist()
    }

    private fun persist() {
        runCatching { PlatformFiles.writeTextAtomic(FILE, json.encodeToString(entries.toList())) }
    }
}
