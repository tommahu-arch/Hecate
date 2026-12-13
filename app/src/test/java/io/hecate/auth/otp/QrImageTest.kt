package io.hecate.auth.otp

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrImageTest {

    private val uri = "otpauth://totp/Example:alice@example.com" +
            "?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example&algorithm=SHA256&digits=8&period=60"

    /** A QR code somewhere in a picture of the size of a screenshot */
    private fun screenshot(dark: Int, light: Int): IntArray {
        val width = 2960
        val pixels = IntArray(width * 1848) { light }
        val code = QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 320, 320)
        for (y in 0 until code.height)
            for (x in 0 until code.width)
                if (code[x, y]) pixels[(700 + y) * width + 1900 + x] = dark
        return pixels
    }

    @Test
    fun readsSmallCodeInScreenshot() {
        assertEquals(uri, QrImage.decode(screenshot(BLACK, WHITE), 2960, 1848))
    }

    @Test
    fun readsInvertedCode() {
        assertEquals(uri, QrImage.decode(screenshot(WHITE, BLACK), 2960, 1848))
    }

    @Test
    fun findsNothingInBlankPicture() {
        assertNull(QrImage.decode(IntArray(100 * 100) { WHITE }, 100, 100))
    }

    @Test
    fun readsCameraFrameWithPaddedRows() {
        val width = 1280
        val rowStride = 1344
        val frame = ByteArray(rowStride * 720) { -1 }
        val code = QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 320, 320)
        for (y in 0 until code.height)
            for (x in 0 until code.width)
                if (code[x, y]) frame[(200 + y) * rowStride + 500 + x] = 0
        assertEquals(uri, QrImage.decodeFrame(frame, rowStride, width, 720))
    }

    @Test
    fun folderPaths() {
        assertEquals("primary:DCIM/Screenshots",
            ScreenshotPicker.documentId("/storage/emulated/0/DCIM/Screenshots"))
        assertEquals("primary:Pictures", ScreenshotPicker.documentId("/sdcard/Pictures/"))
        assertEquals("primary:Pictures", ScreenshotPicker.documentId("Pictures"))
        assertEquals("primary:", ScreenshotPicker.documentId("/storage/emulated/0"))
        assertEquals("1A2B-3C4D:DCIM", ScreenshotPicker.documentId("/storage/1A2B-3C4D/DCIM"))
        assertNull(ScreenshotPicker.documentId("/data/data/other"))
        assertNull(ScreenshotPicker.documentId("/storage/emulated/01"))
        assertNull(ScreenshotPicker.documentId(" "))
    }

    @Test
    fun grantedFolderPaths() {
        for (path in listOf("/storage/emulated/0/DCIM/Screenshots", "/storage/1A2B-3C4D/DCIM",
                "/storage/emulated/0"))
            assertEquals(path, ScreenshotPicker.path(ScreenshotPicker.documentId(path)!!))
        assertNull(ScreenshotPicker.path("home:Documents"))
    }

    private companion object {
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
