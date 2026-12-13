package io.hecate.auth.otp.importer

import org.bouncycastle.crypto.engines.ChaCha7539Engine
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import java.security.MessageDigest

/**
 * Decryption of a single message of libsodium's crypto_secretstream_xchacha20poly1305 without
 * additional data, as written by Ente. Follows secretstream_xchacha20poly1305.c.
 */
internal object SecretStream {

    private const val HEADER_BYTES = 24
    /** The tag byte and the Poly1305 authenticator */
    private const val EXTRA_BYTES = 17

    /** Null if the key is wrong or the content was changed */
    fun decrypt(key: ByteArray, header: ByteArray, input: ByteArray): ByteArray? {
        if (key.size != 32 || header.size != HEADER_BYTES || input.size < EXTRA_BYTES) return null
        val streamKey = hChaCha20(key, header.copyOfRange(0, 16))
        // A block counter starting at 1, then the rest of the header
        val nonce = byteArrayOf(1, 0, 0, 0) + header.copyOfRange(16, HEADER_BYTES)
        val length = input.size - EXTRA_BYTES

        val cipher = ChaCha7539Engine()
        cipher.init(false, ParametersWithIV(KeyParameter(streamKey), nonce))
        fun stream(data: ByteArray): ByteArray =
            ByteArray(data.size).also { cipher.processBytes(data, 0, data.size, it, 0) }

        // Block 0 is the key of the authenticator, block 1 hides the tag, the message starts at block 2
        val macKey = stream(ByteArray(64)).copyOfRange(0, 32)
        val tagBlock = stream(ByteArray(64).also { it[0] = input[0] })
        tagBlock[0] = input[0]
        val message = stream(input.copyOfRange(1, 1 + length))

        val mac = Poly1305()
        mac.init(KeyParameter(macKey))
        mac.update(tagBlock, 0, tagBlock.size)
        mac.update(input, 1, length)
        // libsodium pads this many bytes, not up to a multiple of 16
        mac.update(ByteArray(16), 0, (0x10 - 64 + length) and 0xf)
        mac.update(le64(0), 0, 8)
        mac.update(le64(64L + length), 0, 8)
        val expected = ByteArray(16).also { mac.doFinal(it, 0) }

        streamKey.fill(0)
        macKey.fill(0)
        if (!MessageDigest.isEqual(expected, input.copyOfRange(1 + length, input.size))) return null
        return message
    }

    private fun le64(value: Long) = ByteArray(8) { (value ushr (8 * it)).toByte() }

    private fun hChaCha20(key: ByteArray, input: ByteArray): ByteArray {
        fun word(bytes: ByteArray, at: Int) = (0..3).fold(0) { word, i ->
            word or ((bytes[at + i].toInt() and 0xff) shl (8 * i))
        }
        val x = IntArray(16)
        intArrayOf(0x61707865, 0x3320646e, 0x79622d32, 0x6b206574).copyInto(x)
        for (i in 0 until 8) x[4 + i] = word(key, 4 * i)
        for (i in 0 until 4) x[12 + i] = word(input, 4 * i)
        fun quarter(a: Int, b: Int, c: Int, d: Int) {
            x[a] += x[b]; x[d] = (x[d] xor x[a]).rotateLeft(16)
            x[c] += x[d]; x[b] = (x[b] xor x[c]).rotateLeft(12)
            x[a] += x[b]; x[d] = (x[d] xor x[a]).rotateLeft(8)
            x[c] += x[d]; x[b] = (x[b] xor x[c]).rotateLeft(7)
        }
        repeat(10) {
            quarter(0, 4, 8, 12); quarter(1, 5, 9, 13); quarter(2, 6, 10, 14); quarter(3, 7, 11, 15)
            quarter(0, 5, 10, 15); quarter(1, 6, 11, 12); quarter(2, 7, 8, 13); quarter(3, 4, 9, 14)
        }
        val words = intArrayOf(x[0], x[1], x[2], x[3], x[12], x[13], x[14], x[15])
        return ByteArray(32) { (words[it / 4] ushr (8 * (it % 4))).toByte() }
    }
}
