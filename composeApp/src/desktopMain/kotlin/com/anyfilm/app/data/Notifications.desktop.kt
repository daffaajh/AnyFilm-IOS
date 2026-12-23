package com.anyfilm.app.data

actual object Notifications {
    actual fun requestPermission() {}
    actual fun notify(title: String, body: String) {
        println("[$title] $body")
    }

    actual fun authorizationStatus(onResult: (String) -> Unit) {
        onResult("Tidak didukung di desktop")
    }

    actual fun onApnsToken(hex: String) {}
}
