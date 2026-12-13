package io.hecate.auth.otp.importer

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.R
import io.hecate.auth.database.element.EntryId
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The password of an export, then the list of its codes and what will be done with each
 */
class OtpImportDialogFragment : DialogFragment() {

    interface Importer {
        fun importCodes(items: List<PendingOtpImport.Item>)
    }

    private val viewModel: OtpImportViewModel by activityViewModels()
    private var collection: Job? = null
    private var review: OtpImportViewModel.State.Review? = null

    private lateinit var message: TextView
    private lateinit var password: EditText
    private lateinit var selectAll: CheckBox
    private lateinit var list: ListView

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val space = (16 * resources.displayMetrics.density).toInt()
        message = TextView(context)
        password = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setHint(R.string.password)
        }
        selectAll = CheckBox(context).apply {
            setText(R.string.otp_import_select_all)
            setOnClickListener {
                review?.rows?.filter { it.importable && !it.toChoose }?.forEach { it.ticked = isChecked }
                refresh()
            }
        }
        list = ListView(context).apply {
            adapter = this@OtpImportDialogFragment.adapter
            setOnItemClickListener { _, _, position, _ -> chooseTarget(position) }
        }
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space / 2, space, 0)
            addView(message)
            addView(password)
            addView(selectAll)
            addView(list)
        }
        return AlertDialog.Builder(context)
            .setTitle(R.string.otp_import_title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create().apply {
                window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
    }

    override fun onStart() {
        super.onStart()
        val dialog = dialog as? AlertDialog ?: return
        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            viewModel.cancel()
            dismiss()
        }
        positive.setOnClickListener {
            when (viewModel.state.value) {
                is OtpImportViewModel.State.NeedsPassword -> {
                    val typed = CharArray(password.length())
                    password.text.getChars(0, typed.size, typed, 0)
                    password.text.clear()
                    viewModel.unlock(typed)
                }
                is OtpImportViewModel.State.Review -> startImport()
                else -> {}
            }
        }
        collection = lifecycleScope.launch {
            viewModel.state.collect { state ->
                review = state as? OtpImportViewModel.State.Review
                password.visibility = visible(state is OtpImportViewModel.State.NeedsPassword)
                selectAll.visibility = visible(review != null)
                list.visibility = visible(review != null)
                positive.visibility = visible(state is OtpImportViewModel.State.NeedsPassword || review != null)
                message.text = when (state) {
                    OtpImportViewModel.State.Reading -> getString(R.string.icon_searching)
                    is OtpImportViewModel.State.NeedsPassword -> getString(
                        if (state.wrong) R.string.otp_import_wrong_password else R.string.otp_import_password)
                    is OtpImportViewModel.State.Failed -> getString(
                        if (state.unknown) R.string.otp_import_unknown else R.string.otp_import_unreadable)
                    is OtpImportViewModel.State.Review -> summary(state)
                    else -> ""
                }
                positive.setText(android.R.string.ok)
                refresh()
                if (state is OtpImportViewModel.State.Idle || state is OtpImportViewModel.State.Importing)
                    dismissAllowingStateLoss()
            }
        }
    }

    private fun visible(yes: Boolean) = if (yes) View.VISIBLE else View.GONE

    private fun summary(state: OtpImportViewModel.State.Review): String {
        val present = state.rows.count { it.proposal is Proposal.Present }
        return getString(R.string.otp_import_summary, state.rows.size, present, state.skipped.size)
    }

    private fun refresh() {
        adapter.notifyDataSetChanged()
        val rows = review?.rows ?: return
        val count = rows.count { it.ticked }
        val positive = (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        positive.text = getString(R.string.otp_import_count, count)
        positive.isEnabled = count > 0
        selectAll.isChecked = rows.filter { it.importable && !it.toChoose }.let { all ->
            all.isNotEmpty() && all.all { it.ticked }
        }
    }

    private fun entryLabel(id: EntryId): String {
        val entry = review?.entries?.firstOrNull { it.id == id } ?: return ""
        return listOf(entry.title, entry.username).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun action(row: OtpImportViewModel.Row): String {
        val target = row.target
        return when {
            row.proposal == null -> getString(R.string.otp_import_repeated)
            row.proposal is Proposal.Present ->
                getString(R.string.otp_import_present, entryLabel(row.proposal.id))
            row.toChoose -> getString(R.string.otp_import_choose)
            target != null -> getString(R.string.otp_import_add, entryLabel(target))
            row.proposal is Proposal.Conflict ->
                getString(R.string.otp_import_conflict, entryLabel(row.proposal.id))
            else -> getString(R.string.otp_import_new)
        }
    }

    /** New entry, one of the likely ones, or any other without a code */
    private fun chooseTarget(position: Int) {
        val state = review ?: return
        val row = state.rows.getOrNull(position)?.takeIf { it.importable } ?: return
        val used = state.rows.filter { it !== row && it.ticked }.mapNotNull { it.target }.toSet()
        fun free(id: EntryId) = id !in used && state.entries.any { it.id == id && !it.hasCode }
        val likely = when (val proposal = row.proposal) {
            is Proposal.Add -> listOf(proposal.id)
            is Proposal.Choose -> proposal.candidates
            else -> emptyList()
        }.filter(::free)
        val others = state.entries.filter { free(it.id) && it.id !in likely }
            .sortedBy { it.title.lowercase() }.map { it.id }

        fun pick(title: String, ids: List<EntryId>, more: Boolean) {
            val labels = mutableListOf(getString(R.string.otp_import_new))
            labels.addAll(ids.map(::entryLabel))
            if (more) labels.add(getString(R.string.otp_import_other))
            AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setItems(labels.toTypedArray()) { _, choice ->
                    if (more && choice == labels.lastIndex) pick(title, others, false)
                    else {
                        row.target = ids.getOrNull(choice - 1)
                        row.toChoose = false
                        row.ticked = true
                        refresh()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create().apply { window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                .show()
        }
        pick(name(row.code), likely, others.isNotEmpty())
    }

    private fun name(code: ImportedCode) =
        listOf(code.issuer, code.account).filter { it.isNotEmpty() }.joinToString(" · ")

    private fun startImport() {
        val rows = review?.rows ?: return
        val items = rows.filter { it.ticked }.map { PendingOtpImport.Item(it.target, it.code) }
        (activity as? Importer)?.importCodes(items)
    }

    private val adapter = object : BaseAdapter() {
        // The codes, then what cannot be imported
        override fun getCount() = review?.let { it.rows.size + it.skipped.size } ?: 0
        override fun getItem(position: Int) = position
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val density = resources.displayMetrics.density
            val view = convertView as? LinearLayout ?: LinearLayout(parent.context).apply {
                val space = (8 * density).toInt()
                setPadding(0, space, 0, space)
                gravity = android.view.Gravity.CENTER_VERTICAL
                // The row is clicked to choose the entry, the box to tick it
                addView(CheckBox(context).apply { isFocusable = false })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply { textSize = 16f })
                    addView(TextView(context).apply { textSize = 13f; alpha = 0.7f })
                })
            }
            val box = view.getChildAt(0) as CheckBox
            val texts = view.getChildAt(1) as LinearLayout
            val title = texts.getChildAt(0) as TextView
            val detail = texts.getChildAt(1) as TextView
            val state = review ?: return view
            val row = state.rows.getOrNull(position)
            box.setOnClickListener(null)
            if (row != null) {
                box.isEnabled = row.importable
                box.isChecked = row.ticked
                box.setOnClickListener {
                    if (row.toChoose) {
                        box.isChecked = false
                        chooseTarget(position)
                    } else {
                        row.ticked = box.isChecked
                        refresh()
                    }
                }
                title.text = name(row.code)
                detail.text = action(row)
            } else {
                val skipped = state.skipped[position - state.rows.size]
                box.isEnabled = false
                box.isChecked = false
                title.text = skipped.label
                detail.setText(
                    if (skipped.reason == SkippedCode.Reason.TYPE_NOT_SUPPORTED) R.string.otp_import_type
                    else R.string.otp_import_invalid)
            }
            return view
        }
    }

    override fun onStop() {
        collection?.cancel()
        super.onStop()
    }

    override fun onCancel(dialog: DialogInterface) {
        viewModel.cancel()
        super.onCancel(dialog)
    }

    companion object {
        private const val TAG = "OtpImportDialogFragment"

        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.findFragmentByTag(TAG) == null)
                OtpImportDialogFragment().show(fragmentManager, TAG)
        }
    }
}
