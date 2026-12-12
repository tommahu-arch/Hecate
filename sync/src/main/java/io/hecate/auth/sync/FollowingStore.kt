package io.hecate.auth.sync

import java.io.IOException

/** Where the file known as some id was last seen. */
data class Link(val fileId: Long, val parentId: Long, val name: String)

interface Links {
    operator fun get(key: Long): Link?
    operator fun set(key: Long, link: Link)
}

/**
 * Keeps a file under the id it was first opened with, though some programs replace a file instead of
 * overwriting it, which gives it a new id. The file with the same name in the same folder wins; without
 * one, the file was renamed or moved and keeps its id.
 *
 * Only [stat], [get] and [put] of a followed file translate ids; [stat] comes first.
 */
class FollowingStore(private val store: RemoteStore, private val links: Links) : RemoteStore by store {

    /** The key of the file last asked about, for [put]. */
    private val keys = HashMap<Long, Long>()

    override fun stat(fileId: Long): RemoteEntry {
        val link = links[fileId]
        val namesake = link?.let { found ->
            store.list(found.parentId).firstOrNull { !it.isFolder && it.name == found.name }
        }
        val entry = store.stat(namesake?.id ?: link?.fileId ?: fileId)
        if (link == null || namesake != null) {
            links[fileId] = Link(entry.id, entry.parentId, entry.name)
        } else if (!entry.name.endsWith(".kdbx", ignoreCase = true)) {
            // Such as a backup the other program renamed the file to, while writing the new one
            throw IOException("The vault was renamed or removed")
        }
        keys[entry.id] = fileId
        return entry.copy(id = fileId)
    }

    override fun get(fileId: Long): ByteArray = store.get(links[fileId]?.fileId ?: fileId)

    override fun put(folderId: Long, name: String, content: ByteArray): RemoteEntry {
        val entry = store.put(folderId, name, content)
        return keys[entry.id]?.let { entry.copy(id = it) } ?: entry
    }
}
