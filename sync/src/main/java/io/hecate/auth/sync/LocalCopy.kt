package io.hecate.auth.sync

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The working copy of one remote file, in app-private storage. It remembers the last revision (SHA-1) it had
 * in common with the store: a copy which differs from it holds changes not uploaded yet, never overwritten
 * by a download. Previous contents are kept as backups.
 */
class LocalCopy(private val directory: File, private val fileId: Long) {

    val file = File(directory, fileId.toString())
    private val baseFile = File(directory, "$fileId.base")

    var base: String?
        get() = if (baseFile.exists()) baseFile.readText() else null
        set(value) {
            directory.mkdirs()
            if (value == null) baseFile.delete() else baseFile.writeText(value)
        }

    /** Whether the copy holds changes the store does not have. */
    val dirty: Boolean
        get() {
            val base = base
            return file.exists() && base != null && sha1(file.readBytes()) != base
        }

    /** Set by [refresh] when the store could not be asked, so the copy may be out of date. */
    var stale = false
        private set

    /** Why it could not. */
    var problem: String? = null
        private set

    /** Brings the copy up to date, unless it has changes to upload or the store cannot be reached. */
    fun refresh(store: RemoteStore): File = synchronized(LOCK) {
        stale = false
        if (dirty) return file
        try {
            val revision = store.stat(fileId).revision ?: throw IOException("No revision for the file")
            if (!file.exists() || sha1(file.readBytes()) != revision) {
                replace(download(store, revision))
            }
            base = revision
        } catch (e: IOException) {
            if (!file.exists()) throw e
            stale = true
            problem = e.message ?: e.javaClass.simpleName
        }
        file
    }

    /** The remote content, checked against [revision]. */
    fun download(store: RemoteStore, revision: String): ByteArray {
        val content = store.get(fileId)
        // Also catches a change between the two calls: the next read gets it
        if (sha1(content) != revision) throw IOException("The downloaded file does not match its checksum")
        return content
    }

    /** Takes the remote content downloaded at [revision] as the new copy. */
    fun accept(content: ByteArray, revision: String) = synchronized(LOCK) {
        replace(content)
        base = revision
    }

    /** Makes the content written by [write] the new copy. Nothing changes if writing fails. */
    fun write(write: (File) -> Unit): File = synchronized(LOCK) {
        directory.mkdirs()
        val pending = File(directory, "$fileId.pending")
        try {
            write(pending)
            if (!pending.exists() || pending.length() == 0L) throw IOException("Nothing was written")
            // A copy which was never compared with the store counts as changed
            if (base == null) base = ""
            swap(pending)
        } finally {
            pending.delete()
        }
        file
    }

    private fun replace(content: ByteArray) {
        directory.mkdirs()
        val pending = File(directory, "$fileId.pending")
        pending.writeBytes(content)
        swap(pending)
    }

    /** [pending] becomes the copy, the previous copy becomes the first backup. */
    private fun swap(pending: File) {
        if (file.exists()) {
            backup(BACKUPS).delete()
            for (number in BACKUPS - 1 downTo 1) backup(number).renameTo(backup(number + 1))
            file.copyTo(backup(1), overwrite = true)
        }
        if (!pending.renameTo(file)) throw IOException("Unable to keep the file")
    }

    fun backup(number: Int) = File(directory, "$fileId.backup$number")

    companion object {
        const val BACKUPS = 5
        private val LOCK = Any()

        fun sha1(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
