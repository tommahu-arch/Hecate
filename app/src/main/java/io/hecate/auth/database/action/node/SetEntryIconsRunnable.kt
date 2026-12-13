package io.hecate.auth.database.action.node

import android.content.Context
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.icon.IconImage
import io.hecate.auth.hardware.HardwareKey

/**
 * Give icons, standard or custom, to entries in one change and one save.
 * As KeePassXC does, no history item is added, as it would push older passwords out of the history,
 * except for an entry whose password changed with its last edit: that date is worth keeping.
 */
class SetEntryIconsRunnable(
    context: Context,
    database: ContextualDatabase,
    private val icons: Map<EntryId, IconImage>,
    save: Boolean,
    afterActionNodesFinish: AfterActionNodesFinish?,
    challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray
) : ActionNodeDatabaseRunnable(
    context,
    database,
    afterActionNodesFinish,
    save,
    challengeResponseRetriever
) {

    private val mOldEntries = mutableListOf<Entry>()

    override fun nodeAction() {
        icons.forEach { (entryId, icon) ->
            val entry = database.getEntryById(entryId) ?: return@forEach
            // A custom icon keeps the standard one underneath, a standard one removes the custom
            val newIcon = if (icon.custom.isUnknown) IconImage(icon.standard)
            else IconImage(entry.icon.standard, database.getCustomIcon(icon.custom.uuid) ?: return@forEach)
            mOldEntries.add(Entry(entry))
            // If the last edit changed the password, keep its date: touching the entry would lose it
            val previous = entry.getHistory().maxByOrNull { it.lastModificationTime.instant }
            if (previous != null && !previous.password.contentEquals(entry.password)) {
                entry.addEntryToHistory(Entry(entry, copyHistory = false))
                database.removeOldestEntryHistory(entry, database.attachmentPool)
            }
            entry.icon = newIcon
            entry.touch(modified = true, touchParents = false)
            database.updateEntry(entry)
        }
    }

    override fun nodeFinish(): ActionNodesValues {
        if (!result.isSuccess) {
            mOldEntries.forEach { database.updateEntry(it) }
        }
        return ActionNodesValues(
            oldEntriesIds = mOldEntries.map { it.nodeId },
            newEntriesIds = mOldEntries.map { it.nodeId }
        )
    }
}
