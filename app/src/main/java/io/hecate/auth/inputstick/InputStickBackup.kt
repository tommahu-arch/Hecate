package io.hecate.auth.inputstick

import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * The registered keys in a file the user can carry to another device, protected by a password of their choice.
 *
 * The password goes through Argon2id (the cost is stored in the file, so it can be raised later), then
 * AES-256-GCM encrypts the list. The header is authenticated, so neither the cost nor the salt can be altered.
 *
 * File: "HIKB", version, memory (KiB), iterations, parallelism, salt, nonce, ciphertext and tag.
 */
object InputStickBackup {
    private const val VERSION: Byte = 1
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private val MAGIC = "HIKB".toByteArray()
    private const val HEADER = 4 + 1 + 3 * 4 + SALT_BYTES

    /** Bigger than any list of keys: a larger file is not one of ours. */
    const val MAX_SIZE = 1 shl 20
    const val MIN_PASSWORD = 8

    private class Cost(val memoryKiB: Int, val iterations: Int, val parallelism: Int) {
        /** Bounds for what a file may ask for: a damaged or planted one must not exhaust the device. */
        val acceptable: Boolean
            get() = parallelism in 1..4 && iterations in 1..10 && memoryKiB in 8 * parallelism..256 * 1024
    }

    private val DEFAULT_COST = Cost(64 * 1024, 3, 1)
    private val random = SecureRandom()

    /** What opening a file gave. */
    sealed class Opened {
        class Ok(val devices: List<InputStickDevice>) : Opened()
        /** Also what an altered file looks like: the two cannot be told apart. */
        data object WrongPassword : Opened()
        /** Written by a newer version of the app. */
        data object Newer : Opened()
        data object Damaged : Opened()
    }

    fun seal(devices: List<InputStickDevice>, password: CharArray): ByteArray {
        require(password.size >= MIN_PASSWORD)
        val cost = DEFAULT_COST
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION)
            .putInt(cost.memoryKiB).putInt(cost.iterations).putInt(cost.parallelism).put(salt).array()
        val plain = InputStickDevice.write(devices)
        val key = derive(password, salt, cost)
        try {
            return header + nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, header).doFinal(plain)
        } finally {
            key.fill(0)
            plain.fill(0)
        }
    }

    fun open(file: ByteArray, password: CharArray): Opened {
        if (file.size < 5 || !file.copyOf(4).contentEquals(MAGIC)) return Opened.Damaged
        if (file[4] > VERSION) return Opened.Newer
        if (file[4] != VERSION || file.size < HEADER + NONCE_BYTES + TAG_BYTES) return Opened.Damaged
        val buffer = ByteBuffer.wrap(file, 5, HEADER - 5)
        val cost = Cost(buffer.int, buffer.int, buffer.int)
        if (!cost.acceptable) return Opened.Damaged
        val salt = ByteArray(SALT_BYTES).also { buffer.get(it) }
        if (password.isEmpty()) return Opened.WrongPassword
        val key = derive(password, salt, cost)
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, key, file.copyOfRange(HEADER, HEADER + NONCE_BYTES), file.copyOf(HEADER))
                .doFinal(file, HEADER + NONCE_BYTES, file.size - HEADER - NONCE_BYTES)
        } catch (_: GeneralSecurityException) {
            return Opened.WrongPassword
        } finally {
            key.fill(0)
        }
        return try {
            Opened.Ok(InputStickDevice.read(plain))
        } catch (_: IOException) {
            Opened.Damaged
        } catch (_: RuntimeException) {
            Opened.Damaged
        } finally {
            plain.fill(0)
        }
    }

    /**
     * [imported] added to [existing]. A key that is already there, by id or by Bluetooth address, is replaced
     * and keeps the id it has here.
     */
    fun merge(existing: List<InputStickDevice>, imported: List<InputStickDevice>): List<InputStickDevice> {
        val result = existing.toMutableList()
        for (device in imported) {
            val index = result.indexOfFirst { it.id == device.id || it.address == device.address }
            if (index >= 0) result[index] = InputStickDevice(
                result[index].id, device.label, device.address, device.lowEnergy, device.key
            ) else result += device
        }
        return result
    }

    /** Argon2id, version 1.3. */
    private fun derive(password: CharArray, salt: ByteArray, cost: Cost): ByteArray {
        // The same password typed on two keyboards can arrive composed differently.
        val bytes = Normalizer.normalize(String(password), Normalizer.Form.NFC).toByteArray(Charsets.UTF_8)
        try {
            val generator = Argon2BytesGenerator()
            generator.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withMemoryAsKB(cost.memoryKiB)
                    .withIterations(cost.iterations)
                    .withParallelism(cost.parallelism)
                    .withSalt(salt)
                    .build()
            )
            return ByteArray(32).also { generator.generateBytes(bytes, it) }
        } finally {
            bytes.fill(0)
        }
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, authenticated: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            updateAAD(authenticated)
        }
}
