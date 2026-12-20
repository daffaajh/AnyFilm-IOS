package com.anyfilm.app.data.network

import io.ktor.client.HttpClient

/**
 * Platform HTTP client.
 * iOS routes its traffic through the in-app DoH CONNECT proxy; other platforms
 * use their default engine.
 */
expect fun createHttpClient(): HttpClient
