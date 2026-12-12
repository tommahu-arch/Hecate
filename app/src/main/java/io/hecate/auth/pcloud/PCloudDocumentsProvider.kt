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
import io.hecate.auth.sync.FollowingStore
import io.hecate.auth.sync.Link
import io.hecate.auth.sync.Links
import io.hecate.auth.sync.RemoteStore
import io.hecate.auth.sync.LocalCopy
import io.hecate.auth.sync.PCloudStore
import io.hecate.auth.sync.RemoteEntry
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * The Hecate folder of pCloud, in the system file picker. Read only through this provider: the app saves an open
 * database with [PCloudSync], which can merge the remote changes first.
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
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE)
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

    /**
     * Makes a placeholder for a new vault, filled when the database is first saved. Key file names are refused,
     * ".kdbx" is added to other names which lack it, and an existing file is never replaced.
     */
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        if (mimeType == Document.MIME_TYPE_DIR
            || KEY_FILE_EXTENSIONS.any { displayName.endsWith(it, ignoreCase = true) }) {
            throw FileNotFoundException("Only vaults can be created in pCloud")
        }
        val entry = online { store ->
            val folder = if (parentDocumentId == ROOT_ID) vaultFolder(store) else parse(parentDocumentId)
            val names = store.list(folder).map { it.name.lowercase() }.toSet()
            val base = if (displayName.endsWith(".kdbx", ignoreCase = true))
                displayName.dropLast(".kdbx".length) else displayName
            var name = "$base.kdbx"
            var number = 1
            while (name.lowercase() in names) name = "$base (${number++}).kdbx"
            // One byte: pCloud never answers an empty upload
            store.put(folder, name, ByteArray(1))
        }
        remember(entry)
        return documentId(entry)
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("pCloud files are only written by saving an open database")
        val id = parse(documentId)
        val copy = localCopy(requireContext(), id)
        val file = online { copy.refresh(followingStore(requireContext(), it)) }
        if (copy.stale) {
            PCloudSync.toast(requireContext(), requireContext().getString(R.string.pcloud_offline_copy, copy.problem))
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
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
            .add(Document.COLUMN_FLAGS, if (folder) Document.FLAG_DIR_SUPPORTS_CREATE else 0)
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
        private val KEY_FILE_EXTENSIONS = listOf(".key", ".keyx")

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

        // Not in noBackupFilesDir: the app empties that one each time a database is closed. Backup is off.
        private fun directory(context: Context) = File(context.filesDir, "pcloud")

        /** Tells the file picker that the sign in state changed. */
        fun rootsChanged(context: Context) {
            context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(AUTHORITY), null)
        }

        fun localCopy(context: Context, fileId: Long) = LocalCopy(directory(context), fileId)

        /** For the file of a document: it stays the same one even if another program replaces it. */
        fun followingStore(context: Context, store: RemoteStore): RemoteStore {
            val preferences = context.getSharedPreferences("pcloud_links", Context.MODE_PRIVATE)
            return FollowingStore(store, object : Links {
                override fun get(key: Long): Link? {
                    val parts = preferences.getString(key.toString(), null)?.split('/', limit = 3)
                        ?: return null
                    return Link(parts[0].toLong(), parts[1].toLong(), parts[2])
                }

                override fun set(key: Long, link: Link) {
                    preferences.edit { putString(key.toString(), "${link.fileId}/${link.parentId}/${link.name}") }
                }
            })
        }

        fun updateSize(context: Context, fileId: Long, size: Long) {
            val preferences = metadata(context)
            val parts = preferences.getString(fileId.toString(), null)?.split('/', limit = 3)
            if (parts?.size == 3) {
                preferences.edit { putString(fileId.toString(), "${parts[0]}/$size/${parts[2]}") }
            }
        }

        /** Removes what was kept from the account, except changes not uploaded yet. */
        fun forget(context: Context) {
            val files = directory(context).listFiles().orEmpty()
            val unsent = files.mapNotNull { it.name.toLongOrNull() }
                .filter { localCopy(context, it).dirty }
                .map { it.toString() }
            files.filterNot { it.name.substringBefore('.') in unsent }.forEach { it.delete() }
            if (unsent.isEmpty()) metadata(context).edit { clear() }
        }
    }
}
