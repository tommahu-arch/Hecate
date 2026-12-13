package io.hecate.auth.otp.importer

import android.content.Context
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import io.hecate.auth.R
import io.hecate.auth.database.element.EntryId

/** Choose the entry which takes the one-time code of [source], the likely ones first */
object OtpMoveDialog {

    private class Target(val id: EntryId, val label: String) {
        override fun toString() = label
    }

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
            .map { Target(it.id, label(it)) }
        val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, targets)

        val search = EditText(context).apply {
            setHint(R.string.otp_move_search)
            isSingleLine = true
            doAfterTextChanged { adapter.filter.filter(it) }
        }
        val list = ListView(context).apply { this.adapter = adapter }
        val space = (16 * context.resources.displayMetrics.density).toInt()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space / 2, space, 0)
            addView(search)
            addView(list)
        }
        val dialog = secure(AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.otp_move_title, label(source)))
            .setView(layout)
            .setNegativeButton(android.R.string.cancel, null))
        list.setOnItemClickListener { _, _, position, _ ->
            val target = adapter.getItem(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            secure(AlertDialog.Builder(context)
                .setMessage(context.getString(R.string.otp_move_confirm, label(source), target.label))
                .setPositiveButton(R.string.menu_move) { _, _ -> onMove(target.id) }
                .setNegativeButton(android.R.string.cancel, null)).show()
        }
        dialog.show()
        return dialog
    }

    private fun secure(builder: AlertDialog.Builder): AlertDialog =
        builder.create().apply { window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
}
