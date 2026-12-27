package com.anyfilm.app.data.backend

import com.anyfilm.app.data.AppStorage
import com.anyfilm.app.data.network.createHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

private const val KEY_BASE_URL = "backend_url"
private const val KEY_ACCESS_TOKEN = "backend_access_token"
private const val KEY_REFRESH_TOKEN = "backend_refresh_token"
private const val KEY_USER = "backend_auth_user"
private const val KEY_DEVICE_ID = "backend_device_id"
private const val KEY_DEVICE_NAME = "backend_device_name"
private const val KEY_DEVICE_PLATFORM = "backend_device_platform"

private const val DEFAULT_DEVICE_NAME = "iPhone"

private val BackendJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/** A failed backend call: HTTP [status], machine-readable [code] and a user-facing message. */
class BackendException(
    val status: Int,
    val code: String,
    message: String,
    /** Set on 409 device_busy: the device currently holding the stream. */
    val activeDeviceId: String? = null,
    /** Set on 409 device_busy: name of the device currently holding the stream. */
    val activeDeviceName: String = "",
) : Exception(message)

/**
 * Client for the AnyFilm coordination backend: accounts, devices, synced
 * library/history, the single playback session and the notification feed.
 *
 * Tokens, the signed-in user and the registered device id are persisted in
 * [AppStorage] under `backend_*` keys; on iOS the ones containing "token" or
 * "auth" land in the Keychain automatically. The base URL defaults to
 * [DEFAULT_BASE_URL] and can be overridden through the `backend_url` key.
 *
 * The access token is short-lived: a 401 refreshes it once with the refresh
 * token and replays the request; if the refresh fails the session is cleared.
 */
class BackendClient {
    private val client: HttpClient by lazy {
        createHttpClient().config {
            install(ContentNegotiation) {
                json(BackendJson)
            }
        }
    }

    private val refreshMutex = Mutex()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var accessToken: String? = AppStorage.getString(KEY_ACCESS_TOKEN)
    private var refreshToken: String? = AppStorage.getString(KEY_REFRESH_TOKEN)
    private var user: BackendUser? = loadUser()
    private var device: BackendDevice? = loadDevice()

    var baseUrl: String
        get() = AppStorage.getString(KEY_BASE_URL)?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_BASE_URL
        set(value) {
            val clean = value.trim().trimEnd('/')
            if (clean.isEmpty()) AppStorage.remove(KEY_BASE_URL) else AppStorage.putString(KEY_BASE_URL, clean)
        }

    val isLoggedIn: Boolean get() = user != null && !accessToken.isNullOrBlank()
    val currentUser: BackendUser? get() = user
    val currentDevice: BackendDevice? get() = if (isLoggedIn) device else null

    // ── Auth ────────────────────────────────────────────────────────────────

    suspend fun register(email: String, password: String): BackendSession =
        authenticate("/v1/auth/register", email, password)

    suspend fun login(email: String, password: String): BackendSession =
        authenticate("/v1/auth/login", email, password)

    /**
     * Changes the account password and stores the rotated session: the backend
     * revokes the old tokens, so the new ones replace them immediately.
     */
    suspend fun changePassword(currentPassword: String, newPassword: String): BackendSession {
        val response = call(HttpMethod.Post, "/v1/auth/change-password", buildJsonObject {
            put("currentPassword", currentPassword)
            put("newPassword", newPassword)
        })
        val session = BackendJson
            .decodeFromString(AuthResponse.serializer(), response.bodyAsText())
            .toSession()
        saveSession(session)
        return session
    }

    /** Clears the local session immediately and revokes the refresh token in the background. */
    fun logout() {
        val refresh = refreshToken
        logoutLocally()
        if (refresh != null) {
            backgroundScope.launch { revokeRefreshToken(refresh) }
        }
    }

