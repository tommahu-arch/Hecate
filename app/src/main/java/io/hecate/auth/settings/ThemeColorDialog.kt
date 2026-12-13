package io.hecate.auth.settings

import android.graphics.Color
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isInvisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentActivity
import com.kunzisoft.androidclearchroma.view.ChromaColorView
import io.hecate.auth.R
import io.hecate.auth.activities.stylish.ThemeColors

/** Choose a color of the theme with sliders or by its hexadecimal value */
object ThemeColorDialog {

    private val HEX = Regex("#?([0-9a-fA-F]{6})")

    private fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)

    fun summary(activity: FragmentActivity, role: ThemeColors.Role): String {
        val color = ThemeColors.get(activity, role)
        return activity.getString(R.string.theme_color_summary,
            if (color == null) activity.getString(R.string.theme_color_default) else hex(color))
    }

    /** @return the dialog shown, to dismiss with the screen */
    fun show(activity: FragmentActivity, role: ThemeColors.Role, onChanged: () -> Unit): AlertDialog {
        val view = LayoutInflater.from(activity).inflate(R.layout.fragment_theme_color, null)
        val picker: ChromaColorView = view.findViewById(R.id.theme_color_view)
        val text: EditText = view.findViewById(R.id.theme_color_hex)
        val warning: TextView = view.findViewById(R.id.theme_color_warning)

        var color = ThemeColors.get(activity, role) ?: activity.applicationContext.getColor(role.original)
        var fromText = false
        fun check() {
            warning.isInvisible = ThemeColors.isReadable(activity, color)
        }
        picker.currentColor = color
        text.setText(hex(color))
        check()
        picker.setOnColorChangedListener { picked ->
            if (!fromText) {
                color = picked
                text.setText(hex(picked))
                check()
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
            check()
        }

        return AlertDialog.Builder(activity)
            .setTitle(if (role == ThemeColors.Role.MAIN) R.string.theme_color_main else R.string.theme_color_accent)
            .setView(view)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                ThemeColors.set(activity, role, color)
                onChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.theme_color_reset) { _, _ ->
                ThemeColors.set(activity, role, null)
                onChanged()
            }
            .show()
    }
}
