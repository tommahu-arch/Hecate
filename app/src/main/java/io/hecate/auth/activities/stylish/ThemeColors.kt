package io.hecate.auth.activities.stylish

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.util.Log
import android.view.ContextThemeWrapper
import androidx.annotation.StyleRes
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.preference.PreferenceManager
import com.google.android.material.color.ColorOverrideCompat
import io.hecate.auth.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import com.google.android.material.R as MaterialR

/**
 * A theme of the user: one color for each role in light mode, another in dark mode, used as they are
 */
data class CustomTheme(val name: String, val light: Map<Role, Int>, val night: Map<Role, Int>) {

    /**
     * What a color paints.
     * [attribute] gives its value in the theme which is copied, [onBackground] the role it has to be read on.
     */
    enum class Role(
        val label: Int,
        val attribute: Int,
        val lightIds: IntArray,
        val nightIds: IntArray = lightIds,
        val onBackground: String? = null
    ) {
        BACKGROUND(R.string.theme_role_background, MaterialR.attr.colorSurface,
            intArrayOf(R.color.forest_theme_light_surface, R.color.forest_theme_light_background),
            intArrayOf(R.color.forest_theme_night_surface, R.color.forest_theme_night_background)),
        LEFT_PANEL(R.string.theme_role_left_panel, MaterialR.attr.colorSurface,
            intArrayOf(R.color.theme_left_panel)),
        CARDS(R.string.theme_role_cards, MaterialR.attr.colorSurfaceContainer,
            intArrayOf(R.color.forest_theme_light_surfaceContainer, R.color.forest_theme_light_surfaceContainerLowest,
                R.color.forest_theme_light_surfaceContainerLow, R.color.forest_theme_light_surfaceContainerHighest,
                R.color.forest_theme_light_surfaceVariant, R.color.forest_theme_light_primaryDark),
            intArrayOf(R.color.forest_theme_night_surfaceContainer, R.color.forest_theme_night_surfaceContainerLowest,
                R.color.forest_theme_night_surfaceContainerLow, R.color.forest_theme_night_surfaceContainerHighest,
                R.color.forest_theme_night_surfaceVariant, R.color.forest_theme_night_primaryDark)),
        DIALOGS(R.string.theme_role_dialogs, MaterialR.attr.colorSurfaceContainerHigh,
            intArrayOf(R.color.forest_theme_light_surfaceContainerHigh),
            intArrayOf(R.color.forest_theme_night_surfaceContainerHigh)),
        TEXT(R.string.theme_role_text, MaterialR.attr.colorOnSurface,
            intArrayOf(R.color.forest_theme_light_onSurface, R.color.forest_theme_light_onBackground),
            intArrayOf(R.color.forest_theme_night_onSurface, R.color.forest_theme_night_onBackground),
            "BACKGROUND"),
        SECONDARY_TEXT(R.string.theme_role_secondary_text, MaterialR.attr.colorOnSurfaceVariant,
            intArrayOf(R.color.forest_theme_light_onSurfaceVariant),
            intArrayOf(R.color.forest_theme_night_onSurfaceVariant), "BACKGROUND"),
        OUTLINES(R.string.theme_role_outlines, MaterialR.attr.colorOutline,
            intArrayOf(R.color.forest_theme_light_outline),
            intArrayOf(R.color.forest_theme_night_outline)),
        MAIN(R.string.theme_role_main, androidx.appcompat.R.attr.colorPrimary,
            intArrayOf(R.color.forest_theme_light_primary, R.color.forest_theme_light_primaryContainer,
                R.color.green, R.color.green_light, R.color.green_lighter),
            intArrayOf(R.color.forest_theme_night_primary, R.color.forest_theme_night_primaryContainer,
                R.color.green, R.color.green_light, R.color.green_lighter), "BACKGROUND"),
        ON_MAIN(R.string.theme_role_on_main, MaterialR.attr.colorOnPrimary,
            intArrayOf(R.color.forest_theme_light_onPrimary, R.color.forest_theme_light_onPrimaryContainer,
                R.color.green_white),
            intArrayOf(R.color.forest_theme_night_onPrimary, R.color.forest_theme_night_onPrimaryContainer,
                R.color.green_white), "MAIN"),
        ACCENT(R.string.theme_role_accent, MaterialR.attr.colorSecondary,
            intArrayOf(R.color.forest_theme_light_secondary, R.color.forest_theme_light_secondaryContainer,
                R.color.orange),
            intArrayOf(R.color.forest_theme_night_secondary, R.color.forest_theme_night_secondaryContainer,
                R.color.orange), "BACKGROUND"),
        ON_ACCENT(R.string.theme_role_on_accent, MaterialR.attr.colorOnSecondary,
            intArrayOf(R.color.forest_theme_light_onSecondary, R.color.forest_theme_light_onSecondaryContainer),
            intArrayOf(R.color.forest_theme_night_onSecondary, R.color.forest_theme_night_onSecondaryContainer),
            "ACCENT"),
        ICON_CIRCLES(R.string.theme_role_icon_circles, MaterialR.attr.colorSecondary,
            intArrayOf(R.color.theme_icon_circle)),
        SWITCHES(R.string.theme_role_switches, MaterialR.attr.colorSecondary,
            intArrayOf(R.color.theme_switch, R.color.theme_switch_off)),
        TAGS(R.string.theme_role_tags, MaterialR.attr.colorSecondary,
            intArrayOf(R.color.theme_tag)),
        BUTTON_OUTLINES(R.string.theme_role_button_outlines, MaterialR.attr.colorSecondary,
            intArrayOf(R.color.theme_button_outline, R.color.theme_button_outline_pressed)),
        BANNERS(R.string.theme_role_banners, MaterialR.attr.colorTertiary,
            intArrayOf(R.color.forest_theme_light_tertiary),
            intArrayOf(R.color.forest_theme_night_tertiary), "BACKGROUND"),
        ERRORS(R.string.theme_role_errors, androidx.appcompat.R.attr.colorError,
            intArrayOf(R.color.forest_theme_light_error),
            intArrayOf(R.color.forest_theme_night_error), "BACKGROUND")
    }

