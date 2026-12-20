package com.anyfilm.app.data

/** Local notifications (iOS best effort; no-op elsewhere). */
expect object Notifications {
    fun requestPermission()
    fun notify(title: String, body: String)
}
