package io.hecate.auth.otp.importer

import android.content.Context
import androidx.appcompat.app.AlertDialog
import io.hecate.auth.R
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.view.MoveTargetDialog

/** Choose the entry which takes the one-time code of [source], the likely ones first */
object OtpMoveDialog {

    private fun label(entry: ExistingEntry<EntryId>) =
        listOf(entry.title, entry.username).filter { it.isNotEmpty() }.joinToString(" · ")

    /** @return the dialog shown, to dismiss with the screen */
    fun show(
        context: Context,
        source: ExistingEntry<EntryId>,
        entries: List<ExistingEntry<EntryId>>,
        onMove: (EntryId) -> Unit
    ): AlertDialog {
        val free = entries.filter { !it.hasCode && it.id != source.id }
        val code = ImportedCode(source.title, source.username, "", source.secret ?: ByteArray(0))
        val likely = when (val proposal = OtpMatcher.match(listOf(code), free).single()) {
            is Proposal.Add -> listOf(proposal.id)
            is Proposal.Choose -> proposal.candidates
            else -> emptyList()
        }
        val targets = free
            .sortedWith(compareBy({ it.id !in likely }, { it.title.lowercase() }))
            .map { MoveTargetDialog.Target(it.id, label(it)) }
        return MoveTargetDialog.show(
            context,
            context.getString(R.string.otp_move_title, label(source)),
            targets,
            { context.getString(R.string.otp_move_confirm, label(source), it.toString()) },
            onMove
        )
    }
}
