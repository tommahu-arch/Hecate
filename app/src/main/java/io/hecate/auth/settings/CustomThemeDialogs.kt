package io.hecate.auth.settings

import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import io.hecate.auth.R
import io.hecate.auth.activities.stylish.CustomTheme
import io.hecate.auth.activities.stylish.ThemeColors

/**
 * Choose, create and edit the custom themes. [onChanged] is called when the colors of the app change.
 */
class CustomThemeDialogs(
    private val activity: FragmentActivity,
    private val onChanged: () -> Unit
) {

    private val shown = mutableListOf<AlertDialog>()

    fun dismiss() {
        shown.forEach { it.dismiss() }
        shown.clear()
    }

    private fun AlertDialog.Builder.open(): AlertDialog = show().also { shown.add(it) }

    /** None, one of the custom themes, or a new one */
    fun choose() {
        val themes = ThemeColors.themes(activity)
        val current = ThemeColors.current(activity)
        val names = mutableListOf(activity.getString(R.string.theme_custom_none))
        names.addAll(themes.map { it.name })
        val checked = themes.indexOfFirst { it.name == current?.name } + 1
        val builder = AlertDialog.Builder(activity)
            .setTitle(R.string.theme_custom)
            .setSingleChoiceItems(names.toTypedArray(), checked) { dialog, index ->
                dialog.dismiss()
                ThemeColors.use(activity, themes.getOrNull(index - 1)?.name)
                onChanged()
            }
            .setPositiveButton(R.string.theme_custom_new) { _, _ -> create() }
            .setNegativeButton(android.R.string.cancel, null)
        if (current != null) builder.setNeutralButton(R.string.theme_custom_edit) { _, _ -> edit(current) }
        builder.open()
    }

    private fun create() {
        val templates = ThemeColors.templates
        AlertDialog.Builder(activity)
            .setTitle(R.string.theme_custom_from)
            .setAdapter(ArrayAdapter(activity, android.R.layout.simple_list_item_1,
                templates.map { activity.getString(it.name) })) { _, index ->
                val taken = ThemeColors.themes(activity).map { it.name }.toSet()
                val base = activity.getString(R.string.theme_custom_name_default)
                var name = base
                var number = 2
                while (name in taken) name = "$base ${number++}"
                edit(ThemeColors.copy(activity, name, templates[index]), isNew = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .open()
    }

    private fun edit(theme: CustomTheme, isNew: Boolean = false) {
        val colors = listOf(theme.light.toMutableMap(), theme.night.toMutableMap())
        var night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        val density = activity.resources.displayMetrics.density
        val space = (16 * density).toInt()

        fun edited(name: String) = CustomTheme(name, colors[0], colors[1])
        fun mode() = colors[if (night) 1 else 0]

        val roles = CustomTheme.Role.entries
        val adapter = object : BaseAdapter() {
            override fun getCount() = roles.size
            override fun getItem(position: Int) = roles[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView as? LinearLayout ?: LinearLayout(parent.context).apply {
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, space / 2, 0, space / 2)
                    val size = (32 * density).toInt()
                    addView(View(context), LinearLayout.LayoutParams(size, size))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(space, 0, 0, 0)
                        addView(TextView(context).apply { textSize = 16f })
                        addView(TextView(context).apply { textSize = 13f; alpha = 0.7f })
                    })
                }
                val role = roles[position]
                val color = mode()[role] ?: 0
                view.getChildAt(0).background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke((1 * density).toInt(), 0x80808080.toInt())
                }
                val texts = view.getChildAt(1) as LinearLayout
                (texts.getChildAt(0) as TextView).setText(role.label)
                val warning = if (edited("").isHardToRead(role, night))
                    "  " + activity.getString(R.string.theme_custom_hard_to_read) else ""
                (texts.getChildAt(1) as TextView).text = ThemeColorDialog.hex(color) + warning
                return view
            }
        }

        val name = EditText(activity).apply {
            setText(theme.name)
            setHint(R.string.theme_custom_name)
            isSingleLine = true
        }
        val dark = CheckBox(activity).apply {
            setText(R.string.theme_custom_dark)
            isChecked = night
            setOnCheckedChangeListener { _, checked ->
                night = checked
                adapter.notifyDataSetChanged()
            }
        }
        val list = ListView(activity).apply {
            this.adapter = adapter
            setOnItemClickListener { _, _, position, _ ->
                val role = roles[position]
                shown.add(ThemeColorDialog.show(activity, role.label, mode()[role] ?: 0) {
                    mode()[role] = it
                    adapter.notifyDataSetChanged()
                })
            }
        }
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space / 2, space, 0)
            addView(name)
            addView(dark)
            addView(list)
        }
        val former = theme.name.takeUnless { isNew }
        val builder = AlertDialog.Builder(activity)
            .setTitle(R.string.theme_custom_edit_title)
            .setView(layout)
            .setCancelable(false)
            .setPositiveButton(R.string.theme_custom_save, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (former != null) builder.setNeutralButton(R.string.menu_delete) { _, _ ->
            ThemeColors.delete(activity, former)
            onChanged()
        }
        val dialog = builder.open()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val chosen = name.text.toString().trim()
            val taken = ThemeColors.themes(activity).any { it.name == chosen && it.name != former }
            if (chosen.isEmpty() || taken) {
                name.error = activity.getString(R.string.theme_custom_name_taken)
            } else {
                dialog.dismiss()
                ThemeColors.save(activity, edited(chosen), former)
                onChanged()
            }
        }
    }
}
