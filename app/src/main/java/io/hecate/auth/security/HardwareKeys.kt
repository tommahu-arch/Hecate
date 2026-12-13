package io.hecate.auth.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import io.hecate.auth.biometric.DeviceUnlockManager
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encryption with keys held in secure hardware and usable only while the device is unlocked. */
object HardwareKeys {

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12

    @RequiresApi(Build.VERSION_CODES.M)
    @Synchronized
    fun get(context: Context, alias: String): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).apply {
                setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                setKeySize(256)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setUnlockedDeviceRequired(true)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    && context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
                ) {
                    setIsStrongBoxBacked(true)
                }
            }.build()
        )
        val key = generator.generateKey()
        if (!DeviceUnlockManager.isHardwareBacked(key)) {
            keyStore.deleteEntry(alias)
            throw IOException("This device cannot keep the key in secure hardware")
        }
        return key
    }

    /** A key to fingerprint values with. Not in StrongBox, which is too slow to do it many times. */
    @RequiresApi(Build.VERSION_CODES.M)
    @Synchronized
    fun getMacKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setUnlockedDeviceRequired(true)
                }
            }.build()
        )
        val key = generator.generateKey()
        if (!DeviceUnlockManager.isHardwareBacked(key)) {
            keyStore.deleteEntry(alias)
            throw IOException("This device cannot keep the key in secure hardware")
        }
        return key
    }

    fun seal(key: SecretKey, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == IV_SIZE)
        return cipher.iv + cipher.doFinal(data)
    }

    fun open(key: SecretKey, sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, IV_SIZE))
        return cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE)
    }
}
