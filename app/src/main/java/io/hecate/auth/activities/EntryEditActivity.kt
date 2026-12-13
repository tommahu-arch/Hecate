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
 */
package io.hecate.auth.activities

import io.hecate.auth.database.element.icon.IconImage
import io.hecate.auth.favicon.FaviconViewModel
import io.hecate.auth.favicon.FaviconIcons
import io.hecate.auth.favicon.FaviconFetcher
import io.hecate.auth.favicon.FaviconDialogFragment
import android.app.Activity
import android.content.Context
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
import android.widget.Toast
import android.widget.AdapterView
import android.widget.ProgressBar
import android.widget.Spinner
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.timepicker.MaterialTimePicker.Builder
import io.hecate.auth.R
import io.hecate.auth.activities.dialogs.ColorPickerDialogFragment
import io.hecate.auth.activities.dialogs.DiscardChangesDialogFragment
import io.hecate.auth.activities.dialogs.EntryCustomFieldDialogFragment
import io.hecate.auth.activities.dialogs.FileTooBigDialogFragment
import io.hecate.auth.activities.dialogs.FileTooBigDialogFragment.Companion.MAX_WARNING_BINARY_FILE
import io.hecate.auth.activities.dialogs.OverwriteDataDialogFragment
import io.hecate.auth.activities.dialogs.ReplaceFileDialogFragment
import io.hecate.auth.activities.fragments.EntryEditFragment
import io.hecate.auth.activities.helpers.ExternalFileHelper
import io.hecate.auth.activities.helpers.ExternalFileHelper.openFile
import io.hecate.auth.activities.helpers.ExternalFileHelper.registerOpenFile
import io.hecate.auth.activities.legacy.DatabaseLockActivity
import io.hecate.auth.adapters.TemplatesSelectorAdapter
import io.hecate.auth.credentialprovider.EntrySelectionHelper
import io.hecate.auth.credentialprovider.EntrySelectionHelper.buildSpecialModeResponseAndSetResult
import io.hecate.auth.credentialprovider.EntrySelectionHelper.retrieveRegisterInfo
import io.hecate.auth.credentialprovider.EntrySelectionHelper.retrieveSearchInfo
import io.hecate.auth.credentialprovider.TypeMode
import io.hecate.auth.credentialprovider.UserVerificationActionType
import io.hecate.auth.credentialprovider.UserVerificationData
import io.hecate.auth.credentialprovider.UserVerificationHelper.Companion.checkUserVerification
import io.hecate.auth.credentialprovider.passkey.util.PasskeyHelper.buildPasskeyResponseAndSetResult
import io.hecate.auth.credentialprovider.passkey.util.PasswordHelper.buildPasswordResponseAndSetResult
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Attachment
import io.hecate.auth.database.element.DateInstant
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.node.NodeIdUUID
import io.hecate.auth.database.element.Field
import io.hecate.auth.database.element.GroupId
import io.hecate.auth.database.element.node.NodeId
import io.hecate.auth.database.element.security.ProtectedString
import io.hecate.auth.education.EntryEditActivityEducation
import io.hecate.auth.model.DataTime
import io.hecate.auth.model.EntryAttachmentState
import io.hecate.auth.model.EntryInfo
import io.hecate.auth.model.RegisterInfo
import io.hecate.auth.model.SearchInfo
import io.hecate.auth.otp.ScannedPicture
import io.hecate.auth.services.AttachmentFileNotificationService
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_CREATE_ENTRY_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_UPDATE_ENTRY_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.getNewEntry
import io.hecate.auth.services.KeyboardEntryNotificationService
import io.hecate.auth.settings.PreferencesUtil
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.tasks.AttachmentFileBinderManager
import io.hecate.auth.timeout.TimeoutHelper
import io.hecate.auth.utils.TimeUtil.datePickerToDataDate
import io.hecate.auth.utils.UriUtil.getDocumentFile
import io.hecate.auth.utils.clear
import io.hecate.auth.utils.getParcelableExtraCompat
import io.hecate.auth.view.ToolbarAction
import io.hecate.auth.view.WindowInsetPosition
import io.hecate.auth.view.applyWindowInsets
import io.hecate.auth.view.asError
import io.hecate.auth.view.hideByFading
import io.hecate.auth.view.setTransparentNavigationBar
import io.hecate.auth.view.showByFading
import io.hecate.auth.view.showError
import io.hecate.auth.view.updateButtonPaddingEnd
import io.hecate.auth.view.updateButtonPaddingStart
import io.hecate.auth.viewmodels.AttachmentsViewModel
import io.hecate.auth.viewmodels.ColorPickerViewModel
import io.hecate.auth.viewmodels.EntryEditViewModel
import io.hecate.auth.viewmodels.NodeEditViewModel
import io.hecate.auth.viewmodels.UserVerificationViewModel
import kotlinx.coroutines.launch
import java.util.EnumSet

