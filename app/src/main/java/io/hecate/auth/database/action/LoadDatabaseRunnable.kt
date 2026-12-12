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
import io.hecate.auth.R
import io.hecate.auth.pcloud.PCloudSync
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.MainCredential
import io.hecate.auth.database.element.MasterCredential
import io.hecate.auth.database.exception.UnknownDatabaseLocationException
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.tasks.ProgressTaskUpdater
import io.hecate.auth.utils.AppUtil.getLimits
import io.hecate.auth.utils.getBinaryDir
import io.hecate.auth.utils.getUriInputStream

class LoadDatabaseRunnable(
    private val context: Context,
    private val mDatabase: ContextualDatabase,
    private val mDatabaseUri: Uri,
    private val mMainCredential: MainCredential,
    private val mChallengeResponseRetriever: (hardwareKey: HardwareKey, seed: ByteArray?) -> ByteArray,
    private val mReadonly: Boolean,
    private val mAllowUserVerification: Boolean,
    private val mFixDuplicateUUID: Boolean,
    private val progressTaskUpdater: ProgressTaskUpdater?
) : ActionRunnable() {

    private var masterCredential: MasterCredential? = null
    private val binaryDir = context.getBinaryDir()
    var afterLoadDatabase : ((Result) -> Unit)? = null

    override fun onActionRun() {
        try {
            val contentResolver = context.contentResolver
            val databaseStream = contentResolver.getUriInputStream(mDatabaseUri)
                ?: throw UnknownDatabaseLocationException()
            masterCredential = mMainCredential.toMasterCredential(contentResolver)
            mDatabase.apply {
                // Clear binaries before database loading
                clearAndClose(binaryDir)
                // Save database URI
                fileUri = mDatabaseUri
                loadData(
                    databaseStream = databaseStream,
                    masterCredential = masterCredential!!,
                    challengeResponseRetriever = mChallengeResponseRetriever,
                    readOnly = mReadonly,
                    allowUserVerification = mAllowUserVerification,
                    cacheDirectory = binaryDir,
                    limits = context.getLimits(),
                    fixDuplicateUUID = mFixDuplicateUUID,
                    progressTaskUpdater = progressTaskUpdater
                )
                indicateUpToDateData()
            }
        } catch (e: Exception) {
            setError(e)
        }

        if (!result.isSuccess) {
            mDatabase.clearAndClose(binaryDir)
        } else if (PCloudSync.applies(mDatabaseUri)) {
            syncOnUnlock()
        }
    }

    /** Uploads what was saved on the tablet only. The database stays open if that fails. */
    private fun syncOnUnlock() {
        try {
            PCloudSync.opened(context, mDatabaseUri)
            if (!mReadonly && PCloudSync.pending(context, mDatabaseUri)) {
                PCloudSync.save(context, mDatabase, null, mChallengeResponseRetriever, progressTaskUpdater)
            }
        } catch (e: Exception) {
            PCloudSync.toast(context, context.getString(R.string.pcloud_not_uploaded, e.message))
        }
    }

    override fun onFinishRun() {
        masterCredential?.clear()
        afterLoadDatabase?.invoke(result)
    }
}
