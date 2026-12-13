package io.hecate.auth.breach

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.R
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.Group
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.CharBuffer
import java.security.SecureRandom
import kotlin.random.asKotlinRandom

/** Asks about every password of the open database and lists the entries found in breaches. */
@RequiresApi(Build.VERSION_CODES.M)
object BreachReport {

    private const val TAG = "BreachReport"

    /**
     * The entries grouped by password, the groups in random order: asking about each group once tells the
     * source neither which passwords are used twice nor in which order the entries are.
     */
    fun <T> oncePerPassword(entries: List<T>, password: (T) -> CharArray): List<List<T>> =
        entries.groupBy { CharBuffer.wrap(password(it)) }.values.shuffled(SecureRandom().asKotlinRandom())

    fun run(activity: AppCompatActivity, database: ContextualDatabase, open: (Entry) -> Unit) {
        val entries = mutableListOf<Entry>()
        val bin = database.recycleBin?.nodeId
        val templates = database.templatesGroup?.nodeId
        fun collect(group: Group) {
            if (group.nodeId == bin || group.nodeId == templates) return
            entries.addAll(group.getChildEntries().filter { BreachCheck.isCheckable(it.password) })
            group.getChildGroups().forEach { collect(it) }
        }
        database.rootGroup?.let { collect(it) }
        val passwords = oncePerPassword(entries) { it.password }

        val progress = AlertDialog.Builder(activity)
            .setTitle(R.string.breach_check)
            .setMessage(activity.getString(R.string.breach_checking, 0, passwords.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setCancelable(false)
            .show()
        val job = activity.lifecycleScope.launch {
            val check = BreachCheck(activity.applicationContext)
            val breached = mutableListOf<Entry>()
            try {
                passwords.forEachIndexed { index, same ->
                    ensureActive()
                    progress.setMessage(activity.getString(R.string.breach_checking, index + 1, passwords.size))
                    val password = same.first().password
                    if (withContext(Dispatchers.IO) { check.isBreached(password, again = true) }) {
                        breached.addAll(same)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // An incomplete check must not look like a clean one
                Log.e(TAG, "Unable to check the passwords", e)
                progress.dismiss()
                AlertDialog.Builder(activity)
                    .setMessage(R.string.breach_failed)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return@launch
            }
            progress.dismiss()
            val result = AlertDialog.Builder(activity).setNegativeButton(android.R.string.ok, null)
            if (breached.isEmpty()) {
                result.setMessage(activity.getString(R.string.breach_none, entries.size))
            } else {
                breached.sortBy { it.title.lowercase() }
                val names = breached.map { entry ->
                    entry.title.ifEmpty { entry.username } + (entry.parent?.let { "  —  ${it.title}" } ?: "")
                }
                result.setTitle(activity.getString(R.string.breach_found, breached.size, entries.size))
                    .setItems(names.toTypedArray()) { _, index -> open(breached[index]) }
            }
            result.show()
        }
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            job.cancel()
            progress.dismiss()
        }
    }
}
