package io.hecate.auth.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvelopeTest {

    private val data = ByteArray(100_000) { it.toByte() }

    // Stands for the hardware key: what matters is how much it is given
    private var wrappedSize = 0
    private fun wrap(key: ByteArray) = key.map { (it + 1).toByte() }.toByteArray().also { wrappedSize = key.size }
    private fun unwrap(key: ByteArray) = key.map { (it - 1).toByte() }.toByteArray()

    @Test
    fun givesTheSlowKeyOnlyASmallKey() {
        val sealed = Envelope.seal(data, ::wrap)
        assertEquals(32, wrappedSize)
        assertTrue(Envelope.isEnvelope(sealed))
        assertArrayEquals(data, Envelope.open(sealed, ::unwrap))
    }

    @Test
    fun refusesAChangedContent() {
        val sealed = Envelope.seal(data, ::wrap)
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertThrows(Exception::class.java) { Envelope.open(sealed, ::unwrap) }
    }

    @Test
    fun tellsTheOlderFormApart() {
        assertFalse(Envelope.isEnvelope(ByteArray(64)))
    }
}
