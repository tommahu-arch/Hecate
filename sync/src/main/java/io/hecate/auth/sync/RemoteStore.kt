package io.hecate.auth.sync

/** A file or folder of a remote store. [revision] is a content hash, known only after [RemoteStore.stat] or a put. */
data class RemoteEntry(
    val id: Long,
    val name: String,
    val isFolder: Boolean,
    val size: Long = 0,
    val revision: String? = null,
    val parentId: Long = 0,
)

/** Files are referred to by id, so that moving or renaming them elsewhere does not break the reference. */
interface RemoteStore {
    fun list(folderId: Long): List<RemoteEntry>
    fun stat(fileId: Long): RemoteEntry

    /** The folder [name] in [parentId], created if it does not exist. */
    fun folder(parentId: Long, name: String): RemoteEntry
    fun get(fileId: Long): ByteArray

    /** Creates or overwrites [name] in [folderId]. There is no compare-and-swap: callers check the revision. */
    fun put(folderId: Long, name: String, content: ByteArray): RemoteEntry
}
