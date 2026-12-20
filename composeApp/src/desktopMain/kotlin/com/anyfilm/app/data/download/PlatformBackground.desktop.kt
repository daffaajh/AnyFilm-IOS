package com.anyfilm.app.data.download

actual object PlatformBackground {
    actual fun beginTask(name: String): Long = 0L
    actual fun endTask(id: Long) {}
}
