package io.hecate.auth.activities.stylish

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.util.Log
import androidx.annotation.ColorInt
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.preference.PreferenceManager
import com.google.android.material.color.ColorResourcesOverride
import com.google.android.material.color.utilities.Hct
import io.hecate.auth.R
import kotlin.math.min

/**
 * The main and accent colors chosen by the user for the default theme. The colors of that theme are
 * replaced while the app runs, their shades being derived from the two chosen ones.
 */
@SuppressLint("RestrictedApi")
object ThemeColors {

    enum class Role(val preferenceKey: String, val original: Int) {
        MAIN("theme_color_main", R.color.green),
        ACCENT("theme_color_accent", R.color.orange)
    }

    /** Below this contrast with the background, a color is shaded to stay readable */
    private const val MIN_CONTRAST = 2.5
    private const val MIN_CONTRAST_WITH_WHITE = 3.0
    private const val DARK_TEXT = 0xFF1A1C19.toInt()

    /** An activity of this process has been recolored, so default colors have to be put back too */
    private var overridden = false

    val isAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun get(context: Context, role: Role): Int? {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        return if (preferences.contains(role.preferenceKey))
            preferences.getInt(role.preferenceKey, 0) else null
    }

    fun set(context: Context, role: Role, @ColorInt color: Int?) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            if (color == null) remove(role.preferenceKey)
            else putInt(role.preferenceKey, color or Color.BLACK)
        }
    }

    /** Changes when an activity has to be made again */
    fun signature(context: Context): String = "${get(context, Role.MAIN)}/${get(context, Role.ACCENT)}"

    /** @return true if [color] is used as it is in both modes */
    fun isReadable(context: Context, @ColorInt color: Int): Boolean {
        val resources = context.applicationContext
        return listOf(R.color.forest_theme_light_surface, R.color.forest_theme_night_surface)
            .all { ColorUtils.calculateContrast(color or Color.BLACK, resources.getColor(it)) >= MIN_CONTRAST }
    }

    /** To call once [themeId] is set on [activity] */
    fun apply(activity: Activity, themeId: Int) {
        if (!isAvailable) return
        if (themeId != R.style.KeepassDXStyle_Light && themeId != R.style.KeepassDXStyle_Night) return
        val main = get(activity, Role.MAIN)
        val accent = get(activity, Role.ACCENT)
        if (main == null && accent == null && !overridden) return
        try {
            val override = ColorResourcesOverride.getInstance() ?: return
            if (override.applyIfPossible(activity, colors(activity, main, accent))) {
                overridden = true
                // The override comes with a theme overlay of Material, the theme of the app goes back over it
                activity.theme.applyStyle(themeId, true)
            }
        } catch (e: Exception) {
            Log.e(ThemeColors::class.java.name, "Unable to change the colors of the theme", e)
        }
    }

    private fun colors(context: Context, main: Int?, accent: Int?): Map<Int, Int> {
        // The resources of the application are never overridden: these are the colors of the theme
        val resources = context.applicationContext
        fun original(id: Int) = resources.getColor(id)
        val colors = mutableMapOf<Int, Int>()

        fun shades(chosen: Int?, reference: Int, ids: IntArray) {
            ids.forEach { id ->
                colors[id] = if (chosen == null) original(id)
                else recolor(original(id), original(reference), chosen)
            }
        }
        shades(main, R.color.green, MAIN_SHADES)
        shades(accent, R.color.orange, ACCENT_SHADES)

        fun role(chosen: Int?, surface: Int, filled: IntArray, text: IntArray) {
            var color: Int? = null
            if (chosen != null) color = readable(chosen, colors.getValue(surface))
            filled.forEach { colors[it] = color ?: original(it) }
            text.forEach {
                colors[it] = if (color == null) original(it)
                else if (ColorUtils.calculateContrast(Color.WHITE, color) >= MIN_CONTRAST_WITH_WHITE) Color.WHITE
                else DARK_TEXT
            }
        }
        role(main, R.color.forest_theme_light_surface,
            intArrayOf(R.color.forest_theme_light_primary, R.color.forest_theme_light_primaryContainer),
            intArrayOf(R.color.forest_theme_light_onPrimary, R.color.forest_theme_light_onPrimaryContainer))
        role(main, R.color.forest_theme_night_surface,
            intArrayOf(R.color.forest_theme_night_primary, R.color.forest_theme_night_primaryContainer),
            intArrayOf(R.color.forest_theme_night_onPrimary, R.color.forest_theme_night_onPrimaryContainer))
        role(accent, R.color.forest_theme_light_surface,
            intArrayOf(R.color.forest_theme_light_secondary, R.color.forest_theme_light_secondaryContainer),
            intArrayOf(R.color.forest_theme_light_onSecondary, R.color.forest_theme_light_onSecondaryContainer))
        role(accent, R.color.forest_theme_night_surface,
            intArrayOf(R.color.forest_theme_night_secondary, R.color.forest_theme_night_secondaryContainer),
            intArrayOf(R.color.forest_theme_night_onSecondary, R.color.forest_theme_night_onSecondaryContainer))
        // Used by drawables and layouts
        colors[R.color.green] = main ?: original(R.color.green)
        colors[R.color.orange] = accent ?: original(R.color.orange)
        return colors
    }

    /** [color] with the hue of [chosen], as light as before and no more saturated than [chosen] allows */
    internal fun recolor(color: Int, reference: Int, chosen: Int): Int {
        val shade = Hct.fromInt(color)
        val from = Hct.fromInt(reference)
        val to = Hct.fromInt(chosen)
        val scale = if (from.chroma > 0) min(1.0, to.chroma / from.chroma) else 1.0
        return Hct.from(to.hue, shade.chroma * scale, shade.tone).toInt()
    }

    /** [color], made darker on a light background or lighter on a dark one if it would not show */
    internal fun readable(color: Int, background: Int): Int {
        val step = if (ColorUtils.calculateLuminance(background) > 0.5) -4.0 else 4.0
        var result = color
        val hct = Hct.fromInt(color)
        var tone = hct.tone
        while (ColorUtils.calculateContrast(result, background) < MIN_CONTRAST && tone in 0.0..100.0) {
            tone += step
            result = Hct.from(hct.hue, hct.chroma, tone.coerceIn(0.0, 100.0)).toInt()
        }
        return result
    }

    private val MAIN_SHADES = intArrayOf(
        R.color.green_white, R.color.green_white_lightest, R.color.green_white_light,
        R.color.green_white_dark, R.color.green_white_darker, R.color.green_white_darkest,
        R.color.green_whitest, R.color.green_lightest, R.color.green_lighter, R.color.green_light,
        R.color.green_dark, R.color.green_darker, R.color.green_darkest,
        R.color.green_black_light, R.color.green_black,
        R.color.forest_theme_light_primaryDark, R.color.forest_theme_light_background,
        R.color.forest_theme_light_onBackground, R.color.forest_theme_light_surface,
        R.color.forest_theme_light_onSurface, R.color.forest_theme_light_surfaceContainerLowest,
        R.color.forest_theme_light_surfaceContainerLow, R.color.forest_theme_light_surfaceContainer,
        R.color.forest_theme_light_surfaceContainerHigh,
        R.color.forest_theme_light_surfaceContainerHighest, R.color.forest_theme_light_surfaceVariant,
        R.color.forest_theme_light_onSurfaceVariant, R.color.forest_theme_light_outline,
        R.color.forest_theme_light_inverseOnSurface, R.color.forest_theme_light_inverseSurface,
        R.color.forest_theme_light_inversePrimary,
        R.color.forest_theme_night_primaryDark, R.color.forest_theme_night_background,
        R.color.forest_theme_night_onBackground, R.color.forest_theme_night_surface,
        R.color.forest_theme_night_onSurface, R.color.forest_theme_night_surfaceContainerLowest,
        R.color.forest_theme_night_surfaceContainerLow, R.color.forest_theme_night_surfaceContainer,
        R.color.forest_theme_night_surfaceContainerHigh,
        R.color.forest_theme_night_surfaceContainerHighest, R.color.forest_theme_night_surfaceVariant,
        R.color.forest_theme_night_onSurfaceVariant, R.color.forest_theme_night_outline,
        R.color.forest_theme_night_inverseOnSurface, R.color.forest_theme_night_inverseSurface,
        R.color.forest_theme_night_inversePrimary
    )

    private val ACCENT_SHADES = intArrayOf(
        R.color.orange_lightest, R.color.orange_lighter, R.color.orange_light,
        R.color.orange_dark, R.color.orange_darker, R.color.orange_darkest,
        R.color.forest_theme_light_tertiary, R.color.forest_theme_light_onTertiary,
        R.color.forest_theme_light_tertiaryContainer, R.color.forest_theme_light_onTertiaryContainer,
        R.color.forest_theme_night_tertiary, R.color.forest_theme_night_onTertiary,
        R.color.forest_theme_night_tertiaryContainer, R.color.forest_theme_night_onTertiaryContainer
    )
}
