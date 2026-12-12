package io.hecate.auth.biometric

import io.hecate.auth.biometric.QuickUnlockPolicy.MAX_AGE_MS
import io.hecate.auth.biometric.QuickUnlockPolicy.Moment
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickUnlockPolicyTest {

    private val full = Moment(boot = 7, elapsed = 1000)

    @Test
    fun allowsWithinTheLimit() {
        assertTrue(QuickUnlockPolicy.allows(full, Moment(7, 1000)))
        assertTrue(QuickUnlockPolicy.allows(full, Moment(7, 999 + MAX_AGE_MS)))
    }

    @Test
    fun requiresAFullUnlock() {
        assertFalse(QuickUnlockPolicy.allows(null, Moment(7, 1000)))
        assertFalse(QuickUnlockPolicy.allows(full, Moment(7, 1000 + MAX_AGE_MS)))
        assertFalse(QuickUnlockPolicy.allows(full, Moment(8, 2000)))
        assertFalse(QuickUnlockPolicy.allows(full, Moment(7, 500)))
    }
}
