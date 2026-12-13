package io.hecate.auth.otp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import io.hecate.auth.settings.PreferencesUtil

/**
 * The screenshots folder, once the user has granted it through the system dialog,
 * to list its pictures without any storage permission.
 */
object ScreenshotFolder {

    private val TAG = ScreenshotFolder::class.java.name

    private const val AUTHORITY = "com.android.externalstorage.documents"
    private const val GRANT = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    data class Picture(val uri: Uri, val name: String, val lastModified: Long)

    /** Folder of the settings, to start the system dialog there */
    fun settingUri(context: Context): Uri? =
        ScreenshotPicker.documentId(PreferencesUtil.getScreenshotsFolder(context))?.let {
            DocumentsContract.buildDocumentUri(AUTHORITY, it)
        }

    /** @return the granted folder if it is still the one of the settings */
    fun granted(context: Context): Uri? {
        val tree = PreferencesUtil.getScreenshotsTree(context) ?: return null
        val wanted = ScreenshotPicker.documentId(PreferencesUtil.getScreenshotsFolder(context))
        return tree.takeIf {
            DocumentsContract.getTreeDocumentId(it) == wanted
                    && context.contentResolver.persistedUriPermissions.any { permission ->
                permission.uri == it && permission.isReadPermission
            }
        }
    }

    /**
     * Keep the access to [tree], which becomes the folder of the settings.
     * @return false if it is not a folder of the device storage
     */
    fun keep(context: Context, tree: Uri): Boolean {
        if (tree.authority != AUTHORITY) return false
        val path = ScreenshotPicker.path(DocumentsContract.getTreeDocumentId(tree)) ?: return false
        val previous = PreferencesUtil.getScreenshotsTree(context)
        context.contentResolver.takePersistableUriPermission(tree, GRANT)
        PreferencesUtil.setScreenshotsTree(context, tree, path)
        // Do not keep the access to a folder which is no longer used
        if (previous != null && previous != tree) {
            try {
                context.contentResolver.releasePersistableUriPermission(previous, GRANT)
            } catch (e: SecurityException) {
                Log.w(TAG, "No access to release", e)
            }
        }
        return true
    }

    /** Pictures of the granted [tree], the most recent first */
    fun pictures(context: Context, tree: Uri, limit: Int): List<Picture> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val pictures = mutableListOf<Picture>()
        context.contentResolver.query(children, columns, null, null, null)?.use {
            while (it.moveToNext()) {
                if (it.getString(2)?.startsWith("image/") != true) continue
                pictures.add(Picture(
                    DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)),
                    it.getString(1) ?: "",
                    it.getLong(3)))
            }
        }
        // The provider ignores a sort order in the query
        return pictures.sortedByDescending { it.lastModified }.take(limit)
    }
}
