package com.anyfilm.app.data.download

import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import com.anyfilm.app.data.provider.HlsMediaPlaylist
import com.anyfilm.app.data.provider.isHlsMaster
import com.anyfilm.app.data.provider.parseHlsMediaPlaylist
import com.anyfilm.app.data.provider.parseHlsVariants
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.utils.io.errors.IOException
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.TimeSource

/** Sidecar written next to `<file>.part` so an interrupted download can resume. */
@Serializable
internal data class DownloadCheckpoint(
    val url: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val totalBytes: Long = -1,
    val receivedBytes: Long = 0,
)

private val checkpointJson = Json { ignoreUnknownKeys = true }

private const val MAX_ATTEMPTS = 3
private const val MAX_RESTARTS = 3
private const val RETRY_BASE_DELAY_MS = 1_000L
private const val SOCKET_TIMEOUT_MS = 30_000L
private const val BUFFER_SIZE = 64 * 1024
private const val UI_UPDATE_INTERVAL_MS = 150L
private const val CHECKPOINT_INTERVAL_MS = 2_000L

/** The URL is an HLS playlist we cannot save (encrypted/live/unrecognized). */
internal class HlsUnsupportedException(message: String = "Download HLS belum didukung") : Exception(message)

/** Resume marker for segment-based HLS downloads. */
@Serializable
private data class HlsCheckpoint(
    val variantUrl: String,
    val segmentsDone: Int,
    val segmentCount: Int,
)

/** The server ignored our Range / the partial file is not usable: restart at zero. */
private class RestartFromZeroException : Exception("Restart download from zero")

/** The server answered 416 and the partial file already has the full size. */
private class AlreadyCompleteException : Exception("Download already complete")

private class IncompleteTransferException(val received: Long, val total: Long) :
    IOException("Transfer belum selesai ($received/$total byte)")

private class DownloadHttpException(val status: Int) : IOException("HTTP $status dari server")

