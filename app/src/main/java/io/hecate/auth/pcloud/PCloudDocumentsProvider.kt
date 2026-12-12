package io.hecate.auth.pcloud

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import io.hecate.auth.BuildConfig
import io.hecate.auth.R
import io.hecate.auth.sync.LocalCopy
import io.hecate.auth.sync.PCloudStore
import io.hecate.auth.sync.RemoteEntry
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * The Hecate folder of pCloud, in the system file picker. Read only for now.
 * Document ids carry the pCloud id, so a file renamed or moved elsewhere keeps its reference.
 */
@RequiresApi(Build.VERSION_CODES.N)
class PCloudDocumentsProvider : DocumentsProvider() {

    private val network = Executors.newSingleThreadExecutor()

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        if (PCloudTokenStore(requireContext()).load() != null) {
            cursor.newRow()
                .add(Root.COLUMN_ROOT_ID, ROOT_ID)
                .add(Root.COLUMN_DOCUMENT_ID, ROOT_ID)
                .add(Root.COLUMN_TITLE, requireContext().getString(R.string.pcloud))
                .add(Root.COLUMN_SUMMARY, requireContext().getString(R.string.app_name))
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                .add(Root.COLUMN_FLAGS, 0)
        }
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        if (documentId == ROOT_ID) {
            add(cursor, ROOT_ID, requireContext().getString(R.string.pcloud), true, 0)
        } else {
            val id = parse(documentId)
            // May be called on the main thread: the network is only used when nothing is remembered
            val entry = recall(id) ?: online { it.stat(id) }.also { remember(it) }
            add(cursor, documentId, entry.name, entry.isFolder, entry.size)
        }
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        val entries = online { store ->
            store.list(
                if (parentDocumentId == ROOT_ID) vaultFolder(store)
                else parse(parentDocumentId)
            )
        }
        entries.forEach {
            remember(it)
            add(cursor, documentId(it), it.name, it.isFolder, it.size)
        }
        return cursor
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("pCloud files are read only for now")
        val id = parse(documentId)
        val copy = online { LocalCopy(it, directory(requireContext())).refresh(id) }
        return ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Runs [block] on a thread where the network is allowed, whoever the caller is. */
    private fun <T> online(block: (PCloudStore) -> T): T {
        val access = PCloudTokenStore(requireContext()).load()
            ?: throw FileNotFoundException("Sign in to pCloud first")
        return try {
            network.submit<T> { block(PCloudStore(access)) }.get()
        } catch (e: ExecutionException) {
            throw FileNotFoundException(e.cause?.message)
        }
    }

    private fun add(cursor: MatrixCursor, documentId: String, name: String, folder: Boolean, size: Long) {
        cursor.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, documentId)
            .add(Document.COLUMN_DISPLAY_NAME, name)
            .add(Document.COLUMN_MIME_TYPE, if (folder) Document.MIME_TYPE_DIR else "application/octet-stream")
            .add(Document.COLUMN_SIZE, size)
            .add(Document.COLUMN_FLAGS, 0)
    }

    private fun documentId(entry: RemoteEntry) = (if (entry.isFolder) "d" else "f") + entry.id

    private fun parse(documentId: String): Long =
        documentId.drop(1).toLongOrNull() ?: throw FileNotFoundException("Unknown document")

    private fun remember(entry: RemoteEntry) {
        metadata(requireContext()).edit {
            putString(entry.id.toString(), "${if (entry.isFolder) 1 else 0}/${entry.size}/${entry.name}")
        }
    }

    private fun recall(id: Long): RemoteEntry? {
        val parts = metadata(requireContext()).getString(id.toString(), null)?.split('/', limit = 3)
        return if (parts?.size == 3)
            RemoteEntry(id, parts[2], parts[0] == "1", parts[1].toLongOrNull() ?: 0)
        else null
    }

    companion object {
        const val AUTHORITY = BuildConfig.APPLICATION_ID + ".pcloud"
        private const val ROOT_ID = "root"
        private const val FOLDER_NAME = "Hecate"

        private val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY, Root.COLUMN_ICON, Root.COLUMN_FLAGS
        )
        private val DOCUMENT_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS
        )

        /** The id of the folder holding the vaults, created if missing. */
        fun vaultFolder(store: PCloudStore): Long {
            // Temporary, while we borrow Epicormick's pCloud app: a test vault may sit in Epicormick/Hecate
            val borrowed = store.list(0).firstOrNull { it.isFolder && it.name == "Epicormick" }
                ?.let { parent -> store.list(parent.id).firstOrNull { it.isFolder && it.name == FOLDER_NAME } }
            if (borrowed != null && store.list(borrowed.id).isNotEmpty()) return borrowed.id
            return store.folder(0, FOLDER_NAME).id
        }

        fun isPCloud(uri: Uri?) = uri?.authority == AUTHORITY

        private fun metadata(context: Context) =
            context.getSharedPreferences("pcloud_files", Context.MODE_PRIVATE)

        private fun directory(context: Context) = File(context.noBackupFilesDir, "pcloud")

        /** Tells the file picker that the sign in state changed. */
        fun rootsChanged(context: Context) {
            context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(AUTHORITY), null)
        }

        /** Removes everything kept from the account. */
        fun forget(context: Context) {
            directory(context).deleteRecursively()
            metadata(context).edit { clear() }
        }
    }
}
