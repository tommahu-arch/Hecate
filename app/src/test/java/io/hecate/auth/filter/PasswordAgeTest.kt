package io.hecate.auth.filter

import io.hecate.auth.filter.EntryFilter.Companion.Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordAgeTest {

    private fun version(password: String, modified: Long) = Version(password.toCharArray(), modified)

    private fun since(current: Version, vararg history: Version) =
        EntryFilter.passwordSince(current, 10, history.toList())

    @Test
    fun aNeverChangedPasswordDatesFromTheCreation() {
        assertEquals(10, since(version("a", 50)))
        assertEquals(10, since(version("a", 50), version("a", 20), version("a", 30)))
    }

    @Test
    fun otherEditsDoNotMakeAPasswordRecent() {
        assertEquals(30, since(version("b", 50), version("a", 20), version("b", 30), version("b", 40)))
    }

    @Test
    fun aChangeByTheLastEditDatesFromIt() {
        assertEquals(50, since(version("b", 50), version("a", 20)))
        // Gone back to an older password
        assertEquals(50, since(version("a", 50), version("a", 20), version("b", 30)))
    }

    @Test
    fun oldMeansMoreThanAYear() {
        val year = 365L * 24 * 60 * 60 * 1000
        assertFalse(EntryFilter.isOld(0, year))
        assertTrue(EntryFilter.isOld(0, year + 1))
    }
}
