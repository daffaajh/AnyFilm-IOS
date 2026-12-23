package com.anyfilm.app.data.download

actual object PlatformTransfer {
    actual fun enqueue(jobId: String, url: String, headers: Map<String, String>): Boolean = false

    actual fun cancel(jobId: String) {}

    actual fun supportsBackground(): Boolean = false
}
