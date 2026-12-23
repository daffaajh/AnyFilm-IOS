package com.anyfilm.app.data

import androidx.compose.runtime.snapshotFlow
import com.anyfilm.app.data.backend.BackendHistoryItem
import com.anyfilm.app.data.backend.SharedBackendClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * Two-way watch-history sync with the shared account backend.
 *
 * [start] pulls the account history (newest 100 entries) and merges it into
 * [WatchHistory] - newer local progress always wins - then watches
 * [WatchHistory.entries] and pushes changed entries back after a short debounce.
 * A pull never echoes back: entries received from the backend are marked as
 * already synced before they are merged.
 *
 * All network failures are logged with `println` and swallowed: syncing must
 * never disturb playback or navigation. Watchlist sync is intentionally absent
 * until the app has a watchlist store to push.
 *
 * Call [start]/[stop] from the app lifecycle; the service owns its coroutine scope.
 */
object SyncService {
    /** Same cap as [WatchHistory] so one pull covers the whole local history. */
    private const val PAGE_SIZE = 100
    private const val DEBOUNCE_MS = 3_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var running = false

    /**
     * Starts syncing when the account is logged in; without a session it does
     * nothing. Repeated calls while running are ignored.
     */
    fun start() {
        if (running) return
        if (!SharedBackendClient.isLoggedIn) {
            println("SyncService: not logged in, watch history sync stays off")
            return
        }
        WatchHistory.load()
        running = true
        job = scope.launch {
            try {
                // Baseline lives only for this run: a different account may log in
                // before the next start, so nothing is trusted across runs.
                val synced = mutableMapOf<String, EntrySignature>()
                pullHistory(synced)
                pushPending(synced)
                observeLocalChanges(synced)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("SyncService: sync stopped: ${e.message}")
            } finally {
                running = false
            }
        }
    }

    /** Stops syncing; safe to call when not running. */
    fun stop() {
        running = false
        job?.cancel()
        job = null
    }

    // ── Pull ─────────────────────────────────────────────────────────────────

    private suspend fun pullHistory(synced: MutableMap<String, EntrySignature>) {
        try {
            val remote = SharedBackendClient.getHistory(limit = PAGE_SIZE, offset = 0)
            // Mark before merging so the merge itself is never pushed back.
            for (item in remote) synced[item.key] = item.signature()
            WatchHistory.mergeRemote(remote.map { it.toWatchEntry() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("SyncService: pull watch history failed: ${e.message}")
        }
    }

    // ── Push ─────────────────────────────────────────────────────────────────

    /**
     * Debounced push: [debounce] waits for a quiet period, and [collect] runs the
     * pushes one at a time so a slow request is never cancelled by the next save.
     */
    @OptIn(FlowPreview::class)
    private suspend fun observeLocalChanges(synced: MutableMap<String, EntrySignature>) {
        snapshotFlow { WatchHistory.entries.toList() }
            .debounce(DEBOUNCE_MS)
            .collect {
                pushPending(synced)
            }
    }

    /** Pushes only entries whose signature differs from the last synced one. */
    private suspend fun pushPending(synced: MutableMap<String, EntrySignature>) {
        if (!SharedBackendClient.isLoggedIn) return
        val liveKeys = WatchHistory.entries.mapTo(mutableSetOf()) { it.key }
        synced.keys.retainAll(liveKeys)
        for (entry in WatchHistory.entries.toList()) {
            if (synced[entry.key] == entry.signature()) continue
            try {
                if (!SharedBackendClient.putHistory(entry.toBackendItem())) {
                    // Permanent rejection (bad payload): retrying the same entry is pointless.
                    println("SyncService: backend rejected history entry ${entry.key}")
                }
                synced[entry.key] = entry.signature()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One log is enough: stop this round, the next local change retries.
                println("SyncService: push watch history failed: ${e.message}")
                return
            }
        }
    }

    // ── Mapping ──────────────────────────────────────────────────────────────

    /** Fields that decide whether a history entry still needs a push. */
    private data class EntrySignature(
        val positionMs: Long,
        val durationMs: Long,
        val updatedAt: Long,
    )

    private fun WatchEntry.signature() = EntrySignature(positionMs, durationMs, updatedAt)

    private fun BackendHistoryItem.signature() = EntrySignature(positionMs, durationMs, updatedAt)

    // Mirrors the backend history item (see backend/src/services/history.service.js).
    private fun WatchEntry.toBackendItem() = BackendHistoryItem(
        key = key,
        title = title,
        subjectId = subjectId,
        season = se,
        episode = ep,
        positionMs = positionMs,
        durationMs = durationMs,
        posterUrl = posterUrl,
        updatedAt = updatedAt,
    )

    /**
     * Backend entries only carry progress metadata; stream URLs and cookies stay
     * local, so they are inherited from the matching local entry when present.
     */
    private fun BackendHistoryItem.toWatchEntry(): WatchEntry {
        val local = WatchHistory.entries.firstOrNull { it.key == key }
        return WatchEntry(
            key = key,
            title = title,
            subjectId = subjectId,
            resourceId = local?.resourceId,
            se = season,
            ep = episode,
            isSeries = local?.isSeries ?: (season > 1 || episode > 1),
            positionMs = positionMs,
            durationMs = durationMs,
            posterUrl = posterUrl,
            streamUrl = local?.streamUrl.orEmpty(),
            cookie = local?.cookie.orEmpty(),
            updatedAt = updatedAt,
        )
    }
}
