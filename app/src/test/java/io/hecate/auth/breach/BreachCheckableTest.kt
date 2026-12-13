package io.hecate.auth.breach

import io.hecate.auth.filter.EntryFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BreachCheckableTest {

    @Test
    fun groupsTheEntriesByPassword() {
        val groups = EntryFilter.byPassword(listOf("a1", "b2", "c1", "d1")) { charArrayOf(it[1]) }
        assertEquals(setOf(listOf("a1", "c1", "d1"), listOf("b2")), groups.toSet())
        assertEquals(2, groups.size)
    }

    @Test
    fun leavesOutWhatIsNotAPassword() {
        assertTrue(BreachCheck.isCheckable("secret".toCharArray()))
        assertFalse(BreachCheck.isCheckable(CharArray(0)))
        assertFalse(BreachCheck.isCheckable("{REF:P@I:0123}".toCharArray()))
    }
}
