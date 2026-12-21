package com.anyfilm.app.data

actual object AppStorage {
    private val values = mutableMapOf<String, String>()

    actual fun getString(key: String): String? = values[key]

    actual fun putString(key: String, value: String) {
        values[key] = value
    }

    actual fun remove(key: String) {
        values.remove(key)
    }
}
