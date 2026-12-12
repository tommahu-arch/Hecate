package io.hecate.auth.sync

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Working copies of remote files in app-private storage. The content is downloaded only when the remote
 * revision (SHA-1) differs, and the copy on disk is served when the store cannot be reached.
 */
class LocalCopy(private val store: RemoteStore, private val directory: File) {

    @Synchronized
    fun refresh(fileId: Long): File {
        val copy = File(directory, fileId.toString())
        try {
            val revision = store.stat(fileId).revision ?: throw IOException("No revision for the file")
            if (copy.exists() && sha1(copy.readBytes()) == revision) return copy
            val content = store.get(fileId)
            // Also catches a change between the two calls: the next read gets it
            if (sha1(content) != revision) throw IOException("The downloaded file does not match its checksum")
            directory.mkdirs()
            val partial = File(directory, "$fileId.partial")
            partial.writeBytes(content)
            if (!partial.renameTo(copy)) throw IOException("Unable to keep the downloaded file")
        } catch (e: IOException) {
            if (!copy.exists()) throw e
        }
        return copy
    }

    private fun sha1(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
}
