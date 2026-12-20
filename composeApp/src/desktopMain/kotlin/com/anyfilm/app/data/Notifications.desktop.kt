package com.anyfilm.app.data

actual object Notifications {
    actual fun requestPermission() {}
    actual fun notify(title: String, body: String) {
        println("[$title] $body")
    }
}
