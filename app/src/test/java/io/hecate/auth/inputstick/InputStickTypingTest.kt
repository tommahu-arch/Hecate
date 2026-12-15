package io.hecate.auth.inputstick

import io.hecate.auth.typeout.InputStickSession
import io.hecate.auth.typeout.TypeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputStickTypingTest {

    @Test
    fun showsUpToThreeLayoutsThenOther() {
        assertEquals(listOf("a"), InputStickTyping.shownLayouts(listOf("a")))
        assertEquals(listOf("a", "b", "c"), InputStickTyping.shownLayouts(listOf("a", "b", "c")))
        // From four: two layouts and the third column is "Other…"
        assertEquals(listOf("a", "b"), InputStickTyping.shownLayouts(listOf("a", "b", "c", "d")))
    }

    @Test
    fun putsWhatIsInBracketsOnASecondLine() {
        assertEquals("French\n(Linux)", InputStickTyping.buttonText("fr-FR-linux"))
        assertEquals("German", InputStickTyping.buttonText("de-DE"))
    }

    @Test
    fun turnsLineBreaksAndTabsIntoKeys() {
        val steps = InputStickTyping.steps("ab\r\ncd\te".toCharArray()).map {
            when (it) {
                is TypeStep.Text -> String(it.value)
                TypeStep.Tab -> "TAB"
                TypeStep.Enter -> "ENTER"
                is TypeStep.Code -> "CODE"
            }
        }
        assertEquals(listOf("ab", "ENTER", "cd", "TAB", "e"), steps)
    }

    @Test
    fun theUsualLayoutsTypeEveryPrintableAsciiCharacter() {
        val ascii = CharArray(95) { (32 + it).toChar() }
        for (layout in listOf("fr-FR-linux", "fr-FR", "en-US")) {
            val missing = ascii.filterNot { InputStickSession.canType(charArrayOf(it), layout) }
            assertEquals(layout, emptyList<Char>(), missing)
        }
        assertFalse(InputStickSession.canType("中".toCharArray(), "en-US"))
        assertTrue(InputStickSession.canType("é".toCharArray(), "fr-FR-linux"))
    }

    @Test
    fun waitsForTheNextCodeOnlyNearExpiry() {
        // At 28.5 s of a period of 30, the countdown shows 2
        assertEquals(1_600L, InputStickTyping.waitMillis(28_500, 30, 3))
        // It shows 3 until then: not below the threshold
        assertEquals(0L, InputStickTyping.waitMillis(27_999, 30, 3))
        // Disabled
        assertEquals(0L, InputStickTyping.waitMillis(29_900, 30, 0))
    }
}
