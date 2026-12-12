package io.hecate.auth.sync

import java.io.IOException

/** One remote file, with the number 1. */
class FakeStore(var content: String = "v1") : RemoteStore {
    var offline = false
    var downloads = 0
    var uploads = 0
    var corruptDownloads = false
    var corruptUploads = false

    /** Run before each stat, to change the file behind the client's back. */
    var beforeStat: (Int) -> Unit = {}
    private var stats = 0

    val revision get() = LocalCopy.sha1(content.toByteArray())

    private fun entry() = RemoteEntry(1, "v.kdbx", false, content.length.toLong(), revision, parentId = 5)

    override fun list(folderId: Long) = listOf(entry())
    override fun folder(parentId: Long, name: String) = throw UnsupportedOperationException()

    override fun stat(fileId: Long): RemoteEntry {
        beforeStat(++stats)
        if (offline) throw IOException("offline")
        return entry()
    }

    override fun get(fileId: Long): ByteArray {
        downloads++
        return (if (corruptDownloads) "corrupt" else content).toByteArray()
    }

    override fun put(folderId: Long, name: String, content: ByteArray): RemoteEntry {
        if (offline) throw IOException("offline")
        check(folderId == 5L && name == "v.kdbx")
        uploads++
        this.content = String(content) + if (corruptUploads) "?" else ""
        return entry()
    }
}
