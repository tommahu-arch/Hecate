package io.hecate.auth.interop

import io.hecate.auth.database.element.CustomData
import io.hecate.auth.database.element.CustomDataItem
import io.hecate.auth.database.element.Database
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.Group
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The sync case: one database changed on the PC with KeePassXC and on the tablet with the app, then the
 * PC version merged into the tablet one. KeePassXC reads the result.
 */
class KeePassXCMergeTest : KeePassXCTest() {

    private inner class Vault {
        val pcFile: File
        val pc: KeePassXC
        val tablet: Database

        init {
            val (file, keePassXC) = fixture("pc.kdbx")
            pcFile = file
            pc = keePassXC
            tablet = load(file)
        }

        /** Merges as the app does, returns the saved result. */
        fun merge(): KeePassXC {
            pcFileMergedInto(tablet, pcFile)
            return save(tablet).second
        }
    }

    // Additions and edits

    @Test
    fun additionsOnBothSides() {
        val vault = Vault()
        vault.pc.command("mkdir", "New on PC")
        vault.pc.command("add", "-u", "pc", "New on PC/From PC")
        add(vault.tablet, "From tablet")

        val merged = vault.merge()

        assertPresent(merged, "New on PC/From PC", "From tablet")
    }

    @Test
    fun editsOfDifferentEntries() {
        val vault = Vault()
        vault.pc.command("edit", "-u", "pc", "Plain entry")
        edit(vault.tablet, "Nested entry", "tablet")

        val merged = vault.merge()

        assertEquals("pc", user(merged, "Plain entry"))
        assertEquals("tablet", user(merged, "Internet/Nested entry"))
    }

    @Test
    fun conflictNewerOnPcKeepsTheOtherInHistory() {
        val vault = Vault()
        edit(vault.tablet, "Plain entry", "tablet")
        tick()
        vault.pc.command("edit", "-u", "pc", "Plain entry")

        val merged = vault.merge()

        assertEquals("pc", user(merged, "Plain entry"))
        assertInHistory(merged, "tablet")
        assertInHistory(merged, "alice")
    }

    @Test
    fun conflictNewerOnTabletKeepsTheOtherInHistory() {
        val vault = Vault()
        vault.pc.command("edit", "-u", "pc", "Plain entry")
        tick()
        edit(vault.tablet, "Plain entry", "tablet")

        val merged = vault.merge()

        assertEquals("tablet", user(merged, "Plain entry"))
        assertInHistory(merged, "pc")
    }

    @Test
    fun attachmentAddedOnPc() {
        val vault = Vault()
        val added = File(temporary.root, "added.txt").apply { writeText("added on the PC") }
        vault.pc.command("attachment-import", "Plain entry", "added.txt", added.path)
        edit(vault.tablet, "Nested entry", "tablet")

        val lines = vault.merge().snapshot()

        assertTrue(lines.any { it.startsWith("attachment Plain entry/added.txt = 15 bytes") })
        assertTrue(lines.any { it.startsWith("attachment Rich entry/notes.txt = 14 bytes") })
        assertTrue(lines.any { it.startsWith("attachment Rich entry/data ü.bin = 4096 bytes") })
    }

    // Custom data of entries, where the app keeps the rules of a password

    private fun setRules(database: Database, rules: String) {
        val entry = entry(database, "Plain entry")
        entry.customData = CustomData(entry.customData).apply { put(CustomDataItem(RULES, rules)) }
        entry.touch(modified = true, touchParents = false)
    }

    private fun rules(database: Database) = entry(database, "Plain entry").customData.get(RULES)?.value

    @Test
    fun customDataKeptThroughAnEditWithKeePassXC() {
        val vault = Vault()
        setRules(vault.tablet, "first")
        val (file, pc) = save(vault.tablet)
        tick()
        pc.command("edit", "-u", "pc", "Plain entry")

        assertEquals("first", rules(load(file)))
    }

    @Test
    fun newerCustomDataOnTabletIsNotOverwritten() {
        val vault = Vault()
        setRules(vault.tablet, "first")
        val older = save(vault.tablet).first
        tick()
        setRules(vault.tablet, "second")

        pcFileMergedInto(vault.tablet, older)

        assertEquals("second", rules(vault.tablet))
    }

    @Test
    fun newerCustomDataIsTakenFromTheOtherFile() {
        val vault = Vault()
        setRules(vault.tablet, "first")
        val (file, _) = save(vault.tablet)
        val tablet = load(file)
        tick()
        setRules(vault.tablet, "second")

        pcFileMergedInto(tablet, save(vault.tablet).first)

        assertEquals("second", rules(tablet))
    }