internal fun progressFor(received: Long, total: Long): Float =
    if (total > 0) {
        (received.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()
    } else {
        0f
    }

internal fun isHlsUrl(url: String): Boolean {
    val path = url.substringBefore('#').substringBefore('?')
    return path.endsWith(".m3u8", ignoreCase = true)
}

internal fun readCheckpoint(fileName: String): DownloadCheckpoint? =
    PlatformFiles.readText(fileName + ".part.json")?.let { raw ->
        runCatching { checkpointJson.decodeFromString<DownloadCheckpoint>(raw) }.getOrNull()
    }

internal fun DownloadJob.writeCheckpoint(received: Long = bytesReceived) {
    val checkpoint = DownloadCheckpoint(
        url = url,
        etag = etag,
        lastModified = lastModified,
        totalBytes = totalBytes,
        receivedBytes = received.coerceAtLeast(0),
    )
    PlatformFiles.writeTextAtomic(fileName + ".part.json", checkpointJson.encodeToString(checkpoint))
}

/**
 * Downloads the job to `<file>.part`, resuming when possible and retrying
 * transient failures from the last persisted offset.
 */
internal suspend fun DownloadJob.transferWithRetry(onProgress: (Float) -> Unit = {}) {
    var attempt = 0
    var restarts = 0
    while (true) {
        try {
            transferOnce(onProgress)
            return
        } catch (c: CancellationException) {
            throw c
        } catch (_: AlreadyCompleteException) {
            val partName = fileName + ".part"
            val size = PlatformFiles.size(partName)
            if (totalBytes > 0 && size == totalBytes) {
                bytesReceived = size
                progress = 1f
                if (!PlatformFiles.move(partName, fileName)) throw IOException("Gagal menyimpan file")
                PlatformFiles.delete(partName + ".json")
                onProgress(1f)
                return
            }
            PlatformFiles.delete(partName)
            PlatformFiles.delete(partName + ".json")
        } catch (_: RestartFromZeroException) {
            restarts += 1
            PlatformFiles.delete(fileName + ".part")
            PlatformFiles.delete(fileName + ".part.json")
            etag = null
            lastModified = null
            bytesReceived = 0
            totalBytes = -1
            progress = 0f
            if (restarts > MAX_RESTARTS) throw IOException("Download tidak dapat dilanjutkan")
        } catch (e: HlsUnsupportedException) {
            throw e
        } catch (e: Exception) {
            attempt += 1
            if (attempt >= MAX_ATTEMPTS || !isRetryable(e)) throw e
            delay(RETRY_BASE_DELAY_MS * attempt)
        }
    }
}

private suspend fun DownloadJob.transferOnce(onProgress: (Float) -> Unit) {
    if (isHlsUrl(url)) {
        transferHls(onProgress)
        return
    }

    val partName = fileName + ".part"
    val checkpointName = partName + ".json"

    var checkpoint = readCheckpoint(fileName)
    if (checkpoint != null && checkpoint.url != url) {
        checkpoint = null
        PlatformFiles.delete(checkpointName)
    }

    var partSize = PlatformFiles.size(partName)
    if (partSize <= 0) {
        if (partSize == 0L) PlatformFiles.delete(partName)
        // Without partial data the checkpoint is meaningless.
        PlatformFiles.delete(checkpointName)
        checkpoint = null
        partSize = -1
    } else if (checkpoint == null) {
        // Data we cannot validate (no ETag/URL metadata) is thrown away.
        PlatformFiles.delete(partName)
        partSize = -1
    } else if (checkpoint.totalBytes > 0 && partSize > checkpoint.totalBytes) {
        PlatformFiles.delete(partName)
        partSize = -1
    }
    val resumeFrom = partSize.coerceAtLeast(0)

    if (checkpoint != null) {
        etag = checkpoint.etag
        lastModified = checkpoint.lastModified
        totalBytes = checkpoint.totalBytes
        bytesReceived = resumeFrom
        progress = progressFor(resumeFrom, totalBytes)
    } else {
        etag = null
        lastModified = null
        bytesReceived = 0
        totalBytes = -1
        progress = 0f
    }

    // Local copy: inside the builder `headers` would resolve to the request's
    // own HeadersBuilder instead of the job's header map.
    val requestHeaders = headers
    DownloadStore.client.prepareGet(url) {
        requestHeaders.forEach { (name, value) -> header(name, value) }
        if (resumeFrom > 0) {
            header(HttpHeaders.Range, "bytes=$resumeFrom-")
            (etag ?: lastModified)?.let { header(HttpHeaders.IfRange, it) }
        }
        // Media transfers are long: no overall request timeout, only a socket
        // timeout so a stalled connection still fails instead of hanging forever.
        timeout {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            socketTimeoutMillis = SOCKET_TIMEOUT_MS
        }
    }.execute { response ->
        val status = response.status.value
        val contentType = response.headers[HttpHeaders.ContentType].orEmpty().lowercase()
        if ("mpegurl" in contentType) throw HlsUnsupportedException()

        if (status == 416) {
            val knownTotal = checkpoint?.totalBytes ?: -1
            val currentSize = PlatformFiles.size(partName)
            if (knownTotal > 0 && currentSize == knownTotal) throw AlreadyCompleteException()
            throw RestartFromZeroException()
        }

        val append: Boolean
        val start: Long
        val total: Long
        if (status == 206) {
            val contentRange = response.headers[HttpHeaders.ContentRange]
            val rangeStart = contentRangeStart(contentRange)
            val rangeTotal = contentRangeTotal(contentRange)
            if (resumeFrom <= 0 || rangeStart != resumeFrom) throw RestartFromZeroException()
            if (rangeTotal != null && rangeTotal < resumeFrom) throw RestartFromZeroException()
            val responseEtag = response.headers[HttpHeaders.ETag]
            if (etag != null && responseEtag != null && etag != responseEtag) {
                throw RestartFromZeroException()
            }
            append = true
            start = resumeFrom
            total = rangeTotal ?: response.contentLength()?.let { start + it } ?: -1
            etag = responseEtag ?: etag
            lastModified = response.headers[HttpHeaders.LastModified] ?: lastModified
        } else if (status in 200..299) {
            append = false
            start = 0
            total = uncompressedContentLength(response)
            etag = response.headers[HttpHeaders.ETag]
            lastModified = response.headers[HttpHeaders.LastModified]
        } else {
            throw DownloadHttpException(status)
        }

        totalBytes = total
        bytesReceived = start
        progress = progressFor(start, total)
        writeCheckpoint(start)
        streamBody(response, partName, append, start, total, onProgress)
    }
}

/**
 * Downloads an HLS stream by fetching the playlist, picking one variant and
 * concatenating its segments (init segment included for fMP4). Encrypted or
 * live playlists are rejected with a clear message. Progress follows the
 * playlist duration, and a segment checkpoint allows retries to resume.
 */
private suspend fun DownloadJob.transferHls(onProgress: (Float) -> Unit) {
    val requestHeaders = headers

    suspend fun fetchText(target: String): String =
        DownloadStore.client.prepareGet(target) {
            requestHeaders.forEach { (name, value) -> header(name, value) }
            timeout {
                requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                socketTimeoutMillis = SOCKET_TIMEOUT_MS
            }
        }.execute { response ->
            if (response.status.value !in 200..299) throw DownloadHttpException(response.status.value)
            response.bodyAsText()
        }

    suspend fun fetchBytes(target: String): ByteArray =
        DownloadStore.client.prepareGet(target) {
            requestHeaders.forEach { (name, value) -> header(name, value) }
            timeout {
                requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                socketTimeoutMillis = SOCKET_TIMEOUT_MS
            }
        }.execute { response ->
            if (response.status.value !in 200..299) throw DownloadHttpException(response.status.value)
            response.bodyAsBytes()
        }

    val firstPlaylist = fetchText(url)
    val media: HlsMediaPlaylist
    val variantUrl: String
    if (isHlsMaster(firstPlaylist)) {
        val variants = parseHlsVariants(firstPlaylist, url)
        if (variants.isEmpty()) throw IOException("Playlist HLS tidak berisi varian")
        val variant = variants
            .filter { preferredHeight <= 0 || it.height <= preferredHeight }
            .maxByOrNull { it.height }
            ?: variants.first()
        variantUrl = variant.url
        media = parseHlsMediaPlaylist(fetchText(variantUrl), variantUrl)
            ?: throw IOException("Playlist HLS tidak valid")
    } else {
        variantUrl = url
        media = parseHlsMediaPlaylist(firstPlaylist, url)
            ?: throw IOException("Playlist HLS tidak valid")
    }
    if (media.encrypted) throw HlsUnsupportedException("HLS terenkripsi (DRM) belum didukung")
    if (!media.ended) throw HlsUnsupportedException("HLS live tidak bisa diunduh")

    // fMP4 (with init segment) stays .mp4, MPEG-TS concatenates into .ts.
    val extension = if (media.initUrl != null) ".mp4" else ".ts"
    fileName = fileName.substringBeforeLast('.') + extension

    val partName = fileName + ".part"
    val checkpointName = partName + ".hls.json"
    val checkpoint = PlatformFiles.readText(checkpointName)?.let { raw ->
        runCatching { checkpointJson.decodeFromString<HlsCheckpoint>(raw) }.getOrNull()
    }?.takeIf { it.variantUrl == variantUrl && it.segmentCount == media.segments.size }

    var done = if (checkpoint != null && PlatformFiles.size(partName) > 0) checkpoint.segmentsDone else 0
    if (done == 0) {
        PlatformFiles.delete(partName)
        PlatformFiles.delete(checkpointName)
    }

    val sink = FileSink(PlatformFiles.documentsDir() + "/" + partName, append = done > 0)
    var closed = false
    try {
        if (done == 0) {
            bytesReceived = 0
            media.initUrl?.let { init ->
                val bytes = fetchBytes(init)
                sink.write(bytes, 0, bytes.size)
                bytesReceived += bytes.size
            }
        } else {
            bytesReceived = PlatformFiles.size(partName).coerceAtLeast(0)
        }

        val totalDuration = media.totalDurationSec.takeIf { it > 0 } ?: media.segments.size.toDouble()
        var completedDuration = media.segments.take(done).sumOf { it.durationSec }
        val meter = SpeedMeter()
        meter.update(bytesReceived)

        for ((index, segment) in media.segments.withIndex()) {
            if (index < done) continue
            val bytes = fetchBytes(segment.url)
            sink.write(bytes, 0, bytes.size)
            bytesReceived += bytes.size
            completedDuration += segment.durationSec
            progress = (completedDuration / totalDuration).coerceIn(0.0, 1.0).toFloat()
            speedBytesPerSec = meter.update(bytesReceived)
            onProgress(progress)
            if (index % 10 == 9) {
                sink.sync()
                PlatformFiles.writeTextAtomic(
                    checkpointName,
                    checkpointJson.encodeToString(HlsCheckpoint(variantUrl, index + 1, media.segments.size)),
                )
            }
        }

        sink.sync()
        sink.close()
        closed = true
        if (!PlatformFiles.move(partName, fileName)) throw IOException("Gagal menyimpan file")
        PlatformFiles.delete(checkpointName)
        progress = 1f
        speedBytesPerSec = 0
        onProgress(1f)
    } finally {
        if (!closed) runCatching { sink.close() }
    }
}

private suspend fun DownloadJob.streamBody(
    response: HttpResponse,
    partName: String,
    append: Boolean,
    start: Long,
    total: Long,
    onProgress: (Float) -> Unit,
) {
    val sink = FileSink(PlatformFiles.documentsDir() + "/" + partName, append)
    var closed = false
    try {
        val channel = response.bodyAsChannel()
        val buffer = ByteArray(BUFFER_SIZE)
        var received = start
        val meter = SpeedMeter()
        meter.update(received)
        var lastUiMs = Long.MIN_VALUE
        var lastCheckpointMs = Long.MIN_VALUE

        while (true) {
            val read = channel.readAvailable(buffer, 0, buffer.size)
            if (read < 0) break
            if (read == 0) {
                yield()
                continue
            }
            sink.write(buffer, 0, read)
            received += read
            if (total > 0 && received > total) {
                throw IOException("Server mengirim data melebihi ukuran file")
            }

            val now = meter.elapsedMs()
            if (lastUiMs == Long.MIN_VALUE || now - lastUiMs >= UI_UPDATE_INTERVAL_MS) {
                lastUiMs = now
                bytesReceived = received
                speedBytesPerSec = meter.update(received)
                progress = progressFor(received, total)
                onProgress(progress)
            }
            if (lastCheckpointMs == Long.MIN_VALUE || now - lastCheckpointMs >= CHECKPOINT_INTERVAL_MS) {
                lastCheckpointMs = now
                writeCheckpoint(received)
            }
        }

        bytesReceived = received
        if (total > 0 && received != total) {
            // Keep what we have on disk: the retry resumes from this offset.
            sink.sync()
            throw IncompleteTransferException(received, total)
        }
        sink.sync()
        sink.close()
        closed = true

        if (!PlatformFiles.move(partName, fileName)) throw IOException("Gagal menyimpan file")
        PlatformFiles.delete(partName + ".json")
        progress = 1f
        speedBytesPerSec = 0
        onProgress(1f)
    } finally {
        if (!closed) runCatching { sink.close() }
    }
}

private fun uncompressedContentLength(response: HttpResponse): Long {
    val encoding = response.headers[HttpHeaders.ContentEncoding]
    if (!encoding.isNullOrBlank() && !encoding.equals("identity", ignoreCase = true)) return -1
    return response.contentLength() ?: -1
}

private fun contentRangeStart(value: String?): Long? {
    val raw = value?.substringAfter("bytes", missingDelimiterValue = "")?.trim().orEmpty()
    return raw.substringBefore('-').trim().toLongOrNull()
}

private fun contentRangeTotal(value: String?): Long? {
    val raw = value?.substringAfterLast('/', missingDelimiterValue = "")?.trim().orEmpty()
    return raw.toLongOrNull()?.takeIf { it > 0 }
}

private fun isRetryable(error: Throwable): Boolean = when (error) {
    is IncompleteTransferException -> true
    is DownloadHttpException -> error.status >= 500 || error.status == 408 || error.status == 429
    is HttpRequestTimeoutException -> true
    is IOException -> true
    else -> false
}

/**
 * Sliding-window speed meter (default 4 s) so the displayed speed reflects the
 * current transfer instead of the average since the download started.
 */
internal class SpeedMeter(private val windowMillis: Long = 4_000) {
    private val mark = TimeSource.Monotonic.markNow()
    private val times = ArrayDeque<Long>()
    private val values = ArrayDeque<Long>()
    private var lastSampleMs: Long? = null

    fun elapsedMs(): Long = mark.elapsedNow().inWholeMilliseconds

    fun update(totalBytes: Long): Long {
        val now = elapsedMs()
        val last = lastSampleMs
        if (last == null || now - last >= 250) {
            times.addLast(now)
            values.addLast(totalBytes)
            lastSampleMs = now
            while (times.size > 2 && now - times.first() > windowMillis) {
                times.removeFirst()
                values.removeFirst()
            }
        }
        if (times.isEmpty()) return 0
        val elapsed = (now - times.first()).coerceAtLeast(1)
        val delta = (totalBytes - values.first()).coerceAtLeast(0)
        return delta * 1000 / elapsed
    }
}
