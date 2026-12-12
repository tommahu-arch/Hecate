package io.hecate.auth.keyfile

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.concurrent.thread

/** Gives the kept key files to the app itself (not exported), so that they are read like any other. */
class KeyFileProvider : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context
        if (context == null || mode != "r" || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            throw FileNotFoundException()
        }
        val data = try {
            KeyFileStore.read(context, uri)
        } catch (e: Exception) {
            throw FileNotFoundException("The kept key file cannot be read")
        }
        val (read, write) = ParcelFileDescriptor.createReliablePipe()
        thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(data) }
            } catch (_: IOException) {
                // The reader has gone
            } finally {
                data.fill(0)
            }
        }
        return read
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME)
        return MatrixCursor(columns).apply {
            addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) uri.lastPathSegment else null })
        }
    }

    override fun getType(uri: Uri) = "application/octet-stream"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
