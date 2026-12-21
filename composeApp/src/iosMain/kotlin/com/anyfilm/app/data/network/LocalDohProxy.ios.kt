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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.IO
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.posix.AF_INET
import platform.posix.SOCK_STREAM
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.connect
import platform.posix.listen
import platform.posix.read
import platform.posix.shutdown
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.write

/** Maximum number of proxy log lines kept; older lines are dropped (ring buffer). */
private const val MAX_LOG_LINES = 200

/**
 * SHUT_RDWR from <sys/socket.h> (Darwin: SHUT_RD = 0, SHUT_WR = 1, SHUT_RDWR = 2).
 * Spelled out because cinterop does not guarantee the macro is exposed as a Kotlin constant.
 */
private const val SHUT_RDWR_FLAG = 2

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
 */
@OptIn(ExperimentalForeignApi::class)
class LocalDohProxy(private val provider: DohProvider = DohProvider.Cloudflare) {
    private var serverFd: Int = -1
    private var scope: CoroutineScope? = null
    private var serverPort: Int = -1
    private val logMutex = Mutex()
    private val logLines = ArrayDeque<String>()

    val port: Int get() = serverPort

    suspend fun log(): String = logMutex.withLock { logLines.joinToString("\n") }

    private suspend fun appendLog(line: String) = logMutex.withLock {
        if (logLines.size >= MAX_LOG_LINES) logLines.removeFirst()
        logLines.addLast(line)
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
                val client = accept(serverFd, null, null)
                if (client < 0) break
                launch { handle(client) }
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

    private fun writeAll(fd: Int, data: ByteArray) {
        if (data.isEmpty()) return
        var off = 0
        data.usePinned { pinned ->
            while (off < data.size) {
                val w = write(fd, pinned.addressOf(off), (data.size - off).convert())
                if (w <= 0) return
                off += w.toInt()
            }
        }
    }

    private fun connectTo(ip: String, port: Int): Int = memScoped {
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) return -1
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
        fd
    }

    private suspend fun pipe(from: Int, to: Int, alsoClose: Int) = withContext(Dispatchers.IO) {
        val chunk = ByteArray(8192)
        try {
            while (true) {
                val n = chunk.usePinned { pinned ->
                    read(from, pinned.addressOf(0), chunk.size.convert())
                }
                if (n <= 0) break
                writeAll(to, chunk.copyOf(n.toInt()))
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

            val ip = DohResolver.resolve(host, provider)
            if (ip == null) {
                // Fail closed: never fall back to the raw hostname, which
                // ipv4ToAddr() would turn into 0.0.0.0 / this host.
                appendLog("CONNECT $host:$port -> DoH failed")
                writeAll(clientFd, "HTTP/1.1 502 Bad Gateway\r\n\r\n".encodeToByteArray())
                return
            }
            appendLog("CONNECT $host:$port -> $ip")

            upstream = connectTo(ip, port)
            if (upstream < 0) {
                writeAll(clientFd, "HTTP/1.1 502 Bad Gateway\r\n\r\n".encodeToByteArray())
                return
            }

            writeAll(clientFd, "HTTP/1.1 200 Connection Established\r\n\r\n".encodeToByteArray())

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
