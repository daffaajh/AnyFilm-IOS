package com.anyfilm.app.data.download

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

actual object PlatformFiles {
    actual fun documentsDir(): String {
        val dir = File(System.getProperty("user.home"), "Downloads/AnyFilm")
        dir.mkdirs()
        return dir.absolutePath
    }

    private fun file(name: String): File = File(documentsDir(), name)

    actual fun readText(name: String): String? = runCatching {
        file(name).readText()
    }.getOrNull()

    actual fun writeText(name: String, text: String) {
        runCatching { file(name).writeText(text) }
    }

    actual fun writeTextAtomic(name: String, text: String) {
        val dir = File(documentsDir())
        val target = File(dir, name)
        val tmp = File.createTempFile(target.name + ".", ".tmp", dir)
        try {
            FileOutputStream(tmp).use { out ->
                out.write(text.encodeToByteArray())
                out.fd.sync()
            }
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            tmp.delete()
        }
    }

    actual fun delete(name: String): Boolean =
        runCatching { file(name).delete() }.getOrDefault(false)

    actual fun move(fromName: String, toName: String): Boolean = runCatching {
        val from = file(fromName)
        val to = file(toName)
        try {
            Files.move(
                from.toPath(),
                to.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        true
    }.getOrDefault(false)

    actual fun exists(name: String): Boolean = file(name).exists()

    actual fun size(name: String): Long = file(name).let { if (it.exists()) it.length() else -1L }

    actual fun list(): List<String> = File(documentsDir()).list()?.toList() ?: emptyList()

    actual fun freeSpace(): Long = runCatching { File(documentsDir()).usableSpace }.getOrDefault(-1L)
}

actual class FileSink actual constructor(path: String, append: Boolean) {
    private val out = FileOutputStream(path, append)
    private var closed = false

    actual fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (!closed) out.write(bytes, offset, length)
    }

    actual fun sync() {
        if (!closed) runCatching { out.fd.sync() }
    }

    actual fun close() {
        if (closed) return
        closed = true
        runCatching { out.close() }
    }
}
