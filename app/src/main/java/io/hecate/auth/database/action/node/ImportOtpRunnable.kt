package io.hecate.auth.database.action.node

import android.content.Context
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.Field
import io.hecate.auth.database.element.Group
import io.hecate.auth.database.element.security.ProtectedString
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.otp.OtpEntryFields
import io.hecate.auth.otp.importer.PendingOtpImport

/**
 * Write imported codes: into the `otp` field of an existing entry, which keeps everything else and its
 * previous version in the history, or into new entries. A code is never written over another one.
 */
class ImportOtpRunnable(
    context: Context,
    database: ContextualDatabase,
    private val request: PendingOtpImport.Request,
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
    private val mNewEntries = mutableListOf<Pair<Entry, Group>>()

    private fun canTake(entry: Entry) =
        entry.getExtraFields().none { it.name.equals(OTP_FIELD, ignoreCase = true) }
                && entry.getOtpElement() == null

    override fun nodeAction() {
        request.items.forEach { item ->
            val field = Field(OTP_FIELD, ProtectedString(true, item.code.uri))
            val entry = item.target?.let { database.getEntryById(it) }
            if (entry != null && canTake(entry)) {
                mOldEntries.add(Entry(entry))
                entry.addEntryToHistory(Entry(entry, copyHistory = false))
                database.removeOldestEntryHistory(entry, database.attachmentPool)
                entry.putExtraField(field)
                entry.tags.put(OtpEntryFields.OTP_TAG)
                entry.touch(modified = true, touchParents = false)
                database.updateEntry(entry)
            } else {
                val group = group() ?: return@forEach
                val new = database.createEntry() ?: return@forEach
                new.title = item.code.issuer.ifEmpty { item.code.account }
                new.username = item.code.account
                new.notes = item.code.note
                new.putExtraField(field)
                new.tags.put(OtpEntryFields.OTP_TAG)
                new.touch(modified = true, touchParents = true)
                database.addEntryTo(new, group)
                mNewEntries.add(new to group)
            }
        }
    }

    /** The group of the root which takes the codes without an entry, made if needed */
    private fun group(): Group? {
        val root = database.rootGroup ?: return null
        val bin = database.recycleBin?.nodeId
        root.getChildGroups().firstOrNull { it.title == request.groupTitle && it.nodeId != bin }
            ?.let { return it }
        val group = database.createGroup() ?: return null
        group.title = request.groupTitle
        database.addGroupTo(group, root)
        return group
    }

    override fun nodeFinish(): ActionNodesValues {
        if (!result.isSuccess) {
            mOldEntries.forEach { database.updateEntry(it) }
            mNewEntries.forEach { (entry, group) -> database.removeEntryFrom(entry, group) }
        }
        return ActionNodesValues(
            oldEntriesIds = mOldEntries.map { it.nodeId },
            newEntriesIds = mOldEntries.map { it.nodeId } + mNewEntries.map { it.first.nodeId }
        )
    }

    companion object {
        private const val OTP_FIELD = "otp"
    }
}
