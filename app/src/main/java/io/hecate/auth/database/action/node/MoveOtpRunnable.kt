package io.hecate.auth.database.action.node

import android.content.Context
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.Group
import io.hecate.auth.database.element.Tag
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.otp.OtpEntryFields

/**
 * Move the one-time code of an entry to another one which has none, its previous version going to the
 * history. The source goes to the recycle bin if it held nothing else, and is never deleted for good.
 */
class MoveOtpRunnable(
    context: Context,
    database: ContextualDatabase,
    private val sourceId: EntryId,
    private val targetId: EntryId,
    private val recycleBinTitle: String,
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

    private var mOldTarget: Entry? = null
    private var mOldSource: Entry? = null
    private var mRecycledFrom: Group? = null

    private fun holdsOnlyTheCode(entry: Entry) =
        entry.password.isEmpty() && entry.url.isEmpty() && entry.notes.isEmpty()
                && !entry.containsAttachment()
                && entry.getExtraFields().all { OtpEntryFields.isOtpField(it.name) }

    override fun nodeAction() {
        val source = database.getEntryById(sourceId) ?: return
        val target = database.getEntryById(targetId) ?: return
        val fields = source.getOtpFields()
        if (source.nodeId == target.nodeId || fields.isEmpty()
            || target.getOtpFields().isNotEmpty() || target.getOtpElement() != null) return

        mOldTarget = Entry(target)
        target.addEntryToHistory(Entry(target, copyHistory = false))
        database.removeOldestEntryHistory(target, database.attachmentPool)
        fields.forEach { target.putExtraField(it) }
        target.tags.put(OtpEntryFields.OTP_TAG)
        target.touch(modified = true, touchParents = false)
        database.updateEntry(target)

        mOldSource = Entry(source)
        val parent = source.parent
        if (parent != null && holdsOnlyTheCode(source) && database.canRecycle(source)) {
            // Left whole in the bin, so that it can be restored
            mRecycledFrom = parent
            database.recycle(source, recycleBinTitle)
            source.setPreviousParentGroup(parent)
            source.touch(modified = true, touchParents = true)
        } else {
            source.addEntryToHistory(Entry(source, copyHistory = false))
            database.removeOldestEntryHistory(source, database.attachmentPool)
            source.removeOtpFields()
            source.tags.remove(Tag(OtpEntryFields.OTP_TAG))
            source.touch(modified = true, touchParents = false)
            database.updateEntry(source)
        }
    }

    override fun nodeFinish(): ActionNodesValues {
        if (!result.isSuccess) {
            mOldTarget?.let { database.updateEntry(it) }
            mOldSource?.let { old ->
                mRecycledFrom?.let { database.undoRecycle(old, it) } ?: database.updateEntry(old)
            }
        }
        val ids = listOfNotNull(mOldSource?.nodeId, mOldTarget?.nodeId)
        return ActionNodesValues(oldEntriesIds = ids, newEntriesIds = ids)
    }
}
