package io.hecate.auth.database.action.node

import android.content.Context
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.hardware.HardwareKey

/**
 * Move a counter based code to the next one. No history item: one per code would soon push
 * older passwords out of the history.
 */
class AdvanceHotpCounterRunnable(
    context: Context,
    database: ContextualDatabase,
    private val entryId: EntryId,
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

    private var mOldEntry: Entry? = null

    override fun nodeAction() {
        val entry = database.getEntryById(entryId) ?: return
        val old = Entry(entry)
        keepPasswordDate(database, entry)
        if (!entry.advanceHotpCounter()) return
        mOldEntry = old
        entry.touch(modified = true, touchParents = false)
        database.updateEntry(entry)
    }

    override fun nodeFinish(): ActionNodesValues {
        // A counter which is not saved must not move on, so that the next code is not skipped
        if (!result.isSuccess) mOldEntry?.let { database.updateEntry(it) }
        val ids = listOfNotNull(mOldEntry?.nodeId)
        return ActionNodesValues(oldEntriesIds = ids, newEntriesIds = ids)
    }
}
