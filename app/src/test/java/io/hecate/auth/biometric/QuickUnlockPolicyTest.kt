package io.hecate.auth.biometric

import io.hecate.auth.biometric.QuickUnlockPolicy.Moment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickUnlockPolicyTest {

    private val full = Moment(boot = 7, elapsed = 1000)
    private val limit = QuickUnlockPolicy.maxAge(true, null)!!

    @Test
    fun allowsWithinTheLimit() {
        assertTrue(QuickUnlockPolicy.allows(full, Moment(7, 1000), limit))
        assertTrue(QuickUnlockPolicy.allows(full, Moment(7, 999 + limit), limit))
    }

    @Test
    fun requiresAFullUnlock() {
        assertFalse(QuickUnlockPolicy.allows(null, Moment(7, 1000), limit))
        assertFalse(QuickUnlockPolicy.allows(full, Moment(7, 1000 + limit), limit))
        assertFalse(QuickUnlockPolicy.allows(full, Moment(8, 2000), limit))
        assertFalse(QuickUnlockPolicy.allows(full, Moment(7, 500), limit))
    }

    @Test
    fun readsTheSettings() {
        val hour = 60 * 60 * 1000L
        assertNull(QuickUnlockPolicy.maxAge(false, null))
        assertNull(QuickUnlockPolicy.maxAge(false, "12"))
        assertEquals(72 * hour, QuickUnlockPolicy.maxAge(true, null))
        assertEquals(12 * hour, QuickUnlockPolicy.maxAge(true, "12"))
        assertEquals(72 * hour, QuickUnlockPolicy.maxAge(true, "0"))
        assertEquals(72 * hour, QuickUnlockPolicy.maxAge(true, "abc"))
        assertTrue(QuickUnlockPolicy.allows(full, Moment(7, Long.MAX_VALUE), null))
        assertFalse(QuickUnlockPolicy.allows(full, Moment(8, 2000), null))
    }
}