    // Deletions

    @Test
    fun deletedOnPc() {
        val vault = Vault()
        deletePermanently(vault.pc, "Plain entry")

        val merged = vault.merge()

        assertAbsent(merged, "Plain entry")
    }

    /** Without the record, another copy still holding the entry would bring it back. */
    @Test
    fun deletionRecordFromPcIsKept() {
        val vault = Vault()
        val before = deletions(vault.pc)
        deletePermanently(vault.pc, "Plain entry")
        val expected = deletions(vault.pc) - before
        assertEquals(1, expected.size)

        val merged = vault.merge()

        assertTrue("Lost: $expected", deletions(merged).containsAll(expected))
    }

    @Test
    fun deletedOnPcThenEditedOnTablet() {
        val vault = Vault()
        deletePermanently(vault.pc, "Plain entry")
        tick()
        edit(vault.tablet, "Plain entry", "tablet")

        val merged = vault.merge()

        assertEquals("tablet", user(merged, "Plain entry"))
    }

    @Test
    fun deletedOnTablet() {
        val vault = Vault()
        vault.tablet.deleteEntry(entry(vault.tablet, "Plain entry"))

        val merged = vault.merge()

        assertAbsent(merged, "Plain entry")
    }

    @Test
    fun deletedOnTabletThenEditedOnPc() {
        val vault = Vault()
        vault.tablet.deleteEntry(entry(vault.tablet, "Plain entry"))
        tick()
        vault.pc.command("edit", "-u", "pc", "Plain entry")

        val merged = vault.merge()

        assertEquals("pc", user(merged, "Plain entry"))
    }

    @Test
    fun recycledOnPc() {
        val vault = Vault()
        tick()
        vault.pc.command("rm", "Plain entry")

        val merged = vault.merge()

        assertPresent(merged, "Recycle Bin/Plain entry")
        assertAbsent(merged, "Plain entry")
    }

    /** The merger must terminate when a group and its parent are both deleted. */
    @Test(timeout = 60_000)
    fun nestedGroupsDeletedOnPc() {
        val vault = Vault()
        tick()
        vault.pc.command("rmdir", "Internet")
        vault.pc.command("rmdir", "Recycle Bin/Internet")

        val merged = vault.merge()

        assertTrue(paths(merged).none { "Internet" in it || "Deep" in it })
    }

    @Test(timeout = 60_000)
    fun groupDeletedOnPcWithAnEntryAddedOnTablet() {
        val vault = Vault()
        tick()
        vault.pc.command("rmdir", "Internet")
        vault.pc.command("rmdir", "Recycle Bin/Internet")
        add(vault.tablet, "Added in deleted group", group(vault.tablet, "Deep group"))

        val merged = vault.merge()

        assertTrue(paths(merged).any { it.endsWith("Added in deleted group") })
    }

    // Moves

    @Test
    fun entryMovedOnPc() {
        val vault = Vault()
        tick()
        vault.pc.command("mv", "Plain entry", "Internet")

        val merged = vault.merge()

        assertPresent(merged, "Internet/Plain entry")
        assertAbsent(merged, "Plain entry")
    }

    @Test
    fun entryMovedOnTablet() {
        val vault = Vault()
        tick()
        move(vault.tablet, entry(vault.tablet, "Plain entry"), group(vault.tablet, "Internet"))

        val merged = vault.merge()

        assertPresent(merged, "Internet/Plain entry")
        assertAbsent(merged, "Plain entry")
    }

    @Test
    fun entryMovedOnPcThenEditedOnTablet() {
        val vault = Vault()
        tick()
        vault.pc.command("mv", "Plain entry", "Internet")
        tick()
        edit(vault.tablet, "Plain entry", "tablet")

        val merged = vault.merge()

        assertEquals("tablet", user(merged, "Internet/Plain entry"))
    }

    @Test
    fun entryMovedOnTabletThenEditedOnPc() {
        val vault = Vault()
        tick()
        move(vault.tablet, entry(vault.tablet, "Plain entry"), group(vault.tablet, "Internet"))
        tick()
        vault.pc.command("edit", "-u", "pc", "Plain entry")

        val merged = vault.merge()

        assertEquals("pc", user(merged, "Internet/Plain entry"))
        assertAbsent(merged, "Plain entry")
    }

    @Test
    fun groupMovedOnTablet() {
        val vault = Vault()
        tick()
        val deep = group(vault.tablet, "Deep group")
        deep.touch(modified = true, touchParents = true)
        vault.tablet.moveGroupTo(deep, vault.tablet.rootGroup!!)

        val merged = vault.merge()

        assertPresent(merged, "Deep group/Deep entry")
    }

