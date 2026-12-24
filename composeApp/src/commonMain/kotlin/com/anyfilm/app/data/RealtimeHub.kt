package com.anyfilm.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.anyfilm.app.data.backend.SharedBackendClient
import com.anyfilm.app.data.network.createHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** One event pushed by the backend over the realtime WebSocket (`/ws`). */
data class RealtimeEvent(
    val type: Type,
    /** Monotonic id so two identical events still count as a state change. */
    val seq: Long = 0,
    val rawType: String = "",
    val title: String = "",
    val message: String = "",
    val posterUrl: String = "",
    val url: String = "",
    val deviceId: String = "",
    /** Device the event came from (`handoff`), or the device targeted by `handoff-sent`. */
    val deviceName: String = "",
    /** Sender device exactly as the backend names it (`fromDeviceName` alias). */
    val fromDeviceName: String = "",
    val targetDeviceId: String = "",
    val targetDeviceName: String = "",
    val online: Boolean? = null,
    /** Episode metadata, inherited from [session] when the backend nests it there. */
    val se: Int? = null,
    val ep: Int? = null,
    val isSeries: Boolean? = null,
    val session: HandoffSession? = null,
) {
    /**
     * [PlaybackConflict] means another device now owns the account's single
     * stream: the message is "<device> sedang menonton, silahkan keluar".
     */
    enum class Type { Ready, NewFilm, Handoff, HandoffSent, PlaybackConflict, Presence, SessionRevoked, Unknown }
}

/**
 * Playback session carried by `handoff` / `handoff-sent`. Everything is
 * optional: the server may only know the title and position, while richer
 * payloads also carry the provider ids needed to resolve the stream again.
 */
data class HandoffSession(
    val id: String = "",
    val title: String = "",
    val posterUrl: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val deviceId: String = "",
    val deviceName: String = "",
    val subjectId: String? = null,
    val resourceId: String? = null,
    val streamUrl: String = "",
    val cookie: String = "",
    val se: Int? = null,
    val ep: Int? = null,
    val isSeries: Boolean? = null,
)

/**
 * In-app realtime channel to the backend WebSocket.
 *
 * The newest event lands in [lastEvent]; banner-worthy events (new film,
 * handoff) also queue in [pending] and are removed with [consume] once shown,
 * so a dismissed banner never replays. [isConnected] mirrors the socket state
 * for the app's online indicator. The socket reconnects with exponential
 * backoff (2s → 30s) while it is not stopped and the account is still logged
 * in; it never reconnects while logged out.
 *
 * Presence: while the socket is open a `{"type":"ping"}` packet is sent every
 * [HEARTBEAT_MS] (10s, matching the server timeout window). [goOffline] sends
 * `{"type":"away"}` when the app leaves the foreground so the device shows
 * offline in the admin dashboard immediately instead of after the server's
 * heartbeat timeout.
 */
object RealtimeHub {
    private const val MIN_BACKOFF_MS = 2_000L
    private const val MAX_BACKOFF_MS = 30_000L
    private const val LOGIN_RETRY_MS = 5_000L

    /** Presence heartbeat cadence required by the backend (10 seconds). */
    const val HEARTBEAT_MS = 10_000L
    private const val AWAY_FLUSH_MS = 700L
    private const val PING_FRAME = """{"type":"ping"}"""
    private const val AWAY_FRAME = """{"type":"away"}"""

    /** Old banners are obsolete anyway; keep the queue from growing forever. */
    private const val MAX_PENDING = 8

    var lastEvent by mutableStateOf<RealtimeEvent?>(null)

    /** True while the WebSocket is open; drives the app's online indicator. */
    var isConnected by mutableStateOf(false)
        private set

    private val pendingEvents = mutableStateListOf<RealtimeEvent>()

    /** Banner-worthy events not consumed yet, oldest first. */
    val pending: List<RealtimeEvent> get() = pendingEvents