    fun colors(night: Boolean) = if (night) this.night else light

    /** True if [role] would be hard to read on what it is drawn on */
    fun isHardToRead(role: Role, night: Boolean): Boolean {
        val colors = colors(night)
        val color = colors[role] ?: return false
        val background = role.onBackground?.let { colors[Role.valueOf(it)] } ?: return false
        return ColorUtils.calculateContrast(color or Color.BLACK, background or Color.BLACK) < MIN_CONTRAST
    }

    private fun toJson(): JSONObject {
        fun map(colors: Map<Role, Int>) = JSONObject().also { json ->
            colors.forEach { json.put(it.key.name, it.value) }
        }
        return JSONObject().put("name", name).put("light", map(light)).put("night", map(night))
    }

    companion object {
        private const val MIN_CONTRAST = 2.5

        fun write(themes: List<CustomTheme>): String = JSONArray(themes.map { it.toJson() }).toString()

        /** Roles which are not known are left out, a damaged list gives no theme */
        fun read(text: String?): List<CustomTheme> = try {
            val array = JSONArray(text ?: "[]")
            (0 until array.length()).map { position ->
                val json = array.getJSONObject(position)
                fun map(key: String): Map<Role, Int> {
                    val colors = json.getJSONObject(key)
                    val read = Role.entries.filter { colors.has(it.name) }.associateWith { colors.getInt(it.name) }
                    // Saved before the left panel had its color, it was the one of the background
                    val panel = read[Role.LEFT_PANEL] ?: read[Role.BACKGROUND] ?: return read
                    return read + (Role.LEFT_PANEL to panel)
                }
                CustomTheme(json.getString("name"), map("light"), map("night"))
            }
        } catch (e: JSONException) {
            emptyList()
        }
    }
}

/** A theme of the application which a custom one can start from */
class ThemeTemplate(val name: Int, @StyleRes val light: Int, @StyleRes val night: Int)

/**
 * The custom themes of the user. They go on top of the default theme: its colors are replaced while
 * the app runs.
 */
@SuppressLint("RestrictedApi")
object ThemeColors {

    private const val THEMES = "custom_themes"
    private const val CURRENT = "custom_theme_current"

    /** An activity of this process has been recolored, so default colors have to be put back too */
    private var overridden = false