    /** Signs every device out (best effort) and clears this device's session. */
    fun logoutAll() {
        val token = accessToken
        logoutLocally()
        if (token != null) {
            backgroundScope.launch {
                try {
                    val response = client.post(buildUrl("/v1/auth/logout-all")) {
                        header(HttpHeaders.Authorization, "Bearer $token")
                    }
                    discard(response)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Deletes the account on the server (best effort) and wipes the local session. */
    fun deleteAccount() {
        val token = accessToken
        logoutLocally()
        clearDevice()
        if (token != null) {
            backgroundScope.launch {
                try {
                    val response = client.delete(buildUrl("/v1/auth/account")) {
                        header(HttpHeaders.Authorization, "Bearer $token")
                    }
                    discard(response)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    private suspend fun authenticate(path: String, email: String, password: String): BackendSession {
        val response = client.post(buildUrl(path)) {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("email", email.trim())
                put("password", password)
            })
        }
        response.throwIfError()
        val auth = BackendJson.decodeFromString(AuthResponse.serializer(), response.bodyAsText())
        val session = auth.toSession()
        saveSession(session)
        ensureDevice()
        return session
    }

    // ── Devices ─────────────────────────────────────────────────────────────

    suspend fun listDevices(): List<BackendDevice> {
        val response = call(HttpMethod.Get, "/v1/devices")
        return BackendJson.decodeFromString(ListSerializer(BackendDevice.serializer()), response.bodyAsText())
    }

    suspend fun registerDevice(
        name: String,
        platform: String = "ios",
        // The iOS app is the mobile client: it can hand the session to a TV,
        // but is not itself a TV (the backend treats supportsTv sources as TV).
        supportsTv: Boolean = false,
    ): BackendDevice {
        val response = call(HttpMethod.Post, "/v1/devices", buildJsonObject {
            put("name", name)
            put("platform", platform)
            put("supportsTv", supportsTv)
        })
        return saveDevice(BackendJson.decodeFromString(BackendDevice.serializer(), response.bodyAsText()))
    }

    suspend fun renameDevice(deviceId: String, name: String): BackendDevice {
        val response = call(
            HttpMethod.Patch,
            "/v1/devices/${deviceId.encodeURLPathPart()}",
            buildJsonObject { put("name", name) },
        )
        val renamed = BackendJson.decodeFromString(BackendDevice.serializer(), response.bodyAsText())
        if (renamed.id == device?.id) saveDevice(renamed)
        return renamed
    }

    /**
     * Logs out one device of the account: the server revokes that device's
     * refresh tokens, closes its realtime socket and forgets the device.
     * Logging out the current device also clears this app's session.
     */
    suspend fun logoutDevice(deviceId: String) {
        val response = call(HttpMethod.Delete, "/v1/devices/${deviceId.encodeURLPathPart()}")
        discard(response)
        if (deviceId == device?.id) {
            clearDevice()
            logout()
        }
    }

    suspend fun registerPushToken(token: String) {
        val deviceId = requireDeviceId()
        call(
            HttpMethod.Post,
            "/v1/devices/${deviceId.encodeURLPathPart()}/push-token",
            buildJsonObject {
                put("token", token)
                put("platform", device?.platform ?: "ios")
            },
        )
    }

    /** Registers this device on first login, or restores the id already saved for the account. */
    private suspend fun ensureDevice() {
        if (!isLoggedIn) throw BackendException(401, "unauthorized", "Belum login")
        val storedId = device?.id
        if (storedId != null) {
            val existing = listDevices().firstOrNull { it.id == storedId }
            if (existing != null) {
                saveDevice(existing)
                return
            }
        }
        registerDevice(DEFAULT_DEVICE_NAME, "ios")
    }

    private suspend fun requireDeviceId(): String {
        device?.id?.takeIf { it.isNotBlank() }?.let { return it }
        ensureDevice()
        return device?.id?.takeIf { it.isNotBlank() }
            ?: throw BackendException(400, "no_device", "Perangkat belum terdaftar")
    }

    // ── Library ─────────────────────────────────────────────────────────────

    /** Returns (watchlist, favourites) for the account. */
    suspend fun getLibrary(): Pair<List<BackendLibraryItem>, List<BackendLibraryItem>> {
        val response = call(HttpMethod.Get, "/v1/library")
        val root = BackendJson.parseToJsonElement(response.bodyAsText()).jsonObject
        return root.libraryItems("watchlist") to root.libraryItems("favorites")
    }

    /**
     * Adds/updates a watchlist entry. Returns false when the backend rejects
     * the payload; network and auth failures are thrown.
     */
    suspend fun putWatchlist(id: String, title: String, posterUrl: String = "", provider: String = ""): Boolean =
        attempt {
            call(HttpMethod.Put, "/v1/library/watchlist", buildJsonObject {
                put("id", id)
                put("title", title)
                put("posterUrl", posterUrl)
                put("provider", provider)
            })
        }

    suspend fun removeWatchlist(id: String): Boolean = attempt {
        call(HttpMethod.Delete, "/v1/library/watchlist/${id.encodeURLPathPart()}")
    }

    // ── Watch history ───────────────────────────────────────────────────────

    suspend fun putHistory(item: BackendHistoryItem): Boolean = attempt {
        call(HttpMethod.Put, "/v1/history", buildJsonObject {
            put("key", item.key)
            put("title", item.title)
            put("subjectId", item.subjectId)
            put("season", item.season)
            put("episode", item.episode)
            put("positionMs", item.positionMs)
            put("durationMs", item.durationMs)
            put("posterUrl", item.posterUrl)
        })
    }

    suspend fun getHistory(limit: Int = 50, offset: Int = 0): BackendHistoryPage {
        val response = call(
            HttpMethod.Get,
            "/v1/history",
            query = mapOf("limit" to limit.toString(), "offset" to offset.toString()),
        )
        return BackendJson.decodeFromString(BackendHistoryPage.serializer(), response.bodyAsText())
    }

    // ── Playback ────────────────────────────────────────────────────────────

    suspend fun startPlayback(
        title: String,
        positionMs: Long,
        durationMs: Long,
        posterUrl: String = "",
    ): PlaybackSession {
        val deviceId = requireDeviceId()
        val response = call(HttpMethod.Post, "/v1/playback/start", buildJsonObject {
            put("deviceId", deviceId)
            put("title", title)
            put("posterUrl", posterUrl)
            put("positionMs", positionMs)
            put("durationMs", durationMs)
        })
        return BackendJson.decodeFromString(PlaybackSession.serializer(), response.bodyAsText())
    }

    suspend fun heartbeat(positionMs: Long, durationMs: Long) {
        val deviceId = requireDeviceId()
        call(HttpMethod.Post, "/v1/playback/heartbeat", buildJsonObject {
            put("deviceId", deviceId)
            put("positionMs", positionMs)
            put("durationMs", durationMs)
        })
    }

    suspend fun stopPlayback() {
        val deviceId = requireDeviceId()
        call(HttpMethod.Post, "/v1/playback/stop", buildJsonObject { put("deviceId", deviceId) })
    }

    suspend fun activePlayback(): PlaybackSession? {
        val response = call(HttpMethod.Get, "/v1/playback/active")
        val text = response.bodyAsText().trim()
        if (text.isEmpty() || text == "null") return null
        return BackendJson.decodeFromString(PlaybackSession.serializer(), text)
    }

    suspend fun handoffTo(
        targetDeviceId: String,
        title: String,
        positionMs: Long,
        posterUrl: String = "",
        durationMs: Long = 0L,
    ): PlaybackSession {
        val deviceId = requireDeviceId()
        val response = call(HttpMethod.Post, "/v1/playback/handoff", buildJsonObject {
            put("deviceId", deviceId)
            put("targetDeviceId", targetDeviceId)
            // Server caps: title 200, posterUrl 500 characters.
            put("title", title.take(200))
            put("posterUrl", posterUrl.take(500))
            put("positionMs", positionMs.coerceAtLeast(0L))
            put("durationMs", durationMs.coerceAtLeast(0L))
        })
        val result = BackendJson.decodeFromString(HandoffResponse.serializer(), response.bodyAsText())
        return result.session
            ?: throw BackendException(502, "invalid_response", "Respons handoff tidak berisi sesi")
    }

    // ── TV pairing ──────────────────────────────────────────────────────────

    /**
     * Starts a pairing session. On a signed-in phone the session is bound to
     * the account; the returned [PairingInitiateResponse.pollToken] proves
     * ownership when polling the status.
     */
    suspend fun initiatePairing(
        deviceName: String = DEFAULT_DEVICE_NAME,
        platform: String = "ios",
        supportsTv: Boolean = false,
        deviceId: String? = device?.id,
    ): PairingInitiateResponse {
        val response = execute(
            httpMethod = HttpMethod.Post,
            path = "/v1/pairing/initiate",
            payload = buildJsonObject {
                put("deviceName", deviceName.take(60))
                put("platform", platform.take(30))
                put("supportsTv", supportsTv)
                if (!deviceId.isNullOrBlank()) put("deviceId", deviceId)
            },
            query = emptyMap(),
            token = accessToken,
        )
        response.throwIfError()
        return BackendJson.decodeFromString(PairingInitiateResponse.serializer(), response.bodyAsText())
    }

    /**
     * Polls a pairing session. Works signed out when [pollToken] is the token
     * from [initiatePairing]; the response then carries the account handoff
     * once the other device completes the pairing.
     */
    suspend fun checkPairingStatus(qrToken: String, pollToken: String = ""): PairingStatus {
        val query = if (pollToken.isNotBlank()) mapOf("token" to pollToken) else emptyMap()
        val response = execute(
            httpMethod = HttpMethod.Get,
            path = "/v1/pairing/status/${qrToken.trim().encodeURLPathPart()}",
            payload = null,
            query = query,
            token = accessToken,
        )
        response.throwIfError()
        return BackendJson.decodeFromString(PairingStatus.serializer(), response.bodyAsText())
    }

    /** Phone side: marks the TV QR session as scanned and moves the TV into interactive setup mode. */
    suspend fun scanPairing(
        qrToken: String,
        deviceName: String = DEFAULT_DEVICE_NAME,
    ): PairingStatus {
        val response = call(HttpMethod.Post, "/v1/pairing/scan", buildJsonObject {
            put("qrToken", qrToken.trim())
            put("deviceName", deviceName.take(60))
        })
        return BackendJson.decodeFromString(PairingStatus.serializer(), response.bodyAsText())
    }

    /**
     * Phone side: binds the TV that owns [qrToken] (scanned from the TV QR) to
     * this account. The token is case-sensitive and sent verbatim.
     */
    suspend fun completePairing(
        qrToken: String,
        tvName: String? = null,
        deviceName: String = DEFAULT_DEVICE_NAME,
    ): PairingStatus {
        val response = call(HttpMethod.Post, "/v1/pairing/complete", buildJsonObject {
            put("qrToken", qrToken.trim())
            put("deviceName", deviceName.take(60))
            val cleanTvName = tvName?.trim().orEmpty()
            if (cleanTvName.isNotEmpty()) {
                put("tvName", cleanTvName.take(60))
            }
        })
        return BackendJson.decodeFromString(PairingStatus.serializer(), response.bodyAsText())
    }

    /**
     * Stores the account session delivered by a completed pairing so a TV is
     * signed in without typing credentials. Returns false when incomplete.
     */
    fun adoptPairingHandoff(handoff: PairingHandoff?): Boolean {
        if (handoff == null) return false
        val access = handoff.accessToken.takeIf { it.isNotBlank() } ?: return false
        val refresh = handoff.refreshToken.takeIf { it.isNotBlank() } ?: return false
        val account = handoff.user ?: return false
        saveSession(BackendSession(user = account, accessToken = access, refreshToken = refresh))
        handoff.device?.takeIf { it.id.isNotBlank() }?.let { saveDevice(it) }
        return true
    }

    // ── Notifications ───────────────────────────────────────────────────────

    suspend fun getNotifications(limit: Int = 50): List<BackendNotification> {
        val response = call(
            HttpMethod.Get,
            "/v1/notifications",
            query = mapOf("limit" to limit.toString()),
        )
        return BackendJson.decodeFromString(NotificationPage.serializer(), response.bodyAsText()).items
    }

    // ── App update ─────────────────────────────────────────────────────────

    /**
     * Version policy from `/v1/app/update`, or null when the backend has no
     * update payload. The endpoint is public, so it also works signed out; the
     * access token is sent when one exists.
     */
    suspend fun getUpdateInfo(): AppUpdateInfo? {
        val response = execute(
            httpMethod = HttpMethod.Get,
            path = "/v1/app/update",
            payload = null,
            query = emptyMap(),
            token = accessToken,
        )
        response.throwIfError()
        val text = response.bodyAsText().trim()
        if (text.isEmpty() || text == "null") return null
        return BackendJson.decodeFromString(AppUpdateInfo.serializer(), text)
    }

    // ── Realtime ────────────────────────────────────────────────────────────

    /**
     * WebSocket URL for the realtime hub (`/ws?token=...&deviceId=...`), or null
     * when there is no session or registered device yet. https becomes wss.
     */
    fun wsUrl(): String? {
        val token = accessToken?.takeIf { it.isNotBlank() } ?: return null
        val deviceId = device?.id?.takeIf { it.isNotBlank() } ?: return null
        val base = baseUrl.trimEnd('/')
        val wsBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$wsBase/ws?token=${token.encodeURLParameter()}&deviceId=${deviceId.encodeURLParameter()}"
    }

    // ── HTTP plumbing ───────────────────────────────────────────────────────

    /**
     * Authenticated request. A 401 triggers one refresh + replay; every
     * non-2xx response becomes a [BackendException] carrying the server
     * message so callers can react to 409 (`device_busy`, handoff) directly.
     */
    private suspend fun call(
        method: HttpMethod,
        path: String,
        payload: JsonElement? = null,
        query: Map<String, String> = emptyMap(),
    ): HttpResponse {
        val token = accessToken?.takeIf { it.isNotBlank() }
            ?: throw BackendException(401, "unauthorized", "Belum login")
        var response = execute(method, path, payload, query, token)
        if (response.status == HttpStatusCode.Unauthorized) {
            discard(response)
            if (refreshAfterUnauthorized(token)) {
                val renewed = accessToken?.takeIf { it.isNotBlank() }
                    ?: throw BackendException(401, "unauthorized", "Sesi berakhir, silakan login ulang")
                response = execute(method, path, payload, query, renewed)
            } else {
                throw BackendException(401, "unauthorized", "Sesi berakhir, silakan login ulang")
            }
        }
        response.throwIfError()
        return response
    }

    private suspend fun execute(
        httpMethod: HttpMethod,
        path: String,
        payload: JsonElement?,
        query: Map<String, String>,
        token: String?,
    ): HttpResponse = client.request(buildUrl(path, query)) {
        method = httpMethod
        if (!token.isNullOrBlank()) header(HttpHeaders.Authorization, "Bearer $token")
        if (payload != null) {
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
    }

    private fun buildUrl(path: String, query: Map<String, String> = emptyMap()): String {
        val base = baseUrl.trimEnd('/')
        val url = if (path.startsWith("/")) base + path else "$base/$path"
        if (query.isEmpty()) return url
        val encoded = query.entries.joinToString("&") { (key, value) ->
            "${key.encodeURLParameter()}=${value.encodeURLParameter()}"
        }
        return "$url?$encoded"
    }

    /** Single-flight refresh so parallel 401s share one rotation. */
    private suspend fun refreshAfterUnauthorized(staleToken: String): Boolean = refreshMutex.withLock {
        val current = accessToken
        if (current != null && current != staleToken) return@withLock true
        val refresh = refreshToken
        if (refresh == null) {
            logoutLocally()
            return@withLock false
        }
        val renewed = try {
            val response = client.post(buildUrl("/v1/auth/refresh")) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("refreshToken", refresh)
                    device?.id?.let { put("deviceId", it) }
                })
            }
            if (response.status.isSuccess()) {
                val auth = BackendJson.decodeFromString(AuthResponse.serializer(), response.bodyAsText())
                saveSession(auth.toSession())
                true
            } else {
                discard(response)
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!renewed) logoutLocally()
        renewed
    }

    private suspend fun revokeRefreshToken(refresh: String) {
        try {
            client.post(buildUrl("/v1/auth/logout")) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("refreshToken", refresh) })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun HttpResponse.throwIfError() {
        if (status.isSuccess()) return
        val text = try {
            bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
        val root = try {
            BackendJson.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            null
        }
        throw BackendException(
            status = status.value,
            code = (root?.get("error") as? JsonPrimitive)?.contentOrNull ?: "http_${status.value}",
            message = (root?.get("message") as? JsonPrimitive)?.contentOrNull
                ?: "Permintaan gagal (${status.value})",
            activeDeviceId = (root?.get("activeDeviceId") as? JsonPrimitive)?.contentOrNull,
            activeDeviceName = (root?.get("activeDeviceName") as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    private suspend fun discard(response: HttpResponse) {
        try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /**
     * Runs [block] and reports false only when the backend rejected it with a
     * non-auth 4xx (permanent). Network/auth failures stay exceptions so
     * callers such as the history sync can retry later.
     */
    private suspend fun attempt(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: BackendException) {
        if (e.status in 400..499 && e.status != 401) false else throw e
    }

    // ── Session storage ─────────────────────────────────────────────────────

    private fun saveSession(session: BackendSession) {
        accessToken = session.accessToken
        refreshToken = session.refreshToken
        user = session.user
        AppStorage.putString(KEY_ACCESS_TOKEN, session.accessToken)
        AppStorage.putString(KEY_REFRESH_TOKEN, session.refreshToken)
        AppStorage.putString(KEY_USER, BackendJson.encodeToString(BackendUser.serializer(), session.user))
    }

    private fun logoutLocally() {
        accessToken = null
        refreshToken = null
        user = null
        AppStorage.remove(KEY_ACCESS_TOKEN)
        AppStorage.remove(KEY_REFRESH_TOKEN)
        AppStorage.remove(KEY_USER)
    }

    private fun loadUser(): BackendUser? = AppStorage.getString(KEY_USER)?.let { stored ->
        try {
            BackendJson.decodeFromString(BackendUser.serializer(), stored)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadDevice(): BackendDevice? {
        val id = AppStorage.getString(KEY_DEVICE_ID)?.takeIf { it.isNotBlank() } ?: return null
        return BackendDevice(
            id = id,
            name = AppStorage.getString(KEY_DEVICE_NAME) ?: DEFAULT_DEVICE_NAME,
            platform = AppStorage.getString(KEY_DEVICE_PLATFORM) ?: "ios",
        )
    }

    private fun saveDevice(value: BackendDevice): BackendDevice {
        device = value
        AppStorage.putString(KEY_DEVICE_ID, value.id)
        AppStorage.putString(KEY_DEVICE_NAME, value.name)
        AppStorage.putString(KEY_DEVICE_PLATFORM, value.platform)
        return value
    }

    private fun clearDevice() {
        device = null
        AppStorage.remove(KEY_DEVICE_ID)
        AppStorage.remove(KEY_DEVICE_NAME)
        AppStorage.remove(KEY_DEVICE_PLATFORM)
    }

    // ── JSON helpers ────────────────────────────────────────────────────────

    private fun JsonObject.libraryItems(key: String): List<BackendLibraryItem> {
        val array = this[key] as? JsonArray ?: return emptyList()
        return array.mapNotNull { it as? JsonObject }.map(::libraryItem)
    }

    private fun libraryItem(raw: JsonObject): BackendLibraryItem = BackendLibraryItem(
        id = raw.text("id"),
        title = raw.text("title"),
        posterUrl = raw.text("posterUrl"),
        provider = raw.text("provider"),
        year = raw.text("year"),
        addedAt = (raw["addedAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
        raw = raw,
    )

    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun AuthResponse.toSession(): BackendSession {
        val access = this.accessToken.ifBlank { this.token }
        if (access.isBlank() || this.refreshToken.isBlank()) {
            throw BackendException(502, "invalid_response", "Respons login tidak lengkap")
        }
        return BackendSession(user = this.user, accessToken = access, refreshToken = this.refreshToken)
    }

    companion object {
        /** Live backend used when `backend_url` has not been overridden. */
        const val DEFAULT_BASE_URL = "https://anyfilm-api.backend.nyc.boxd.sh"
    }
}

/**
 * Version policy returned by `/v1/app/update`. iOS cannot install updates by
 * itself, so the app only shows a notice when [latestVersion] is newer.
 */
@Serializable
data class AppUpdateInfo(
    val minVersion: String,
    val latestVersion: String,
    val forceUpdate: Boolean = false,
    val message: String = "",
    val url: String = "",
)

@Serializable
private data class AuthResponse(
    val user: BackendUser,
    val token: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
)

@Serializable
private data class HandoffResponse(
    val ok: Boolean = false,
    val session: PlaybackSession? = null,
)

/** Result of `POST /v1/pairing/initiate`: the QR to show and the poll secret. */
@Serializable
data class PairingInitiateResponse(
    val qrToken: String = "",
    val qrPayload: String = "",
    val serverUrl: String = "",
    val pollToken: String = "",
    val expiresInSeconds: Int = 0,
    val status: String = "pending",
    val progress: Int = 0,
)

/** Account session handed to the TV once the phone completes the pairing. */
@Serializable
data class PairingHandoff(
    val accessToken: String = "",
    val refreshToken: String = "",
    val user: BackendUser? = null,
    val device: BackendDevice? = null,
)

/** Poll result for a pairing code: `pending`, `done`, `expired` or `failed`. */
@Serializable
data class PairingStatus(
    val status: String,
    val deviceName: String? = null,
    val progress: Int? = null,
    val error: String? = null,
    val completedByName: String? = null,
    val expiresAt: Long? = null,
    val handoff: PairingHandoff? = null,
)

@Serializable
private data class NotificationPage(
    val items: List<BackendNotification> = emptyList(),
)

/** One process-wide client; screens and services share the same session. */
val SharedBackendClient: BackendClient by lazy { BackendClient() }
