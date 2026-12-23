package com.anyfilm.app.data.download

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileProtectionComplete
import platform.Foundation.NSFileProtectionKey
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSTemporaryDirectory
import platform.posix.O_APPEND
import platform.posix.O_CREAT
import platform.posix.O_RDONLY
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.close
import platform.posix.fsync
import platform.posix.open
import platform.posix.read
import platform.posix.rename
import platform.posix.write

@OptIn(ExperimentalForeignApi::class)
private fun protectFile(path: String) {
    // Strongest iOS data-protection class: encrypted at rest and unreadable while locked.
    NSFileManager.defaultManager.setAttributes(
        mapOf(NSFileProtectionKey to NSFileProtectionComplete),
        ofItemAtPath = path,
        error = null,
    )
}

@OptIn(ExperimentalForeignApi::class)
actual object PlatformFiles {
    actual fun documentsDir(): String =
        NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
            .firstOrNull() as? String
            ?: NSTemporaryDirectory()

    private fun path(name: String): String = documentsDir() + "/" + name

    actual fun readText(name: String): String? {
        val fd = open(path(name), O_RDONLY)
        if (fd < 0) return null
        return try {
            val sb = StringBuilder()
            val buffer = ByteArray(64 * 1024)
            buffer.usePinned { pinned ->
                while (true) {
                    val n = read(fd, pinned.addressOf(0), buffer.size.convert())
                    if (n <= 0) break
                    sb.append(buffer.decodeToString(0, n.toInt()))
                }
            }
            sb.toString()
        } finally {
            close(fd)
        }
    }

    actual fun writeText(name: String, text: String) {
        val sink = FileSink(path(name), append = false)
        try {
            val bytes = text.encodeToByteArray()
            sink.write(bytes, 0, bytes.size)
        } finally {
            sink.close()
        }
    }

    actual fun writeTextAtomic(name: String, text: String) {
        // Unique temp name in the same directory so the final rename is atomic.
        val tmp = name + ".tmp-" + NSProcessInfo.processInfo.globallyUniqueString
        val sink = FileSink(path(tmp), append = false)
        try {
            val bytes = text.encodeToByteArray()
            sink.write(bytes, 0, bytes.size)
            sink.sync()
        } finally {
            sink.close()
        }
        if (!move(tmp, name)) {
            delete(tmp)
            error("Gagal menulis $name")
        }
    }

    actual fun delete(name: String): Boolean =
        NSFileManager.defaultManager.removeItemAtPath(path(name), error = null)

    actual fun move(fromName: String, toName: String): Boolean {
        val from = path(fromName)
        val to = path(toName)
        if (rename(from, to) == 0) {
            protectFile(to)
            return true
        }
        // Fallback when the destination blocks the rename (e.g. different volume).
        NSFileManager.defaultManager.removeItemAtPath(to, error = null)
        return NSFileManager.defaultManager.moveItemAtPath(from, to, null).also { moved ->
            if (moved) protectFile(to)
        }
    }

    actual fun exists(name: String): Boolean =
        NSFileManager.defaultManager.fileExistsAtPath(path(name))

    actual fun size(name: String): Long {
        val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path(name), error = null)
            ?: return -1
        return (attributes[NSFileSize] as? NSNumber)?.longLongValue
            ?: (attributes[NSFileSize] as? Long)
            ?: -1
    }

    actual fun list(): List<String> =
        (NSFileManager.defaultManager.contentsOfDirectoryAtPath(documentsDir(), error = null) as? List<*>)
            ?.filterIsInstance<String>()
            ?: emptyList()

    actual fun freeSpace(): Long {
        val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath(documentsDir(), error = null)
        val free = attributes?.get("NSFileSystemFreeSize") as? NSNumber
        return free?.longLongValue ?: -1L
    }
}

@OptIn(ExperimentalForeignApi::class)
actual class FileSink actual constructor(path: String, append: Boolean) {
    private val fd: Int = open(
        path,
        O_WRONLY or O_CREAT or (if (append) O_APPEND else O_TRUNC),
        0x1A4,
    )
    private var closed = false

    init {
        // Protect the freshly created/opened file (the .part file of a download too).
        if (fd >= 0) protectFile(path)
    }

    actual fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (fd < 0 || closed || length <= 0) return
        bytes.usePinned { pinned ->
            var written = 0
            while (written < length) {
                val w = write(fd, pinned.addressOf(offset + written), (length - written).convert())
                if (w <= 0) return
                written += w.toInt()
            }
        }
    }

    actual fun sync() {
        if (fd >= 0 && !closed) fsync(fd)
    }

    actual fun close() {
        if (closed) return
        closed = true
        if (fd >= 0) close(fd)
    }
}
