package io.hecate.auth.inputstick

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputStickDeviceTest {

    @Test
    fun readsAnyWritingOfAnAddress() {
        assertEquals("00:1A:7D:DA:71:13", InputStickDevice.address(" 00-1a-7d-da-71-13 "))
        assertEquals("00:1A:7D:DA:71:13", InputStickDevice.address("001A7DDA7113"))
        assertNull(InputStickDevice.address("00:1A:7D:DA:71"))
        assertNull(InputStickDevice.address("00:1A:7D:DA:71:ZZ"))
    }

    @Test
    fun keepsAnyNumberOfKeys() {
        val devices = List(40) {
            InputStickDevice("id$it", "Poste $it é", "00:1A:7D:DA:71:13", it % 2 == 0,
                if (it % 3 == 0) null else ByteArray(16) { byte -> (byte + it).toByte() })
        }
        val read = InputStickDevice.read(InputStickDevice.write(devices))
        assertEquals(devices.map { listOf(it.id, it.label, it.address, it.lowEnergy) },
            read.map { listOf(it.id, it.label, it.address, it.lowEnergy) })
        devices.zip(read).forEach { (written, back) -> assertArrayEquals(written.key, back.key) }
    }
}
