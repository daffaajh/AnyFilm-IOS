package com.anyfilm.app.data.download

import com.anyfilm.app.data.provider.HlsMediaPlaylist
import com.anyfilm.app.data.provider.isHlsMaster
import com.anyfilm.app.data.provider.parseHlsMediaPlaylist
import com.anyfilm.app.data.provider.parseHlsVariants
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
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
private const val RETRY_MAX_DELAY_MS = 8_000L
private const val SOCKET_TIMEOUT_MS = 30_000L
private const val BUFFER_SIZE = 64 * 1024
private const val UI_UPDATE_INTERVAL_MS = 150L
private const val CHECKPOINT_INTERVAL_MS = 2_000L
private const val SPEED_WINDOW_MS = 4_000L
private const val SPEED_SAMPLE_INTERVAL_MS = 250L
private const val MIN_SPEED_ELAPSED_MS = 750L

/** Headroom kept free so a transfer never fills the volume to the last byte. */
private const val SPACE_MARGIN_BYTES = 16L * 1024 * 1024

/** Minimum free space accepted when the final file size cannot be known yet. */
private const val MIN_FREE_SPACE_BYTES = 16L * 1024 * 1024

/** The URL is an HLS playlist we cannot save (encrypted/live/unrecognized). */
internal class HlsUnsupportedException(message: String = "Download HLS belum didukung") : Exception(message)

/** Not enough room on disk: fail fast instead of filling the volume. */
internal class InsufficientSpaceException(requiredBytes: Long, availableBytes: Long) : Exception(
    "Ruang penyimpanan tidak cukup: butuh ${formatByteCount(requiredBytes)}, " +
        "tersedia ${formatByteCount(availableBytes)}",
)

/** Resume marker for segment-based HLS downloads. */
@Serializable
private data class HlsCheckpoint(
    val variantUrl: String,
    val segmentsDone: Int,
    val segmentCount: Int,
    /**
     * Size of the part file when the checkpoint was written, i.e. the bytes
     * that belong to [segmentsDone] finished segments (init segment included).
     * -1 on old checkpoints whose offset is unknown.
     */
    val bytesDone: Long = -1,
)

/** The server ignored our Range / the partial file is not usable: restart at zero. */
private class RestartFromZeroException : Exception("Restart download from zero")

/** The server answered 416 and the partial file already has the full size. */
private class AlreadyCompleteException : Exception("Download already complete")

/** The partial segment prefix no longer matches what the server serves. */
private class HlsSegmentMismatchException : IOException("Segmen HLS tidak konsisten")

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

/** Short human-readable size used in download error messages. */
internal fun formatByteCount(bytes: Long): String {
    if (bytes < 0) return "?"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit += 1
    }
    val rounded = (value * 10).toLong() / 10.0
    return "$rounded ${units[unit]}"
}

/**
 * Fails fast when the volume cannot hold [requiredBytes] more data. A negative
 * free-space result means the platform cannot tell: assume it is fine.
 */
internal fun requireFreeSpace(requiredBytes: Long) {
    if (requiredBytes <= 0) return
    val free = PlatformFiles.freeSpace()
    if (free < 0) return
    val needed = requiredBytes + SPACE_MARGIN_BYTES
    if (free < needed) throw InsufficientSpaceException(needed, free)
}

/** Cheap guard for transfers whose final size is not known yet. */
internal fun requireMinimumFreeSpace(minimumBytes: Long = MIN_FREE_SPACE_BYTES) {
    val free = PlatformFiles.freeSpace()
    if (free >= 0 && free < minimumBytes) throw InsufficientSpaceException(minimumBytes, free)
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
 * transient failures from the last persisted offset. Retries never delete the
 * partial file or its checkpoint: only an explicit restart does.
 */
internal suspend fun DownloadJob.transferWithRetry(onProgress: (Float) -> Unit = {}) {
    var attempt = 0
    var restarts = 0
    var bestReceived = -1L

    fun restartFromZero() {
        restarts += 1
        if (restarts > MAX_RESTARTS) throw IOException("Download tidak dapat dilanjutkan")
        PlatformFiles.delete(fileName + ".part")
        PlatformFiles.delete(fileName + ".part.json")
        PlatformFiles.delete(fileName + ".part.hls.json")
        etag = null
        lastModified = null
        bytesReceived = 0
        totalBytes = -1
        progress = 0f
        attempt = 0
        bestReceived = -1
    }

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
                PlatformFiles.delete(partName + ".hls.json")
                onProgress(1f)
                return
            }
            // 416 but the part does not match: the data is unusable, not a retry.
            restartFromZero()
        } catch (_: RestartFromZeroException) {
            restartFromZero()
        } catch (e: HlsUnsupportedException) {
            throw e
        } catch (e: InsufficientSpaceException) {
            throw e
        } catch (e: Exception) {
            if (!isRetryable(e)) throw e
            val onDisk = PlatformFiles.size(fileName + ".part").coerceAtLeast(bytesReceived)
            if (onDisk > bestReceived) {
                // The retry is making progress: give it a fresh attempt budget.
                bestReceived = onDisk
                attempt = 0
            }
            attempt += 1
            if (attempt >= MAX_ATTEMPTS) throw e
            delay(retryDelayMs(attempt))
        }
    }
}

