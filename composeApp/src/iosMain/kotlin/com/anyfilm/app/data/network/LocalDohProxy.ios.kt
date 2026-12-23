package com.anyfilm.app.data.network

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.posix.AF_INET
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_RCVTIMEO
import platform.posix.SO_SNDTIMEO
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.connect
import platform.posix.listen
import platform.posix.read
import platform.posix.setsockopt
import platform.posix.shutdown
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.timeval
import platform.posix.write

/** Maximum number of proxy log lines kept; older lines are dropped (ring buffer). */
private const val MAX_LOG_LINES = 200

/**
 * SHUT_RDWR from <sys/socket.h> (Darwin: SHUT_RD = 0, SHUT_WR = 1, SHUT_RDWR = 2).
 * Spelled out because cinterop does not guarantee the macro is exposed as a Kotlin constant.
 */
private const val SHUT_RDWR_FLAG = 2

/** Maximum concurrent CONNECT tunnels; excess clients get a fast 503 instead of piling up. */
private const val MAX_TUNNELS = 12

/**
 * Blocking read()/write() timeout for tunnel sockets (SO_RCVTIMEO / SO_SNDTIMEO).
 * Without it a peer that disappears without FIN/RST pins an IO thread forever.
 */
private const val SOCKET_TIMEOUT_SECONDS = 30

/**
 * Best-effort timeout for the upstream connect(). Darwin applies SO_SNDTIMEO to
 * a blocking connect() in most cases; even when it does not, the timeout is
 * harmless and the normal socket timeouts take over once connected.
 */
private const val CONNECT_TIMEOUT_SECONDS = 10

/** Back-off after a transient accept() failure (EINTR, EMFILE, ...) to avoid a busy spin. */
private const val ACCEPT_RETRY_DELAY_MS = 150L

/**
 * Consecutive read timeouts tolerated per direction before a tunnel is given up
 * (20 x 30 s = 10 minutes). A single timeout only means "no bytes in this
 * direction", which is normal for a long one-way transfer (e.g. a download), so
 * it must not tear the tunnel down immediately; a truly dead one is still
 * reclaimed eventually.
 */
private const val MAX_IDLE_READ_TIMEOUTS = 20

/** Byte-swap for the 16-bit network fields (htons/ntohs are not exposed by cinterop). */
private fun swap16(value: UShort): UShort {
    val v = value.toInt()
    return (((v and 0xFF) shl 8) or ((v shr 8) and 0xFF)).toUShort()
}

/** Dotted-quad to in_addr.s_addr (network byte order stored in a little-endian UInt). */
private fun ipv4ToAddr(ip: String): UInt {
    val parts = ip.split(".").mapNotNull { it.toUIntOrNull() }
    if (parts.size != 4) return 0u
    return parts[0] or (parts[1] shl 8) or (parts[2] shl 16) or (parts[3] shl 24)
}

/**
 * iOS implementation of the local CONNECT proxy that resolves upstream hosts
 * through DNS-over-HTTPS. Mirrors the JVM reference implementation
 * (desktopMain/LocalDohProxy.kt), which is covered by tests.
 *
 * Resilience notes:
 * - the accept loop survives transient accept() errors and only stops when the
 *   listening socket is closed by [stop];
 * - at most [MAX_TUNNELS] tunnels run at once, the rest are rejected with 503;
 * - every tunnel socket has read/write timeouts so a stalled peer cannot block
 *   an IO thread forever;
 * - a failing connection is caught per connection and never tears down the scope.
 *
 * The DoH provider comes from [activeProvider]: the choice saved by Profile
 * wins, and [provider] is only the fallback when nothing was chosen yet.
 */
@OptIn(ExperimentalForeignApi::class)
class LocalDohProxy(private val provider: DohProvider = DohProvider.Cloudflare) {
    private var serverFd: Int = -1
    private var scope: CoroutineScope? = null
    private var serverPort: Int = -1
    private val logMutex = Mutex()
    private val logLines = ArrayDeque<String>()
    private val tunnelSlots = Semaphore(MAX_TUNNELS)

    val port: Int get() = serverPort

    /** Number of CONNECT tunnels currently holding a slot (diagnostics). */
    val activeTunnels: Int get() = MAX_TUNNELS - tunnelSlots.availablePermits

    suspend fun log(): String = logMutex.withLock { logLines.joinToString("\n") }

