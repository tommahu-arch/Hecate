package io.hecate.auth.otp

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer

/**
 * Reads a QR code from a picture, on the device and without the camera.
 * The text of the code holds an OTP secret: never log it.
 */
object QrImage {

    // Enough for a screenshot of the tablet, and bounds the memory taken by a larger picture
    private const val MAX_SIDE = 4096

    /** @return the text of the QR code found in the picture at [uri], null if there is none */
    fun read(contentResolver: ContentResolver, uri: Uri): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE)
            sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val width = bitmap.width
        val height = bitmap.height
        bitmap.recycle()
        return decode(pixels, width, height)
    }

    /** @return the text of the QR code in these ARGB [pixels], null if there is none */
    fun decode(pixels: IntArray, width: Int, height: Int): String? =
        decode(RGBLuminanceSource(width, height, pixels))

    /**
     * @return the text of the QR code in a camera frame, null if there is none.
     * [luminance] is its Y plane, with rows of [rowStride] bytes.
     */
    fun decodeFrame(luminance: ByteArray, rowStride: Int, width: Int, height: Int): String? =
        decode(PlanarYUVLuminanceSource(
            luminance, rowStride, height, 0, 0, width, height, false))

    private fun decode(source: LuminanceSource): String? {
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.ALSO_INVERTED to true // Pages in dark mode
        )
        for (binarizer in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            try {
                return MultiFormatReader().decode(BinaryBitmap(binarizer), hints).text
            } catch (_: NotFoundException) {
                // Try the next one
            }
        }
        return null
    }
}
