package com.anyfilm.app.data.download

import java.io.File
import java.io.FileOutputStream

actual object PlatformFiles {
    actual fun documentsDir(): String {
        val dir = File(System.getProperty("user.home"), "Downloads/AnyFilm")
        dir.mkdirs()
        return dir.absolutePath
    }

    actual fun readText(name: String): String? = runCatching {
        File(documentsDir(), name).readText()
    }.getOrNull()

    actual fun writeText(name: String, text: String) {
        runCatching { File(documentsDir(), name).writeText(text) }
    }

    actual fun delete(name: String): Boolean =
        runCatching { File(documentsDir(), name).delete() }.getOrDefault(false)

    actual fun move(fromName: String, toName: String): Boolean = runCatching {
        val from = File(documentsDir(), fromName)
        val to = File(documentsDir(), toName)
        if (to.exists()) to.delete()
        from.renameTo(to)
    }.getOrDefault(false)
}

actual class FileSink actual constructor(path: String) {
    private val out = FileOutputStream(path)

    actual fun write(bytes: ByteArray, offset: Int, length: Int) {
        out.write(bytes, offset, length)
    }

    actual fun close() {
        runCatching { out.close() }
    }
}