    /**
     * Saved choice from Profile wins; [provider] is the fallback when nothing
     * was chosen yet (or [DohProvider.Off] was chosen, which has no proxy
     * behaviour: the proxy cannot fall back to system DNS).
     */
    private fun activeProvider(): DohProvider =
        savedDohProviderOrNull()?.takeIf { it.enabled } ?: provider

    private suspend fun appendLog(line: String) = logMutex.withLock {
        if (logLines.size >= MAX_LOG_LINES) logLines.removeFirst()
        logLines.addLast(line)
    }

    /**
     * Sets one SO_*TIMEO option on [fd]; [option] is SO_RCVTIMEO or SO_SNDTIMEO.
     */
    private fun applyTimeout(fd: Int, option: Int, seconds: Int) {
        memScoped {
            val tv = alloc<timeval>()
            tv.tv_sec = seconds.convert()
            tv.tv_usec = 0.convert()
            val len: UInt = sizeOf<timeval>().convert()
            setsockopt(fd, SOL_SOCKET, option, tv.ptr, len)
        }
    }

    /**
     * Bounds blocking read()/write() on [fd] with SO_RCVTIMEO/SO_SNDTIMEO so a
     * stalled peer cannot pin an IO thread forever. A timed-out read returns -1;
     * [pipe] retries a bounded number of times before giving the tunnel up.
     */
    private fun applySocketTimeouts(fd: Int) {
        applyTimeout(fd, SO_RCVTIMEO, SOCKET_TIMEOUT_SECONDS)
        applyTimeout(fd, SO_SNDTIMEO, SOCKET_TIMEOUT_SECONDS)
    }

    fun start() {
        if (serverFd >= 0) return
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) return

        memScoped {
            val addr = alloc<sockaddr_in>()
            addr.sin_family = AF_INET.convert()
            addr.sin_port = swap16(0u)
            addr.sin_addr.s_addr = ipv4ToAddr("127.0.0.1")

            if (bind(fd, addr.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) < 0) {
                close(fd)
                return
            }
            listen(fd, 50)

            val len = alloc<UIntVar>()
            len.value = sizeOf<sockaddr_in>().convert()
            if (platform.posix.getsockname(fd, addr.ptr.reinterpret(), len.ptr) == 0) {
                serverPort = swap16(addr.sin_port).toInt()
            }
        }

        serverFd = fd
        val newScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        scope = newScope
        newScope.launch {
            while (isActive) {
                val server = serverFd
                if (server < 0) break
                val client = accept(server, null, null)
                if (client < 0) {
                    // A transient failure (EINTR, EMFILE, ...) must not kill the proxy.
                    // Keep serving until stop() closes the listening socket.
                    if (serverFd < 0 || !isActive) break
                    appendLog("accept failed; retrying")
                    delay(ACCEPT_RETRY_DELAY_MS)
                    continue
                }
                if (!isActive) {
                    runCatching { close(client) }
                    break
                }
                if (!tunnelSlots.tryAcquire()) {
                    appendLog("CONNECT rejected: all $MAX_TUNNELS tunnels busy")
                    writeAll(client, "HTTP/1.1 503 Service Unavailable\r\n\r\n".encodeToByteArray())
                    runCatching { close(client) }
                    continue
                }
                // Launch on the supervised scope, not as a child of the accept loop:
                // one failing tunnel must never cancel the listener. The permit is
                // released from invokeOnCompletion so it is returned even when the
                // job is cancelled before its body starts.
                val tunnel = newScope.launch {
                    try {
                        handle(client)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (t: Throwable) {
                        appendLog("tunnel error: ${t.message ?: "unknown"}")
                    }
                }
                tunnel.invokeOnCompletion { tunnelSlots.release() }
            }
        }
    }

    fun stop() {
        val fd = serverFd
        serverFd = -1
        if (fd >= 0) runCatching { close(fd) }
        scope?.cancel()
        scope = null
    }

    private fun readHead(fd: Int): String {
        val sb = StringBuilder()
        var last4 = 0
        memScoped {
            val b = alloc<ByteVar>()
            while (true) {
                val n = read(fd, b.ptr, 1.convert())
                if (n <= 0) break
                val v = b.value.toInt() and 0xFF
                sb.append(v.toChar())
                last4 = (last4 shl 8) or v
                if (last4 == 0x0D0A0D0A) break
                if (sb.length > 8192) break
            }
        }
        return sb.toString()
    }

