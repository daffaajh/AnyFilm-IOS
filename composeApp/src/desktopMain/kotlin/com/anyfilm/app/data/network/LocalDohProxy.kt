package com.anyfilm.app.data.network

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking

/**
 * Minimal HTTP CONNECT proxy that resolves upstream hosts through DNS-over-HTTPS.
 *
 * This JVM implementation is the reference behaviour (used by tests); the iOS
 * actual uses POSIX sockets with the same logic so the app can enforce DoH.
 */
class LocalDohProxy(private val provider: DohProvider = DohProvider.Cloudflare) {
    private var server: ServerSocket? = null

    @Volatile
    private var running = false

    val port: Int get() = server?.localPort ?: -1

    val log = StringBuilder()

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
                thread(isDaemon = true) { handle(client) }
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

            val ip = runBlocking { DohResolver.resolve(host, provider) }
            if (ip == null) {
                // Fail closed instead of falling back to the system resolver.
                synchronized(log) { log.appendLine("CONNECT $host:$port -> DoH failed") }
                runCatching {
                    c.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray())
                }
                return
            }
            synchronized(log) { log.appendLine("CONNECT $host:$port -> $ip") }

            val upstream = try {
                Socket(ip, port)
            } catch (_: Exception) {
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
