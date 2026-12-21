package com.anyfilm.app.data

/** Small persistent key-value store (NSUserDefaults on iOS, in-memory on desktop). */
expect object AppStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}
