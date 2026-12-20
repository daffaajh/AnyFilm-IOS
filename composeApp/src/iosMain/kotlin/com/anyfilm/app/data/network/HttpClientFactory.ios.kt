package com.anyfilm.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout

// One proxy for the whole app so all providers share the same DoH resolution.
private val sharedProxy = LocalDohProxy(DohProvider.Cloudflare)

actual fun createHttpClient(): HttpClient {
    if (sharedProxy.port < 0) sharedProxy.start()
    val proxyPort = sharedProxy.port

    return HttpClient(Darwin) {
        install(HttpTimeout) {
            requestTimeoutMillis = 20_000
            connectTimeoutMillis = 15_000
        }
        engine {
            configureSession {
                connectionProxyDictionary = mapOf(
                    "HTTPEnable" to 1,
                    "HTTPProxy" to "127.0.0.1",
                    "HTTPPort" to proxyPort,
                    "HTTPSEnable" to 1,
                    "HTTPSProxy" to "127.0.0.1",
                    "HTTPSPort" to proxyPort,
                )
            }
        }
    }
}
