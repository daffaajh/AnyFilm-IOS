package com.anyfilm.app.data.download

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSLock
import platform.UIKit.UIApplication

@OptIn(ExperimentalForeignApi::class)
actual object PlatformBackground {
    private val lock = NSLock()
    private val finished = mutableSetOf<Long>()

    actual fun beginTask(name: String): Long {
        var identifier: ULong = 0u
        identifier = UIApplication.sharedApplication.beginBackgroundTaskWithName(name) {
            // Time is up: release the assertion so iOS does not kill the app.
            endTask(identifier.toLong())
        }
        return identifier.toLong()
    }

    actual fun endTask(id: Long) {
        if (id == 0L) return
        // The expiration handler and the download coroutine may both end the
        // same assertion; UIKit must only see one endBackgroundTask per id.
        lock.lock()
        val first = finished.add(id)
        lock.unlock()
        if (first) {
            UIApplication.sharedApplication.endBackgroundTask(id.toULong())
        }
    }
}