private fun retryDelayMs(attempt: Int): Long =
    (RETRY_BASE_DELAY_MS shl (attempt - 1).coerceIn(0, 3)).coerceAtMost(RETRY_MAX_DELAY_MS)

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
        // Fail before writing anything when the file obviously cannot fit.
        if (total > start) requireFreeSpace(total - start)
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
    requireMinimumFreeSpace()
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
    val stored = PlatformFiles.readText(checkpointName)?.let { raw ->
        runCatching { checkpointJson.decodeFromString<HlsCheckpoint>(raw) }.getOrNull()
    }
    var bytesOnDisk = PlatformFiles.size(partName).coerceAtLeast(0)
    var done = 0
    var skipInNext = 0L
    val resumable = stored != null &&
        stored.variantUrl == variantUrl &&
        stored.segmentCount == media.segments.size &&
        stored.bytesDone >= 0 &&
        bytesOnDisk >= stored.bytesDone
    if (resumable && stored != null) {
        done = stored.segmentsDone.coerceIn(0, media.segments.size)
        skipInNext = bytesOnDisk - stored.bytesDone
    } else {
        done = 0
        skipInNext = 0
        bytesOnDisk = 0
        PlatformFiles.delete(partName)
        PlatformFiles.delete(checkpointName)
    }

    val sink = FileSink(PlatformFiles.documentsDir() + "/" + partName, append = bytesOnDisk > 0)
    var closed = false
    try {
        // One fixed buffer reused for every segment: no full-segment allocation.
        val buffer = ByteArray(BUFFER_SIZE)
        if (bytesOnDisk == 0L) {
            media.initUrl?.let { init ->
                bytesOnDisk += streamFetch(init, requestHeaders, sink, buffer)
            }
        }
        bytesReceived = bytesOnDisk
        if (!resumable) {
            // Anchor checkpoint: if the first segment dies half-way, the next
            // run knows how many leading bytes are already on disk.
            writeHlsCheckpoint(checkpointName, variantUrl, 0, media.segments.size, bytesOnDisk)
        }

        val totalDuration = media.totalDurationSec.takeIf { it > 0 } ?: media.segments.size.toDouble()
        var completedDuration = media.segments.take(done).sumOf { it.durationSec }
        val meter = SpeedMeter()
        meter.update(bytesOnDisk)
        val ui = UpdateThrottle(UI_UPDATE_INTERVAL_MS)

        for ((index, segment) in media.segments.withIndex()) {
            if (index < done) continue
            // Fail fast instead of filling the disk: estimate from the average
            // segment size seen so far (checked every few segments).
            if (index % 5 == 0) {
                val average = if (index > 0) bytesOnDisk / index else 0
                if (average > 0) {
                    requireFreeSpace(average * (media.segments.size - index))
                } else {
                    requireMinimumFreeSpace()
                }
            }
            val skip = if (index == done) skipInNext else 0L
            bytesOnDisk += streamFetch(segment.url, requestHeaders, sink, buffer, skip)
            bytesReceived = bytesOnDisk
            completedDuration += segment.durationSec
            val now = meter.elapsedMs()
            if (ui.ready(now) || index == media.segments.lastIndex) {
                progress = (completedDuration / totalDuration).coerceIn(0.0, 1.0).toFloat()
                speedBytesPerSec = meter.update(bytesOnDisk)
                onProgress(progress)
            }
            // Checkpoint every finished segment so a retry resumes instead of
            // starting over (the write is atomic and tiny).
            writeHlsCheckpoint(checkpointName, variantUrl, index + 1, media.segments.size, bytesOnDisk)
        }

        sink.sync()
        sink.close()
        closed = true
        if (!PlatformFiles.move(partName, fileName)) throw IOException("Gagal menyimpan file")
        PlatformFiles.delete(checkpointName)
        progress = 1f
        speedBytesPerSec = 0
        onProgress(1f)
    } catch (e: HlsSegmentMismatchException) {
        // The partial data no longer matches the stream: drop it so the retry
        // starts from zero instead of hitting the same mismatch.
        sink.close()
        closed = true
        PlatformFiles.delete(partName)
        PlatformFiles.delete(checkpointName)
        throw IOException("Segmen HLS berubah, mengunduh ulang")
    } finally {
        if (!closed) runCatching { sink.close() }
    }
}

