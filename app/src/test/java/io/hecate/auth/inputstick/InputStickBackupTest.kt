package io.hecate.auth.inputstick

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InputStickBackupTest {
    private val keys = listOf(
        InputStickDevice("a", "Desk", "00:11:22:33:44:55", true, byteArrayOf(1, 2, 3)),
        InputStickDevice("b", "Server", "AA:BB:CC:DD:EE:FF", false, null)
    )
    private val password = "correct horse battery".toCharArray()

    @Test
    fun roundTrip() {
        val file = InputStickBackup.seal(keys, password)
        val opened = InputStickBackup.open(file, password) as InputStickBackup.Opened.Ok
        assertEquals(listOf("a", "b"), opened.devices.map { it.id })
        assertEquals("Desk", opened.devices[0].label)
        assertArrayEquals(byteArrayOf(1, 2, 3), opened.devices[0].key)
        assertNull(opened.devices[1].key)
    }

    @Test
    fun wrongPasswordAndAlteredFile() {
        val file = InputStickBackup.seal(keys, password)
        assertTrue(InputStickBackup.open(file, "another one".toCharArray()) === InputStickBackup.Opened.WrongPassword)
        // Cost in the header is authenticated, as is the content
        for (position in listOf(8, 20, file.size - 1)) {
            val altered = file.copyOf().also { it[position] = (it[position] + 1).toByte() }
            assertTrue(InputStickBackup.open(altered, password) !is InputStickBackup.Opened.Ok)
        }
    }

    @Test
    fun hostileCostIsRefused() {
        val file = InputStickBackup.seal(keys, password).copyOf()
        file[5] = 0x7f // memory in the billions of KiB
        assertTrue(InputStickBackup.open(file, password) === InputStickBackup.Opened.Damaged)
        assertTrue(InputStickBackup.open(ByteArray(3), password) === InputStickBackup.Opened.Damaged)
    }

    @Test
    fun mergeReplacesBySameIdOrAddress() {
        val imported = listOf(
            InputStickDevice("x", "Desk new", "00:11:22:33:44:55", true, byteArrayOf(9)),
            InputStickDevice("c", "Third", "01:02:03:04:05:06", true, null)
        )
        val merged = InputStickBackup.merge(keys, imported)
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
        assertEquals("Desk new", merged[0].label)
    }
}
