package io.hecate.auth.model

import io.hecate.auth.database.element.Field
import io.hecate.auth.database.element.security.ProtectedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasskeyMoveTest {

    private fun field(name: String, value: String) = Field(name, ProtectedString(false, value))

    private fun added(source: List<Field>, target: List<Field>) =
        PasskeyMove.appFieldsToAdd(source, target).map { it.name to it.protectedValue.toString() }

    private val source = listOf(field("AndroidApp", "org.example"), field("AndroidApp Signature", "AA"))

    @Test
    fun anAppIsAddedToAnEntryWithoutOne() {
        assertEquals(listOf("AndroidApp" to "org.example", "AndroidApp Signature" to "AA"), added(source, listOf()))
    }

    @Test
    fun anotherAppIsNotWrittenOver() {
        assertEquals(
            listOf("AndroidApp_1" to "org.example", "AndroidApp Signature_1" to "AA"),
            added(source, listOf(field("AndroidApp", "org.other")))
        )
    }

    @Test
    fun aKnownAppGetsItsSignatureOnly() {
        assertEquals(listOf("AndroidApp Signature" to "AA"), added(source, listOf(field("AndroidApp", "org.example"))))
        assertEquals(listOf<Pair<String, String>>(), added(source, source))
    }

    @Test
    fun anotherSignatureIsKeptBesideTheFirst() {
        val target = listOf(field("AndroidApp", "org.example"), field("AndroidApp Signature", "BB"))
        assertEquals(listOf("AndroidApp_1" to "org.example", "AndroidApp Signature_1" to "AA"), added(source, target))
    }

    @Test
    fun sitesOfTheRelyingParty() {
        assertTrue(PasskeyMove.isSiteOf("example.org", "example.org"))
        assertTrue(PasskeyMove.isSiteOf("login.example.org", "example.org"))
        assertFalse(PasskeyMove.isSiteOf("badexample.org", "example.org"))
        assertFalse(PasskeyMove.isSiteOf(null, "example.org"))
    }
}
