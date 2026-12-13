package io.hecate.auth.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class HardwareKeysTest {

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val data = ByteArray(2048) { it.toByte() }

    @Test
    fun givesTheSameBytesBack() {
        val sealed = HardwareKeys.seal(key, data)
        assertFalse(sealed.copyOfRange(12, 12 + data.size).contentEquals(data))
        assertArrayEquals(data, HardwareKeys.open(key, sealed))
    }

    @Test
    fun refusesAnAlteredCopy() {
        val sealed = HardwareKeys.seal(key, data)
        sealed[20] = (sealed[20] + 1).toByte()
        assertThrows(AEADBadTagException::class.java) { HardwareKeys.open(key, sealed) }
    }
}
