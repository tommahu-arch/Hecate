package io.hecate.auth.pcloud

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import io.hecate.auth.sync.PCloudAccess
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The pCloud access, encrypted with an AES key that stays in the Android Keystore. */
@RequiresApi(Build.VERSION_CODES.M)
class PCloudTokenStore(context: Context) {

    private val preferences = context.applicationContext.getSharedPreferences("pcloud", Context.MODE_PRIVATE)

    fun load(): PCloudAccess? = try {
        preferences.getString(PREF_ACCESS, null)?.let {
            val sealed = Base64.decode(it, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_SIZE))
            PCloudAccess.parse(String(cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE), Charsets.UTF_8))
        }
    } catch (e: Exception) {
        // Key lost or data damaged: sign in again
        null
    }

    fun save(access: PCloudAccess) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(access.serialize().toByteArray(Charsets.UTF_8))
        preferences.edit { putString(PREF_ACCESS, Base64.encodeToString(sealed, Base64.NO_WRAP)) }
    }

    fun clear() {
        preferences.edit { remove(PREF_ACCESS) }
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "io.hecate.auth.pcloud.token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREF_ACCESS = "access"
        const val IV_SIZE = 12
    }
}
