package com.anyfilm.app.data.download

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIApplication

@OptIn(ExperimentalForeignApi::class)
actual object PlatformBackground {
    actual fun beginTask(name: String): Long {
        var identifier: ULong = 0u
        identifier = UIApplication.sharedApplication.beginBackgroundTaskWithName(name) {
            // Time is up: release the assertion so iOS does not kill the app.
            UIApplication.sharedApplication.endBackgroundTask(identifier)
        }
        return identifier.toLong()
    }

    actual fun endTask(id: Long) {
        if (id != 0L) {
            UIApplication.sharedApplication.endBackgroundTask(id.toULong())
        }
    }
}
