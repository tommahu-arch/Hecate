package io.hecate.auth.breach

import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.hecate.auth.R
import io.hecate.auth.security.HardwareKeys
import java.io.IOException
import java.nio.CharBuffer
import javax.crypto.Mac

/**
 * Checks passwords against known breaches, only when the user turned it on.
 *
 * What is kept is, for each password, whether it was found and when it was asked: under a fingerprint which
 * only this device can compute, never the password nor its hash.
 */
@RequiresApi(Build.VERSION_CODES.M)
class BreachCheck(context: Context, private val source: BreachSource = PwnedPasswords()) {

    private val preferences = context.getSharedPreferences("breach_results", Context.MODE_PRIVATE)

    /**
     * Whether [password] is in known breaches. The source is asked only about a password it has not been asked
     * about, or when [again] is true and the answer is no longer recent ([isRecent]). Network: not for the
     * main thread.
     */
    @Throws(IOException::class)
    fun isBreached(password: CharArray, again: Boolean = false): Boolean {
        val fingerprint = fingerprint(password)
        preferences.getString(fingerprint, null)?.let {
            val asked = it.substringAfter(':').toLongOrNull() ?: 0
            if (!again || isRecent(asked, System.currentTimeMillis())) return it.startsWith(FOUND)
        }
        val found = source.count(password) > 0
        preferences.edit {
            putString(fingerprint, (if (found) FOUND else CLEAN) + System.currentTimeMillis())
        }
        return found
    }

    private fun fingerprint(password: CharArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(HardwareKeys.getMacKey("io.hecate.auth.breach.key"))
        val buffer = Charsets.UTF_8.encode(CharBuffer.wrap(password))
        mac.update(buffer)
        if (buffer.hasArray()) buffer.array().fill(0)
        return Base64.encodeToString(mac.doFinal(), Base64.NO_WRAP)
    }

    companion object {
        private const val FOUND = "1:"
        private const val CLEAN = "0:"

        fun isEnabled(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(context.getString(R.string.breach_check_key), false)

        /** Not a password of its own: nothing, or a reference to another entry. */
        fun isCheckable(password: CharArray): Boolean =
            password.isNotEmpty() && !String(password).startsWith("{REF:", ignoreCase = true)
    }
}
