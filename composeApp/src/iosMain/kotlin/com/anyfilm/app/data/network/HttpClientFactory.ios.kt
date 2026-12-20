package com.anyfilm.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import platform.Foundation.NSMutableDictionary
import platform.Foundation.NSNumber
import platform.Foundation.NSString

// One proxy for the whole app so all providers share the same DoH resolution.
private val sharedProxy = LocalDohProxy(DohProvider.Cloudflare)

private fun proxyKey(value: String): NSString = NSString(string = value)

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
                val proxy = NSMutableDictionary()
                proxy.setObject(NSNumber(int = 1), forKey = proxyKey("HTTPEnable"))
                proxy.setObject(proxyKey("127.0.0.1"), forKey = proxyKey("HTTPProxy"))
                proxy.setObject(NSNumber(int = proxyPort), forKey = proxyKey("HTTPPort"))
                proxy.setObject(NSNumber(int = 1), forKey = proxyKey("HTTPSEnable"))
                proxy.setObject(proxyKey("127.0.0.1"), forKey = proxyKey("HTTPSProxy"))
                proxy.setObject(NSNumber(int = proxyPort), forKey = proxyKey("HTTPSPort"))
                connectionProxyDictionary = proxy
            }
        }
    }
}
