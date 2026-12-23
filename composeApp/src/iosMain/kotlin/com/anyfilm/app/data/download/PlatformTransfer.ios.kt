@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.anyfilm.app.data.download

import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSLock
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDownloadDelegateProtocol
import platform.Foundation.NSURLSessionDownloadTask
import platform.Foundation.NSURLSessionTask
// Category members are Kotlin/Native extension functions: import them explicitly.
import platform.Foundation.setValue
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.pthread_main_np

/** Identifier of the app's single background NSURLSession. Must never change. */
private const val BACKGROUND_SESSION_IDENTIFIER = "com.anyfilm.downloads"

/**
 * iOS background transfer built on NSURLSession.
 *
 * Kotlin/Native interop symbols used:
 * - platform.Foundation: NSURLSession, NSURLSessionConfiguration,
 *   NSURLSessionDownloadTask, NSURLSessionTask, NSMutableURLRequest, NSURL,
 *   NSError, NSLock, NSFileManager, NSHTTPURLResponse, NSURLErrorDomain,
 *   NSURLErrorCancelled
 * - platform.Foundation.NSURLSessionDownloadDelegateProtocol (it inherits
 *   NSURLSessionTaskDelegateProtocol and NSURLSessionDelegateProtocol)
 * - platform.darwin: NSObject, dispatch_async, dispatch_get_main_queue
 * - platform.posix: pthread_main_np
 *
 * The delegate queue is left nil on purpose: NSURLSession then uses its own
 * serial queue, so delegate callbacks never block the main thread.
 */
actual object PlatformTransfer {
    private val lock = NSLock()

    /** Live tasks by job id; guarded by [lock]. */
    private val tasks = mutableMapOf<String, NSURLSessionDownloadTask>()

    /**
     * Outcome of didFinishDownloadingToURL per job id: true when the file was
     * moved to Documents, false when it was rejected. Only touched on the
     * (serial) delegate queue.
     */
    private val finishedFiles = mutableMapOf<String, Boolean>()

    private val delegate = TransferDelegate()

    private val session: NSURLSession by lazy {
        val configuration = NSURLSessionConfiguration
            .backgroundSessionConfigurationWithIdentifier(BACKGROUND_SESSION_IDENTIFIER)
        // Let iOS relaunch the app when a transfer finishes in the background.
        configuration.sessionSendsLaunchEvents = true
        // User-initiated downloads must start now, not when iOS feels like it.
        configuration.discretionary = false
        NSURLSession.sessionWithConfiguration(configuration, delegate, delegateQueue = null)
    }

    actual fun enqueue(jobId: String, url: String, headers: Map<String, String>): Boolean {
        lock.lock()
        val existing = tasks[jobId]
        lock.unlock()
        // A task restored after a relaunch may already be running for this job.
        if (existing != null) return true

        val nsUrl = NSURL(string = url)
        // GET is the default method; only the media headers need to be added.
        val request = NSMutableURLRequest(uRL = nsUrl)
        headers.forEach { (name, value) -> request.setValue(value, forHTTPHeaderField = name) }
        val task = session.downloadTaskWithRequest(request)
        task.taskDescription = jobId
        lock.lock()
        tasks[jobId] = task
        lock.unlock()
        task.resume()
        return true
    }

    actual fun cancel(jobId: String) {
        lock.lock()
        val task = tasks.remove(jobId)
        lock.unlock()
        if (task != null) {
            task.cancel()
            return
        }
        // Nothing in memory (e.g. right after a relaunch): ask the session.
        session.getTasksWithCompletionHandler { _, _, downloadTasks ->
            cancelTask(downloadTasks, jobId)
        }
    }

    actual fun supportsBackground(): Boolean = true

    internal fun onProgress(task: NSURLSessionDownloadTask, written: Long, expected: Long) {
        val jobId = jobIdOf(task) ?: return
        lock.lock()
        tasks[jobId] = task
        lock.unlock()
        PlatformTransferEvents.progress(jobId, written, expected)
    }

    internal fun onFinished(task: NSURLSessionDownloadTask, location: NSURL) {
        val jobId = jobIdOf(task) ?: return
        val fileName = DownloadStore.fileNameForBackgroundJob(jobId) ?: return
        // NSURLSession treats HTTP errors as a successful download of the error
        // body, so the status code must be checked before accepting the file.
        val response = task.response as? NSHTTPURLResponse
        val status = response?.statusCode?.toLong() ?: 0L
        if (response != null && status !in 200L..299L) {
            finishedFiles[jobId] = false
            PlatformTransferEvents.failed(jobId, "HTTP $status dari server")
            return
        }
        val partName = fileName + ".part"
        val destination = PlatformFiles.documentsDir() + "/" + partName
        // A partial file from an earlier attempt must not block the move.
        PlatformFiles.delete(partName)
        val moved = NSFileManager.defaultManager.moveItemAtURL(
            location,
            NSURL.fileURLWithPath(destination),
            null,
        )
        finishedFiles[jobId] = moved
        if (!moved) PlatformTransferEvents.failed(jobId, "Gagal memindahkan file unduhan")
    }

    internal fun onCompleted(task: NSURLSessionTask, error: NSError?) {
        val jobId = jobIdOf(task) ?: return
        lock.lock()
        tasks.remove(jobId)
        lock.unlock()
        val accepted = finishedFiles.remove(jobId)
        if (error != null) {
            val cancelled = error.domain == NSURLErrorDomain &&
                error.code.toLong() == NSURLErrorCancelled.toLong()
            if (cancelled) {
                PlatformTransferEvents.cancelled(jobId)
            } else {
                PlatformTransferEvents.failed(jobId, error.localizedDescription)
            }
            return
        }
        when (accepted) {
            true -> PlatformTransferEvents.completed(jobId)
            // onFinished already reported why the file was rejected.
            false -> Unit
            null -> PlatformTransferEvents.failed(jobId, "File hasil transfer tidak diterima")
        }
    }

    /** Stores the system handler until the event pump has drained. */
    internal fun storeCompletionHandler(handler: () -> Unit) {
        PlatformTransferEvents.setCompletionHandler { onMain { handler() } }
    }

    /** Forces the lazy session (and its delegate) to exist. */
    internal fun touch(): NSURLSession = session

    private fun jobIdOf(task: NSURLSessionTask): String? =
        task.taskDescription ?: task.originalRequest?.URL?.absoluteString?.let {
            DownloadStore.jobIdForBackgroundUrl(it)
        }

    private fun cancelTask(candidates: Any?, jobId: String) {
        val list = candidates as? List<*> ?: return
        list.filterIsInstance<NSURLSessionDownloadTask>()
            .firstOrNull { it.taskDescription == jobId }
            ?.cancel()
    }

    private fun onMain(block: () -> Unit) {
        if (pthread_main_np() != 0) block() else dispatch_async(dispatch_get_main_queue()) { block() }
    }
}

