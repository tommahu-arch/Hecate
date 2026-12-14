package io.hecate.auth.database.action.node

import android.content.Context
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.Group
import io.hecate.auth.database.element.Tag
import io.hecate.auth.favicon.FaviconFetcher
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.model.PasskeyEntryFields
import io.hecate.auth.model.PasskeyMove

/**
 * Move the passkey of an entry to another one which has none, with the Android apps which use it, its previous
 * version going to the history. The source goes to the recycle bin if it held nothing else, and is never
 * deleted for good.
 */
class MovePasskeyRunnable(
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

    private fun holdsOnlyThePasskey(source: Entry, target: Entry, relyingParty: String) =
        source.password.isEmpty() && source.notes.isEmpty() && !source.containsAttachment()
                && (source.url.isEmpty() || source.url == target.url
                || PasskeyMove.isSiteOf(FaviconFetcher.siteUrl(source.url)?.host, relyingParty))
                && source.getExtraFields().all {
                    PasskeyMove.isPasskeyField(it.name) || PasskeyMove.isAppField(it.name)
                }

    override fun nodeAction() {
        val source = database.getEntryById(sourceId) ?: return
        val target = database.getEntryById(targetId) ?: return
        val passkey = source.getPasskey() ?: return
        if (source.nodeId == target.nodeId
            || target.getExtraFields().any { PasskeyMove.isPasskeyField(it.name) }) return
        val fields = source.getExtraFields().filter { PasskeyMove.isPasskeyField(it.name) }

        mOldTarget = Entry(target)
        target.addEntryToHistory(Entry(target, copyHistory = false))
        database.removeOldestEntryHistory(target, database.attachmentPool)
        PasskeyMove.appFieldsToAdd(source.getExtraFields(), target.getExtraFields())
            .forEach { target.putExtraField(it) }
        fields.forEach { target.putExtraField(it) }
        if (target.url.isEmpty()) target.url = source.url
        if (target.username.isEmpty()) target.username = passkey.username
        target.tags.put(PasskeyEntryFields.PASSKEY_TAG)
        target.touch(modified = true, touchParents = false)
        database.updateEntry(target)

        mOldSource = Entry(source)
        val parent = source.parent
        if (parent != null && holdsOnlyThePasskey(source, target, passkey.relyingParty)
            && database.canRecycle(source)) {
            // Left whole in the bin, so that it can be restored
            mRecycledFrom = parent
            database.recycle(source, recycleBinTitle)
            source.setPreviousParentGroup(parent)
            source.touch(modified = true, touchParents = true)
        } else {
            source.addEntryToHistory(Entry(source, copyHistory = false))
            database.removeOldestEntryHistory(source, database.attachmentPool)
            fields.forEach { source.removeExtraField(it.name) }
            source.tags.remove(Tag(PasskeyEntryFields.PASSKEY_TAG))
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
