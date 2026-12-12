package io.hecate.auth.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class LocalCopyTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private class FakeStore : RemoteStore {
        var content = "abc"
        var revision = "a9993e364706816aba3e25717850c26c9cd0d89d" // SHA-1 of abc
        var offline = false
        var downloads = 0

        override fun list(folderId: Long) = emptyList<RemoteEntry>()
        override fun folder(parentId: Long, name: String) = throw UnsupportedOperationException()
        override fun put(folderId: Long, name: String, content: ByteArray) = throw UnsupportedOperationException()

        override fun stat(fileId: Long): RemoteEntry {
            if (offline) throw IOException("offline")
            return RemoteEntry(fileId, "v.kdbx", false, revision = revision)
        }

        override fun get(fileId: Long): ByteArray {
            downloads++
            return content.toByteArray()
        }
    }

    private val store = FakeStore()
    private fun copy() = LocalCopy(store, temporary.root)

    @Test
    fun downloadsOnlyWhenTheRevisionChanges() {
        assertEquals("abc", copy().refresh(1).readText())
        copy().refresh(1)
        assertEquals(1, store.downloads)
    }

    @Test
    fun servesTheCopyWhenOffline() {
        copy().refresh(1)
        store.offline = true
        assertEquals("abc", copy().refresh(1).readText())
    }

    @Test
    fun failsWhenOfflineWithoutACopy() {
        store.offline = true
        assertThrows(IOException::class.java) { copy().refresh(1) }
    }

    @Test
    fun keepsThePreviousCopyOnABadDownload() {
        copy().refresh(1)
        store.revision = "0000"
        store.content = "corrupt"
        assertEquals("abc", copy().refresh(1).readText())
    }
}
