package io.hecate.auth.otp

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.format.DateUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.hecate.auth.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pictures of the screenshots folder, the most recent first.
 * The chosen one is sent as a fragment result under [REQUEST_KEY].
 */
class ScreenshotListDialogFragment : DialogFragment() {

    private val mPickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { tree ->
        if (tree != null && !ScreenshotFolder.keep(requireContext(), tree))
            toast(R.string.screenshots_folder_refused)
        // The list is loaded again in onResume
    }

    private val mAdapter = PictureAdapter()
    private var mMessage: TextView? = null
    // Ask for the folder once without a tap, not after a refusal
    private var mAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mAsked = savedInstanceState?.getBoolean(KEY_ASKED) ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ASKED, mAsked)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val padding = resources.getDimensionPixelSize(R.dimen.default_margin)
        val message = TextView(context).apply {
            setPadding(padding, padding, padding, padding)
        }
        mMessage = message
        val list = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context,
                (resources.configuration.screenWidthDp / 200).coerceIn(2, 4))
            adapter = mAdapter
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(message)
            addView(list)
        }
        return AlertDialog.Builder(context)
            .setTitle(R.string.screenshots_list_title)
            .setView(content)
            .setNeutralButton(R.string.screenshots_change_folder, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .apply {
                // Screenshots of setup codes show secrets
                window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE)
            }
    }

    override fun onStart() {
        super.onStart()
        // Set here so that a tap does not close the dialog
        (dialog as? AlertDialog)?.apply {
            getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { askFolder() }
        }
    }

    override fun onResume() {
        super.onResume()
        val context = requireContext().applicationContext
        val tree = ScreenshotFolder.granted(context)
        if (tree == null) {
            show(emptyList(), R.string.screenshots_no_access)
            if (!mAsked) askFolder()
            return
        }
        lifecycleScope.launch {
            val pictures = withContext(Dispatchers.IO) {
                try {
                    ScreenshotFolder.pictures(context, tree, MAX_PICTURES)
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to list the screenshots", e)
                    emptyList()
                }
            }
            show(pictures, R.string.screenshots_empty)
        }
    }

    private fun show(pictures: List<ScreenshotFolder.Picture>, emptyMessage: Int) {
        mAdapter.pictures = pictures
        mMessage?.apply {
            setText(emptyMessage)
            visibility = if (pictures.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun askFolder() {
        mAsked = true
        try {
            mPickFolder.launch(ScreenshotFolder.settingUri(requireContext()))
        } catch (_: ActivityNotFoundException) {
            toast(R.string.otp_qr_no_picker)
        }
    }

    private fun toast(message: Int) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }

    private fun choose(uri: Uri) {
        setFragmentResult(REQUEST_KEY, bundleOf(KEY_URI to uri))
        dismissAllowingStateLoss()
    }

    private inner class PictureHolder(
        view: View,
        val image: ImageView,
        val date: TextView
    ) : RecyclerView.ViewHolder(view) {
        var loading: Job? = null
    }

    private inner class PictureAdapter : RecyclerView.Adapter<PictureHolder>() {

        var pictures: List<ScreenshotFolder.Picture> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getItemCount(): Int = pictures.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PictureHolder {
            val context = parent.context
            val density = context.resources.displayMetrics.density
            val image = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, (120 * density).toInt())
            }
            val date = TextView(context).apply { gravity = Gravity.CENTER }
            val view = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val padding = (8 * density).toInt()
                setPadding(padding, padding, padding, padding)
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT)
                addView(image)
                addView(date)
            }
            return PictureHolder(view, image, date)
        }

        override fun onBindViewHolder(holder: PictureHolder, position: Int) {
            val picture = pictures[position]
            holder.date.text = DateUtils.getRelativeTimeSpanString(picture.lastModified)
            holder.image.contentDescription = picture.name
            holder.image.setImageDrawable(null)
            holder.itemView.setOnClickListener { choose(picture.uri) }
            holder.loading?.cancel()
            val contentResolver = requireContext().applicationContext.contentResolver
            holder.loading = lifecycleScope.launch {
                val thumbnail = withContext(Dispatchers.IO) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                            DocumentsContract.getDocumentThumbnail(
                                contentResolver, picture.uri, Point(512, 512), null)
                        else null
                    } catch (e: Exception) {
                        Log.w(TAG, "No thumbnail", e)
                        null
                    }
                }
                holder.image.setImageBitmap(thumbnail)
            }
        }
    }

    companion object {
        private val TAG = ScreenshotListDialogFragment::class.java.name
        private const val KEY_ASKED = "KEY_ASKED"
        private const val MAX_PICTURES = 40

        const val REQUEST_KEY = "io.hecate.auth.SCREENSHOT"
        const val KEY_URI = "uri"
    }
}
