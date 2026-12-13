package io.hecate.auth.favicon

import android.app.Dialog
import android.os.Bundle
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Settings of the icon pack: where it comes from, update and removal
 */
class IconPackDialogFragment : DialogFragment() {

    private val store by lazy { IconPackStore(requireContext().applicationContext) }
    private lateinit var status: TextView
    private lateinit var list: ListView

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { perform { store.installFromFile(it) } }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val padding = (16 * resources.displayMetrics.density).toInt()
        status = TextView(context)
        list = ListView(context)
        list.adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, listOf(
            getString(R.string.icon_pack_default),
            getString(R.string.icon_pack_url),
            getString(R.string.icon_pack_file),
            getString(R.string.icon_pack_remove)
        ))
        list.setOnItemClickListener { _, _, position, _ ->
            when (position) {
                0 -> perform { store.installDefault() }
                1 -> askUrl()
                2 -> filePicker.launch(arrayOf("application/zip", "application/octet-stream"))
                else -> perform { store.remove(); null }
            }
        }
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, 0)
            addView(status)
            addView(list)
        }
        return AlertDialog.Builder(context)
            .setTitle(R.string.icon_pack_title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        perform { store.pack() }
    }

    private fun askUrl() {
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            hint = "https://"
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.icon_pack_url)
            .setView(input)
            .setPositiveButton(R.string.download) { _, _ ->
                val address = input.text.toString()
                perform { store.installFromUrl(address) }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Do [action] off the main thread, then show which pack is installed */
    private fun perform(action: () -> IconPack?) {
        list.isEnabled = false
        status.setText(R.string.icon_searching)
        lifecycleScope.launch {
            var error: String? = null
            val pack = withContext(Dispatchers.IO) {
                try {
                    action()
                } catch (e: IOException) {
                    error = e.message
                } catch (e: RuntimeException) {
                    error = e.message
                }
                store.pack()
            }
            list.isEnabled = true
            status.text = listOfNotNull(
                error?.let { getString(R.string.icon_pack_error, it) },
                pack?.let { getString(R.string.icon_pack_installed, it.name, it.version, it.icons.size) }
                    ?: getString(R.string.icon_pack_none)
            ).joinToString("\n")
        }
    }
}
