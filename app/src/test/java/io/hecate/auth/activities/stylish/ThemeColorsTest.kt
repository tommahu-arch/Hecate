package io.hecate.auth.activities.stylish

import android.content.Context
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import io.hecate.auth.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeColorsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun aCopyTakesTheColorsOfItsTemplateInBothModes() {
        val theme = ThemeColors.copy(context, "a", ThemeColors.templates.first())
        assertEquals(context.getColor(R.color.forest_theme_light_surface), theme.light[CustomTheme.Role.BACKGROUND])
        assertEquals(context.getColor(R.color.forest_theme_night_surface), theme.night[CustomTheme.Role.BACKGROUND])
        assertEquals(CustomTheme.Role.entries.size, theme.light.size)
    }

    @Test
    fun themesAreKeptAsTheyWere() {
        val themes = ThemeColors.templates.take(2).mapIndexed { index, template ->
            ThemeColors.copy(context, "theme $index", template)
        }
        assertEquals(themes, CustomTheme.read(CustomTheme.write(themes)))
        assertTrue(CustomTheme.read("damaged").isEmpty())
    }

    @Test
    fun aThemeWithoutALeftPanelColorUsesItsBackground() {
        val colors = mapOf(CustomTheme.Role.BACKGROUND to Color.BLACK)
        val theme = CustomTheme.read(CustomTheme.write(listOf(CustomTheme("a", colors, colors)))).single()
        assertEquals(Color.BLACK, theme.night[CustomTheme.Role.LEFT_PANEL])
    }

    @Test
    fun noResourceBelongsToTwoRoles() {
        listOf(false, true).forEach { night ->
            val ids = CustomTheme.Role.entries.flatMap { (if (night) it.nightIds else it.lightIds).toList() }
            assertEquals(ids.size, ids.toSet().size)
        }
    }

    @Test
    fun warnsAboutTextWhichWouldNotShow() {
        val colors = mapOf(CustomTheme.Role.BACKGROUND to Color.WHITE, CustomTheme.Role.TEXT to Color.LTGRAY)
        val theme = CustomTheme("a", colors, colors + (CustomTheme.Role.BACKGROUND to Color.BLACK))
        assertTrue(theme.isHardToRead(CustomTheme.Role.TEXT, false))
        assertFalse(theme.isHardToRead(CustomTheme.Role.TEXT, true))
    }
}
