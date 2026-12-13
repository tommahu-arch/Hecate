package io.hecate.auth.settings

import android.graphics.Color
import android.view.LayoutInflater
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentActivity
import com.kunzisoft.androidclearchroma.view.ChromaColorView
import io.hecate.auth.R

/** Choose a color with sliders or by its hexadecimal value */
object ThemeColorDialog {

    private val HEX = Regex("#?([0-9a-fA-F]{6})")

    fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)

    fun show(activity: FragmentActivity, title: Int, initial: Int, onPicked: (Int) -> Unit): AlertDialog {
        val view = LayoutInflater.from(activity).inflate(R.layout.fragment_theme_color, null)
        val picker: ChromaColorView = view.findViewById(R.id.theme_color_view)
        val text: EditText = view.findViewById(R.id.theme_color_hex)

        var color = initial
        var fromText = false
        picker.currentColor = color
        text.setText(hex(color))
        picker.setOnColorChangedListener { picked ->
            if (!fromText) {
                color = picked or Color.BLACK
                text.setText(hex(picked))
            }
        }
        text.doAfterTextChanged { typed ->
            val digits = HEX.matchEntire(typed?.toString().orEmpty())?.groupValues?.get(1)
                ?: return@doAfterTextChanged
            val value = Color.parseColor("#$digits")
            if (value and 0xFFFFFF == color and 0xFFFFFF) return@doAfterTextChanged
            color = value
            // Moving the sliders must not write the text being typed
            fromText = true
            picker.currentColor = value
            fromText = false
        }

        return AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(view)
            .setPositiveButton(android.R.string.ok) { _, _ -> onPicked(color) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
