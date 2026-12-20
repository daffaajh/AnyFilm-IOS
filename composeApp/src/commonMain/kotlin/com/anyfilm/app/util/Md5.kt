package com.anyfilm.app.util

// Portable MD5 + HMAC-MD5 (the MovieBox signer needs them; javax.crypto is JVM-only).
// Verified against RFC 1321 / RFC 2202 test vectors in desktopTest.

private val S = intArrayOf(
    7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
    5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
    4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
    6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
)

private val K = IntArray(64) { i ->
    (kotlin.math.abs(kotlin.math.sin(i + 1.0)) * 4294967296.0).toLong().toInt()
}

fun md5(input: ByteArray): ByteArray {
    val bitLen = input.size.toLong() * 8
    val padLen = ((56 - (input.size + 1) % 64) + 64) % 64
    val msg = ByteArray(input.size + 1 + padLen + 8)
    input.copyInto(msg)
    msg[input.size] = 0x80.toByte()
    for (i in 0 until 8) {
        msg[msg.size - 8 + i] = ((bitLen ushr (8 * i)) and 0xFF).toByte()
    }

    var a0 = 0x67452301
    var b0 = 0xefcdab89.toInt()
    var c0 = 0x98badcfe.toInt()
    var d0 = 0x10325476

    val m = IntArray(16)
    var offset = 0
    while (offset < msg.size) {
        for (i in 0 until 16) {
            val p = offset + i * 4
            m[i] = (msg[p].toInt() and 0xFF) or
                ((msg[p + 1].toInt() and 0xFF) shl 8) or
                ((msg[p + 2].toInt() and 0xFF) shl 16) or
                ((msg[p + 3].toInt() and 0xFF) shl 24)
        }
        var a = a0
        var b = b0
        var c = c0
        var d = d0
        for (i in 0 until 64) {
            val f: Int
            val g: Int
            when {
                i < 16 -> {
                    f = (b and c) or (b.inv() and d)
                    g = i
                }
                i < 32 -> {
                    f = (d and b) or (d.inv() and c)
                    g = (5 * i + 1) % 16
                }
                i < 48 -> {
                    f = b xor c xor d
                    g = (3 * i + 5) % 16
                }
                else -> {
                    f = c xor (b or d.inv())
                    g = (7 * i) % 16
                }
            }
            val tmp = d
            d = c
            c = b
            b = b + ((a + f + K[i] + m[g]).rotateLeft(S[i]))
            a = tmp
        }
        a0 += a
        b0 += b
        c0 += c
        d0 += d
        offset += 64
    }

    val out = ByteArray(16)
    intArrayOf(a0, b0, c0, d0).forEachIndexed { idx, v ->
        for (i in 0 until 4) {
            out[idx * 4 + i] = ((v ushr (8 * i)) and 0xFF).toByte()
        }
    }
    return out
}

fun ByteArray.toHex(): String =
    joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

fun md5Hex(input: String): String = md5(input.encodeToByteArray()).toHex()

fun md5Hex(input: ByteArray): String = md5(input).toHex()

fun hmacMd5(key: ByteArray, data: ByteArray): ByteArray {
    val block = 64
    val k = if (key.size > block) md5(key) else key
    val padded = ByteArray(block).also { k.copyInto(it) }
    val ipad = ByteArray(block) { (padded[it].toInt() xor 0x36).toByte() }
    val opad = ByteArray(block) { (padded[it].toInt() xor 0x5c).toByte() }
    return md5(opad + md5(ipad + data))
}

fun hmacMd5Hex(key: String, data: String): String =
    hmacMd5(key.encodeToByteArray(), data.encodeToByteArray()).toHex()
