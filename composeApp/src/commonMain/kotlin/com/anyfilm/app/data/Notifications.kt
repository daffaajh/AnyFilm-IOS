package com.anyfilm.app.data

/** Local notifications (iOS best effort; no-op elsewhere). */
expect object Notifications {
    fun requestPermission()
    fun notify(title: String, body: String)

    /**
     * Reads the current permission state and reports a short Indonesian label
     * ("Diizinkan", "Ditolak", "Belum diminta", "Provisional"). On iOS the
     * callback is delivered on the main queue so it can drive Compose state.
     */
    fun authorizationStatus(onResult: (String) -> Unit)

    /**
     * Receives the APNs device token as hex. iOS persists it and registers it
     * with the backend when signed in; other platforms ignore it.
     */
    fun onApnsToken(hex: String)
}