    /** Newest event waiting for a banner (the one shown), or null when nothing is queued. */
    val currentEvent: RealtimeEvent? get() = pendingEvents.lastOrNull()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var connection: Job? = null
    private var activeSession: DefaultClientWebSocketSession? = null
    private var running = false

    /** Bumped on every start/stop/goOffline so an old connection loop exits. */
    private var generation = 0L
    private var sequence = 0L

    fun start() {
        if (running && connection?.isActive == true) return
        running = true
        val gen = ++generation
        connection?.cancel()
        connection = scope.launch { connectLoop(gen) }
    }

    fun stop() {
        running = false
        generation += 1
        connection?.cancel()
        connection = null
        activeSession = null
        isConnected = false
    }

    /**
     * App left the foreground (background / terminating): tell the server the
     * device is away right now and stop reconnecting until [start] is called
     * again. The server frees any playback session owned by this device.
     */
    fun goOffline() {
        running = false
        generation += 1
        isConnected = false
        val session = activeSession
        activeSession = null
        val job = connection
        connection = null
        if (session == null) {
            job?.cancel()
            return
        }
        // Enqueue `away` before anything is cancelled so it flushes over the
        // live socket; the server closes the socket in response.
        val queued = runCatching { session.outgoing.trySend(Frame.Text(AWAY_FRAME)) }.isSuccess
        scope.launch {
            try {
                if (queued) delay(AWAY_FLUSH_MS)
                withTimeoutOrNull(500) {
                    session.close(CloseReason(CloseReason.Codes.NORMAL, "away"))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Socket already gone.
            } finally {
                job?.cancel()
            }
        }
    }

    private suspend fun connectLoop(gen: Long) {
        var backoff = MIN_BACKOFF_MS
        while (gen == generation && currentCoroutineContext().isActive) {
            // Login/logout can happen from the shell while this loop is alive;
            // isLoggedIn is a plain getter, so wait for it instead of exiting.
            if (!SharedBackendClient.isLoggedIn) {
                backoff = MIN_BACKOFF_MS
                delay(LOGIN_RETRY_MS)
                continue
            }
            val url = SharedBackendClient.wsUrl()
            if (url.isNullOrBlank()) {
                delay(backoff)
                backoff = nextBackoff(backoff)
                continue
            }
            val client = openClient()
            var openedSession: DefaultClientWebSocketSession? = null
            try {
                client.webSocket(url) {
                    val session = this
                    openedSession = session
                    activeSession = session
                    isConnected = true
                    // Presence heartbeat: a packet every 10 seconds keeps the
                    // device online on the server and in the admin dashboard.
                    val heartbeat = launch {
                        while (isActive) {
                            delay(HEARTBEAT_MS)
                            if (gen != generation) break
                            try {
                                session.send(Frame.Text(PING_FRAME))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                                break
                            }
                        }
                    }
                    try {
                        for (frame in incoming) {
                            if (frame !is Frame.Text) continue
                            val event = parseEvent(frame.readText())
                            // A server `ready` means the session is healthy again.
                            if (event.type == RealtimeEvent.Type.Ready) backoff = MIN_BACKOFF_MS
                            publish(event)
                        }
                    } finally {
                        heartbeat.cancel()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Handshake failed or connection dropped: reconnect below.
            } finally {
                // Only the loop that still owns the active socket flips the
                // indicator; a reconnect may already have installed a new one.
                if (openedSession != null && activeSession === openedSession) {
                    activeSession = null
                    isConnected = false
                }
                client.close()
            }
            if (gen != generation) break
            // Logged out while connected: wait for the next login instead of
            // burning the backoff on doomed handshakes.
            if (!SharedBackendClient.isLoggedIn) {
                backoff = MIN_BACKOFF_MS
                continue
            }
            delay(backoff)
            backoff = nextBackoff(backoff)
        }
    }

    /**
     * Records a new event and queues it when it deserves a banner. Every event
     * gets a fresh [RealtimeEvent.seq], so equal payloads still count as new.
     */
    private fun publish(event: RealtimeEvent) {
        lastEvent = event
        // The account logged this device out elsewhere: drop the local session
        // so the UI falls back to the login form instead of retrying forever.
        if (event.type == RealtimeEvent.Type.SessionRevoked) {
            // No banner from the dead session may survive into the next login.
            pendingEvents.clear()
            SharedBackendClient.logout()
            return
        }
        if (event.type != RealtimeEvent.Type.NewFilm &&
            event.type != RealtimeEvent.Type.Handoff &&
            event.type != RealtimeEvent.Type.PlaybackConflict
        ) {
            return
        }
        pendingEvents.add(event)
        while (pendingEvents.size > MAX_PENDING) pendingEvents.removeAt(0)
    }

    /**
     * Fallback for a playback conflict detected over HTTP (heartbeat 409) when
     * the socket event may not arrive: feeds the same PlaybackConflict path so
     * the player exits and the banner says "<device> sedang menonton, silahkan
     * keluar".
     */
    fun reportPlaybackConflict(deviceId: String, deviceName: String, message: String) {
        publish(
            RealtimeEvent(
                type = RealtimeEvent.Type.PlaybackConflict,
                seq = ++sequence,
                rawType = "playback-conflict",
                deviceId = deviceId,
                deviceName = deviceName,
                message = message,
            ),
        )
    }

    /**
     * Marks [event] (default: the current banner) as seen. Banners replace each
     * other, so everything queued before it is dropped too and consuming can
     * never bring an older event back. Safe to call more than once.
     */
    fun consume(event: RealtimeEvent? = pendingEvents.lastOrNull()) {
        if (event == null) return
        val index = pendingEvents.indexOfFirst { it.seq == event.seq }
        if (index < 0) return
        repeat(index + 1) { pendingEvents.removeAt(0) }
    }

    private fun nextBackoff(current: Long): Long = (current * 2).coerceAtMost(MAX_BACKOFF_MS)

    /**
     * The shared factory may or may not install the WebSockets plugin; add it
     * only when missing so a double install never kills the connection.
     */
    private fun openClient(): HttpClient {
        val base = createHttpClient()
        return if (base.pluginOrNull(WebSockets) != null) base
        else base.config { install(WebSockets) }
    }

    // ── Tolerant JSON parsing ────────────────────────────────────────────
    // The server owns the payload shape and may add/rename fields, so every
    // read is optional, tries several aliases and never throws.

    private fun parseEvent(raw: String): RealtimeEvent {
        val seq = ++sequence
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return RealtimeEvent(type = RealtimeEvent.Type.Unknown, seq = seq)
        val rawType = root.text("type", "event")
        val type = when (rawType.lowercase().replace('_', '-')) {
            "ready" -> RealtimeEvent.Type.Ready
            "new-film", "newfilm" -> RealtimeEvent.Type.NewFilm
            "handoff" -> RealtimeEvent.Type.Handoff
            "handoff-sent", "handoffsent" -> RealtimeEvent.Type.HandoffSent
            "playback-conflict", "playbackconflict", "device-conflict" ->
                RealtimeEvent.Type.PlaybackConflict
            "session-revoked", "sessionrevoked" -> RealtimeEvent.Type.SessionRevoked
            "presence" -> RealtimeEvent.Type.Presence
            else -> RealtimeEvent.Type.Unknown
        }
        val session = parseSession(root)
        val fromDeviceName = root.text(
            "fromDeviceName",
            "from_device_name",
            "sourceDeviceName",
            "source_device_name",
            "fromDevice",
        )
        return RealtimeEvent(
            type = type,
            seq = seq,
            rawType = rawType,
            title = root.text("title", "name").ifBlank { session?.title.orEmpty() },
            message = root.text("message", "body"),
            posterUrl = root.text("posterUrl", "poster", "poster_url", "posterPath", "poster_path")
                .ifBlank { session?.posterUrl.orEmpty() },
            url = root.text("url", "link"),
            deviceId = root.text("deviceId", "device_id"),
            deviceName = fromDeviceName.ifBlank {
                root.text("deviceName", "device_name", "device")
            }.ifBlank { session?.deviceName.orEmpty() },
            fromDeviceName = fromDeviceName,
            targetDeviceId = root.text("targetDeviceId", "target_device_id"),
            targetDeviceName = root.text("targetDeviceName", "target_device"),
            online = root.bool("online", "connected", "present"),
            se = root.intOrNull("se", "season", "seasonNumber", "season_number")
                ?.takeIf { it > 0 } ?: session?.se,
            ep = root.intOrNull("ep", "episode", "episodeNumber", "episode_number")
                ?.takeIf { it > 0 } ?: session?.ep,
            isSeries = root.bool("isSeries", "is_series", "series")
                ?: session?.isSeries,
            session = session,
        )
    }

    private fun parseSession(root: JsonObject): HandoffSession? {
        val source = root.obj("session", "playback", "data") ?: root
        val title = source.text("title", "name")
        val positionMs = source.long("positionMs", "position", "position_ms")
        val durationMs = source.long("durationMs", "duration", "duration_ms")
        val streamUrl = source.text("streamUrl", "stream_url")
        val subjectId = source.text("subjectId", "subject_id", "mediaId")
        val resourceId = source.text("resourceId", "resource_id")
        val id = source.text("id", "sessionId")
        val posterUrl = source.text("posterUrl", "poster", "poster_url", "posterPath", "poster_path")
        val se = source.intOrNull("se", "season", "seasonNumber", "season_number")
            ?.takeIf { it > 0 }
        val ep = source.intOrNull("ep", "episode", "episodeNumber", "episode_number")
            ?.takeIf { it > 0 }
        val hasContent = title.isNotBlank() || positionMs > 0 || durationMs > 0 ||
            streamUrl.isNotBlank() || subjectId.isNotBlank() || id.isNotBlank() ||
            posterUrl.isNotBlank() || se != null || ep != null
        if (!hasContent) return null
        return HandoffSession(
            id = id,
            title = title,
            posterUrl = posterUrl,
            positionMs = positionMs,
            durationMs = durationMs,
            deviceId = source.text("deviceId", "device_id"),
            deviceName = source.text(
                "deviceName",
                "device_name",
                "fromDeviceName",
                "from_device_name",
                "sourceDeviceName",
                "device",
            ),
            subjectId = subjectId.takeIf { it.isNotBlank() },
            resourceId = resourceId.takeIf { it.isNotBlank() },
            streamUrl = streamUrl,
            cookie = source.text("cookie", "streamCookie"),
            se = se,
            ep = ep,
            isSeries = source.bool("isSeries", "is_series", "series"),
        )
    }

    private fun JsonObject.text(vararg keys: String): String {
        for (key in keys) {
            val found = when (val value = this[key]) {
                is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }
                is JsonObject -> value.text("name", "deviceName", "title", "id")
                else -> null
            }
            if (found != null) return found
        }
        return ""
    }

    private fun JsonObject.longOrNull(vararg keys: String): Long? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            val parsed = value.longOrNull ?: value.doubleOrNull?.toLong()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun JsonObject.long(vararg keys: String): Long = longOrNull(*keys) ?: 0L

    private fun JsonObject.intOrNull(vararg keys: String): Int? = longOrNull(*keys)?.toInt()

    private fun JsonObject.bool(vararg keys: String): Boolean? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            value.booleanOrNull?.let { return it }
            when (value.contentOrNull?.trim()?.lowercase()) {
                "1", "yes", "on" -> return true
                "0", "no", "off" -> return false
            }
        }
        return null
    }

    private fun JsonObject.obj(vararg keys: String): JsonObject? {
        for (key in keys) {
            val value = this[key] as? JsonObject
            if (value != null) return value
        }
        return null
    }
}
