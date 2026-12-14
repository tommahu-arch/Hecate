package io.hecate.auth.view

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

/** Choose the entry which takes something from another one, then confirm */
object MoveTargetDialog {

    class Target(val id: EntryId, private val label: String) {
        override fun toString() = label
    }

    /** @return the dialog shown, to dismiss with the screen */
    fun show(
        context: Context,
        title: String,
        targets: List<Target>,
        confirmation: (Target) -> String,
        onMove: (EntryId) -> Unit
    ): AlertDialog {
        val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, targets.toMutableList())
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
            .setTitle(title)
            .setView(layout)
            .setNegativeButton(android.R.string.cancel, null))
        list.setOnItemClickListener { _, _, position, _ ->
            val target = adapter.getItem(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            secure(AlertDialog.Builder(context)
                .setMessage(confirmation(target))
                .setPositiveButton(R.string.menu_move) { _, _ -> onMove(target.id) }
                .setNegativeButton(android.R.string.cancel, null)).show()
        }
        dialog.show()
        return dialog
    }

    private fun secure(builder: AlertDialog.Builder): AlertDialog =
        builder.create().apply { window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
}
