package com.anyfilm.app.data.network

import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking

/** Maximum concurrent CONNECT tunnels; excess clients get a fast 503. */
private const val MAX_TUNNELS = 12

/** Upstream TCP connect timeout; a black-holed peer must not pin a thread. */
private const val CONNECT_TIMEOUT_MS = 10_000

/**
 * Minimal HTTP CONNECT proxy that resolves upstream hosts through DNS-over-HTTPS.
 *
 * This JVM implementation is the reference behaviour (used by tests); the iOS
 * actual uses POSIX sockets with the same logic so the app can enforce DoH.
 */
class LocalDohProxy(private val provider: DohProvider = DohProvider.Cloudflare) {
    @Volatile
    private var server: ServerSocket? = null

    @Volatile
    private var running = false

    private val tunnelSlots = Semaphore(MAX_TUNNELS)

    val port: Int get() = server?.localPort ?: -1

    val log = StringBuilder()

    /**
     * The saved choice from Profile wins; [provider] is only the fallback when
     * nothing was chosen yet (or [DohProvider.Off] was chosen, which has no
     * proxy behaviour: the proxy cannot fall back to system DNS).
     */
    private fun activeProvider(): DohProvider =
        savedDohProviderOrNull()?.takeIf { it.enabled } ?: provider

    private fun appendLog(line: String) {
        synchronized(log) { log.appendLine(line) }
    }

    fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        running = true
        thread(name = "doh-proxy", isDaemon = true) {
            while (running) {
                val client = try {
                    server?.accept() ?: break
                } catch (_: Exception) {
                    break
                }
                if (!tunnelSlots.tryAcquire()) {
                    appendLog("CONNECT rejected: all $MAX_TUNNELS tunnels busy")
                    runCatching {
                        client.getOutputStream()
                            .write("HTTP/1.1 503 Service Unavailable\r\n\r\n".toByteArray())
                        client.close()
                    }
                    continue
                }
                thread(isDaemon = true) {
                    try {
                        handle(client)
                    } finally {
                        tunnelSlots.release()
                    }
                }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
    }

    private fun readHead(input: InputStream): String {
        val sb = StringBuilder()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            sb.append(b.toChar())
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (sb.length > 8192) break
        }
        return sb.toString()
    }

    private fun handle(client: Socket) {
        client.use { c ->
            val head = readHead(c.getInputStream())
            val firstLine = head.lineSequence().firstOrNull() ?: return
            val parts = firstLine.trim().split(" ")
            if (parts.size < 2 || !parts[0].equals("CONNECT", ignoreCase = true)) {
                runCatching {
                    c.getOutputStream().write("HTTP/1.1 405 Method Not Allowed\r\n\r\n".toByteArray())
                }
                return
            }
            val authority = parts[1]
            val host = authority.substringBefore(':')
            val port = authority.substringAfter(':', "443").toIntOrNull() ?: 443

            val provider = activeProvider()
            val ip = runBlocking { DohResolver.resolve(host, provider) }
            if (ip == null) {
                // Fail closed instead of falling back to the system resolver.
                appendLog("CONNECT $host:$port -> DoH failed (${provider.label})")
                runCatching {
                    c.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray())
                }
                return
            }
            appendLog("CONNECT $host:$port -> $ip (${provider.label})")

            val upstream = try {
                Socket().apply { connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS) }
            } catch (_: Exception) {
                appendLog("CONNECT $host:$port -> upstream connect failed")
                runCatching {
                    c.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray())
                }
                return
            }

            upstream.use { up ->
                runCatching { c.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray()) }
                val pumpUp = thread(isDaemon = true) {
                    runCatching { c.getInputStream().copyTo(up.getOutputStream()) }
                    runCatching { up.close() }
                }
                runCatching { up.getInputStream().copyTo(c.getOutputStream()) }
                runCatching { c.close() }
                pumpUp.join(1000)
            }
        }
    }
}