class EntryEditActivity : DatabaseLockActivity() {

    // Views
    private var container: View? = null
    private var coordinatorError: CoordinatorLayout? = null
    private var coordinatorLayout: CoordinatorLayout? = null
    private var scrollView: NestedScrollView? = null
    private var templateSelectorSpinner: Spinner? = null
    private var entryEditAddToolBar: ToolbarAction? = null
    private var validateButton: View? = null
    private var lockView: View? = null
    private var mDeletePictureDialog: AlertDialog? = null
    private var loadingView: ProgressBar? = null

    private val mEntryEditViewModel: EntryEditViewModel by viewModels()
    private val mAttachmentsViewModel: AttachmentsViewModel by viewModels()
    private var mTemplatesSelectorAdapter: TemplatesSelectorAdapter? = null

    private val mColorPickerViewModel: ColorPickerViewModel by viewModels()
    private val mUserVerificationViewModel: UserVerificationViewModel by viewModels()

    // To manage attachments
    private var mAttachmentFileBinderManager: AttachmentFileBinderManager = AttachmentFileBinderManager()
    private var openAttachmentResultLauncher: ExternalFileHelper.OpenFileResultLauncher = registerOpenFile { uri ->
        uri?.let { attachmentToUploadUri ->
            attachmentToUploadUri.getDocumentFile(this)?.also { documentFile ->
                documentFile.name?.let { fileName ->
                    if (documentFile.length() > MAX_WARNING_BINARY_FILE) {
                        FileTooBigDialogFragment.build(attachmentToUploadUri, fileName)
                            .show(supportFragmentManager, "fileTooBigFragment")
                    } else {
                        mAttachmentsViewModel.buildNewAttachment(attachmentToUploadUri, fileName)
                    }
                }
            }
        }
    }

    private val mFaviconViewModel: FaviconViewModel by viewModels()

    // Education
    private var mEntryEditActivityEducation = EntryEditActivityEducation(this)

    private var mIconSelectionActivityResultLauncher = IconPickerActivity.registerIconSelectionForResult(this) { icon ->
        mEntryEditViewModel.selectIcon(icon)
    }

    private var mKeyGeneratorResultLauncher = KeyGeneratorActivity.registerForGeneratedKeyResult(this) { keyGenerated ->
        keyGenerated?.let {
            mEntryEditViewModel.passwordField?.let {
                it.protectedValue = ProtectedString(
                    it.protectedValue.isProtected,
                    keyGenerated
                )
                mEntryEditViewModel.selectPassword(it)
                keyGenerated.clear()
            }
        }
        mEntryEditViewModel.passwordField = null
        Handler(Looper.getMainLooper()).post {
            performedNextEducation()
        }
    }

    override fun manageDatabaseInfo(): Boolean = true

