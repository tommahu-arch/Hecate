package io.hecate.auth.inputstick

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.util.AtomicFile
import io.hecate.auth.security.HardwareKeys
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/** A registered key. [key] stands for its password, null when it has none. */
class InputStickDevice(
    val id: String,
    val label: String,
    val address: String,
    val lowEnergy: Boolean,
    val key: ByteArray?
) {
    companion object {
        private const val VERSION = 1
        private val ADDRESS = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

        /** The Bluetooth address as Android wants it, or null when it is not one. */
        fun address(text: String): String? {
            val digits = text.uppercase().filterNot { it == ':' || it == '-' || it.isWhitespace() }
            return digits.chunked(2).joinToString(":").takeIf { ADDRESS.matches(it) }
        }

        fun write(devices: List<InputStickDevice>): ByteArray {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { output ->
                output.writeInt(VERSION)
                output.writeInt(devices.size)
                devices.forEach {
                    output.writeUTF(it.id)
                    output.writeUTF(it.label)
                    output.writeUTF(it.address)
                    output.writeBoolean(it.lowEnergy)
                    output.writeInt(it.key?.size ?: -1)
                    it.key?.let { key -> output.write(key) }
                }
            }
            return bytes.toByteArray()
        }

        fun read(data: ByteArray): List<InputStickDevice> =
            DataInputStream(ByteArrayInputStream(data)).use { input ->
                if (input.readInt() != VERSION) throw IOException("Unknown list of keys")
                List(input.readInt()) {
                    val id = input.readUTF()
                    val label = input.readUTF()
                    val address = input.readUTF()
                    val lowEnergy = input.readBoolean()
                    val size = input.readInt()
                    val key = if (size < 0) null else ByteArray(size).also { input.readFully(it) }
                    InputStickDevice(id, label, address, lowEnergy, key)
                }
            }
    }
}

/** The registered keys, kept encrypted in the private storage of the app. */
@RequiresApi(Build.VERSION_CODES.M)
class InputStickDevices(private val context: Context) {

    private val file = AtomicFile(File(context.filesDir, "inputstick"))

    fun list(): List<InputStickDevice> {
        if (!file.baseFile.exists()) return emptyList()
        return InputStickDevice.read(HardwareKeys.open(key(), file.readFully()))
    }

    /** Adds the key, or replaces the one with the same id. */
    fun put(device: InputStickDevice) = save(list().filterNot { it.id == device.id } + device)

    fun remove(id: String) = save(list().filterNot { it.id == id })

    private fun save(devices: List<InputStickDevice>) {
        val sealed = HardwareKeys.seal(key(), InputStickDevice.write(devices))
        val output = file.startWrite()
        try {
            output.write(sealed)
            file.finishWrite(output)
        } catch (e: IOException) {
            file.failWrite(output)
            throw e
        }
    }

    private fun key() = HardwareKeys.get(context, "io.hecate.auth.inputstick.key")
}
