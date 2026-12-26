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
package io.hecate.auth.activities

import io.hecate.auth.activities.helpers.ExternalFileHelper.openFile
import io.hecate.auth.keyfile.KeptKeyFiles
import java.io.IOException
import io.hecate.auth.utils.UriUtil.getDocumentFile
import io.hecate.auth.utils.isForbiddenKeyFileLocation
import io.hecate.auth.keyfile.KeyFileStore
import io.hecate.auth.biometric.QuickUnlockPolicy
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.biometric.BiometricManager
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.isVisible
import androidx.fragment.app.commit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import io.hecate.auth.R
import io.hecate.auth.activities.helpers.ExternalFileHelper
import io.hecate.auth.activities.helpers.ExternalFileHelper.registerOpenFile
import io.hecate.auth.activities.helpers.ExternalFileHelper.setOpenFileClickListener
import io.hecate.auth.activities.legacy.DatabaseModeActivity
import io.hecate.auth.app.database.FileDatabaseHistoryAction
import io.hecate.auth.biometric.DeviceUnlockFragment
import io.hecate.auth.biometric.DeviceUnlockManager
import io.hecate.auth.biometric.deviceUnlockError
import io.hecate.auth.credentialprovider.EntrySelectionHelper
import io.hecate.auth.credentialprovider.SpecialMode
import io.hecate.auth.credentialprovider.TypeMode
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.MainCredential
import io.hecate.auth.database.element.Database.Companion.DEFAULT_PASSWORD_ENCODING
import io.hecate.auth.database.exception.DuplicateUuidDatabaseException
import io.hecate.auth.database.exception.FileNotFoundDatabaseException
import io.hecate.auth.education.PasswordActivityEducation
import io.hecate.auth.hardware.HardwareKey
import io.hecate.auth.model.CipherDecryptDatabase
import io.hecate.auth.model.CipherEncryptDatabase
import io.hecate.auth.model.CredentialStorage
import io.hecate.auth.model.DatabaseFile
import io.hecate.auth.model.RegisterInfo
import io.hecate.auth.model.SearchInfo
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_LOAD_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.CIPHER_DATABASE_KEY
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.DATABASE_URI_KEY
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.MAIN_CREDENTIAL_KEY
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.READ_ONLY_KEY
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.USER_VERIFICATION_KEY
import io.hecate.auth.settings.AppearanceSettingsActivity
import io.hecate.auth.settings.DeviceUnlockSettingsActivity
import io.hecate.auth.settings.PreferencesUtil
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.utils.BACK_PREVIOUS_KEYBOARD_ACTION
import io.hecate.auth.utils.MenuUtil
import io.hecate.auth.utils.UriUtil.getUri
import io.hecate.auth.utils.getParcelableCompat
import io.hecate.auth.utils.getParcelableExtraCompat
import io.hecate.auth.view.MainCredentialView
import io.hecate.auth.view.asError
import io.hecate.auth.viewmodels.DeviceUnlockViewModel
import io.hecate.auth.viewmodels.MainCredentialViewModel
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.CharBuffer


class MainCredentialActivity : DatabaseModeActivity() {

    // Views
    private var toolbar: Toolbar? = null
    private var filenameView: TextView? = null
    private var logotypeButton: View? = null
    private var deviceUnlockButton: View? = null
    private lateinit var mainCredentialView: MainCredentialView
    private var confirmButtonView: Button? = null
    private var infoContainerView: ViewGroup? = null
    private lateinit var coordinatorLayout: CoordinatorLayout
    private var deviceUnlockFragment: DeviceUnlockFragment? = null

