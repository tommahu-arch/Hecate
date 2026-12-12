/*
 * Copyright 2025 Jeremy Jamet / Kunzisoft.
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
package io.hecate.auth.credentialprovider.viewmodel

import android.app.Activity.RESULT_CANCELED
import android.app.Activity.RESULT_OK
import android.app.Application
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.activity.result.ActivityResult
import androidx.annotation.RequiresApi
import androidx.credentials.CreatePasswordResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.PasswordCredential
import androidx.credentials.provider.PendingIntentHandler
import androidx.lifecycle.viewModelScope
import io.hecate.auth.credentialprovider.EntrySelectionHelper.removeInfo
import io.hecate.auth.credentialprovider.EntrySelectionHelper.removeNodeId
import io.hecate.auth.credentialprovider.EntrySelectionHelper.retrieveNodeId
import io.hecate.auth.credentialprovider.EntrySelectionHelper.retrieveSearchInfo
import io.hecate.auth.credentialprovider.SpecialMode
import io.hecate.auth.credentialprovider.TypeMode
import io.hecate.auth.credentialprovider.passkey.util.PassHelper.checkSecurity
import io.hecate.auth.credentialprovider.passkey.util.PasswordHelper.removePasswordInfo
import io.hecate.auth.credentialprovider.passkey.util.PasswordHelper.retrievePasswordCreationRequestParameters
import io.hecate.auth.credentialprovider.passkey.util.PasswordHelper.retrievePasswordInfo
import io.hecate.auth.credentialprovider.passkey.util.PasswordHelper.retrievePasswordUsageRequestParameters
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.exception.AppOriginSignatureMismatchException
import io.hecate.auth.database.helper.SearchHelper
import io.hecate.auth.model.AppOrigin
import io.hecate.auth.model.PasswordInfo
import io.hecate.auth.model.RegisterInfo
import io.hecate.auth.model.SearchInfo
import io.hecate.auth.settings.PreferencesUtil
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InvalidObjectException

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasswordLauncherViewModel(application: Application): CredentialLauncherViewModel(application) {

    // To check registration
    private var mPasswordInfo: PasswordInfo? = null

    // To check usage
    private var mAppOrigin: AppOrigin? = null

    private var mLockDatabaseAfterSelection: Boolean = false

    fun initialize() {
        mLockDatabaseAfterSelection = PreferencesUtil.isPasskeyCloseDatabaseEnable(getApplication())
    }

    override fun launchActionIfNeeded(
        intent: Intent,
        specialMode: SpecialMode,
        database: ContextualDatabase?
    ) {
        // Launch with database when a nodeId is present
        if ((database != null && database.loaded) || intent.retrieveNodeId() == null) {
            super.launchActionIfNeeded(intent, specialMode, database)
        }
    }

    override suspend fun launchAction(
        intent: Intent,
        specialMode: SpecialMode,
        database: ContextualDatabase?
    ) {
        val searchInfo = intent.retrieveSearchInfo() ?: SearchInfo()
        val nodeId = intent.retrieveNodeId()
        intent.removeInfo()
        intent.removeNodeId()
        checkSecurity(intent, nodeId)
        when (specialMode) {
            SpecialMode.SELECTION -> {
                launchSelection(
                    intent = intent,
                    database = database,
                    nodeId = nodeId,
                    searchInfo = searchInfo
                )
            }
            SpecialMode.REGISTRATION -> {
                launchRegistration(
                    intent = intent,
                    database = database,
                    searchInfo = searchInfo
                )
            }
            else -> {
                throw InvalidObjectException("Passkey launch mode not supported")
            }
        }
    }

    // -------------
    //  Selection
    // -------------

    private suspend fun launchSelection(
        intent: Intent,
        database: ContextualDatabase?,
        nodeId: EntryId?,
        searchInfo: SearchInfo
    ) {
        withContext(Dispatchers.IO) {
            Log.d(TAG, "Launch password selection")
            retrievePasswordUsageRequestParameters(
                intent = intent,
                context = getApplication()
            ) { appOrigin ->
                mAppOrigin = appOrigin
                nodeId?.let { nodeId ->
                    selectPasswordAndSetResult(database, nodeId)
                } ?: run {
                    SearchHelper.checkAutoSearchInfo(
                        context = getApplication(),
                        database = database,
                        searchInfo = searchInfo,
                        onItemsFound = { _, _ ->
                            Log.w(
                                TAG, "Password found for auto selection, should not append," +
                                        "use PasswordProviderService instead"
                            )
                            cancelResult()
                        },
                        onItemNotFound = { openedDatabase ->
                            Log.d(
                                TAG, "No password found for selection," +
                                        "launch manual selection in opened database"
                            )
                            mCredentialUiState.value =
                                CredentialState.LaunchGroupActivityForSelection(
                                    database = openedDatabase,
                                    searchInfo = searchInfo,
                                    typeMode = TypeMode.PASSWORD
                                )
                        },
                        onDatabaseClosed = {
                            Log.d(TAG, "Manual password selection in closed database")
                            mCredentialUiState.value =
                                CredentialState.LaunchFileDatabaseSelectActivityForSelection(
                                    searchInfo = searchInfo,
                                    typeMode = TypeMode.PASSWORD
                                )
                        }
                    )
                }
            }
        }
    }

    private suspend fun selectPasswordAndSetResult(
        passwordInfo: PasswordInfo
    ) {
        withContext(Dispatchers.IO) {
            // Check AppOrigin
            val origin = passwordInfo.appOrigin
            // TODO Change
            if (origin != null && origin.containsAndroidOriginSignature()) {
                if (mAppOrigin == null || origin.isTheSameOriginThan(mAppOrigin).not())
                    throw AppOriginSignatureMismatchException()
            }
            val passwordCredential = PasswordCredential(
                id = passwordInfo.username,
                password = String(passwordInfo.password)
            )
            // Build the response
            val result = Intent()
            PendingIntentHandler.setGetCredentialResponse(
                result,
                GetCredentialResponse(passwordCredential)
            )
            withContext(Dispatchers.Main) {
                setResult(result, lockDatabase = mLockDatabaseAfterSelection)
            }
        }
    }

    private suspend fun selectPasswordAndSetResult(
        database: ContextualDatabase?,
        nodeId: EntryId
    ) {
        // To get the password from the database
        val entry = database
            ?.getEntryInfoById(nodeId)
            ?: throw IOException(
                "No entry with nodeId $nodeId found"
            )
        selectPasswordAndSetResult(
            passwordInfo = PasswordInfo(
                username = entry.username,
                password = entry.password,
                appOrigin = entry.appOrigin
            )
        )
    }

    override fun manageSelectionResult(
        database: ContextualDatabase,
        activityResult: ActivityResult
    ) {
        super.manageSelectionResult(database, activityResult)
        val intent = activityResult.data
        viewModelScope.launch(CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unable to create selection response for password", e)
            showError(e)
        }) {
            // Build a new formatted response from the selection response
            when (activityResult.resultCode) {
                RESULT_OK -> {
                    withContext(Dispatchers.IO) {
                        Log.d(TAG, "Password selection result")
                        if (intent == null)
                            throw IOException("Intent is null")
                        val passwordInfo = intent.retrievePasswordInfo()
                            ?: throw IOException("Password info is null")
                        intent.removePasswordInfo()
                        selectPasswordAndSetResult(passwordInfo)
                    }
                }
                RESULT_CANCELED -> {
                    withContext(Dispatchers.Main) {
                        cancelResult()
                    }
                }
            }
        }
    }

    // -------------
    //  Registration
    // -------------

    private suspend fun launchRegistration(
        intent: Intent,
        database: ContextualDatabase?,
        searchInfo: SearchInfo
    ) {
        withContext(Dispatchers.IO) {
            Log.d(TAG, "Launch password registration")
            retrievePasswordCreationRequestParameters(
                intent = intent,
                context = getApplication()
            ) { passwordInfo ->
                    // Save the requested parameters
                    mPasswordInfo = passwordInfo
                    // Manage the password info and create a register info
                    val registerInfo = RegisterInfo(
                        searchInfo = searchInfo,
                        username = passwordInfo.username,
                        password = passwordInfo.password,
                        appOrigin = passwordInfo.appOrigin
                    )
                SearchHelper.checkAutoSearchInfo(
                    context = getApplication(),
                    database = database,
                    searchInfo = searchInfo,
                    onItemsFound = { openedDatabase, _ ->
                        Log.w(
                            TAG, "Password found for registration, " +
                                    "but launch manual registration for a new entry"
                        )
                        mCredentialUiState.value =
                            CredentialState.LaunchGroupActivityForRegistration(
                                database = openedDatabase,
                                registerInfo = registerInfo,
                                typeMode = TypeMode.PASSWORD
                            )
                    },
                    onItemNotFound = { openedDatabase ->
                        Log.d(TAG, "Launch new manual registration in opened database")
                        mCredentialUiState.value =
                            CredentialState.LaunchGroupActivityForRegistration(
                                database = openedDatabase,
                                registerInfo = registerInfo,
                                typeMode = TypeMode.PASSWORD
                            )
                    },
                    onDatabaseClosed = {
                        Log.d(TAG, "Manual password registration in closed database")
                        mCredentialUiState.value =
                            CredentialState.LaunchFileDatabaseSelectActivityForRegistration(
                                registerInfo = registerInfo,
                                typeMode = TypeMode.PASSWORD
                            )
                    }
                )
            }
        }
    }

    override fun manageRegistrationResult(activityResult: ActivityResult) {
        val intent = activityResult.data
        viewModelScope.launch(CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Unable to create registration response for password", e)
            showError(e)
        }) {
            // Build a new formatted response from the creation response
            when (activityResult.resultCode) {
                RESULT_OK -> {
                    withContext(Dispatchers.IO) {
                        Log.d(TAG, "Password registration result")
                        val passwordInfo = intent?.retrievePasswordInfo()
                        intent?.removePasswordInfo()
                        val responseIntent = Intent()
                        // If registered password info is the same as the one we want to validate,
                        if (mPasswordInfo == passwordInfo) {
                            PendingIntentHandler.setCreateCredentialResponse(
                                intent = responseIntent,
                                response = CreatePasswordResponse()
                            )
                        } else {
                            throw SecurityException("Password was modified before registration")
                        }
                        withContext(Dispatchers.Main) {
                            setResult(responseIntent)
                        }
                    }
                }
                RESULT_CANCELED -> {
                    withContext(Dispatchers.Main) {
                        cancelResult()
                    }
                }
            }
        }
    }

    companion object {
        private val TAG = PasswordLauncherViewModel::class.java.name
    }
}