    // The next sync, back on the PC

    /** keepassxc-cli merge applies no deletions, even between its own files: only the rest is compared. */
    @Test
    fun keePassXCMergingTheResultKeepsBothSides() {
        val vault = Vault()
        vault.pc.command("edit", "-u", "pc", "Plain entry")
        add(vault.tablet, "From tablet")
        pcFileMergedInto(vault.tablet, vault.pcFile)
        val result = save(vault.tablet).first

        vault.pc.command("merge", "-s", result.path)

        assertPresent(vault.pc, "From tablet", "Plain entry")
        assertEquals("pc", user(vault.pc, "Plain entry"))
    }

    @Test
    fun deletionRecordFromTabletIsKept() {
        val vault = Vault()
        val before = deletions(vault.pc)
        vault.tablet.deleteEntry(entry(vault.tablet, "Plain entry"))

        val merged = vault.merge()

        assertEquals(1, (deletions(merged) - before).size)
    }

    /** KeePassXC cannot extract attachments from history, so the app's own reader checks them. */
    @Test
    fun attachmentInPcHistorySurvives() {
        val vault = Vault()
        val attached = File(temporary.root, "old.txt").apply { writeText("only in history") }
        tick()
        vault.pc.command("attachment-import", "Plain entry", "old.txt", attached.path)
        tick()
        vault.pc.command("attachment-rm", "Plain entry", "old.txt")
        assertEquals(listOf(15L), historyAttachmentSizes(load(vault.pcFile), "Plain entry"))

        pcFileMergedInto(vault.tablet, vault.pcFile)
        val saved = load(save(vault.tablet).first)

        assertEquals(listOf(15L), historyAttachmentSizes(saved, "Plain entry"))
    }

    private fun historyAttachmentSizes(database: Database, title: String): List<Long> =
        entry(database, title).getHistory()
            .flatMap { it.getAttachments(database.attachmentPool) }
            .map { it.binaryData.getSize() }

    private fun pcFileMergedInto(database: Database, pcFile: File) {
        pcFile.inputStream().use {
            database.mergeData(it, null, { _, _ -> error("No hardware key") }, limits, null)
        }
    }

    private fun add(database: Database, title: String, parent: Group = database.rootGroup!!) {
        val added = database.createEntry()!!.apply { this.title = title }
        database.addEntryTo(added, parent)
    }

    /** As the app's entry update does it. */
    private fun edit(database: Database, title: String, username: String) {
        val old = entry(database, title)
        val edited = Entry(old).apply { this.username = username }
        edited.touch(modified = true, touchParents = true)
        edited.addEntryToHistory(Entry(old, copyHistory = false))
        database.updateEntry(edited)
    }

    /** As the app's move does it. */
    private fun move(database: Database, entry: Entry, newParent: Group) {
        val oldParent = entry.parent!!
        entry.touch(modified = true, touchParents = true)
        database.moveEntryTo(entry, newParent)
        entry.setPreviousParentGroup(oldParent)
        entry.touch(modified = true, touchParents = true)
    }

    /** KeePassXC moves to the recycle bin first, removing from there records the deletion. */
    private fun deletePermanently(keePassXC: KeePassXC, title: String) {
        tick()
        keePassXC.command("rm", title)
        keePassXC.command("rm", "Recycle Bin/$title")
    }

    private fun paths(keePassXC: KeePassXC): List<String> =
        keePassXC.command("ls", "-R", "-f").lines().filter { it.isNotBlank() }.sorted()

    private fun user(keePassXC: KeePassXC, path: String): String =
        keePassXC.command("show", "-a", "UserName", path).trim()

    private fun deletions(keePassXC: KeePassXC): Set<String> =
        keePassXC.snapshot().filter { "/DeletedObject/UUID" in it }.toSet()

    private fun assertPresent(keePassXC: KeePassXC, vararg expected: String) {
        val paths = paths(keePassXC)
        expected.forEach { assertTrue("$it not in $paths", it in paths) }
    }

    private fun assertAbsent(keePassXC: KeePassXC, path: String) {
        val paths = paths(keePassXC)
        assertTrue("$path still in $paths", path !in paths)
    }

    private fun assertInHistory(keePassXC: KeePassXC, username: String) {
        assertTrue(
            "$username not in history",
            keePassXC.snapshot().any { "/History/" in it && it.endsWith("/String[UserName]/Value = $username") }
        )
    }

    /** KDBX times have a resolution of one second. */
    private fun tick() = Thread.sleep(1100)

    private companion object {
        const val RULES = "io.hecate.auth.passwordRules"
    }
}
