package io.hecate.auth.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class LocalCopyTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val store = FakeStore()
    private fun copy() = LocalCopy(temporary.root, 1)

    @Test
    fun downloadsOnlyWhenTheRevisionChanges() {
        assertEquals("v1", copy().refresh(store).readText())
        copy().refresh(store)
        assertEquals(1, store.downloads)
        store.content = "v2"
        assertEquals("v2", copy().refresh(store).readText())
    }

    @Test
    fun servesTheCopyWhenOfflineAndSaysSo() {
        copy().refresh(store)
        store.offline = true
        val copy = copy()
        assertEquals("v1", copy.refresh(store).readText())
        assertTrue(copy.stale)
    }

    @Test
    fun failsWhenOfflineWithoutACopy() {
        store.offline = true
        assertThrows(IOException::class.java) { copy().refresh(store) }
    }

    @Test
    fun keepsThePreviousCopyOnABadDownload() {
        copy().refresh(store)
        store.content = "v2"
        store.corruptDownloads = true
        assertEquals("v1", copy().refresh(store).readText())
    }

    @Test
    fun neverOverwritesChangesNotUploaded() {
        copy().refresh(store)
        copy().write { it.writeText("local") }
        store.content = "v2"
        assertEquals("local", copy().refresh(store).readText())
    }

    @Test
    fun acceptsARemoteContent() {
        copy().refresh(store)
        copy().accept("v2".toByteArray(), LocalCopy.sha1("v2".toByteArray()))
        assertEquals("v2", copy().file.readText())
        assertEquals("v1", copy().backup(1).readText())
        assertFalse(copy().dirty)
    }

    @Test
    fun aFailedWriteChangesNothing() {
        copy().refresh(store)
        assertThrows(IOException::class.java) {
            copy().write {
                it.writeText("half")
                throw IOException("disk full")
            }
        }
        assertEquals("v1", copy().file.readText())
        assertFalse(copy().dirty)
    }

    @Test
    fun keepsAFewBackups() {
        repeat(8) { number -> copy().write { it.writeText("v$number") } }
        assertEquals("v7", copy().file.readText())
        assertEquals("v6", copy().backup(1).readText())
        assertEquals("v2", copy().backup(LocalCopy.BACKUPS).readText())
        assertEquals(1 + LocalCopy.BACKUPS, temporary.root.listFiles()!!.count { !it.name.endsWith(".base") })
    }
}
