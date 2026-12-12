package io.hecate.auth.keyfile

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import io.hecate.auth.biometric.DeviceUnlockManager
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Copies of key files kept in the private storage of the app, encrypted with a key held in secure hardware and
 * usable only while the device is unlocked. They are lost with the app: the user keeps the original elsewhere.
 */
object KeyFileStore {

    /** Far more than a key file needs. */
    const val MAX_SIZE = 1024 * 1024

    private const val KEY_ALIAS = "io.hecate.auth.keyfile.key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12

    fun authority(context: Context) = "${context.packageName}.keyfiles"

    fun isStored(context: Context, uri: Uri) = uri.authority == authority(context)

    @RequiresApi(Build.VERSION_CODES.M)
    fun import(context: Context, name: String, data: ByteArray): Uri {
        if (data.isEmpty() || data.size > MAX_SIZE) throw IOException("Not a key file")
        val id = UUID.randomUUID().toString()
        val file = file(context, id)
        file.parentFile?.mkdirs()
        val sealed = seal(key(context), data)
        file.writeBytes(sealed)
        // Never rely on a copy which cannot be read back
        if (!open(key(context), file.readBytes()).contentEquals(data)) {
            file.delete()
            throw IOException("The key file could not be kept")
        }
        return Uri.Builder().scheme("content").authority(authority(context))
            .appendPath(id).appendPath(name).build()
    }

    @RequiresApi(Build.VERSION_CODES.M)
    fun read(context: Context, uri: Uri): ByteArray {
        val id = UUID.fromString(uri.pathSegments.first()).toString()
        return open(key(context), file(context, id).readBytes())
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

    private fun file(context: Context, id: String) = File(File(context.filesDir, "keyfiles"), id)

    @RequiresApi(Build.VERSION_CODES.M)
    @Synchronized
    private fun key(context: Context): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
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
            keyStore.deleteEntry(KEY_ALIAS)
            throw IOException("This device cannot keep the key in secure hardware")
        }
        return key
    }
}
