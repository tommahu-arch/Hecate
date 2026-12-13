package io.hecate.auth.activities.stylish

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeColorsTest {

    private val green = Color.parseColor("#43a047")
    private val paleSurface = Color.parseColor("#E5F6E4")

    private fun hsl(color: Int) = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }

    @Test
    fun aShadeTakesTheChosenHueAndStaysAsLight() {
        val shade = ThemeColors.recolor(paleSurface, green, Color.parseColor("#1565C0"))
        assertTrue(hsl(shade)[0] in 180f..280f)
        assertEquals(ColorUtils.calculateLuminance(paleSurface), ColorUtils.calculateLuminance(shade), 0.03)
    }

    @Test
    fun aGrayGivesGrays() {
        val shade = ThemeColors.recolor(paleSurface, green, Color.GRAY)
        assertTrue(maxOf(Color.red(shade), Color.green(shade), Color.blue(shade)) -
                minOf(Color.red(shade), Color.green(shade), Color.blue(shade)) < 8)
    }

    @Test
    fun aColorWhichWouldNotShowIsShaded() {
        val yellow = Color.parseColor("#FFF59D")
        assertTrue(ColorUtils.calculateContrast(ThemeColors.readable(yellow, paleSurface), paleSurface) >= 2.5)
        assertEquals(yellow, ThemeColors.readable(yellow, Color.BLACK))
    }
}