    val isAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    val templates = listOf(
        ThemeTemplate(R.string.style_name_forest, R.style.KeepassDXStyle_Light, R.style.KeepassDXStyle_Night),
        ThemeTemplate(R.string.style_name_divine, R.style.KeepassDXStyle_White, R.style.KeepassDXStyle_Black),
        ThemeTemplate(R.string.style_name_classic, R.style.KeepassDXStyle_Clear, R.style.KeepassDXStyle_Dark),
        ThemeTemplate(R.string.style_name_simple, R.style.KeepassDXStyle_Simple, R.style.KeepassDXStyle_Simple_Night),
        ThemeTemplate(R.string.style_name_moon, R.style.KeepassDXStyle_Blue, R.style.KeepassDXStyle_Blue_Night),
        ThemeTemplate(R.string.style_name_sun, R.style.KeepassDXStyle_Red, R.style.KeepassDXStyle_Red_Night),
        ThemeTemplate(R.string.style_name_reply, R.style.KeepassDXStyle_Reply, R.style.KeepassDXStyle_Reply_Night),
        ThemeTemplate(R.string.style_name_kunzite, R.style.KeepassDXStyle_Purple, R.style.KeepassDXStyle_Purple_Dark)
    )

    private fun preferences(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun themes(context: Context): List<CustomTheme> =
        CustomTheme.read(preferences(context).getString(THEMES, null))

    fun current(context: Context): CustomTheme? {
        val name = preferences(context).getString(CURRENT, null) ?: return null
        return themes(context).firstOrNull { it.name == name }
    }

    fun use(context: Context, name: String?) {
        preferences(context).edit {
            if (name == null) remove(CURRENT) else putString(CURRENT, name)
        }
    }

    /** Saves [theme] in place of the one called [former], and uses it */
    fun save(context: Context, theme: CustomTheme, former: String?) {
        val others = themes(context).filterNot { it.name == former || it.name == theme.name }
        preferences(context).edit {
            putString(THEMES, CustomTheme.write((others + theme).sortedBy { it.name.lowercase() }))
            putString(CURRENT, theme.name)
        }
    }

    fun delete(context: Context, name: String) {
        val others = themes(context).filterNot { it.name == name }
        preferences(context).edit {
            putString(THEMES, CustomTheme.write(others))
            if (preferences(context).getString(CURRENT, null) == name) remove(CURRENT)
        }
    }

    /** A new theme with the colors of [template] */
    fun copy(context: Context, name: String, template: ThemeTemplate): CustomTheme {
        fun colors(style: Int): Map<CustomTheme.Role, Int> {
            // Over the application, whose resources are never replaced
            val theme = ContextThemeWrapper(context.applicationContext, style).theme
            return CustomTheme.Role.entries.associateWith { role ->
                val attributes = theme.obtainStyledAttributes(intArrayOf(role.attribute))
                try {
                    attributes.getColor(0, Color.GRAY)
                } finally {
                    attributes.recycle()
                }
            }
        }
        return CustomTheme(name, colors(template.light), colors(template.night))
    }

    /** Changes when an activity has to be made again */
    fun signature(context: Context): String = current(context)?.toString() ?: ""

    /** To call once [themeId] is set on [activity] */
    fun apply(activity: Activity, themeId: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val night = when (themeId) {
            R.style.KeepassDXStyle_Light -> false
            R.style.KeepassDXStyle_Night -> true
            else -> return
        }
        val custom = current(activity)
        if (custom == null && !overridden) return
        try {
            val override = ColorOverrideCompat.getInstance() ?: return
            if (override.applyIfPossible(activity, colors(activity, custom, night))) {
                overridden = true
                // The override comes with a theme overlay of Material, the theme of the app goes back over it
                activity.theme.applyStyle(themeId, true)
                if (custom != null) activity.theme.applyStyle(R.style.ThemeOverlay_Hecate_LeftPanel, true)
            }
        } catch (e: Exception) {
            Log.e(ThemeColors::class.java.name, "Unable to change the colors of the theme", e)
        }
    }

    private fun colors(context: Context, custom: CustomTheme?, night: Boolean): Map<Int, Int> {
        val resources = context.applicationContext
        val colors = mutableMapOf<Int, Int>()
        CustomTheme.Role.entries.forEach { role ->
            val chosen = custom?.colors(night)?.get(role)
            (if (night) role.nightIds else role.lightIds).forEach {
                colors[it] = chosen ?: resources.getColor(it)
            }
        }
        return colors
    }
}