private fun writeHlsCheckpoint(name: String, variantUrl: String, done: Int, count: Int, bytesDone: Long) {
    PlatformFiles.writeTextAtomic(
        name,
        checkpointJson.encodeToString(HlsCheckpoint(variantUrl, done, count, bytesDone)),
    )
}

/**
 * Streams one URL into [sink] through the shared [buffer], skipping the first
 * [skip] bytes (a partial segment left by an interrupted run).
 */
private suspend fun streamFetch(
    url: String,
    headers: Map<String, String>,
    sink: FileSink,
    buffer: ByteArray,
    skip: Long = 0,
): Long {
    var skipped = 0L
    var written = 0L
    DownloadStore.client.prepareGet(url) {
        headers.forEach { (name, value) -> header(name, value) }
        timeout {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            socketTimeoutMillis = SOCKET_TIMEOUT_MS
        }
    }.execute { response ->
        if (response.status.value !in 200..299) throw DownloadHttpException(response.status.value)
        val channel = response.bodyAsChannel()
        while (true) {
            val read = channel.readAvailable(buffer, 0, buffer.size)
            if (read < 0) break
            if (read == 0) {
                yield()
                continue
            }
            var offset = 0
            if (skipped < skip) {
                val toSkip = minOf(skip - skipped, read.toLong()).toInt()
                skipped += toSkip
                offset = toSkip
            }
            if (offset < read) {
                sink.write(buffer, offset, read - offset)
                written += read - offset
            }
        }
    }
    if (skipped < skip) throw HlsSegmentMismatchException()
    return written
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
        // One fixed buffer for the whole transfer, reused for every chunk.
        val buffer = ByteArray(BUFFER_SIZE)
        var received = start
        val meter = SpeedMeter()
        meter.update(received)
        val ui = UpdateThrottle(UI_UPDATE_INTERVAL_MS)
        val checkpoint = UpdateThrottle(CHECKPOINT_INTERVAL_MS)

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
            if (ui.ready(now)) {
                bytesReceived = received
                speedBytesPerSec = meter.update(received)
                progress = progressFor(received, total)
                onProgress(progress)
            }
            if (checkpoint.ready(now)) {
                writeCheckpoint(received)
                if (total <= 0) requireMinimumFreeSpace()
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

/** Calls a time-based throttle decision without allocating. */
internal class UpdateThrottle(private val intervalMs: Long) {
    private var lastMs = Long.MIN_VALUE

    fun ready(nowMs: Long): Boolean {
        if (lastMs != Long.MIN_VALUE && nowMs - lastMs < intervalMs) return false
        lastMs = nowMs
        return true
    }
}

/**
 * Sliding-window speed meter (default 4 s) so the displayed speed reflects the
 * current transfer instead of the average since the download started. Samples
 * live in fixed-size ring buffers, so updating it allocates nothing.
 */
internal class SpeedMeter(
    private val windowMillis: Long = SPEED_WINDOW_MS,
    private val sampleIntervalMillis: Long = SPEED_SAMPLE_INTERVAL_MS,
) {
    private val mark = TimeSource.Monotonic.markNow()
    private val capacity = ((windowMillis / sampleIntervalMillis).toInt() + 2).coerceAtLeast(2)
    private val times = LongArray(capacity)
    private val values = LongArray(capacity)
    private var head = 0
    private var size = 0
    private var lastSampleMs = Long.MIN_VALUE

    fun elapsedMs(): Long = mark.elapsedNow().inWholeMilliseconds

    fun update(totalBytes: Long): Long {
        val now = elapsedMs()
        if (size > 0 && totalBytes < values[lastIndex()]) {
            // Bytes went backwards (a fresh transfer): start a new window.
            head = 0
            size = 0
            lastSampleMs = Long.MIN_VALUE
        }
        if (lastSampleMs == Long.MIN_VALUE || now - lastSampleMs >= sampleIntervalMillis) {
            add(now, totalBytes)
            lastSampleMs = now
            trim(now)
        }
        if (size == 0) return 0
        val elapsed = (now - times[head]).coerceAtLeast(1)
        if (elapsed < MIN_SPEED_ELAPSED_MS) return 0
        val delta = (totalBytes - values[head]).coerceAtLeast(0)
        return delta * 1000 / elapsed
    }

    private fun lastIndex(): Int = (head + size - 1) % capacity

    private fun add(time: Long, value: Long) {
        if (size < capacity) {
            val index = (head + size) % capacity
            times[index] = time
            values[index] = value
            size += 1
        } else {
            times[head] = time
            values[head] = value
            head = (head + 1) % capacity
        }
    }

    private fun trim(now: Long) {
        // Keep one sample older than the window so the estimate always spans
        // at least the full window instead of a noisy few milliseconds.
        while (size > 2 && now - times[head] > windowMillis) {
            head = (head + 1) % capacity
            size -= 1
        }
    }
}
