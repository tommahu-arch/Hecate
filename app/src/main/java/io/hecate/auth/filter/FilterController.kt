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
    /** The title of the filters, and once they are known the entries, each with what it matched. */
    private val show: (title: String, entries: List<Pair<EntryId, String>>?) -> Unit,
    private val clear: () -> Unit,
    /** The filters in use, kept by the caller as long as its list: longer than this screen. */
    private val filters: KMutableProperty0<Set<EntryFilter>>
) {
    private var job: Job? = null
    private var entropy: PasswordEntropy? = null

    /** Several filters can be ticked: an entry which matches any of them is listed. */
    fun choose() {
        val all = EntryFilter.entries
        val ticked = BooleanArray(all.size) { all[it] in filters.get() }
        AlertDialog.Builder(activity)
            .setTitle(R.string.filter)
            .setMultiChoiceItems(all.map { activity.getString(it.label) }.toTypedArray(), ticked) { _, index, on ->
                ticked[index] = on
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                start(all.filterIndexed { index, _ -> ticked[index] }.toSet())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun refresh() {
        val current = filters.get()
        // Not before the database is there: no entry would look like all of them solved
        if (current.isNotEmpty() && database() != null && job?.isActive != true) search(current, again = false)
    }

    /** The filters are left: nothing more to look for. */
    fun stop() {
        job?.cancel()
        filters.set(emptySet())
    }

    private fun start(ticked: Set<EntryFilter>) {
        var chosen = ticked
        if (EntryFilter.BREACHED in chosen && !BreachCheck.isEnabled(activity)) {
            Toast.makeText(activity, R.string.filter_breach_disabled, Toast.LENGTH_LONG).show()
            chosen = chosen - EntryFilter.BREACHED
            if (chosen.isEmpty()) return
        }
        stop()
        if (chosen.isEmpty()) return clear()
        filters.set(chosen)
        // Nothing is listed before it is found: an empty list, not the group under this name
        show(name(chosen), emptyList())
        search(chosen, again = true)
    }

    private fun name(chosen: Set<EntryFilter>) = chosen.sorted().joinToString { activity.getString(it.label) }

    private fun search(chosen: Set<EntryFilter>, again: Boolean) {
        val entries = entries()
        val name = name(chosen)
        job = activity.lifecycleScope.launch {
            val found = LinkedHashMap<EntryId, Pair<Entry, MutableList<String>>>()
            var current: EntryFilter? = null
            try {
                chosen.sorted().forEach { filter ->
                    current = filter
                    val label = activity.getString(filter.label)
                    matching(filter, entries, again) { done, total ->
                        show(name + "  —  " + activity.getString(R.string.breach_checking, done, total), null)
                    }.forEach { entry ->
                        found.getOrPut(entry.nodeId) { entry to mutableListOf() }.second.add(label)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // An incomplete search must not look like a clean result
                Log.e(TAG, "Unable to filter the entries", e)
                val message =
                    if (current == EntryFilter.BREACHED) R.string.breach_failed else R.string.filter_failed
                show(name + "  —  " + activity.getString(message), emptyList())
                return@launch
            }
            show(
                activity.getString(R.string.filter_count, name, found.size),
                found.values.sortedBy { it.first.title.lowercase() }.map { (entry, labels) ->
                    // With one filter, the title of the list already says why
                    entry.nodeId to if (chosen.size > 1) labels.joinToString() else ""
                }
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
            EntryFilter.OLD_PASSWORD -> {
                val now = System.currentTimeMillis()
                withPassword().filter { EntryFilter.isOld(passwordSince(it), now) }
            }
            EntryFilter.ONE_TIME_CODE -> entries.filter { it.getOtpElement() != null }
            EntryFilter.PASSKEY -> entries.filter { it.getPasskey() != null }
        }
    }

    private fun passwordSince(entry: Entry): Long {
        fun version(of: Entry) = EntryFilter.Companion.Version(of.password, of.lastModificationTime.instant.millis)
        return EntryFilter.passwordSince(
            version(entry), entry.creationTime.instant.millis, entry.getHistory().map(::version))
    }

    private suspend fun newEstimator(): PasswordEntropy = suspendCancellableCoroutine { continuation ->
        lateinit var estimator: PasswordEntropy
        estimator = PasswordEntropy { continuation.resume(estimator) }
    }

    companion object {
        private const val TAG = "FilterController"
    }
}