    override fun errorCoordinatorView(): View? = coordinatorError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_entry_edit)

        // Bottom Bar
        entryEditAddToolBar = findViewById(R.id.entry_edit_bottom_bar)
        container = findViewById(R.id.activity_entry_edit_container)
        coordinatorError = findViewById(R.id.error_coordinator)
        coordinatorLayout = findViewById(R.id.entry_edit_coordinator_layout)
        scrollView = findViewById(R.id.entry_edit_scroll)
        scrollView?.scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
        templateSelectorSpinner = findViewById(R.id.entry_edit_template_selector)
        lockView = findViewById(R.id.lock_button)
        validateButton = findViewById(R.id.entry_edit_validate)
        loadingView = findViewById(R.id.loading)

        setSupportActionBar(entryEditAddToolBar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        // To apply fit window with transparency
        setTransparentNavigationBar(applyToStatusBar = true) {
            container?.applyWindowInsets(EnumSet.of(
                WindowInsetPosition.TOP_MARGINS,
                WindowInsetPosition.BOTTOM_MARGINS,
                WindowInsetPosition.START_MARGINS,
                WindowInsetPosition.END_MARGINS,
            ))
        }

        stopService(Intent(this, KeyboardEntryNotificationService::class.java))

        mEntryEditViewModel.loadTemplateEntry(
            // Entry is retrieve, it's an entry to update
            entryId = intent.getParcelableExtraCompat<EntryId>(KEY_ENTRY),
            // Parent is retrieve, it's a new entry to create
            parentId = intent.getParcelableExtraCompat<GroupId>(KEY_PARENT),
            // Register info from search
            registerInfo = intent.retrieveRegisterInfo()
                ?: intent.retrieveSearchInfo()?.toRegisterInfo()
        )

        // Lock button
        lockView?.setOnClickListener { lockAndExit() }
        // Save button
        validateButton?.setOnClickListener { requestEntryValidation() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mFaviconViewModel.state.collect { state ->
                        if (state is FaviconViewModel.State.Finished)
                            useDownloadedIcon(state)
                    }
                }
                launch {
                    mEntryEditViewModel.entryEditUIState.collect { uiState ->
                        if (uiState.loaded)
                            loadingView?.hideByFading()
                        else
                            loadingView?.showByFading()

                        uiState.templates?.let { templatesData ->
                            val templates = templatesData.templates
                            val defaultTemplate = templatesData.defaultTemplate
                            templateSelectorSpinner?.apply {
                                // Build template selector
                                if (adapter == null) {
                                    if (templates.isNotEmpty()) {
                                        mTemplatesSelectorAdapter = TemplatesSelectorAdapter(
                                            this@EntryEditActivity,
                                            templates
                                        ).apply {
                                            iconDrawableFactory = mDatabase?.iconDrawableFactory
                                        }
                                        adapter = mTemplatesSelectorAdapter
                                        onItemSelectedListener =
                                            object : AdapterView.OnItemSelectedListener {
                                                override fun onItemSelected(
                                                    parent: AdapterView<*>?,
                                                    view: View?,
                                                    position: Int,
                                                    id: Long
                                                ) {
                                                    mEntryEditViewModel.changeTemplate(templates[position])
                                                }
                                                override fun onNothingSelected(parent: AdapterView<*>?) {}
                                            }
                                    } else {
                                        visibility = View.GONE
                                    }
                                }
                                val targetPosition = templates.indexOf(defaultTemplate)
                                if (targetPosition >= 0 && selectedItemPosition != targetPosition) {
                                    setSelection(targetPosition)
                                }
                            }
                        }
                        invalidateOptionsMenu()
                    }
                }
                launch {
                    mEntryEditViewModel.entryEditEvents.collect { event ->
                        when (event) {
                            is EntryEditViewModel.EntryEditEvent.RequestPasswordSelection -> {
                                KeyGeneratorActivity.launch(
                                    context = this@EntryEditActivity,
                                    resultLauncher = mKeyGeneratorResultLauncher
                                )
                            }
                            is EntryEditViewModel.EntryEditEvent.RequestCustomFieldEdition -> {
                                editCustomField(event.field)
                            }
                            is EntryEditViewModel.EntryEditEvent.OnCustomFieldError -> {
                                coordinatorLayout?.let {
                                    Snackbar.make(it, R.string.error_field_name_already_exists, Snackbar.LENGTH_LONG)
                                        .asError()
                                        .show()
                                }
                            }
                            is EntryEditViewModel.EntryEditEvent.CreateEntry -> {
                                // Build new entry from the entry info retrieved
                                createEntry(
                                    parentId = event.parentId,
                                    entryInfo = event.newEntry
                                )
                            }
                            is EntryEditViewModel.EntryEditEvent.UpdateEntry -> {
                                updateEntry(event.entry)
                            }
                            is EntryEditViewModel.EntryEditEvent.CloseEntry -> {
                                mAttachmentFileBinderManager.stopUploadAllAttachments(this@EntryEditActivity)
                                when(event.closeType) {
                                    EntryEditViewModel.CloseType.DATABASE_BACK_PRESSED -> {
                                        super@EntryEditActivity.onDatabaseBackPressed()
                                    }
                                    EntryEditViewModel.CloseType.CANCEL_SPECIAL_MODE -> {
                                        super@EntryEditActivity.onCancelSpecialMode()
                                        finish()
                                    }
                                }
                            }
                            is EntryEditViewModel.EntryEditEvent.ScrollTo -> {
                                // Scroll to the attachment position
                                val offset = findViewById<View>(R.id.entry_edit_content).top
                                // Calculate position less 24px from top to show title
                                scrollView?.smoothScrollTo(
                                    0,
                                    (event.viewPosition + offset - 24).coerceAtLeast(0)
                                )
                            }
                            is EntryEditViewModel.EntryEditEvent.AskToDiscardChanges -> {
                                DiscardChangesDialogFragment.newInstance(event.closeType)
                                    .show(supportFragmentManager, "discardChangesDialog")
                            }
                            is EntryEditViewModel.EntryEditEvent.ShowOverwriteMessage -> {
                                OverwriteDataDialogFragment.newInstance()
                                    .show(supportFragmentManager, "overwriteDataDialog")
                            }
                            is EntryEditViewModel.EntryEditEvent.OnChangeFieldProtectionRequested -> {
                                mDatabase?.let { database ->
                                    val fieldProtection = event.fieldProtection
                                    if (mDatabaseAllowUserVerification
                                        && fieldProtection.needUserVerificationToReveal
                                        && !fieldProtection.isRevealed) {
                                        checkUserVerification(
                                            userVerificationViewModel = mUserVerificationViewModel,
                                            dataToVerify = UserVerificationData(
                                                actionType = UserVerificationActionType.SHOW_PROTECTED_FIELD,
                                                database = database,
                                                fieldProtection = fieldProtection
                                            )
                                        )
                                    } else {
                                        // Toggle field protection directly without user verification
                                        mEntryEditViewModel.updateFieldProtection(
                                            fieldProtection = fieldProtection,
                                            isRevealed = !fieldProtection.isRevealed
                                        )
                                    }
                                }
                            }
                            else -> {}
                        }
                    }
                }
                launch {
                    mEntryEditViewModel.nodeEditEvents.collect { event ->
                        when (event) {
                            is NodeEditViewModel.NodeEditEvent.RequestIconSelection -> {
                                IconPickerActivity.launch(
                                    context = this@EntryEditActivity,
                                    previousIcon = event.icon,
                                    resultLauncher = mIconSelectionActivityResultLauncher
                                )
                            }
                            is NodeEditViewModel.NodeEditEvent.OnIconSelected -> {}
                            is NodeEditViewModel.NodeEditEvent.RequestColorSelection -> {
                                ColorPickerDialogFragment.newInstance(event.color)
                                    .show(supportFragmentManager, "ColorPickerFragment")
                            }
                            is NodeEditViewModel.NodeEditEvent.RequestDateTimeSelection -> {
                                if (event.dateInstant.type == DateInstant.Type.TIME) {
                                    // Launch the time picker
                                    Builder().build().apply {
                                        addOnPositiveButtonClickListener {
                                            mEntryEditViewModel.selectTime(DataTime(this.hour, this.minute))
                                        }
                                        show(supportFragmentManager, "TimePickerFragment")
                                    }
                                } else {
                                    // Launch the date picker
                                    MaterialDatePicker.Builder.datePicker().build().apply {
                                        addOnPositiveButtonClickListener {
                                            mEntryEditViewModel.selectDate(datePickerToDataDate(it))
                                        }
                                        show(supportFragmentManager, "DatePickerFragment")
                                    }
                                }
                            }
                            else -> {}
                        }
                    }
                }
                launch {
                    mColorPickerViewModel.colorPicked.collect { color ->
                        mEntryEditViewModel.selectColor(color)
                    }
                }
                launch {
                    for (event in mAttachmentsViewModel.attachmentStateEvents) {
                        when (event) {
                            is AttachmentsViewModel.AttachmentEvent.OnBuildNewAttachment -> {
                                mDatabaseViewModel.buildNewBinaryAttachment()?.let { binaryAttachment ->
                                    mAttachmentsViewModel.onNewBinaryAttachmentBuilt(
                                        attachment = Attachment(event.fileName, binaryAttachment),
                                        allowMultipleAttachment = mDatabase?.allowMultipleAttachments ?: true,
                                        attachmentToUploadUri = event.attachmentToUploadUri
                                    )
                                }
                            }
                            is AttachmentsViewModel.AttachmentEvent.OnStartUploadAttachment -> {
                                // Start uploading in service
                                mAttachmentFileBinderManager.startUploadAttachment(
                                    activity = this@EntryEditActivity,
                                    uploadFileUri = event.attachmentToUploadUri,
                                    attachment = event.attachment
                                )
                            }
                            is AttachmentsViewModel.AttachmentEvent.OnDeleteAttachment -> {
                                mAttachmentFileBinderManager.removeBinaryAttachment(
                                    activity = this@EntryEditActivity,
                                    event.attachment
                                )
                            }
                            AttachmentsViewModel.AttachmentEvent.OnAttachmentError -> {
                                coordinatorLayout?.let {
                                    Snackbar.make(
                                        it,
                                        R.string.error_file_not_create,
                                        Snackbar.LENGTH_LONG
                                    ).asError().show()
                                }
                            }
                            is AttachmentsViewModel.AttachmentEvent.ShowReplaceFile -> {
                                ReplaceFileDialogFragment.build(
                                    event.attachmentToUploadUri,
                                    event.attachment
                                ).show(supportFragmentManager, "replacementFileFragment")
                            }
                            is AttachmentsViewModel.AttachmentEvent.OnEntryReadyForSave -> {
                                mEntryEditViewModel.saveEntryInfo(event.entryInfo)
                            }
                        }
                    }
                }
                launch {
                    mUserVerificationViewModel.onUserVerificationCanceled.collect { result ->
                        coordinatorLayout?.showError(result.error)
                    }
                }
                launch {
                    mUserVerificationViewModel.onUserVerificationSucceeded.collect { data ->
                        when (data.actionType) {
                            UserVerificationActionType.SHOW_PROTECTED_FIELD -> {
                                data.fieldProtection?.let { fieldProtection ->
                                    mEntryEditViewModel.updateFieldProtection(
                                        fieldProtection = fieldProtection,
                                        isRevealed = true
                                    )
                                }
                            }
                            else -> {}
                        }
                    }
                }
            }
        }
    }

    override fun viewToInvalidateTimeout(): View? = coordinatorLayout

    override fun finishActivityIfReloadRequested(): Boolean = true

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        super.onDatabaseRetrieved(database)
        mEntryEditViewModel.onDatabaseLoaded(database)
        mTemplatesSelectorAdapter?.apply {
            iconDrawableFactory = database.iconDrawableFactory
            notifyDataSetChanged()
        }
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        super.onDatabaseActionFinished(database, actionTask, result)
        mEntryEditViewModel.unlockAction()
        when (actionTask) {
            ACTION_DATABASE_CREATE_ENTRY_TASK,
            ACTION_DATABASE_UPDATE_ENTRY_TASK -> {
                try {
                    if (result.isSuccess) {
                        result.data?.getNewEntry(database)?.let { entry ->
                            mEntryEditViewModel.savedEntry = entry
                            concludeSave()
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Unable to retrieve entry after database action", e)
                }
            }
        }
    }

    private fun entryValidatedForSave(entry: EntryInfo) {
        onValidateSpecialMode()
        finishForEntryResult(entry)
    }

    private fun entryValidatedForKeyboardSelection(entry: EntryInfo) {
        // Build Magikeyboard response with the entry selected
        this.buildSpecialModeResponseAndSetResult(
            entryInfo = entry,
            extras = buildEntryResult(entry)
        )
        onValidateSpecialMode()
    }

    private fun entryValidatedForAutofill(entry: EntryInfo) {
        // Build Autofill response with the entry selected
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            this.buildSpecialModeResponseAndSetResult(
                entryInfo = entry,
                extras = buildEntryResult(entry)
            )
        }
        onValidateSpecialMode()
    }

    private fun entryValidatedForPassword(entry: EntryInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            this.buildPasswordResponseAndSetResult(
                entryInfo = entry,
                extras = buildEntryResult(entry)
            )
        }
        onValidateSpecialMode()
    }

    private fun entryValidatedForPasskey(entry: EntryInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            this.buildPasskeyResponseAndSetResult(
                entryInfo = entry,
                extras = buildEntryResult(entry) // To update the previous screen
            )
        }
        onValidateSpecialMode()
    }

    override fun onResume() {
        super.onResume()

        // Ask again about the picture after a rotation
        concludeSave()

        lockView?.visibility = if (PreferencesUtil.showLockDatabaseButton(this)) {
            View.VISIBLE
        } else {
            View.GONE
        }

        // Padding if lock button visible
        entryEditAddToolBar?.updateButtonPaddingStart()
        entryEditAddToolBar?.updateButtonPaddingEnd()

        // To show the attachment upload progress
        mAttachmentFileBinderManager.apply {
            registerProgressTask(this@EntryEditActivity)
            onActionTaskListener = object : AttachmentFileNotificationService.ActionTaskListener {
                override fun onAttachmentAction(fileUri: Uri, entryAttachmentState: EntryAttachmentState) {
                    mAttachmentsViewModel.onAttachmentAction(entryAttachmentState)
                }
            }
        }

        // Keep the screen on
        if (PreferencesUtil.isKeepScreenOnEnabled(this)) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onPause() {
        mAttachmentFileBinderManager.unregisterProgressTask(this)
        super.onPause()
    }

    /**
     * Add a new customized field
     */
    private fun addNewCustomField() {
        EntryCustomFieldDialogFragment.getInstance().show(supportFragmentManager, "customFieldDialog")
    }

    private fun editCustomField(field: Field) {
        EntryCustomFieldDialogFragment.getInstance(field).show(supportFragmentManager, "customFieldDialog")
    }

    /**
     * Add a new attachment
     */
    private fun addNewAttachment() {
        openFile(openFileResultLauncher = openAttachmentResultLauncher)
    }

    /**
     * Set up OTP (HOTP or TOTP) and add it as extra field
     */
    private fun setupOtp() {
        mEntryEditViewModel.setupOtp()
    }

    /**
     * Validate the new entry or update an existing entry in the database
     */
    private fun requestEntryValidation() {
        mAttachmentFileBinderManager.stopUploadAllAttachments(this)
        mEntryEditViewModel.requestEntryValidation()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        super.onCreateOptionsMenu(menu)
        if (mEntryEditViewModel.entryLoaded) {
            menuInflater.inflate(R.menu.entry_edit, menu)
            Handler(Looper.getMainLooper()).post {
                performedNextEducation()
            }
        }
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu?): Boolean {
        menu?.findItem(R.id.menu_add_field)?.apply {
            isEnabled = mEntryEditViewModel.allowCustomFields
            isVisible = isEnabled
        }
        menu?.findItem(R.id.menu_add_attachment)?.apply {
            isEnabled = !mEntryEditViewModel.isTemplate
            isVisible = isEnabled
        }
        menu?.findItem(R.id.menu_download_icon)?.isVisible =
            mDatabase?.allowCustomIcons == true && !mEntryEditViewModel.isTemplate
        menu?.findItem(R.id.menu_add_otp)?.apply {
            isEnabled = mEntryEditViewModel.allowOTP && !mEntryEditViewModel.isTemplate
            isVisible = isEnabled
        }
        return super.onPrepareOptionsMenu(menu)
    }

    private fun performedNextEducation() {

        val entryEditFragment = supportFragmentManager.findFragmentById(R.id.entry_edit_content)
                as? EntryEditFragment?
        val generatePasswordView = entryEditFragment?.getActionImageView()
        val generatePasswordEductionPerformed = generatePasswordView != null
                && mEntryEditActivityEducation.checkAndPerformedGeneratePasswordEducation(
            generatePasswordView,
            {
                entryEditFragment.launchGeneratePasswordEductionAction()
            },
            {
                performedNextEducation()
            }
        )

        if (!generatePasswordEductionPerformed) {
            val addNewFieldView: View? = entryEditAddToolBar?.findViewById(R.id.menu_add_field)
            val addNewFieldEducationPerformed = mEntryEditViewModel.allowCustomFields
                    && addNewFieldView != null
                    && addNewFieldView.isVisible
                    && mEntryEditActivityEducation.checkAndPerformedEntryNewFieldEducation(
                    addNewFieldView,
                    {
                        addNewCustomField()
                    },
                    {
                        performedNextEducation()
                    }
            )
            if (!addNewFieldEducationPerformed) {
                val attachmentView: View? = entryEditAddToolBar?.findViewById(R.id.menu_add_attachment)
                val addAttachmentEducationPerformed = attachmentView != null
                        && attachmentView.isVisible
                        && mEntryEditActivityEducation.checkAndPerformedAttachmentEducation(
                        attachmentView,
                        {
                            addNewAttachment()
                        },
                        {
                            performedNextEducation()
                        }
                )
                if (!addAttachmentEducationPerformed) {
                    val setupOtpView: View? = entryEditAddToolBar?.findViewById(R.id.menu_add_otp)
                    val validateEntryEducationPerformed = setupOtpView != null
                            && setupOtpView.isVisible
                            && mEntryEditActivityEducation.checkAndPerformedSetUpOTPEducation(
                            setupOtpView,
                            {
                                setupOtp()
                            },
                            {
                                performedNextEducation()
                            }
                    )
                    if (!validateEntryEducationPerformed) {
                        val entryValidateView = validateButton
                        mEntryEditViewModel.allowCustomFields
                                && entryValidateView != null
                                && entryValidateView.isVisible
                                && mEntryEditActivityEducation.checkAndPerformedValidateEntryEducation(
                                entryValidateView,
                                {
                                    requestEntryValidation()
                                }
                        )
                    }
                }
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_add_field -> {
                addNewCustomField()
                return true
            }
            R.id.menu_add_attachment -> {
                addNewAttachment()
                return true
            }
            R.id.menu_download_icon -> {
                downloadIcon()
                return true
            }
            R.id.menu_add_otp -> {
                setupOtp()
                return true
            }
            android.R.id.home -> {
                onDatabaseBackPressed()
            }
        }

        return super.onOptionsItemSelected(item)
    }

    private fun downloadIcon() {
        val fragment = supportFragmentManager.findFragmentById(R.id.entry_edit_content)
                as? EntryEditFragment ?: return
        val site = FaviconFetcher.siteUrl(fragment.currentUrl())
        if (site == null) {
            showMessage(getString(R.string.favicon_nothing))
            return
        }
        // Only the address is used, the identifier is a placeholder
        mFaviconViewModel.targets = mapOf(NodeIdUUID() to site)
        FaviconDialogFragment.show(supportFragmentManager)
    }

    private fun useDownloadedIcon(finished: FaviconViewModel.State.Finished) {
        val database = mDatabase ?: return
        mFaviconViewModel.consume()
        val icon = FaviconIcons.addToDatabase(database, finished.images).values.firstOrNull()
        if (icon == null)
            showMessage(getString(R.string.favicon_none))
        else
            mEntryEditViewModel.selectIcon(IconImage(icon))
    }

    private fun showMessage(message: String) {
        coordinatorLayout?.let { Snackbar.make(it, message, Snackbar.LENGTH_LONG).show() }
    }

    override fun onDatabaseBackPressed() {
        mEntryEditViewModel.askToClose(
            EntryEditViewModel.CloseType.DATABASE_BACK_PRESSED
        )
    }

    override fun onCancelSpecialMode() {
        mEntryEditViewModel.askToClose(
            EntryEditViewModel.CloseType.CANCEL_SPECIAL_MODE
        )
    }

    private fun buildEntryResult(entry: EntryInfo): Bundle {
        return Bundle().apply {
            putParcelable(ADD_OR_UPDATE_ENTRY_KEY, entry.nodeId)
        }
    }

    override fun onDestroy() {
        mDeletePictureDialog?.dismiss()
        super.onDestroy()
    }

    /** Ask about the picture of the QR code if there is one, then leave */
    private fun concludeSave() {
        val entry = mEntryEditViewModel.savedEntry ?: return
        val picture = mEntryEditViewModel.scannedPicture
        if (picture == null) {
            mEntryEditViewModel.savedEntry = null
            leaveAfterSave(entry)
            return
        }
        if (mDeletePictureDialog?.isShowing == true) return
        val name = ScannedPicture.name(contentResolver, picture) ?: ""
        var message = getString(R.string.otp_qr_delete_message, name)
        if (!mAutoSaveEnable)
            message += "\n\n" + getString(R.string.otp_qr_delete_unsaved)
        fun answer(delete: Boolean) {
            if (delete) {
                val deleted = ScannedPicture.delete(contentResolver, picture)
                Toast.makeText(applicationContext,
                    if (deleted) R.string.otp_qr_deleted else R.string.otp_qr_delete_failed,
                    Toast.LENGTH_LONG).show()
            }
            mEntryEditViewModel.scannedPicture = null
            concludeSave()
        }
        mDeletePictureDialog = AlertDialog.Builder(this)
            .setTitle(R.string.otp_qr_delete_title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.otp_qr_delete) { _, _ -> answer(true) }
            .setNegativeButton(R.string.otp_qr_keep) { _, _ -> answer(false) }
            .show()
    }

    private fun leaveAfterSave(entry: EntryInfo) {
        EntrySelectionHelper.doSpecialAction(
            activity = this,
            defaultAction = {
                // Finish naturally
                finishForEntryResult(entry)
            },
            searchAction = {
                // Nothing when search retrieved
            },
            selectionAction = { _, typeMode, _ ->
                when(typeMode) {
                    TypeMode.DEFAULT -> {}
                    TypeMode.MAGIKEYBOARD ->
                        entryValidatedForKeyboardSelection(entry)
                    TypeMode.AUTOFILL ->
                        entryValidatedForAutofill(entry)
                    TypeMode.PASSWORD ->
                        entryValidatedForPassword(entry)
                    TypeMode.PASSKEY ->
                        entryValidatedForPasskey(entry)
                }
            },
            registrationAction = { _, typeMode, _ ->
                when(typeMode) {
                    TypeMode.DEFAULT ->
                        entryValidatedForSave(entry)
                    TypeMode.MAGIKEYBOARD -> {}
                    TypeMode.AUTOFILL ->
                        entryValidatedForAutofill(entry)
                    TypeMode.PASSWORD ->
                        entryValidatedForPassword(entry)
                    TypeMode.PASSKEY ->
                        entryValidatedForPasskey(entry)
                }
            }
        )
    }

    private fun finishForEntryResult(entry: EntryInfo) {
        // Assign entry callback as a result
        try {
            val bundle = buildEntryResult(entry)
            val intentEntry = Intent()
            intentEntry.putExtras(bundle)
            setResult(RESULT_OK, intentEntry)
            super.finish()
        } catch (e: Exception) {
            // Exception when parcelable can't be done
            Log.e(TAG, "Cant add entry as result", e)
        }
    }

    enum class RegistrationType {
        UPDATE, CREATE
    }

    companion object {

        private val TAG = EntryEditActivity::class.java.name

        // Keys for current Activity
        private const val KEY_ENTRY = "entry"
        private const val KEY_PARENT = "parent"
        const val ADD_OR_UPDATE_ENTRY_KEY = "ADD_OR_UPDATE_ENTRY_KEY"

        fun registerForEntryResult(
            activity: FragmentActivity,
            entryAddedOrUpdatedListener: (EntryId?) -> Unit
        ): ActivityResultLauncher<Intent> {
            return activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    entryAddedOrUpdatedListener.invoke(
                        result.data?.getParcelableExtraCompat(ADD_OR_UPDATE_ENTRY_KEY)
                    )
                } else {
                    entryAddedOrUpdatedListener.invoke(null)
                }
            }
        }

        /**
         * Launch EntryEditActivity to update an existing entry or to add a new entry in an existing group
         */
        fun launch(
            activity: Activity,
            database: ContextualDatabase,
            registrationType: RegistrationType,
            nodeId: NodeId<*>,
            activityResultLauncher: ActivityResultLauncher<Intent>
        ) {
            if (database.loaded && !database.isReadOnly) {
                if (TimeoutHelper.checkTimeAndLockIfTimeout(activity)) {
                    val intent = Intent(activity, EntryEditActivity::class.java)
                    when (registrationType) {
                        RegistrationType.UPDATE -> intent.putExtra(KEY_ENTRY, nodeId)
                        RegistrationType.CREATE -> intent.putExtra(KEY_PARENT, nodeId)
                    }
                    activityResultLauncher.launch(intent)
                }
            }
        }

        /**
         * Launch EntryEditActivity to add a new entry in special selection
         */
        fun launchForSelection(
            context: Context,
            database: ContextualDatabase,
            typeMode: TypeMode,
            groupId: GroupId,
            searchInfo: SearchInfo? = null,
            activityResultLauncher: ActivityResultLauncher<Intent>? = null,
        ) {
            if (database.loaded && !database.isReadOnly) {
                if (TimeoutHelper.checkTimeAndLockIfTimeout(context)) {
                    val intent = Intent(context, EntryEditActivity::class.java)
                    intent.putExtra(KEY_PARENT, groupId)
                    EntrySelectionHelper.startActivityForSelectionModeResult(
                        context = context,
                        intent = intent,
                        typeMode = typeMode,
                        searchInfo = searchInfo,
                        activityResultLauncher = activityResultLauncher
                    )
                }
            }
        }

        /**
         * Launch EntryEditActivity to update an updated entry or register a new entry (from autofill)
         */
        fun launchForRegistration(
            context: Context,
            database: ContextualDatabase,
            nodeId: NodeId<*>,
            registerInfo: RegisterInfo? = null,
            typeMode: TypeMode,
            registrationType: RegistrationType,
            activityResultLauncher: ActivityResultLauncher<Intent>? = null,
        ) {
            if (database.loaded && !database.isReadOnly) {
                if (TimeoutHelper.checkTimeAndLockIfTimeout(context)) {
                    val intent = Intent(context, EntryEditActivity::class.java)
                    when (registrationType) {
                        RegistrationType.UPDATE -> intent.putExtra(KEY_ENTRY, nodeId)
                        RegistrationType.CREATE -> intent.putExtra(KEY_PARENT, nodeId)
                    }
                    EntrySelectionHelper.startActivityForRegistrationModeResult(
                        context,
                        activityResultLauncher,
                        intent,
                        registerInfo,
                        typeMode
                    )
                }
            }
        }
    }
}