/**
 * Serial delegate of the background session; see [PlatformTransfer].
 * Method names/parameter names mirror the Objective-C selectors exactly.
 */
private class TransferDelegate : NSObject(), NSURLSessionDownloadDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didWriteData: Long,
        totalBytesWritten: Long,
        totalBytesExpectedToWrite: Long,
    ) {
        PlatformTransfer.onProgress(downloadTask, totalBytesWritten, totalBytesExpectedToWrite)
    }

    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didResumeAtOffset: Long,
        expectedTotalBytes: Long,
    ) {
        PlatformTransfer.onProgress(downloadTask, didResumeAtOffset, expectedTotalBytes)
    }

    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didFinishDownloadingToURL: NSURL,
    ) {
        PlatformTransfer.onFinished(downloadTask, didFinishDownloadingToURL)
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        PlatformTransfer.onCompleted(task, didCompleteWithError)
    }

    override fun URLSessionDidFinishEventsForBackgroundURLSession(session: NSURLSession) {
        PlatformTransferEvents.eventsFinished()
    }
}

/**
 * Swift entry point used by AppDelegate in iOSApp.swift:
 * `PlatformTransferBridge.shared.handleEventsForBackgroundURLSession(...)`.
 */
object PlatformTransferBridge {
    /**
     * Forwards
     * `application(_:handleEventsForBackgroundURLSession:completionHandler:)`.
     * The handler is kept until every event of the background session was
     * handled by the event pump.
     */
    fun handleEventsForBackgroundURLSession(identifier: String, completionHandler: () -> Unit) {
        if (identifier != BACKGROUND_SESSION_IDENTIFIER) {
            // Not our session: never leak the system handler.
            completionHandler()
            return
        }
        // Relaunched for background transfers: rebuild the persisted jobs so
        // the delegate can find them by id, keep the handler, then let the
        // session deliver its events.
        try {
            DownloadStore.load()
            PlatformTransfer.storeCompletionHandler(completionHandler)
        } catch (_: Exception) {
            completionHandler()
            return
        }
        PlatformTransfer.touch()
    }
}
