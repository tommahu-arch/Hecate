package io.hecate.auth.breach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class PwnedPasswordsTest {

    // SHA-1("password") = 5BAA61E4C9B93F3F0682250B6CF8331B7EE68FD8
    private val suffix = "1E4C9B93F3F0682250B6CF8331B7EE68FD8"
    private val other = "0018A45C4D1DEF81644B54AB7F969B88D65"
    private val asked = mutableListOf<String>()

    private fun source(answer: String) = PwnedPasswords { url ->
        asked.add(url)
        answer.toByteArray()
    }

    private fun count(answer: String) = source(answer).count("password".toCharArray())

    @Test
    fun sendsOnlyFiveCharactersOfTheHash() {
        count("$other:3")
        assertEquals(listOf("https://api.pwnedpasswords.com/range/5BAA6"), asked)
    }

    @Test
    fun comparesTheEndingHere() {
        assertEquals(42L, count("$other:3\r\n$suffix:42\r\n"))
        assertEquals(0L, count("$other:3\r\n"))
        // Padding lines have a count of zero
        assertEquals(0L, count("$suffix:0"))
    }

    @Test
    fun neverTakesAWrongAnswerForAClean() {
        assertThrows(IOException::class.java) { count("") }
        assertThrows(IOException::class.java) { count("<html>Sign in to the Wi-Fi</html>") }
    }
}
