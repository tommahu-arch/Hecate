package io.hecate.auth.security

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * For data too large for a slow key, such as one in StrongBox: the data is encrypted with a key of its own, and
 * only that small key is sealed by the slow one.
 */
object Envelope {

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val KEY_SIZE = 32
    private val MARK = "HCTENV01".toByteArray()

    fun isEnvelope(sealed: ByteArray) =
        sealed.size > MARK.size && sealed.copyOf(MARK.size).contentEquals(MARK)

    /** [wrap] seals the new data key. */
    fun seal(data: ByteArray, wrap: (ByteArray) -> ByteArray): ByteArray {
        val key = ByteArray(KEY_SIZE).also { SecureRandom().nextBytes(it) }
        try {
            val wrapped = wrap(key)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            check(cipher.iv.size == IV_SIZE)
            val encrypted = cipher.doFinal(data)
            return ByteBuffer.allocate(MARK.size + Int.SIZE_BYTES + wrapped.size + IV_SIZE + encrypted.size)
                .put(MARK).putInt(wrapped.size).put(wrapped).put(cipher.iv).put(encrypted)
                .array()
        } finally {
            key.fill(0)
        }
    }

    /** [unwrap] opens what [seal] got from its wrap. */
    fun open(sealed: ByteArray, unwrap: (ByteArray) -> ByteArray): ByteArray {
        require(isEnvelope(sealed))
        val buffer = ByteBuffer.wrap(sealed, MARK.size, sealed.size - MARK.size)
        val size = buffer.getInt()
        require(size in 1..buffer.remaining() - IV_SIZE)
        val wrapped = ByteArray(size).also { buffer.get(it) }
        val iv = ByteArray(IV_SIZE).also { buffer.get(it) }
        val key = unwrap(wrapped)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return cipher.doFinal(sealed, buffer.position(), buffer.remaining())
        } finally {
            key.fill(0)
        }
    }
}
