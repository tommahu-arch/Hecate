package io.hecate.auth.sync

import java.io.File
import java.io.IOException

/**
 * Saves an open database to its remote file: save locally, merge what changed remotely, upload.
 *
 * The store has no compare-and-swap. The remote revision is checked right before the upload, so only a write
 * landing between that check and the upload is overwritten; the store keeps it as an old version.
 */
class VaultSync(private val store: RemoteStore, private val copy: LocalCopy, private val fileId: Long) {

    class Outcome(
        /** The remote revision the open database now contains. */
        val held: String?,
        /** Whether remote changes were merged in the open database. */
        val merged: Boolean,
        /** Null if the store has what was saved, else why the save only happened locally. */
        val problem: String?,
    )

    /**
     * [held] is the remote revision the open database already contains, null if unknown. [merge] merges a
     * remote content in the open database, [export] writes the open database to a file. Only a failure of
     * [export] is thrown: the database is then not saved at all.
     */
    fun save(held: String?, merge: (ByteArray) -> Unit, export: (File) -> Unit): Outcome {
        var known = held
        var merged = false
        var saved = false
        val problem = try {
            var result: String? = "The file keeps changing"
            for (attempt in 1..ATTEMPTS) {
                val remote = store.stat(fileId)
                val revision = remote.revision ?: throw IOException("No revision for the file")
                // A file of one byte at most is a vault just created: nothing to merge
                if (remote.size <= 1) {
                    known = revision
                } else if (revision != known) {
                    val content = copy.download(store, revision)
                    try {
                        merge(content)
                    } catch (e: Exception) {
                        throw IOException("Unable to merge: ${e.message}", e)
                    }
                    known = revision
                    merged = true
                }
                saved = false
                val file = copy.write(export)
                saved = true
                val bytes = file.readBytes()
                // Check again: exporting takes time
                if (store.stat(fileId).revision != known) continue
                val uploaded = store.put(remote.parentId, remote.name, bytes)
                if (uploaded.id != fileId) throw IOException("The file was renamed or moved during the upload")
                if (uploaded.revision != LocalCopy.sha1(bytes)) throw IOException("The upload does not match")
                known = uploaded.revision
                copy.base = known
                result = null
                break
            }
            result
        } catch (e: Exception) {
            // Whatever went wrong, the database must still be saved below
            e.message ?: e.javaClass.simpleName
        }
        if (!saved) copy.write(export)
        return Outcome(known, merged, problem)
    }

    /**
     * Writes the open database to a file just created, for a copy. A file which already holds a vault is left
     * alone: nothing is merged in or replaced.
     */
    fun fill(export: (File) -> Unit): Outcome {
        if (store.stat(fileId).size > 1) throw IOException("This file already holds a vault: choose a new name")
        return save(null, merge = { throw IOException("The file changed, try again") }, export = export)
    }

    private companion object {
        const val ATTEMPTS = 3
    }
}
