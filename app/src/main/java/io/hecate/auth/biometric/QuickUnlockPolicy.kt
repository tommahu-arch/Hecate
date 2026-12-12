package io.hecate.auth.biometric

import androidx.preference.PreferenceManager
import io.hecate.auth.R
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit

/**
 * Device unlock is a shortcut after a full unlock (the credentials typed and chosen), not a replacement: the
 * full one is required again after a restart and, at the strict level, after a number of hours.
 *
 * The time used counts since the start of the device: changing the date does not extend it.
 */
object QuickUnlockPolicy {

    const val DEFAULT_HOURS = 72
    private const val HOUR_MS = 60 * 60 * 1000L
    private const val LEVEL_STANDARD = "standard"

    data class Moment(val boot: Int, val elapsed: Long)

    /** [maxAge] null: valid until the next restart. */
    fun allows(fullUnlock: Moment?, now: Moment, maxAge: Long?): Boolean {
        if (fullUnlock == null || fullUnlock.boot != now.boot) return false
        val age = now.elapsed - fullUnlock.elapsed
        return age >= 0 && (maxAge == null || age < maxAge)
    }

    /** The time limit set by the user. Anything unexpected means the strict default. */
    fun maxAge(level: String?, hours: String?): Long? =
        if (level == LEVEL_STANDARD) null
        else (hours?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_HOURS) * HOUR_MS

    fun allows(context: Context, databaseUri: Uri?): Boolean {
        val parts = preferences(context).getString(databaseUri?.toString(), null)?.split('/')
        val boot = parts?.getOrNull(0)?.toIntOrNull()
        val elapsed = parts?.getOrNull(1)?.toLongOrNull()
        val fullUnlock = if (boot != null && elapsed != null) Moment(boot, elapsed) else null
        val settings = PreferenceManager.getDefaultSharedPreferences(context)
        return allows(fullUnlock, now(context), maxAge(
            settings.getString(context.getString(R.string.quick_unlock_level_key), null),
            settings.getString(context.getString(R.string.quick_unlock_hours_key), null)
        ))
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
