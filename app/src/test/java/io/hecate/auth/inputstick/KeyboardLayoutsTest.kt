package io.hecate.auth.inputstick

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardLayoutsTest {

    @Test
    fun startsWithFrenchByDefaultAndUsAsTheOther() {
        val layouts = KeyboardLayouts.of(null, null)
        assertEquals("fr-FR-linux", layouts.default)
        assertEquals(listOf("en-US"), layouts.alternates)
    }

    @Test
    fun keepsTheDefaultAmongTheEnabled() {
        assertEquals("de-DE", KeyboardLayouts.of(listOf("de-DE"), "en-US").default)
        assertEquals("en-US", KeyboardLayouts.of(listOf("fr-BE", "en-US"), "en-US").default)
        assertEquals(listOf("fr-FR-linux"), KeyboardLayouts.of(listOf("xx"), "xx").enabled)
        assertEquals(2, KeyboardLayouts.of(listOf("en-US", "en-GB", "fr-BE"), "en-US").alternates.size)
    }
}
