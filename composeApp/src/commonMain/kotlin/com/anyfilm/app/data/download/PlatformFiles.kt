package com.anyfilm.app.data.download

/** Platform file access for the offline library (Documents folder on iOS). */
expect object PlatformFiles {
    fun documentsDir(): String
    fun readText(name: String): String?
    fun writeText(name: String, text: String)
    fun delete(name: String): Boolean
    fun move(fromName: String, toName: String): Boolean
}

/** Streaming file sink so downloads never load a whole film into memory. */
expect class FileSink(path: String) {
    fun write(bytes: ByteArray, offset: Int, length: Int)
    fun close()
}
