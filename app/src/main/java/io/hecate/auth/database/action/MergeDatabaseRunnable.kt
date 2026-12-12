/*
 * Copyright 2021 Jeremy Jamet / Kunzisoft.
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

import io.hecate.auth.pcloud.PCloudSync
import android.content.Context
import android.net.Uri
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.MainCredential
import io.hecate.auth.database.element.MasterCredential
import io.hecate.auth.database.exception.UnknownDatabaseLocationException
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.tasks.ProgressTaskUpdater
import io.hecate.auth.utils.AppUtil.getLimits
import io.hecate.auth.utils.getUriInputStream

class MergeDatabaseRunnable(
    context: Context,
    private val mDatabaseToMergeUri: Uri?,
    private val mDatabaseToMergeMainCredential: MainCredential?,
    private val mDatabaseToMergeChallengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    database: ContextualDatabase,
    save: Boolean,
    challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    progressTaskUpdater: ProgressTaskUpdater?
) : SaveDatabaseRunnable(
    context,
    database,
    save,
    mainCredential = null,
    challengeResponseRetriever,
    progressTaskUpdater = progressTaskUpdater
) {

    private var mergeMasterCredential: MasterCredential? = null

    override fun onActionRun() {
        // A pCloud vault merged with its own file: only upload if something is waiting
        if (mDatabaseToMergeUri == null && PCloudSync.applies(database.fileUri)) {
            try {
                PCloudSync.pull(context, database, cachingRetriever, progressTaskUpdater)
            } catch (e: Exception) {
                setError(e)
            }
            return
        }
        try {
            val contentResolver = context.contentResolver
            val mergeStream = contentResolver.getUriInputStream(
                mDatabaseToMergeUri ?: database.fileUri
            ) ?: throw UnknownDatabaseLocationException()
            mergeMasterCredential = mDatabaseToMergeMainCredential?.toMasterCredential(contentResolver)
            database.apply {
                mergeData(
                    databaseToMergeStream = mergeStream,
                    databaseToMergeMasterCredential = mergeMasterCredential,
                    databaseToMergeChallengeResponseRetriever = mDatabaseToMergeChallengeResponseRetriever,
                    limits = context.getLimits(),
                    progressTaskUpdater = progressTaskUpdater
                )
                wasReloaded = true
            }
        } catch (e: Exception) {
            setError(e)
        }
        // Save the database
        super.onActionRun()
    }

    override fun onFinishRun() {
        mergeMasterCredential?.clear()
        super.onFinishRun()
    }
}
