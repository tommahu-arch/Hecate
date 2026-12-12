package io.hecate.auth.biometric

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit

/**
 * Device unlock is a shortcut after a full unlock (the credentials typed and chosen), not a replacement: the
 * full one is required again after a restart and after [MAX_AGE_MS].
 *
 * The time used counts since the start of the device: changing the date does not extend it.
 */
object QuickUnlockPolicy {

    const val MAX_AGE_MS = 72 * 60 * 60 * 1000L

    data class Moment(val boot: Int, val elapsed: Long)

    fun allows(fullUnlock: Moment?, now: Moment): Boolean =
        fullUnlock != null
                && fullUnlock.boot == now.boot
                && now.elapsed - fullUnlock.elapsed in 0 until MAX_AGE_MS

    fun allows(context: Context, databaseUri: Uri?): Boolean {
        val parts = preferences(context).getString(databaseUri?.toString(), null)?.split('/')
        val boot = parts?.getOrNull(0)?.toIntOrNull()
        val elapsed = parts?.getOrNull(1)?.toLongOrNull()
        val fullUnlock = if (boot != null && elapsed != null) Moment(boot, elapsed) else null
        return allows(fullUnlock, now(context))
    }

    /** The database was opened with its full credentials. */
    fun recordFullUnlock(context: Context, databaseUri: Uri) {
        val now = now(context)
        preferences(context).edit { putString(databaseUri.toString(), "${now.boot}/${now.elapsed}") }
    }

    private fun now(context: Context) = Moment(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        else 0,
        SystemClock.elapsedRealtime()
    )

    private fun preferences(context: Context) =
        context.getSharedPreferences("quick_unlock", Context.MODE_PRIVATE)
}
