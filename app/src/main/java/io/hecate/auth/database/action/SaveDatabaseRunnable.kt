/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 *     
 * This file is part of KeePassDX.
 *
 *  KeePassDX is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  KeePassDX is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with KeePassDX.  If not, see <http://www.gnu.org/licenses/>.
 *
 */
package io.hecate.auth.database.action

import android.content.Context
import android.net.Uri
import io.hecate.auth.pcloud.PCloudSync
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.MainCredential
import io.hecate.auth.database.element.MasterCredential
import io.hecate.auth.database.exception.DatabaseException
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.tasks.ProgressTaskUpdater
import io.hecate.auth.utils.AppUtil.getLimits
import io.hecate.auth.utils.clear
import io.hecate.auth.utils.getUriOutputStream
import java.io.File
import java.io.IOException

open class SaveDatabaseRunnable(
    protected var context: Context,
    protected var database: ContextualDatabase,
    private var save: Boolean,
    private var mainCredential: MainCredential?, // If null, uses composite Key
    protected var challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    private var databaseCopyUri: Uri? = null,
    private var dataModified: Boolean = !save,
    protected var progressTaskUpdater: ProgressTaskUpdater? = null
) : ActionRunnable() {

    private var mMasterCredential: MasterCredential? = null
    var afterSaveDatabase: ((Result) -> Unit)? = null

    private var cachedHardwareResponse: ByteArray? = null
    protected val cachingRetriever: (HardwareKey, ByteArray?) -> ByteArray = { hardwareKey, seed ->
        cachedHardwareResponse ?: challengeResponseRetriever(hardwareKey, seed).also {
            cachedHardwareResponse = it
        }
    }

    override fun onStartRun() {}

    override fun onActionRun() {
        database.checkVersion()
        // Save database in all cases if it's a copy
        if ((databaseCopyUri != null || save) && result.isSuccess) {
            try {
                val contentResolver = context.contentResolver
                mMasterCredential = mainCredential?.toMasterCredential(contentResolver)
                if (databaseCopyUri == null && PCloudSync.applies(database.fileUri)) {
                    PCloudSync.save(context, database, mMasterCredential, cachingRetriever, progressTaskUpdater)
                } else if (databaseCopyUri != null && PCloudSync.applies(databaseCopyUri)) {
                    PCloudSync.saveCopy(context, databaseCopyUri!!, database, mMasterCredential, cachingRetriever)
                } else {
                    // Build temp database file to avoid file corruption if error
                    database.saveData(
                        cacheFile = File.createTempFile("db_", ".tmp", context.cacheDir),
                        databaseOutputStream = {
                            contentResolver.getUriOutputStream(databaseCopyUri ?: database.fileUri)
                        },
                        masterCredential = mMasterCredential,
                        challengeResponseRetriever = cachingRetriever,
                        limits = context.getLimits()
                    )
                }
                // Indicate data was saved only if it's not a new location
                if (databaseCopyUri == null) {
                    database.indicateUpToDateData()
                }
            } catch (e: DatabaseException) {
                setError(e)
            } catch (e: IOException) {
                setError(e)
            }
        } else if (dataModified) {
            database.indicateNotSavedData()
        }
    }

    override fun onFinishRun() {
        // Need to call super.onFinishRun() in child class
        mMasterCredential?.clear()
        cachedHardwareResponse?.clear()
        afterSaveDatabase?.invoke(result)
    }
}
