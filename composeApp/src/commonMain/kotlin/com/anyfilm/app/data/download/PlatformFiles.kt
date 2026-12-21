package com.anyfilm.app.data.download

/** Platform file access for the offline library (Documents folder on iOS). */
expect object PlatformFiles {
    fun documentsDir(): String
    fun readText(name: String): String?

    /** Plain (non-atomic) write; prefer [writeTextAtomic] for metadata files. */
    fun writeText(name: String, text: String)

    /** Writes to a temporary file, fsyncs it and renames it over [name]. */
    fun writeTextAtomic(name: String, text: String)

    fun delete(name: String): Boolean
    fun move(fromName: String, toName: String): Boolean
    fun exists(name: String): Boolean

    /** File size in bytes, or -1 when the file does not exist. */
    fun size(name: String): Long

    /** Names of the files inside the documents directory. */
    fun list(): List<String>

    /** Free space left on the volume that holds the app storage, in bytes. */
    fun freeSpace(): Long
}

/** Streaming file sink so downloads never load a whole film into memory. */
expect class FileSink(path: String, append: Boolean = false) {
    fun write(bytes: ByteArray, offset: Int, length: Int)

    /** Flushes the OS buffers to disk (fsync). */
    fun sync()
    fun close()
}