    private val mMainCredentialViewModel: MainCredentialViewModel by viewModels()
    private val mDeviceUnlockViewModel: DeviceUnlockViewModel? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ViewModelProvider(this)[DeviceUnlockViewModel::class.java]
        } else null
    }

    private var mSkipDeviceUnlockConnection = false

    // The password is wiped when the whole app leaves the screen (not on rotation or inside the app),
    // except while a picker of the system is open: it would erase the password typed before the key file
    private var mWaitingForExternalResult = false
    private val mAppLeftScreenObserver = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            if (!mWaitingForExternalResult
                && PreferencesUtil.deletePasswordAfterConnexionAttempt(this@MainCredentialActivity)) {
                mainCredentialView.populatePasswordTextView(null)
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        mWaitingForExternalResult = true
        super.startActivityForResult(intent, requestCode, options)
    }

    private val mPasswordActivityEducation = PasswordActivityEducation(this)

    // Manage keyfile selection
    private var openFileResultLauncher: ExternalFileHelper.OpenFileResultLauncher = registerOpenFile(ExternalFileHelper.internalStorage) { uri ->
        uri?.let {
            mainCredentialView.populateKeyFileView(uri)
            offerToKeepKeyFile(uri)
        }
    }

    private fun offerToKeepKeyFile(uri: Uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M
            || uri.isForbiddenKeyFileLocation()
            || KeyFileStore.isStored(this, uri)) return
        AlertDialog.Builder(this)
            .setTitle(R.string.keyfile_keep_title)
            .setMessage(R.string.keyfile_keep_message)
            .setPositiveButton(R.string.keyfile_keep) { _, _ ->
                try {
                    val name = uri.getDocumentFile(this)?.name ?: "keyfile"
                    val data = contentResolver.openInputStream(uri)?.use { input ->
                        // One byte more than allowed is enough to refuse it
                        val buffer = ByteArray(KeyFileStore.MAX_SIZE + 1)
                        var size = 0
                        while (size < buffer.size) {
                            val read = input.read(buffer, size, buffer.size - size)
                            if (read < 0) break
                            size += read
                        }
                        buffer.copyOf(size).also { buffer.fill(0) }
                    } ?: throw IOException()
                    val stored = KeyFileStore.import(this, name, data)
                    data.fill(0)
                    mainCredentialView.populateKeyFileView(stored)
                    Toast.makeText(this, R.string.keyfile_kept, Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Log.e(TAG, "Unable to keep the key file", e)
                    Toast.makeText(this, R.string.keyfile_not_kept, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun manageDatabaseInfo(): Boolean  = false

    override fun errorCoordinatorView(): View = coordinatorLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main_credential)
        ProcessLifecycleOwner.get().lifecycle.addObserver(mAppLeftScreenObserver)

        toolbar = findViewById(R.id.toolbar)
        toolbar?.title = getString(R.string.app_name)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)

        filenameView = findViewById(R.id.filename)
        logotypeButton = findViewById(R.id.activity_password_logotype)
        deviceUnlockButton = findViewById(R.id.fragment_device_unlock_container_view)
        mainCredentialView = findViewById(R.id.activity_password_credentials)
        confirmButtonView = findViewById(R.id.activity_password_open_button)
        infoContainerView = findViewById(R.id.activity_password_info_container)
        coordinatorLayout = findViewById(R.id.activity_password_coordinator_layout)

        mainCredentialView.keyFileSelectionView.setOpenFileClickListener(this, openFileResultLauncher)
        // Copies kept by the app first, if there are any: their names only show once asked for
        mainCredentialView.keyFileSelectionView.setOnClickListener {
            KeptKeyFiles.choose(this, { mainCredentialView.populateKeyFileView(it) }) {
                openFile(openFileResultLauncher, getContent = false)
            }
        }

        // If is a view intent
        getUriFromIntent(intent)

        // Show appearance
        logotypeButton?.setOnClickListener {
            startActivity(Intent(this, AppearanceSettingsActivity::class.java))
        }

        // Listen password checkbox to init advanced unlock and confirmation button
        mainCredentialView.onConditionToStoreCredentialChanged = { _, verified ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                mDeviceUnlockViewModel?.checkConditionToStoreCredential(condition = verified)
            }
            mMainCredentialViewModel.onConditionChanged(mainCredentialView.isFill())
        }

        // Encapsulate function to load database
        fun loadDatabase() {
            mMainCredentialViewModel.loadDatabase(
                mainCredential = mainCredentialView.getMainCredential(),
                specialMode = mSpecialMode
            )
        }

        // If Activity is launch with a password and want to open directly
        val intent = intent
        // TODO Change to getCharArrayExtra(KEY_PASSWORD)
        val password = intent.getStringExtra(KEY_PASSWORD)
        // Consume the intent extra password
        intent.removeExtra(KEY_PASSWORD)
        if (password != null) {
            mainCredentialView.populatePasswordTextView(password.toCharArray())
        }
        val launchImmediately = intent.getBooleanExtra(KEY_LAUNCH_IMMEDIATELY, false)
        intent.removeExtra(KEY_LAUNCH_IMMEDIATELY)
        // Loading already: no unlock prompt on the first resume
        mSkipDeviceUnlockConnection = launchImmediately
        if (launchImmediately) {
            loadDatabase()
        } else {
            // Init Biometric elements
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                mDeviceUnlockViewModel?.connect(mMainCredentialViewModel.databaseFileUri)
            }
        }
        // To validate with the keyboard
        mainCredentialView.onValidateListener = {
            loadDatabase()
        }
        // Define listener for validate button
        confirmButtonView?.setOnClickListener {
            loadDatabase()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mMainCredentialViewModel.databaseFileUIState.collect { state ->
                        infoContainerView?.isVisible = state.showFileRevokedErrorMessage
                        filenameView?.text = state.fileName
                        state.keyFileUri?.let {
                            mainCredentialView.populateKeyFileView(it)
                        }
                        state.hardwareKey?.let {
                            mainCredentialView.populateHardwareKeyView(it)
                        }
                        // Enable or not the open button if setting is checked
                        confirmButtonView?.isEnabled = state.confirmButtonEnabled
                        invalidateOptionsMenu()
                        mainCredentialView.focusPasswordFieldAndOpenKeyboard()
                    }
                }
                launch {
                    mMainCredentialViewModel.databaseFileEvent.collect { event ->
                        when (event) {
                            is MainCredentialViewModel.DatabaseFileEvent.ClearCredentialsView -> {
                                clearCredentialsViews(
                                    clearPassword = event.clearPassword,
                                    clearKeyFile = event.clearKeyFile,
                                    clearHardwareKey = event.clearHardwareKey
                                )
                            }
                            is MainCredentialViewModel.DatabaseFileEvent.LoadDatabase -> {
                                mDatabaseViewModel.loadDatabase(
                                    databaseUri = event.databaseUri,
                                    mainCredential = event.mainCredential,
                                    readOnly = event.readOnly,
                                    allowUserVerification = event.allowUserVerification,
                                    cipherEncryptDatabase = event.cipherEncryptDatabase
                                )
                            }
                            is MainCredentialViewModel.DatabaseFileEvent.OpenGroup -> {
                                clearCredentialsViews(
                                    clearKeyFile = true,
                                    clearHardwareKey = true
                                )
                                GroupActivity.launch(
                                    this@MainCredentialActivity,
                                    event.database,
                                    onValidateSpecialMode = { onValidateSpecialMode() },
                                    onCancelSpecialMode = { onCancelSpecialMode() },
                                    onLaunchActivitySpecialMode = { onLaunchActivitySpecialMode() },
                                    mCredentialActivityResultLauncher
                                )
                            }
                            is MainCredentialViewModel.DatabaseFileEvent.ShowErrorSaveReadOnlyDatabase -> {
                                Snackbar.make(coordinatorLayout,
                                    R.string.error_save_read_only,
                                    Snackbar.LENGTH_LONG).asError().show()
                            }
                            is MainCredentialViewModel.DatabaseFileEvent.ShowLoadDatabaseDuplicateUuidMessage -> {
                                AlertDialog.Builder(this@MainCredentialActivity).apply {
                                    val message = getString(R.string.contains_duplicate_uuid) +
                                            "\n\n" + getString(R.string.contains_duplicate_uuid_procedure)
                                    setMessage(message)
                                    setPositiveButton(getString(android.R.string.ok)) { _, _ ->
                                        event.databaseUri?.let { databaseFileUri ->
                                            mDatabaseViewModel.loadDatabase(
                                                databaseUri = databaseFileUri,
                                                mainCredential = event.mainCredential,
                                                readOnly = event.readOnly,
                                                allowUserVerification = event.allowUserVerification,
                                                cipherEncryptDatabase = event.cipherEncryptDatabase,
                                                fixDuplicateUuid = true,
                                            )
                                        }
                                    }
                                    setNegativeButton(getString(android.R.string.cancel)) { _, _ -> }
                                    create().show()
                                }
                            }
                            is MainCredentialViewModel.DatabaseFileEvent.ShowWarningDatabaseAlreadyOpened -> {
                                Toast.makeText(this@MainCredentialActivity,
                                    R.string.warning_database_already_opened,
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
                launch {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        mDeviceUnlockViewModel?.let { deviceUnlockViewModel ->
                            deviceUnlockViewModel.uiState.collect { uiState ->
                                // New value received
                                uiState.credentialRequiredCipher?.let { cipher ->
                                    deviceUnlockViewModel.encryptCredential(
                                        credential = getCredentialForEncryption(),
                                        cipher = cipher
                                    )
                                }
                                uiState.cipherEncryptDatabase?.let { cipherEncryptDatabase ->
                                    onCredentialEncrypted(cipherEncryptDatabase)
                                    deviceUnlockViewModel.consumeCredentialEncrypted()
                                }
                                uiState.cipherDecryptDatabase?.let { cipherDecryptDatabase ->
                                    onCredentialDecrypted(cipherDecryptDatabase)
                                    deviceUnlockViewModel.consumeCredentialDecrypted()
                                }
                                uiState.exception?.let { error ->
                                    Snackbar.make(
                                        coordinatorLayout,
                                        deviceUnlockError(error, this@MainCredentialActivity),
                                        Snackbar.LENGTH_LONG
                                    ).asError().show()
                                    deviceUnlockViewModel.exceptionShown()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        mWaitingForExternalResult = false

        // Init Biometric elements only if allowed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            && PreferencesUtil.isDeviceUnlockEnable(this)) {
            deviceUnlockFragment = supportFragmentManager
                .findFragmentByTag(UNLOCK_FRAGMENT_TAG) as? DeviceUnlockFragment?
            if (deviceUnlockFragment == null) {
                deviceUnlockFragment = DeviceUnlockFragment().also {
                    supportFragmentManager.commit {
                        replace(
                            R.id.fragment_device_unlock_container_view,
                            it,
                            UNLOCK_FRAGMENT_TAG
                        )
                    }
                }
            }
        }

        // Again on each return: device unlock may have been enabled while this screen was in the background,
        // and it needs to know the database to link. Nothing happens if it already does.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (mSkipDeviceUnlockConnection) {
                mSkipDeviceUnlockConnection = false
            } else {
                mDeviceUnlockViewModel?.connect(mMainCredentialViewModel.databaseFileUri)
            }
        }

        mMainCredentialViewModel.refreshPreferences()
        mMainCredentialViewModel.onConditionChanged(mainCredentialView.isFill())

        // Back to previous keyboard is setting activated
        if (PreferencesUtil.isKeyboardPreviousDatabaseCredentialsEnable(this@MainCredentialActivity)) {
            sendBroadcast(Intent(BACK_PREVIOUS_KEYBOARD_ACTION))
        }

        mMainCredentialViewModel.loadDatabaseFile(
            mainCredential = mainCredentialView.getMainCredential(),
            specialMode = mSpecialMode,
            typeMode = mTypeMode
        )
    }

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        super.onDatabaseRetrieved(database)
        // Trying to load another database
        mMainCredentialViewModel.onDatabaseRetrieved(database)
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        super.onDatabaseActionFinished(database, actionTask, result)
        when (actionTask) {
            ACTION_DATABASE_LOAD_TASK -> {
                if (result.isSuccess) {
                    if (mMainCredentialViewModel.fullCredential) {
                        mMainCredentialViewModel.databaseFileUri?.let {
                            QuickUnlockPolicy.recordFullUnlock(this, it)
                        }
                    }
                    mMainCredentialViewModel.onDatabaseRetrieved(database)
                } else {
                    mainCredentialView.requestPasswordFocus()
                    // Manage special exceptions
                    when (result.exception) {
                        is DuplicateUuidDatabaseException -> {
                            // Relaunch loading if we need to fix UUID
                            result.data?.let { resultData ->
                                mMainCredentialViewModel.showLoadDatabaseDuplicateUuidMessage(
                                    databaseUri = resultData.getParcelableCompat(DATABASE_URI_KEY),
                                    mainCredential = resultData.getParcelableCompat(MAIN_CREDENTIAL_KEY) ?: MainCredential(),
                                    readOnly = resultData.getBoolean(READ_ONLY_KEY),
                                    allowUserVerification = resultData.getBoolean(USER_VERIFICATION_KEY),
                                    cipherEncryptDatabase = resultData.getParcelableCompat(CIPHER_DATABASE_KEY)
                                )
                            }
                        }
                        is FileNotFoundDatabaseException -> {
                            // Remove this default database inaccessible
                            mMainCredentialViewModel.removeDefaultDatabase()
                        }
                    }
                }
            }
        }
        result.clear()
    }

    private fun getUriFromIntent(intent: Intent?) {
        // If is a view intent
        val action = intent?.action
        if (action == VIEW_INTENT) {
            fillCredentials(
                intent.data,
                intent.getUri(KEY_KEYFILE),
                HardwareKey.getHardwareKeyFromString(intent.getStringExtra(KEY_HARDWARE_KEY))
            )
        } else {
            fillCredentials(
                intent?.getParcelableExtraCompat(KEY_FILENAME),
                intent?.getParcelableExtraCompat(KEY_KEYFILE),
                HardwareKey.getHardwareKeyFromString(intent?.getStringExtra(KEY_HARDWARE_KEY))
            )
        }
        try {
            intent?.removeExtra(KEY_KEYFILE)
            intent?.removeExtra(KEY_HARDWARE_KEY)
        } catch (_: Exception) {}
    }

    private fun fillCredentials(
        databaseUri: Uri?,
        keyFileUri: Uri?,
        hardwareKey: HardwareKey?
    ) {
        mMainCredentialViewModel.assignDatabaseUri(databaseUri)
        mainCredentialView.populateKeyFileView(keyFileUri)
        mainCredentialView.populateHardwareKeyView(hardwareKey)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        getUriFromIntent(intent)
    }

    private val credentialStorageListener = object: MainCredentialView.CredentialStorageListener {
        override fun passwordToStore(password: CharArray?): ByteArray? {
            if (password == null) return null
            val byteBuffer = DEFAULT_PASSWORD_ENCODING.encode(
                CharBuffer.wrap(password)
            )
            val bytes = ByteArray(byteBuffer.remaining())
            byteBuffer.get(bytes)
            return bytes
        }

        override fun keyfileToStore(keyfile: Uri?): ByteArray? {
            // TODO create byte array to store keyfile
            return null
        }

        override fun hardwareKeyToStore(): ByteArray? {
            // TODO create byte array to store hardware key
            return null
        }
    }

    private fun getCredentialForEncryption(): ByteArray {
        return mainCredentialView.retrieveCredentialForStorage(credentialStorageListener)
            ?: byteArrayOf()
    }

    private fun onCredentialEncrypted(cipherEncryptDatabase: CipherEncryptDatabase) {
        // Load the database if password is registered with biometric
        mMainCredentialViewModel.loadDatabase(
            mainCredential = mainCredentialView.getMainCredential(),
            specialMode = mSpecialMode,
            cipherEncryptDatabase = cipherEncryptDatabase
        )
    }

    private fun onCredentialDecrypted(cipherDecryptDatabase: CipherDecryptDatabase) {
        // Load the database if password is retrieve from biometric
        // Retrieve from biometric
        val tempMainCredential = mainCredentialView.getMainCredential()
        when (cipherDecryptDatabase.credentialStorage) {
            CredentialStorage.PASSWORD -> {
                val charBuffer = DEFAULT_PASSWORD_ENCODING.decode(
                    ByteBuffer.wrap(cipherDecryptDatabase.decryptedValue)
                )
                val password = CharArray(charBuffer.remaining())
                charBuffer.get(password)
                tempMainCredential.password = password
            }
            CredentialStorage.KEY_FILE -> {
                // TODO advanced unlock key file
            }
            CredentialStorage.HARDWARE_KEY -> {
                // TODO advanced unlock hardware key
            }
        }
        mMainCredentialViewModel.loadDatabase(
            mainCredential = tempMainCredential,
            specialMode = mSpecialMode,
            fullCredential = false
        )
    }

    private fun clearCredentialsViews(
        clearKeyFile: Boolean,
        clearHardwareKey: Boolean,
        clearPassword: Boolean = true
    ) {
        if (clearPassword) {
            mainCredentialView.populatePasswordTextView(null)
        }
        if (clearKeyFile) {
            mainCredentialView.populateKeyFileView(null)
        }
        if (clearHardwareKey) {
            mainCredentialView.populateHardwareKeyView(null)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val inflater = menuInflater
        // Read menu
        inflater.inflate(R.menu.open_file, menu)
        if (mMainCredentialViewModel.isReadOnlyToggleAllowed()) {
            changeDatabaseReadModeIcon(menu.findItem(R.id.menu_open_file_read_mode_key))
        } else {
            menu.removeItem(R.id.menu_open_file_read_mode_key)
        }

        if (mMainCredentialViewModel.isUserVerificationToggleAllowed()) {
            changeUserVerificationModeIcon(
                menu.findItem(R.id.menu_open_file_user_verification_mode_key)
            )
        } else {
            menu.removeItem(R.id.menu_open_file_user_verification_mode_key)
        }

        if (mSpecialMode == SpecialMode.DEFAULT) {
            MenuUtil.defaultMenuInflater(inflater, menu)
        }

        super.onCreateOptionsMenu(menu)

        launchEducation(menu)

        return true
    }

    // To fix multiple view education
    private var performedEductionInProgress = false
    private fun launchEducation(menu: Menu) {
        if (!performedEductionInProgress) {
            performedEductionInProgress = true
            // Show education views
            Handler(Looper.getMainLooper()).post {
                performedNextEducation(menu)
            }
        }
    }

    private fun performedNextEducation(menu: Menu) {
        val educationToolbar = toolbar
        val unlockEducationPerformed = educationToolbar != null
                && mPasswordActivityEducation.checkAndPerformedUnlockEducation(
                educationToolbar,
                        {
                            performedNextEducation(menu)
                        },
                        {
                            performedNextEducation(menu)
                        })
        if (!unlockEducationPerformed) {
            val readOnlyEducationPerformed =
                    educationToolbar?.findViewById<View>(R.id.menu_open_file_read_mode_key) != null
                    && mPasswordActivityEducation.checkAndPerformedReadOnlyEducation(
                    educationToolbar.findViewById(R.id.menu_open_file_read_mode_key),
                    {
                        try {
                            menu.findItem(R.id.menu_open_file_read_mode_key)
                        } catch (e: Exception) {
                            Log.e(TAG, "Unable to find read mode menu", e)
                        }
                        performedNextEducation(menu)
                    },
                    {
                        performedNextEducation(menu)
                    })
            if (!readOnlyEducationPerformed) {
                val userVerificationEducationPerformed =
                    educationToolbar?.findViewById<View>(R.id.menu_open_file_user_verification_mode_key) != null
                            && mPasswordActivityEducation.checkAndPerformedUserVerificationEducation(
                        educationToolbar.findViewById(R.id.menu_open_file_user_verification_mode_key),
                        {
                            try {
                                menu.findItem(R.id.menu_open_file_user_verification_mode_key)
                            } catch (e: Exception) {
                                Log.e(TAG, "Unable to find user verification mode menu", e)
                            }
                            performedNextEducation(menu)
                        },
                        {
                            performedNextEducation(menu)
                        })
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        && !userVerificationEducationPerformed
                    ) {
                        val biometricCanAuthenticate = DeviceUnlockManager.canAuthenticate(this)
                        if ((biometricCanAuthenticate == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
                                    || biometricCanAuthenticate == BiometricManager.BIOMETRIC_SUCCESS)
                            && deviceUnlockButton != null
                        ) {
                            mPasswordActivityEducation.checkAndPerformedBiometricEducation(
                                deviceUnlockButton!!,
                                {
                                    startActivity(
                                        Intent(
                                            this,
                                            DeviceUnlockSettingsActivity::class.java
                                        )
                                    )
                                },
                                {

                                })
                        }
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private fun changeDatabaseReadModeIcon(readOnlyMenuItem: MenuItem) {
        if (mMainCredentialViewModel.readOnly) {
            readOnlyMenuItem.setTitle(R.string.menu_file_selection_read_only)
            readOnlyMenuItem.setIcon(R.drawable.ic_read_only_white_24dp)
        } else {
            readOnlyMenuItem.setTitle(R.string.menu_open_file_read_and_write)
            readOnlyMenuItem.setIcon(R.drawable.ic_read_write_white_24dp)
        }
    }

    private fun changeUserVerificationModeIcon(userVerificationMenuItem: MenuItem) {
        if (mMainCredentialViewModel.userVerificationMode) {
            userVerificationMenuItem.setTitle(R.string.menu_user_verification_enabled)
            userVerificationMenuItem.setIcon(R.drawable.ic_user_verification_enabled_white_24dp)
        } else {
            userVerificationMenuItem.setTitle(R.string.menu_user_verification_disabled)
            userVerificationMenuItem.setIcon(R.drawable.ic_user_verification_disabled_white_24dp)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {

        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.menu_open_file_read_mode_key -> {
                mMainCredentialViewModel.toggleReadOnly()
                changeDatabaseReadModeIcon(item)
                // Save the read-only state to database
                mMainCredentialViewModel.databaseFileUri?.let { databaseUri ->
                    FileDatabaseHistoryAction.getInstance(applicationContext).addOrUpdateDatabaseFile(
                        DatabaseFile(
                            databaseUri = databaseUri,
                            readOnly = mMainCredentialViewModel.readOnly
                        )
                    )
                }
            }
            R.id.menu_open_file_user_verification_mode_key -> {
                mMainCredentialViewModel.toggleUserVerificationMode()
                changeUserVerificationModeIcon(item)
                // Save the user verification state to database
                mMainCredentialViewModel.databaseFileUri?.let { databaseUri ->
                    FileDatabaseHistoryAction.getInstance(applicationContext).addOrUpdateDatabaseFile(
                        DatabaseFile(
                            databaseUri = databaseUri,
                            userVerification = mMainCredentialViewModel.userVerificationMode
                        )
                    )
                }
            }
            else -> MenuUtil.onDefaultMenuOptionsItemSelected(this, item)
        }

        return super.onOptionsItemSelected(item)
    }

    override fun onDestroy() {
        super.onDestroy()
        ProcessLifecycleOwner.get().lifecycle.removeObserver(mAppLeftScreenObserver)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            mDeviceUnlockViewModel?.disconnect()
        }
    }

    companion object {

        private val TAG = MainCredentialActivity::class.java.name

        private const val UNLOCK_FRAGMENT_TAG = "UNLOCK_FRAGMENT_TAG"

        private const val KEY_FILENAME = "fileName"
        private const val KEY_KEYFILE = "keyFile"
        private const val KEY_HARDWARE_KEY = "hardwareKey"
        private const val VIEW_INTENT = "android.intent.action.VIEW"

        private const val KEY_PASSWORD = "password"
        private const val KEY_LAUNCH_IMMEDIATELY = "launchImmediately"

        private fun buildAndLaunchIntent(
            activity: Activity,
            databaseFile: Uri,
            keyFile: Uri?,
            hardwareKey: HardwareKey?,
            intentBuildLauncher: (Intent) -> Unit
        ) {
            val intent = Intent(activity, MainCredentialActivity::class.java)
            intent.putExtra(KEY_FILENAME, databaseFile)
            if (keyFile != null)
                intent.putExtra(KEY_KEYFILE, keyFile)
            if (hardwareKey != null)
                intent.putExtra(KEY_HARDWARE_KEY, hardwareKey.toString())
            intentBuildLauncher.invoke(intent)
        }

        /*
         * -------------------------
         * 		Standard Launch
         * -------------------------
         */

        @Throws(FileNotFoundException::class)
        fun launch(
            activity: Activity,
            databaseFile: Uri,
            keyFile: Uri?,
            hardwareKey: HardwareKey?
        ) {
            buildAndLaunchIntent(activity, databaseFile, keyFile, hardwareKey) { intent ->
                activity.startActivity(intent)
            }
        }

        /*
         * -------------------------
         * 		Share Launch
         * -------------------------
         */

        @Throws(FileNotFoundException::class)
        fun launchForSearchResult(
            activity: Activity,
            databaseFile: Uri,
            keyFile: Uri?,
            hardwareKey: HardwareKey?,
            searchInfo: SearchInfo
        ) {
            buildAndLaunchIntent(activity, databaseFile, keyFile, hardwareKey) { intent ->
                EntrySelectionHelper.startActivityForSearchModeResult(
                    context = activity,
                    intent = intent,
                    searchInfo = searchInfo
                )
            }
        }

        /*
         * -------------------------
         * 		Selection Launch
         * -------------------------
         */

        @Throws(FileNotFoundException::class)
        fun launchForSelection(
            activity: Activity,
            databaseFile: Uri,
            keyFile: Uri?,
            hardwareKey: HardwareKey?,
            typeMode: TypeMode,
            searchInfo: SearchInfo?,
            activityResultLauncher: ActivityResultLauncher<Intent>?
        ) {
            buildAndLaunchIntent(activity, databaseFile, keyFile, hardwareKey) { intent ->
                EntrySelectionHelper.startActivityForSelectionModeResult(
                    context = activity,
                    intent = intent,
                    typeMode = typeMode,
                    searchInfo = searchInfo,
                    activityResultLauncher = activityResultLauncher
                )
            }
        }

        /*
         * -------------------------
         *      Registration Launch
         * -------------------------
         */

        @Throws(FileNotFoundException::class)
        fun launchForRegistration(
            activity: Activity,
            databaseFile: Uri,
            keyFile: Uri?,
            hardwareKey: HardwareKey?,
            typeMode: TypeMode,
            registerInfo: RegisterInfo?,
            activityResultLauncher: ActivityResultLauncher<Intent>?
        ) {
            buildAndLaunchIntent(activity, databaseFile, keyFile, hardwareKey) { intent ->
                EntrySelectionHelper.startActivityForRegistrationModeResult(
                    context = activity,
                    intent = intent,
                    typeMode = typeMode,
                    registerInfo = registerInfo,
                    activityResultLauncher = activityResultLauncher,
                )
            }
        }
    }
}