    /** Writes all of [data]; false means the socket failed/timed out and the stream is broken. */
    private fun writeAll(fd: Int, data: ByteArray): Boolean {
        if (data.isEmpty()) return true
        var off = 0
        data.usePinned { pinned ->
            while (off < data.size) {
                val w = write(fd, pinned.addressOf(off), (data.size - off).convert())
                if (w <= 0) return false
                off += w.toInt()
            }
        }
        return true
    }

    private fun connectTo(ip: String, port: Int): Int = memScoped {
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) return -1
        // Bound the connect attempt itself, then restore the data timeouts.
        applyTimeout(fd, SO_SNDTIMEO, CONNECT_TIMEOUT_SECONDS)
        val addr = alloc<sockaddr_in>()
        addr.sin_family = AF_INET.convert()
        addr.sin_port = swap16(port.toUShort())
        val address = ipv4ToAddr(ip)
        // ipv4ToAddr() returns 0 for anything that is not a dotted quad, and
        // connect() to 0.0.0.0 is treated as "this host" on many systems.
        if (address == 0u) {
            close(fd)
            return -1
        }
        addr.sin_addr.s_addr = address
        if (connect(fd, addr.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) < 0) {
            close(fd)
            return -1
        }
        applySocketTimeouts(fd)
        fd
    }

    private suspend fun pipe(from: Int, to: Int, alsoClose: Int) = withContext(Dispatchers.IO) {
        val chunk = ByteArray(8192)
        var idleTimeouts = 0
        try {
            while (true) {
                val n = chunk.usePinned { pinned ->
                    read(from, pinned.addressOf(0), chunk.size.convert())
                }.toInt()
                if (n > 0) {
                    idleTimeouts = 0
                    if (!writeAll(to, chunk.copyOf(n))) break
                    continue
                }
                if (n == 0) break // peer closed the connection
                // n < 0: socket error or SO_RCVTIMEO timeout. Retry a bounded
                // number of times instead of killing a healthy tunnel just
                // because this direction was idle for one timeout period.
                if (++idleTimeouts > MAX_IDLE_READ_TIMEOUTS) {
                    appendLog("tunnel closed after $idleTimeouts idle read timeouts")
                    break
                }
                delay(1)
            }
        } finally {
            // Half-close: unblock the sibling direction instead of leaking fds/threads.
            // shutdown() (not close()) is used on purpose: handle() owns the single
            // close() for both fds, so there is no double-close race.
            runCatching { shutdown(alsoClose, SHUT_RDWR_FLAG) }
        }
    }

    private suspend fun handle(clientFd: Int) {
        var upstream = -1
        try {
            applySocketTimeouts(clientFd)
            val head = readHead(clientFd)
            val first = head.lineSequence().firstOrNull()?.trim() ?: return
            val parts = first.split(" ")
            if (parts.size < 2 || !parts[0].equals("CONNECT", ignoreCase = true)) {
                writeAll(clientFd, "HTTP/1.1 405 Method Not Allowed\r\n\r\n".encodeToByteArray())
                return
            }

            val authority = parts[1]
            val host = authority.substringBefore(':')
            val port = authority.substringAfter(':', "443").toIntOrNull() ?: 443

            val activeProvider = activeProvider()
            val ip = DohResolver.resolve(host, activeProvider)
            if (ip == null) {
                // Fail closed: never fall back to the raw hostname, which
                // ipv4ToAddr() would turn into 0.0.0.0 / this host.
                appendLog("CONNECT $host:$port -> DoH failed (${activeProvider.label})")
                writeAll(clientFd, "HTTP/1.1 502 Bad Gateway\r\n\r\n".encodeToByteArray())
                return
            }
            appendLog("CONNECT $host:$port -> $ip (${activeProvider.label})")

            upstream = connectTo(ip, port)
            if (upstream < 0) {
                writeAll(clientFd, "HTTP/1.1 502 Bad Gateway\r\n\r\n".encodeToByteArray())
                return
            }

            val established = writeAll(clientFd, "HTTP/1.1 200 Connection Established\r\n\r\n".encodeToByteArray())
            if (!established) return

            val up = scope?.launch { pipe(clientFd, upstream, alsoClose = upstream) }
            val down = scope?.launch { pipe(upstream, clientFd, alsoClose = clientFd) }
            listOfNotNull(up, down).joinAll()
        } catch (cancel: CancellationException) {
            // Propagate cancellation; only real tunnel errors are swallowed below.
            throw cancel
        } catch (_: Exception) {
            // tunnel closed
        } finally {
            if (upstream >= 0) runCatching { close(upstream) }
            runCatching { close(clientFd) }
        }
    }
}
