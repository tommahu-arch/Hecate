package io.hecate.auth.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** The open database is a set of changes: merging adds the remote ones, exporting writes them all. */
class VaultSyncTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val store = FakeStore("base")
    private val copy get() = LocalCopy(temporary.root, 1)
    private val database = linkedSetOf("base", "tablet")

    private fun open(): String {
        copy.refresh(store)
        return copy.base!!
    }

    private fun save(held: String?) = VaultSync(store, copy, 1).save(
        held,
        merge = { database.addAll(String(it).split("+")) },
        export = { it.writeText(database.joinToString("+")) }
    )

    @Test
    fun uploadsWhenNothingChangedRemotely() {
        val outcome = save(open())
        assertNull(outcome.problem)
        assertFalse(outcome.merged)
        assertEquals("base+tablet", store.content)
        assertEquals(store.revision, outcome.held)
        assertFalse(copy.dirty)
    }

    @Test
    fun mergesRemoteChangesBeforeUploading() {
        val held = open()
        store.content = "base+pc"
        val outcome = save(held)
        assertTrue(outcome.merged)
        assertEquals("base+tablet+pc", store.content)
    }

    /** A read elsewhere may refresh the copy: only what the open database contains counts. */
    @Test
    fun mergesEvenIfTheCopyWasRefreshedSince() {
        val held = open()
        store.content = "base+pc"
        copy.refresh(store)
        save(held)
        assertEquals("base+tablet+pc", store.content)
    }

    @Test
    fun fillsANewEmptyFileWithoutMerging() {
        store.content = ""
        val outcome = VaultSync(store, copy, 1).save(
            null, merge = { error("nothing to merge") }, export = { it.writeText("new") }
        )
        assertNull(outcome.problem)
        assertEquals("new", store.content)
    }

    @Test
    fun aCopyNeverReplacesAnExistingVault() {
        assertThrows(IOException::class.java) {
            VaultSync(store, copy, 1).fill { it.writeText("copy") }
        }
        assertEquals("base", store.content)
        store.content = ""
        assertNull(VaultSync(store, copy, 1).fill { it.writeText("copy") }.problem)
        assertEquals("copy", store.content)
    }

    @Test
    fun mergesWhenTheHeldRevisionIsUnknown() {
        store.content = "base+pc"
        save(null)
        assertEquals("base+tablet+pc", store.content)
    }

    @Test
    fun mergesAChangeArrivingWhileExporting() {
        val held = open()
        // The first stat of open(), one before the export, then the check before the upload
        store.beforeStat = { if (it == 3) store.content = "base+late" }
        val outcome = save(held)
        assertNull(outcome.problem)
        assertEquals("base+tablet+late", store.content)
        assertEquals(1, store.uploads)
    }

    @Test
    fun givesUpIfTheFileKeepsChanging() {
        val held = open()
        store.beforeStat = { store.content = "base+$it" }
        val outcome = save(held)
        assertNotNull(outcome.problem)
        assertEquals(0, store.uploads)
        assertTrue(copy.dirty)
    }

    @Test
    fun savesLocallyWhenOfflineAndUploadsLater() {
        val held = open()
        store.offline = true
        val offline = save(held)
        assertNotNull(offline.problem)
        assertEquals("base+tablet", copy.file.readText())
        assertTrue(copy.dirty)

        store.offline = false
        store.content = "base+pc"
        // As after a restart: the copy is kept, and its base is what the database holds
        assertEquals("base+tablet", copy.refresh(store).readText())
        assertNull(save(copy.base).problem)
        assertEquals("base+tablet+pc", store.content)
    }

    @Test
    fun aFailedMergeSavesLocallyWithoutUploading() {
        val held = open()
        store.content = "other key"
        val outcome = VaultSync(store, copy, 1).save(
            held, merge = { error("wrong key") }, export = { it.writeText("tablet") }
        )
        assertNotNull(outcome.problem)
        assertEquals("other key", store.content)
        assertEquals("tablet", copy.file.readText())
        assertTrue(copy.dirty)
    }

    @Test
    fun aBadDownloadIsNeitherMergedNorOverwritten() {
        val held = open()
        store.content = "base+pc"
        store.corruptDownloads = true
        assertNotNull(save(held).problem)
        assertEquals("base+pc", store.content)
    }

    @Test
    fun anUploadWhichDoesNotMatchStaysToBeDone() {
        val held = open()
        store.corruptUploads = true
        assertNotNull(save(held).problem)
        assertTrue(copy.dirty)
    }

    @Test
    fun anUnexpectedErrorStillSavesLocally() {
        val held = open()
        store.beforeStat = { error("bug") }
        assertNotNull(save(held).problem)
        assertEquals("base+tablet", copy.file.readText())
    }

    @Test
    fun aFailedExportIsReported() {
        val held = open()
        assertThrows(IOException::class.java) {
            VaultSync(store, copy, 1).save(held, merge = {}, export = { throw IOException("disk full") })
        }
        assertEquals("base", store.content)
    }
}
