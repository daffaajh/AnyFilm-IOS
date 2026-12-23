@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package com.anyfilm.app.data

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryCreate
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecDuplicateItem
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlock
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * NSUserDefaults for ordinary settings, the iOS Keychain for sensitive values
 * (auth tokens, credentials, ...) so they are encrypted at rest by the OS.
 *
 * Keys are classified with [isSensitive]; values written under a sensitive key
 * never stay in NSUserDefaults (a plaintext legacy value is migrated to the
 * Keychain on first read). If the Keychain is unavailable (e.g. a simulator
 * without keychain entitlements) we fall back to NSUserDefaults so the app
 * keeps working.
 */
actual object AppStorage {
    private val defaults = NSUserDefaults.standardUserDefaults

    /** Keychain service name that groups all items owned by this store. */
    private const val SERVICE = "com.anyfilm.app.AppStorage"

    /** Keychain generic-password item is bound to the service, kept for the process lifetime. */
    private val serviceRef: CFTypeRef? = CFBridgingRetain(SERVICE)

    private val SENSITIVE_MARKERS = listOf(
        "token", "secret", "password", "passwd", "credential", "cookie", "session", "auth",
    )

    private fun isSensitive(key: String): Boolean {
        val lower = key.lowercase()
        return SENSITIVE_MARKERS.any { lower.contains(it) }
    }

    actual fun getString(key: String): String? {
        if (!isSensitive(key)) return defaults.stringForKey(key)
        keychainRead(key)?.let { return it }
        // Legacy plaintext value written before the Keychain was used: migrate it.
        val legacy = defaults.stringForKey(key) ?: return null
        if (keychainWrite(key, legacy)) defaults.removeObjectForKey(key)
        return legacy
    }

    actual fun putString(key: String, value: String) {
        if (!isSensitive(key)) {
            defaults.setObject(value, forKey = key)
            return
        }
        if (keychainWrite(key, value)) {
            // Never keep a plaintext copy of a secret around.
            defaults.removeObjectForKey(key)
        } else {
            defaults.setObject(value, forKey = key)
        }
    }

    actual fun remove(key: String) {
        keychainDelete(key)
        defaults.removeObjectForKey(key)
    }

    private fun keychainRead(key: String): String? = withBridgedValues(key) { cf ->
        memScoped {
            val result = alloc<COpaquePointerVar>()
            val status = withQuery(
                kSecAttrService to serviceRef,
                kSecAttrAccount to cf[0],
                kSecReturnData to kCFBooleanTrue,
                kSecMatchLimit to kSecMatchLimitOne,
            ) { SecItemCopyMatching(it, result.ptr) }
            if (status == 0) {
                (CFBridgingRelease(result.value) as? NSData)
                    ?.let { NSString.create(it, NSUTF8StringEncoding)?.toKString() }
            } else {
                null
            }
        }
    }

    private fun keychainWrite(key: String, value: String): Boolean {
        val data = value.toNSString().dataUsingEncoding(NSUTF8StringEncoding) ?: return false
        return withBridgedValues(key, data) { cf ->
            val addStatus = withQuery(
                kSecAttrService to serviceRef,
                kSecAttrAccount to cf[0],
                kSecValueData to cf[1],
                kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlock,
            ) { SecItemAdd(it, null) }
            when (addStatus) {
                0 -> true
                errSecDuplicateItem -> withQuery(
                    kSecAttrService to serviceRef,
                    kSecAttrAccount to cf[0],
                ) { query ->
                    withDictionary(mapOf(kSecValueData to cf[1])) { attributes ->
                        SecItemUpdate(query, attributes) == 0
                    }
                }
                else -> false
            }
        }
    }

    private fun keychainDelete(key: String) {
        withBridgedValues(key) { cf ->
            withQuery(
                kSecAttrService to serviceRef,
                kSecAttrAccount to cf[0],
            ) { SecItemDelete(it) }
        }
    }

    /** Runs [block] with a generic-password query, releasing the dictionary afterwards. */
    private inline fun <T> withQuery(
        vararg entries: Pair<CFStringRef?, CFTypeRef?>,
        block: (CFDictionaryRef?) -> T,
    ): T = withDictionary(
        mapOf<CFStringRef?, CFTypeRef?>(kSecClass to kSecClassGenericPassword) + mapOf(*entries),
        block,
    )

    private inline fun <T> withDictionary(
        entries: Map<CFStringRef?, CFTypeRef?>,
        block: (CFDictionaryRef?) -> T,
    ): T = memScoped {
        val dictionary = cfDictionaryOf(entries)
        try {
            block(dictionary)
        } finally {
            CFBridgingRelease(dictionary)
        }
    }

    private fun cfDictionaryOf(map: Map<CFStringRef?, CFTypeRef?>): CFDictionaryRef? = memScoped {
        val keys = allocArray<COpaquePointerVar>(map.size)
        val values = allocArray<COpaquePointerVar>(map.size)
        map.keys.forEachIndexed { index, key -> keys[index] = key }
        map.values.forEachIndexed { index, value -> values[index] = value }
        CFDictionaryCreate(
            kCFAllocatorDefault,
            keys.reinterpret(),
            values.reinterpret(),
            map.size.convert(),
            null,
            null,
        )
    }

    /** Bridges [values] to CFTypeRefs for the duration of [block], then releases them. */
    private inline fun <T> withBridgedValues(vararg values: Any?, block: (Array<CFTypeRef?>) -> T): T {
        val bridged = values.map { CFBridgingRetain(it) }
        try {
            return block(bridged.toTypedArray())
        } finally {
            bridged.forEach { CFBridgingRelease(it) }
        }
    }
}

@Suppress("CAST_NEVER_SUCCEEDS")
private fun String.toNSString(): NSString = this as NSString

@Suppress("CAST_NEVER_SUCCEEDS")
private fun NSString.toKString(): String = this as String
