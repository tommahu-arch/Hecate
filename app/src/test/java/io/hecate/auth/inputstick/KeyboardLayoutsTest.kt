package io.hecate.auth.inputstick

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardLayoutsTest {

    @Test
    fun startsWithFrenchByDefaultAndUsAsTheOther() {
        val layouts = KeyboardLayouts.of(null)
        assertEquals("fr-FR-linux", layouts.default)
        assertEquals(listOf("en-US"), layouts.alternates)
    }

    @Test
    fun theFirstIsTheDefaultAndTheOrderIsKept() {
        val layouts = KeyboardLayouts.of(listOf("en-US", "de-DE", "fr-BE"))
        assertEquals("en-US", layouts.default)
        assertEquals(listOf("de-DE", "fr-BE"), layouts.alternates)
    }

    @Test
    fun dropsWhatIsUnknownOrRepeated() {
        assertEquals(listOf("fr-FR-linux"), KeyboardLayouts.of(listOf("xx")).enabled)
        assertEquals(listOf("fr-FR-linux"), KeyboardLayouts.of(emptyList()).enabled)
        assertEquals(listOf("en-US", "de-DE"), KeyboardLayouts.of(listOf("en-US", "xx", "de-DE", "en-US")).enabled)
    }
}
