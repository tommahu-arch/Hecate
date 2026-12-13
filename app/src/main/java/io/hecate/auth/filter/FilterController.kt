package io.hecate.auth.filter

import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.R
import io.hecate.auth.breach.BreachCheck
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.Group
import io.hecate.auth.password.PasswordEntropy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.reflect.KMutableProperty0

/**
 * Finds the entries of the open database which match a filter, for the list to show them. [refresh] looks
 * again, so that what was solved leaves the list.
 */
class FilterController(
    private val activity: AppCompatActivity,
    private val database: () -> ContextualDatabase?,
    /** The title of the filter, and the entries once they are known. */
    private val show: (title: String, entries: List<EntryId>?) -> Unit,
    /** The filter in use, kept by the caller as long as its list: longer than this screen. */
    private val filter: KMutableProperty0<EntryFilter?>
) {
    private var job: Job? = null
    private var entropy: PasswordEntropy? = null

    fun choose() {
        val filters = EntryFilter.entries
        AlertDialog.Builder(activity)
            .setTitle(R.string.filter)
            .setItems(filters.map { activity.getString(it.label) }.toTypedArray()) { _, index ->
                start(filters[index])
            }
            .show()
    }

    fun refresh() {
        val current = filter.get() ?: return
        // Not before the database is there: no entry would look like all of them solved
        if (database() != null && job?.isActive != true) search(current, again = false)
    }

    /** The filter is left: nothing more to look for. */
    fun stop() {
        job?.cancel()
        filter.set(null)
    }

    private fun start(chosen: EntryFilter) {
        if (chosen == EntryFilter.BREACHED && !BreachCheck.isEnabled(activity)) {
            Toast.makeText(activity, R.string.filter_breach_disabled, Toast.LENGTH_LONG).show()
            return
        }
        stop()
        filter.set(chosen)
        // Nothing is listed before it is found: an empty list, not the group under this name
        show(activity.getString(chosen.label), emptyList())
        search(chosen, again = true)
    }

    private fun search(chosen: EntryFilter, again: Boolean) {
        val entries = entries()
        val name = activity.getString(chosen.label)
        job = activity.lifecycleScope.launch {
            val found = try {
                matching(chosen, entries, again) { done, total ->
                    show(name + "  —  " + activity.getString(R.string.breach_checking, done, total), null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // An incomplete search must not look like a clean result
                Log.e(TAG, "Unable to filter the entries", e)
                val message =
                    if (chosen == EntryFilter.BREACHED) R.string.breach_failed else R.string.filter_failed
                show(name + "  —  " + activity.getString(message), emptyList())
                return@launch
            }
            show(
                activity.getString(R.string.filter_count, name, found.size),
                found.sortedBy { it.title.lowercase() }.map { it.nodeId }
            )
        }
    }

    /** Every entry, without those of the recycle bin and the templates. */
    private fun entries(): List<Entry> {
        val database = database() ?: return emptyList()
        val entries = mutableListOf<Entry>()
        val bin = database.recycleBin?.nodeId
        val templates = database.templatesGroup?.nodeId
        fun collect(group: Group) {
            if (group.nodeId == bin || group.nodeId == templates) return
            entries.addAll(group.getChildEntries())
            group.getChildGroups().forEach { collect(it) }
        }
        database.rootGroup?.let { collect(it) }
        return entries
    }

    private suspend fun matching(
        chosen: EntryFilter,
        entries: List<Entry>,
        again: Boolean,
        progress: (Int, Int) -> Unit
    ): List<Entry> {
        fun withPassword() = entries.filter { BreachCheck.isCheckable(it.password) }
        return when (chosen) {
            EntryFilter.WEAK -> {
                val estimator = entropy ?: newEstimator().also { entropy = it }
                val candidates = withPassword()
                withContext(Dispatchers.Default) {
                    candidates.filter {
                        ensureActive()
                        estimator.estimateNow(String(it.password)).strength <=
                                PasswordEntropy.Strength.SOMEWHAT_GUESSABLE
                    }
                }
            }
            EntryFilter.BREACHED -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return emptyList()
                val check = BreachCheck(activity.applicationContext)
                val groups = EntryFilter.byPassword(withPassword()) { it.password }
                val breached = mutableListOf<Entry>()
                groups.forEachIndexed { index, same ->
                    progress(index + 1, groups.size)
                    val password = same.first().password
                    if (withContext(Dispatchers.IO) { check.isBreached(password, again) }) breached.addAll(same)
                }
                breached
            }
            EntryFilter.REUSED ->
                EntryFilter.byPassword(withPassword()) { it.password }.filter { it.size > 1 }.flatten()
            EntryFilter.EXPIRED -> entries.filter { it.isCurrentlyExpires }
            EntryFilter.ONE_TIME_CODE -> entries.filter { it.getOtpElement() != null }
            EntryFilter.PASSKEY -> entries.filter { it.getPasskey() != null }
        }
    }

    private suspend fun newEstimator(): PasswordEntropy = suspendCancellableCoroutine { continuation ->
        lateinit var estimator: PasswordEntropy
        estimator = PasswordEntropy { continuation.resume(estimator) }
    }

    companion object {
        private const val TAG = "FilterController"
    }
}
