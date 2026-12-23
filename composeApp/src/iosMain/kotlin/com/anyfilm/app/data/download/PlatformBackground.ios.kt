package com.anyfilm.app.data.download

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSLock
import platform.UIKit.UIApplication
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import platform.posix.pthread_main_np

@OptIn(ExperimentalForeignApi::class)
actual object PlatformBackground {
    private val lock = NSLock()
    private val finished = mutableSetOf<Long>()

    actual fun beginTask(name: String): Long {
        var identifier: ULong = 0u
        onMainThread {
            identifier = UIApplication.sharedApplication.beginBackgroundTaskWithName(name) {
                // Time is up: release the assertion so iOS does not kill the app.
                endTask(identifier.toLong())
            }
        }
        // UIKit may recycle the identifier of an ended task; let it be ended again.
        lock.lock()
        finished.remove(identifier.toLong())
        lock.unlock()
        return identifier.toLong()
    }

    actual fun endTask(id: Long) {
        if (id == 0L) return
        // The expiration handler and the download coroutine may both end the
        // same assertion; UIKit must only see one endBackgroundTask per id.
        lock.lock()
        val first = finished.add(id)
        lock.unlock()
        if (!first) return
        onMainThread {
            UIApplication.sharedApplication.endBackgroundTask(id.toULong())
        }
    }

    /**
     * Runs [block] on the main thread: UIKit background-task assertions must be
     * begun and ended there. Uses a synchronous dispatch so [beginTask] can
     * return the identifier and so an end is never lost when the app is
     * suspended right after it is requested; on the main thread it runs inline.
     */
    private fun onMainThread(block: () -> Unit) {
        if (pthread_main_np() != 0) block() else dispatch_sync(dispatch_get_main_queue()) { block() }
    }
}
