package io.hecate.auth.favicon

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Says what will be changed and which sites will be contacted before doing it, then shows
 * the progress. The activity collects the result from [IconViewModel].
 */
class IconDialogFragment : DialogFragment() {

    private val viewModel: IconViewModel by activityViewModels()
    private var progress: Job? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.icon_title)
            .setMessage(R.string.icon_searching)
            .setPositiveButton(R.string.download, null)
            .setNeutralButton(R.string.icon_without_pack, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

    override fun onStart() {
        super.onStart()
        val dialog = dialog as? AlertDialog ?: return
        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            viewModel.cancel()
            dismiss()
        }
        neutral.setOnClickListener { viewModel.answerPack(false) }
        progress = lifecycleScope.launch {
            viewModel.state.collect { state ->
                neutral.visibility = if (state is IconViewModel.State.NeedsPack) View.VISIBLE else View.GONE
                positive.isEnabled = state is IconViewModel.State.NeedsPack
                        || state is IconViewModel.State.Ready
                when (state) {
                    IconViewModel.State.NeedsPack -> {
                        dialog.setMessage(getString(R.string.icon_pack_needed))
                        positive.setOnClickListener { viewModel.answerPack(true) }
                    }
                    IconViewModel.State.Preparing -> dialog.setMessage(getString(R.string.icon_searching))
                    is IconViewModel.State.Ready -> {
                        dialog.setMessage(preview(state))
                        positive.setText(if (state.sites.isEmpty()) R.string.icon_apply else R.string.download)
                        positive.isEnabled = state.matches.isNotEmpty() || state.sites.isNotEmpty()
                        positive.setOnClickListener { viewModel.confirm() }
                    }
                    is IconViewModel.State.Downloading ->
                        dialog.setMessage(getString(R.string.favicon_progress, state.done, state.total))
                    is IconViewModel.State.Finished -> dismissAllowingStateLoss()
                    // The activity may have used the result before this was told of it
                    IconViewModel.State.Idle -> dismissAllowingStateLoss()
                }
            }
        }
    }

    private fun preview(state: IconViewModel.State.Ready): String {
        val parts = mutableListOf<String>()
        if (state.packFailed)
            parts.add(getString(R.string.icon_pack_failed))
        val hosts = state.sites.values.map { it.host }.distinct()
        if (hosts.size == 1 && state.matches.isEmpty())
            parts.add(getString(R.string.favicon_confirm_one, hosts.first()))
        else if (hosts.isNotEmpty())
            parts.add(getString(R.string.favicon_confirm_many, hosts.size, state.sites.size))
        if (state.matches.isNotEmpty())
            parts.add(getString(R.string.icon_pack_matches, state.matches.size) + "\n" +
                    state.matches.values.joinToString("\n") { "${it.first} → ${it.second.name}" })
        return if (parts.isEmpty()) getString(R.string.favicon_none) else parts.joinToString("\n\n")
    }

    override fun onStop() {
        progress?.cancel()
        super.onStop()
    }

    override fun onCancel(dialog: DialogInterface) {
        viewModel.cancel()
        super.onCancel(dialog)
    }

    companion object {
        private const val TAG = "IconDialogFragment"

        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.findFragmentByTag(TAG) == null)
                IconDialogFragment().show(fragmentManager, TAG)
        }
    }
}
