package com.anyfilm.app.data.download

/**
 * Receives events from [PlatformTransfer].
 *
 * Calls may arrive on any thread (on iOS they come from the NSURLSession
 * delegate queue). Implementations must be thread-safe; [DownloadStore]
 * forwards everything to its single background-event pump.
 */
interface PlatformTransferListener {
    /** Bytes written so far; [totalBytes] is -1 when the server sent no length. */
    fun onTransferProgress(jobId: String, bytesReceived: Long, totalBytes: Long)

    /** The platform stored the finished file as `<fileName>.part` in Documents. */
    fun onTransferCompleted(jobId: String)

    /** Terminal failure; [message] is a human-readable reason when known. */
    fun onTransferFailed(jobId: String, message: String?)

    /** The transfer stopped because it was cancelled (pause/cancel or the system). */
    fun onTransferCancelled(jobId: String)

    /** Every event of one background-session wake-up was delivered. */
    fun onTransferEventsFinished()
}

/**
 * Event bus between the platform actual and its listener. It also keeps the
 * iOS background-session completion handler until the event pump has drained
 * the events it belongs to.
 */
internal object PlatformTransferEvents {
    private var listener: PlatformTransferListener? = null
    private var completionHandler: (() -> Unit)? = null

    fun setListener(listener: PlatformTransferListener?) {
        this.listener = listener
    }

    /** iOS hands the system completion handler here when it wakes the app. */
    fun setCompletionHandler(handler: (() -> Unit)?) {
        completionHandler = handler
    }

    /** Releases the stored completion handler; safe to call when there is none. */
    fun releaseCompletionHandler() {
        val handler = completionHandler
        completionHandler = null
        handler?.invoke()
    }

    fun progress(jobId: String, bytesReceived: Long, totalBytes: Long) {
        listener?.onTransferProgress(jobId, bytesReceived, totalBytes)
    }

    fun completed(jobId: String) {
        listener?.onTransferCompleted(jobId)
    }

    fun failed(jobId: String, message: String?) {
        listener?.onTransferFailed(jobId, message)
    }

    fun cancelled(jobId: String) {
        listener?.onTransferCancelled(jobId)
    }

    fun eventsFinished() {
        listener?.onTransferEventsFinished()
    }
}

/**
 * Native background transfer for plain (non-HLS) media files.
 *
 * iOS backs it with one NSURLSession background session (fixed identifier), so
 * transfers survive the app being suspended or killed. Desktop has no
 * background transfer and [supportsBackground] returns false there.
 */
expect object PlatformTransfer {
    /**
     * Starts [url] for [jobId] with [headers]. Returns false when the platform
     * cannot transfer in the background, so the caller can use the in-process
     * engine instead.
     */
    fun enqueue(jobId: String, url: String, headers: Map<String, String>): Boolean

    /** Stops the platform transfer of [jobId] (pause, cancel or delete). */
    fun cancel(jobId: String)

    /** True when [enqueue] can keep a transfer alive outside the process. */
    fun supportsBackground(): Boolean
}
