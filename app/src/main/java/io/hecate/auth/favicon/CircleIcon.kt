package io.hecate.auth.favicon

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.widget.ImageView
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.widget.ImageViewCompat
import io.hecate.auth.R
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.icon.IconImage
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The icon of an entry shown in a circle. A custom icon fills it: a round logo up to the edge,
 * a square one as large as its corners allow. Standard icons keep their margin.
 */
object CircleIcon {

    private const val VISIBLE_ALPHA = 16

    fun assign(imageView: ImageView, database: ContextualDatabase, icon: IconImage, tintColor: Int) {
        // The margin of the circle, as the background set it
        val margins = imageView.getTag(R.id.circle_icon_margins) as? IntArray
            ?: intArrayOf(imageView.paddingLeft, imageView.paddingTop, imageView.paddingRight, imageView.paddingBottom)
                .also { imageView.setTag(R.id.circle_icon_margins, it) }
        imageView.setPadding(margins[0], margins[1], margins[2], margins[3])
        database.iconDrawableFactory.assignDatabaseIcon(imageView, icon, tintColor)

        if (icon.custom.isUnknown) return
        val binary = database.getBinaryForCustomIcon(icon.custom.uuid) ?: return
        val source = runCatching {
            binary.getUnGzipInputDataStream(database.binaryCache).use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return
        val size = imageView.resources.getDimensionPixelSize(R.dimen.icon_size) + margins[0] + margins[2]
        val filled = fill(source, size) ?: return
        imageView.setPadding(0, 0, 0, 0)
        ImageViewCompat.setImageTintList(imageView, null)
        imageView.setImageDrawable(filled.toDrawable(imageView.resources))
    }

    /**
     * [source] centered in a square of [size], as large as its visible pixels fit in the circle.
     * Null if nothing is visible.
     */
    fun fill(source: Bitmap, size: Int): Bitmap? {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        var left = width
        var top = height
        var right = 0
        var bottom = 0
        pixels.forEachIndexed { index, pixel ->
            if (Color.alpha(pixel) > VISIBLE_ALPHA) {
                val x = index % width
                val y = index / width
                left = min(left, x)
                top = min(top, y)
                right = max(right, x + 1)
                bottom = max(bottom, y + 1)
            }
        }
        if (right <= left) return null
        // Farthest visible pixel corner from the middle of the drawing
        val centerX = (left + right) / 2f
        val centerY = (top + bottom) / 2f
        var radius = 0f
        pixels.forEachIndexed { index, pixel ->
            if (Color.alpha(pixel) > VISIBLE_ALPHA) {
                val x = index % width + 0.5f - centerX
                val y = index / width + 0.5f - centerY
                radius = max(radius, sqrt(x * x + y * y))
            }
        }
        val scale = size / 2f / max(radius, 0.5f)
        val result = createBitmap(size, size)
        val target = RectF(0f, 0f, width * scale, height * scale)
        target.offset(size / 2f - centerX * scale, size / 2f - centerY * scale)
        Canvas(result).drawBitmap(source, null, target,
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return result
    }
}
