package com.anyfilm.app.data.network

import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.test.Test
import kotlin.test.assertTrue

class LocalDohProxyTest {
    @Test
    fun tunnelsTlsToMovieBoxThroughDohProxy() {
        val proxy = LocalDohProxy(DohProvider.Cloudflare)
        proxy.start()
        try {
            val socket = Socket("127.0.0.1", proxy.port)
            socket.getOutputStream().write(
                "CONNECT api.inmoviebox.com:443 HTTP/1.1\r\nHost: api.inmoviebox.com:443\r\n\r\n"
                    .toByteArray(),
            )
            socket.getOutputStream().flush()
            val status = socket.getInputStream().bufferedReader().readLine()
            println("PROXY status: $status")
            assertTrue(status.contains("200"), "proxy should accept CONNECT, got: $status")

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(socket, "api.inmoviebox.com", 443, true) as SSLSocket
            ssl.startHandshake()

            val out = ssl.getOutputStream()
            out.write(
                ("GET /wefeed-mobile-bff/subject-api/trending/v2 HTTP/1.1\r\n" +
                    "Host: api.inmoviebox.com\r\n" +
                    "Connection: close\r\n\r\n").toByteArray(),
            )
            out.flush()
            val response = ssl.getInputStream().bufferedReader().readText()
            println("PROXY https response head: ${response.take(220)}")
            assertTrue(response.startsWith("HTTP/"), "expected an HTTP response through the tunnel")

            println("PROXY log:\n${proxy.log}")
        } finally {
            proxy.stop()
        }
    }
}
