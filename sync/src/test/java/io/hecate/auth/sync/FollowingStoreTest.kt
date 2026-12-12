package io.hecate.auth.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class FollowingStoreTest {

    /** Files of one folder, by id. */
    private val files = LinkedHashMap<Long, Pair<String, String>>().apply { put(1, "v.kdbx" to "old") }
    private var nextId = 2L

    private fun entry(id: Long): RemoteEntry {
        val (name, content) = files[id] ?: throw IOException("File not found")
        return RemoteEntry(id, name, false, content.length.toLong(), LocalCopy.sha1(content.toByteArray()), parentId = 5)
    }

    private val remote = object : RemoteStore {
        override fun list(folderId: Long) = files.keys.map { entry(it) }
        override fun folder(parentId: Long, name: String) = throw UnsupportedOperationException()
        override fun stat(fileId: Long) = entry(fileId)
        override fun get(fileId: Long) = files.getValue(fileId).second.toByteArray()
        override fun put(folderId: Long, name: String, content: ByteArray): RemoteEntry {
            val id = files.entries.firstOrNull { it.value.first == name }?.key ?: nextId++
            files[id] = name to String(content)
            return entry(id)
        }
    }

    private val links = object : Links {
        val map = HashMap<Long, Link>()
        override fun get(key: Long) = map[key]
        override fun set(key: Long, link: Link) {
            map[key] = link
        }
    }

    private val store = FollowingStore(remote, links).apply { stat(1) }

    private fun replace() {
        files.remove(1)
        files[9] = "v.kdbx" to "from the pc"
    }

    @Test
    fun followsAReplacedFile() {
        replace()
        val found = store.stat(1)
        assertEquals(1L, found.id)
        assertEquals("from the pc", String(store.get(1)))
        assertEquals(1L, store.put(found.parentId, found.name, "tablet".toByteArray()).id)
        assertEquals("v.kdbx" to "tablet", files[9])
    }

    @Test
    fun followsAReplacementKeptAsBackup() {
        files[1] = "v.bak-1" to "old"
        files[9] = "v.kdbx" to "from the pc"
        assertEquals("from the pc", store.stat(1).let { String(store.get(1)) })
    }

    @Test
    fun followsARenamedFile() {
        files[1] = "other.kdbx" to "old"
        assertEquals("other.kdbx", store.stat(1).name)
    }

    @Test
    fun doesNotFollowABackupWhileTheNewFileIsMissing() {
        files[1] = "v.bak-1" to "old"
        assertThrows(IOException::class.java) { store.stat(1) }
        files[9] = "v.kdbx" to "from the pc"
        assertEquals("from the pc", store.stat(1).let { String(store.get(1)) })
    }

    @Test
    fun aSavedSyncGoesToTheNewFile() {
        replace()
        val directory = java.nio.file.Files.createTempDirectory("sync").toFile()
        try {
            var merged = ""
            val outcome = VaultSync(store, LocalCopy(directory, 1), 1).save(
                "old", merge = { merged = String(it) }, export = { it.writeText("$merged + tablet") }
            )
            assertEquals(null, outcome.problem)
            assertEquals("from the pc + tablet", files[9]!!.second)
        } finally {
            directory.deleteRecursively()
        }
    }
}
