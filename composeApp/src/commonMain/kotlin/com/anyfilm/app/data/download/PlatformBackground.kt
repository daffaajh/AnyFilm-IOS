package com.anyfilm.app.data.download

/**
 * Keeps the process alive while a download runs after the app is minimized.
 * iOS grants a bounded amount of extra time via a background task assertion;
 * desktop is a no-op.
 */
expect object PlatformBackground {
    fun beginTask(name: String): Long
    fun endTask(id: Long)
}
