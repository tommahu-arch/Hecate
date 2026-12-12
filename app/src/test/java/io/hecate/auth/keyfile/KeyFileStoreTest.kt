package io.hecate.auth.keyfile

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class KeyFileStoreTest {

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val data = ByteArray(2048) { it.toByte() }

    @Test
    fun givesTheSameBytesBack() {
        val sealed = KeyFileStore.seal(key, data)
        assertFalse(sealed.copyOfRange(12, 12 + data.size).contentEquals(data))
        assertArrayEquals(data, KeyFileStore.open(key, sealed))
    }

    @Test
    fun refusesAnAlteredCopy() {
        val sealed = KeyFileStore.seal(key, data)
        sealed[20] = (sealed[20] + 1).toByte()
        assertThrows(AEADBadTagException::class.java) { KeyFileStore.open(key, sealed) }
    }
}
