package io.hecate.auth.favicon

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.icon.IconImageCustom
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.max

object FaviconIcons {

    private const val MAX_SOURCE_DIMENSION = 1024
    private const val MAX_ICON_DIMENSION = 128

    /**
     * The downloaded bytes as a small PNG, null if they are not a reasonably sized image
     */
    fun toPng(bytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..MAX_SOURCE_DIMENSION || bounds.outHeight !in 1..MAX_SOURCE_DIMENSION)
            return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val largest = max(bitmap.width, bitmap.height)
        val resized = if (largest <= MAX_ICON_DIMENSION) bitmap else bitmap.scale(
            max(1, bitmap.width * MAX_ICON_DIMENSION / largest),
            max(1, bitmap.height * MAX_ICON_DIMENSION / largest)
        )
        return ByteArrayOutputStream().also {
            resized.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
    }

    /**
     * Put [images] in the database as custom icons, sharing one icon between identical images.
     * Returns the icon of each key.
     */
    fun <K> addToDatabase(database: ContextualDatabase, images: Map<K, ByteArray>): Map<K, IconImageCustom> {
        val byContent = HashMap<ByteBuffer, IconImageCustom>()
        database.doForEachCustomIcons { icon, binary ->
            runCatching {
                binary.getUnGzipInputDataStream(database.binaryCache).use { it.readBytes() }
            }.getOrNull()?.let { byContent[ByteBuffer.wrap(it)] = icon }
        }
        val icons = LinkedHashMap<K, IconImageCustom>()
        images.forEach { (key, png) ->
            val content = ByteBuffer.wrap(png)
            val icon = byContent[content] ?: run {
                var added: IconImageCustom? = null
                database.buildNewCustomIcon { customIcon, binary ->
                    if (customIcon != null && binary != null) {
                        binary.getGzipOutputDataStream(database.binaryCache).use { it.write(png) }
                        added = customIcon
                    }
                }
                added?.also { byContent[content] = it }
            }
            icon?.let { icons[key] = it }
        }
        return icons
    }
}
