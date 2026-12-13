package io.hecate.auth.otp

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log

/** The picture a QR code was read from: it keeps the secret until it is deleted */
object ScannedPicture {

    private val TAG = ScannedPicture::class.java.name

    fun name(contentResolver: ContentResolver, uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "Unable to read the picture name", e)
        null
    }

    /** @return false if the provider of the picture did not delete it */
    fun delete(contentResolver: ContentResolver, uri: Uri): Boolean = try {
        DocumentsContract.deleteDocument(contentResolver, uri)
    } catch (e: Exception) {
        Log.w(TAG, "Unable to delete the picture", e)
        false
    }
}
