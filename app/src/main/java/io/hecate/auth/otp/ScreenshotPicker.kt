package io.hecate.auth.otp

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts
import io.hecate.auth.settings.PreferencesUtil

/**
 * System file picker opened in the screenshots folder of the settings.
 * The app gets the chosen picture only, so it needs no storage permission.
 */
class ScreenshotPicker : ActivityResultContracts.OpenDocument() {

    override fun createIntent(context: Context, input: Array<String>): Intent {
        return super.createIntent(context, input).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            val documentId = documentId(PreferencesUtil.getScreenshotsFolder(context))
            if (documentId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", documentId))
            }
        }
    }

    companion object {
        private val INTERNAL = Regex("^/(?:storage/emulated/0|sdcard)(?=/|$)")
        private val CARD = Regex("^/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})(?=/|$)")

        /** Path of the folder with this id of the system storage provider */
        fun path(documentId: String): String? {
            val volume = documentId.substringBefore(':', "")
            val root = when {
                volume == "primary" -> "/storage/emulated/0"
                Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}").matches(volume) -> "/storage/$volume"
                else -> return null
            }
            val folder = documentId.substringAfter(':')
            return if (folder.isEmpty()) root else "$root/$folder"
        }

        /**
         * Id of the folder at [path] for the system storage provider.
         * A relative path is in the internal storage. Null if the path is elsewhere.
         */
        fun documentId(path: String): String? {
            val trimmed = path.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            if (!trimmed.startsWith("/")) return "primary:$trimmed"
            INTERNAL.find(trimmed)?.let {
                return "primary:" + trimmed.substring(it.range.last + 1).trimStart('/')
            }
            CARD.find(trimmed)?.let {
                return it.groupValues[1] + ":" + trimmed.substring(it.range.last + 1).trimStart('/')
            }
            return null
        }
    }
}
