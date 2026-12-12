package io.hecate.auth.pcloud

import io.hecate.auth.settings.PreferencesUtil
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import io.hecate.auth.R
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.MasterCredential
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.sync.PCloudStore
import io.hecate.auth.sync.VaultSync
import io.hecate.auth.tasks.ProgressTaskUpdater
import io.hecate.auth.utils.AppUtil.getLimits
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Connects the open database to its pCloud file: saving merges the remote changes and uploads. Call from the
 * database tasks only, never from the main thread.
 */
object PCloudSync {

    private const val TAG = "PCloudSync"

    /** For each file, the remote revision the open database contains. */
    private val held = ConcurrentHashMap<Long, String>()

    /** For each file, the last remote revision [pull] failed on. */
    private val failed = ConcurrentHashMap<Long, String>()

    fun applies(uri: Uri?) =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && PCloudDocumentsProvider.isPCloud(uri)

    private fun fileId(uri: Uri): Long = DocumentsContract.getDocumentId(uri).drop(1).toLong()

    /** Reloading only drops unsaved changes: there are none to drop when every change is saved. */
    fun reloadUseless(context: Context, uri: Uri?) =
        applies(uri) && PreferencesUtil.isAutoSaveDatabaseEnabled(context)

    /** The database was just read from [uri]. */
    fun opened(context: Context, uri: Uri?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && uri != null && applies(uri)) {
            val id = fileId(uri)
            val base = PCloudDocumentsProvider.localCopy(context, id).base
            if (base.isNullOrEmpty()) held.remove(id) else held[id] = base
        }
    }

    /** Whether changes saved on the tablet still have to be uploaded. */
    fun pending(context: Context, uri: Uri?): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && uri != null && applies(uri)
                && PCloudDocumentsProvider.localCopy(context, fileId(uri)).dirty

    /** Saves [database] on the tablet and in pCloud. Throws only if it could not be saved on the tablet. */
    fun save(
        context: Context,
        database: ContextualDatabase,
        masterCredential: MasterCredential?,
        challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
        progressTaskUpdater: ProgressTaskUpdater?
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val id = fileId(database.fileUri!!)
        val copy = PCloudDocumentsProvider.localCopy(context, id)
        val export = exporter(context, database, masterCredential, challengeResponseRetriever)
        val access = PCloudTokenStore(context).load()
        val problem = if (access == null) {
            copy.write(export)
            context.getString(R.string.pcloud_signed_out)
        } else {
            val outcome = VaultSync(PCloudDocumentsProvider.followingStore(context, PCloudStore(access)), copy, id).save(
                held[id],
                merge = {
                    database.mergeData(
                        databaseToMergeStream = it.inputStream(),
                        databaseToMergeMasterCredential = null,
                        databaseToMergeChallengeResponseRetriever = challengeResponseRetriever,
                        limits = context.getLimits(),
                        progressTaskUpdater = progressTaskUpdater
                    )
                    database.wasReloaded = true
                },
                export = export
            )
            outcome.held?.let { held[id] = it }
            if (outcome.merged && outcome.problem == null) toast(context, context.getString(R.string.pcloud_merged))
            outcome.problem
        }
        finish(context, id, problem)
    }

    /**
     * Whether [pull] has something to do: the remote file changed, or changes saved here are not uploaded.
     * A revision which could not be merged or uploaded is not offered again. Uses the network.
     */
    fun changed(context: Context, database: ContextualDatabase): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !applies(database.fileUri)) return false
        return try {
            val id = fileId(database.fileUri!!)
            val access = PCloudTokenStore(context).load() ?: return false
            val remote = PCloudDocumentsProvider.followingStore(context, PCloudStore(access)).stat(id)
            val unsent = !database.isReadOnly && PCloudDocumentsProvider.localCopy(context, id).dirty
            remote.revision != failed[id] && (unsent || (remote.size > 1 && remote.revision != held[id]))
        } catch (e: Exception) {
            false
        }
    }

    /** Merges the remote changes in the open database. What it holds and did not save stays in it. */
    fun pull(
        context: Context,
        database: ContextualDatabase,
        challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
        progressTaskUpdater: ProgressTaskUpdater?
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val id = fileId(database.fileUri!!)
        val access = PCloudTokenStore(context).load() ?: return
        val store = PCloudDocumentsProvider.followingStore(context, PCloudStore(access))
        val copy = PCloudDocumentsProvider.localCopy(context, id)
        val remote = store.stat(id)
        val revision = remote.revision ?: return
        try {
            if (revision != held[id] && remote.size > 1) {
                val content = copy.download(store, revision)
                database.mergeData(
                    databaseToMergeStream = content.inputStream(),
                    databaseToMergeMasterCredential = null,
                    databaseToMergeChallengeResponseRetriever = challengeResponseRetriever,
                    limits = context.getLimits(),
                    progressTaskUpdater = progressTaskUpdater
                )
                database.wasReloaded = true
                held[id] = revision
                if (!copy.dirty) {
                    copy.accept(content, revision)
                    PCloudDocumentsProvider.updateSize(context, id, content.size.toLong())
                }
            }
            if (copy.dirty && !database.isReadOnly) {
                save(context, database, null, challengeResponseRetriever, progressTaskUpdater)
                if (copy.dirty) failed[id] = revision
            }
        } catch (e: Exception) {
            failed[id] = revision
            throw e
        }
    }

    /** Saves a copy of [database] in the new pCloud file at [uri]. The open database stays where it is. */
    fun saveCopy(
        context: Context,
        uri: Uri,
        database: ContextualDatabase,
        masterCredential: MasterCredential?,
        challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val id = fileId(uri)
        val access = PCloudTokenStore(context).load()
            ?: throw IOException(context.getString(R.string.pcloud_signed_out))
        val store = PCloudDocumentsProvider.followingStore(context, PCloudStore(access))
        val outcome = VaultSync(store, PCloudDocumentsProvider.localCopy(context, id), id)
            .fill(exporter(context, database, masterCredential, challengeResponseRetriever))
        finish(context, id, outcome.problem)
    }

    private fun exporter(
        context: Context,
        database: ContextualDatabase,
        masterCredential: MasterCredential?,
        challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    ): (File) -> Unit = { file ->
        database.saveData(
            cacheFile = File.createTempFile("db_", ".tmp", context.cacheDir),
            databaseOutputStream = { FileOutputStream(file) },
            masterCredential = masterCredential,
            challengeResponseRetriever = challengeResponseRetriever,
            limits = context.getLimits()
        )
    }

    private fun finish(context: Context, id: Long, problem: String?) {
        PCloudDocumentsProvider.updateSize(context, id, PCloudDocumentsProvider.localCopy(context, id).file.length())
        if (problem != null) {
            Log.w(TAG, "Not uploaded: $problem")
            toast(context, context.getString(R.string.pcloud_not_uploaded, problem))
        }
    }

    fun toast(context: Context, text: String) {
        val application = context.applicationContext
        Handler(Looper.getMainLooper()).post { Toast.makeText(application, text, Toast.LENGTH_LONG).show() }
    }
}
