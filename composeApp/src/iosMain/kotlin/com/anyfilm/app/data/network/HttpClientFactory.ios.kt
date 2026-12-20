package com.anyfilm.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import platform.Foundation.NSMutableDictionary
import platform.Foundation.NSNumber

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
            configureSession { configuration ->
                val proxy = NSMutableDictionary()
                proxy.setValue(NSNumber(int = 1), forKey = "HTTPEnable")
                proxy.setValue("127.0.0.1", forKey = "HTTPProxy")
                proxy.setValue(NSNumber(int = proxyPort), forKey = "HTTPPort")
                proxy.setValue(NSNumber(int = 1), forKey = "HTTPSEnable")
                proxy.setValue("127.0.0.1", forKey = "HTTPSProxy")
                proxy.setValue(NSNumber(int = proxyPort), forKey = "HTTPSPort")
                configuration.connectionProxyDictionary = proxy
                configuration
            }
        }
    }
}
