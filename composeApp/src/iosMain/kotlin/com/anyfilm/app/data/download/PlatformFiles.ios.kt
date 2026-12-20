package com.anyfilm.app.data.download

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.writeToFile
import platform.posix.O_CREAT
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.close
import platform.posix.open
import platform.posix.write

@OptIn(ExperimentalForeignApi::class)
actual object PlatformFiles {
    actual fun documentsDir(): String =
        NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
            .firstOrNull() as? String
            ?: NSTemporaryDirectory()

    private fun path(name: String): String = documentsDir() + "/" + name

    actual fun readText(name: String): String? = runCatching {
        NSString.stringWithContentsOfFile(path(name), encoding = NSUTF8StringEncoding, error = null) as? String
    }.getOrNull()

    actual fun writeText(name: String, text: String) {
        runCatching {
            (text as NSString).writeToFile(path(name), atomically = true, encoding = NSUTF8StringEncoding, error = null)
        }
    }

    actual fun delete(name: String): Boolean =
        NSFileManager.defaultManager.removeItemAtPath(path(name), error = null)
}

@OptIn(ExperimentalForeignApi::class)
actual class FileSink actual constructor(path: String) {
    private val fd: Int = open(path, O_WRONLY or O_CREAT or O_TRUNC, 0x1A4)

    actual fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (fd < 0 || length <= 0) return
        bytes.usePinned { pinned ->
            var written = 0
            while (written < length) {
                val w = write(fd, pinned.addressOf(offset + written), (length - written).convert())
                if (w <= 0) return
                written += w.toInt()
            }
        }
    }

    actual fun close() {
        if (fd >= 0) close(fd)
    }
}
