package io.hecate.auth.favicon

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Says how many sites will be contacted before doing it, then shows the progress.
 * The activity collects the result from [FaviconViewModel].
 */
class FaviconDialogFragment : DialogFragment() {

    private val viewModel: FaviconViewModel by activityViewModels()
    private var progress: Job? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val sites = viewModel.targets.values.map { it.host }.distinct()
        val message = if (sites.size == 1)
            getString(R.string.favicon_confirm_one, sites.first())
        else
            getString(R.string.favicon_confirm_many, sites.size, viewModel.targets.size)
        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.favicon_download)
            .setMessage(message)
            .setPositiveButton(R.string.download, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val dialog = dialog as? AlertDialog ?: return
        val download = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        download.setOnClickListener { viewModel.start() }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            viewModel.cancel()
            dismiss()
        }
        progress = lifecycleScope.launch {
            viewModel.state.collect { state ->
                when (state) {
                    is FaviconViewModel.State.Downloading -> {
                        download.isEnabled = false
                        dialog.setMessage(getString(R.string.favicon_progress, state.done, state.total))
                    }
                    is FaviconViewModel.State.Finished -> dismissAllowingStateLoss()
                    // The activity may have used the result before this was told of it
                    FaviconViewModel.State.Idle ->
                        if (viewModel.targets.isEmpty()) dismissAllowingStateLoss()
                }
            }
        }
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
        private const val TAG = "FaviconDialogFragment"

        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.findFragmentByTag(TAG) == null)
                FaviconDialogFragment().show(fragmentManager, TAG)
        }
    }
}
