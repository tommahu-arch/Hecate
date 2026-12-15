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

import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_ADVANCE_HOTP_TASK
import io.hecate.auth.favicon.CircleIcon
import io.hecate.auth.favicon.FaviconIcons
import io.hecate.auth.favicon.IconDialogFragment
import io.hecate.auth.favicon.IconTarget
import io.hecate.auth.favicon.IconViewModel
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_SET_ENTRY_ICONS_TASK
import io.hecate.auth.database.element.icon.IconImage
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.google.android.material.snackbar.Snackbar
import io.hecate.auth.breach.BreachCheck
import io.hecate.auth.model.FieldProtection
import io.hecate.auth.view.TemplateView
import io.hecate.auth.inputstick.InputStickTyping
import android.widget.Toast
import android.os.Build
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.viewModels
import androidx.appcompat.widget.Toolbar
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.BlendModeColorFilterCompat
import androidx.core.graphics.BlendModeCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.appbar.CollapsingToolbarLayout
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.tabs.TabLayout
import io.hecate.auth.R
import io.hecate.auth.activities.fragments.EntryFragment
import io.hecate.auth.activities.helpers.ExternalFileHelper.registerCreateFile
import io.hecate.auth.activities.helpers.ExternalFileHelper.createFile
import io.hecate.auth.activities.legacy.DatabaseLockActivity
import io.hecate.auth.adapters.TagsAdapter
import io.hecate.auth.credentialprovider.SpecialMode
import io.hecate.auth.credentialprovider.UserVerificationActionType
import io.hecate.auth.credentialprovider.UserVerificationData
import io.hecate.auth.credentialprovider.UserVerificationHelper.Companion.checkUserVerification
import io.hecate.auth.credentialprovider.magikeyboard.MagikeyboardService
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Attachment
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.Field
import io.hecate.auth.database.element.Tags
import io.hecate.auth.database.element.template.TemplateField
import io.hecate.auth.database.helper.getLocalizedName
import io.hecate.auth.education.EntryActivityEducation
import io.hecate.auth.model.EntryAttachmentState
import io.hecate.auth.services.AttachmentFileNotificationService
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_DELETE_ENTRY_HISTORY
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_RESTORE_ENTRY_HISTORY
import io.hecate.auth.settings.PreferencesUtil
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.tasks.AttachmentFileBinderManager
import io.hecate.auth.timeout.TimeoutHelper
import io.hecate.auth.timeout.timeoutCopyToClipboard
import io.hecate.auth.utils.getParcelableExtraCompat
import io.hecate.auth.view.WindowInsetPosition
import io.hecate.auth.view.applyWindowInsets
import io.hecate.auth.view.changeControlColor
import io.hecate.auth.view.changeTitleColor
import io.hecate.auth.view.hideByFading
import io.hecate.auth.view.setTransparentNavigationBar
import io.hecate.auth.view.showByFading
import io.hecate.auth.view.showError
import io.hecate.auth.viewmodels.AttachmentsViewModel
import io.hecate.auth.viewmodels.EntryViewModel
import io.hecate.auth.viewmodels.UserVerificationViewModel
import kotlinx.coroutines.launch
import java.util.EnumSet

class EntryActivity : DatabaseLockActivity() {

    private var container: View? = null
    private var coordinatorError: CoordinatorLayout? = null
    private var coordinatorLayout: CoordinatorLayout? = null
    private var collapsingToolbarLayout: CollapsingToolbarLayout? = null
    private var appBarLayout: AppBarLayout? = null
    private var titleIconView: ImageView? = null
    private var historyView: View? = null
    private var tagsListView: RecyclerView? = null
    private var entryContentTab: TabLayout? = null
    private var tagsAdapter: TagsAdapter? = null
    private var entryProgress: LinearProgressIndicator? = null
    private var lockView: View? = null
    private var toolbar: Toolbar? = null
    private var loadingView: ProgressBar? = null
    private var editFab: FloatingActionButton? = null

    private val mEntryViewModel: EntryViewModel by viewModels()
    private val mIconViewModel: IconViewModel by viewModels()
    private val mAttachmentsViewModel: AttachmentsViewModel by viewModels()
    private val mUserVerificationViewModel: UserVerificationViewModel by viewModels()

    private val mEntryActivityEducation = EntryActivityEducation(this)

    private var mAttachmentFileBinderManager: AttachmentFileBinderManager = AttachmentFileBinderManager()
    private var mAttachmentSelected: Attachment? = null
    private var createAttachmentResultLauncher: ActivityResultLauncher<String> = registerCreateFile { uri ->
        mAttachmentSelected?.let { attachment ->
            uri?.let {
                mAttachmentFileBinderManager.startDownloadAttachment(
                    activity = this@EntryActivity,
                    downloadFileUri = uri,
                    attachment
                )
            }
            mAttachmentSelected = null
        }
    }

    private var mEntryActivityResultLauncher = EntryEditActivity.registerForEntryResult(this) { entryId ->
        entryId?.let {
            // Reload the current id from database
            mEntryViewModel.loadDatabase(mDatabase)
        }
    }

    override fun manageDatabaseInfo(): Boolean = true

    override fun errorCoordinatorView(): View? = coordinatorError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_entry)

        toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)

        // Get views
        container = findViewById(R.id.activity_entry_container)
        coordinatorError = findViewById(R.id.error_coordinator)
        coordinatorLayout = findViewById(R.id.toolbar_coordinator)
        collapsingToolbarLayout = findViewById(R.id.toolbar_layout)
        appBarLayout = findViewById(R.id.app_bar)
        titleIconView = findViewById(R.id.entry_icon)
        historyView = findViewById(R.id.history_container)
        tagsListView = findViewById(R.id.entry_tags_list_view)
        entryContentTab = findViewById(R.id.entry_content_tab)
        entryProgress = findViewById(R.id.entry_progress)
        lockView = findViewById(R.id.lock_button)
        loadingView = findViewById(R.id.loading)
        editFab = findViewById(R.id.entry_edit_fab)

        // To apply fit window with transparency
        setTransparentNavigationBar {
            // To fix margin with API 27
            ViewCompat.setOnApplyWindowInsetsListener(collapsingToolbarLayout!!, null)
            container?.applyWindowInsets(EnumSet.of(
                WindowInsetPosition.TOP_MARGINS,
                WindowInsetPosition.BOTTOM_MARGINS,
                WindowInsetPosition.START_MARGINS,
                WindowInsetPosition.END_MARGINS,
            ))
        }

        // Empty title
        collapsingToolbarLayout?.title = " "
        toolbar?.title = " "

        // Set the theme to retrieve the toolbar color
        theme.obtainStyledAttributes(intArrayOf(R.attr.colorSecondary)).also { taColorSecondary ->
            mEntryViewModel.colorSecondary = taColorSecondary.getColor(0, Color.BLACK)
        }.recycle()
        theme.obtainStyledAttributes(intArrayOf(R.attr.colorSurface)).also { taColorSurface ->
            mEntryViewModel.colorSurface = taColorSurface.getColor(0, Color.BLACK)
        }.recycle()
        theme.obtainStyledAttributes(intArrayOf(R.attr.colorOnSurface)).also { taColorOnSurface ->
            mEntryViewModel.colorOnSurface = taColorOnSurface.getColor(0, Color.BLACK)
        }.recycle()
        theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground)).also { taColorBackground ->
            mEntryViewModel.colorBackground = taColorBackground.getColor(0, Color.BLACK)
        }.recycle()

        // Init Tags adapter
        tagsAdapter = TagsAdapter(this)
        tagsListView?.apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = tagsAdapter
            isFocusable = false
        }

        // Init content tab
        entryContentTab?.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                mEntryViewModel.onSectionSelected(EntryViewModel.EntrySection.
                    getEntrySectionByPosition(tab?.position ?: 0)
                )
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}

            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        // Get Entry from UUID
        try {
            intent.getParcelableExtraCompat<EntryId>(KEY_ENTRY)?.let { mainEntryId ->
                intent.removeExtra(KEY_ENTRY)
                val historyPosition = intent.getIntExtra(KEY_ENTRY_HISTORY_POSITION, -1)
                intent.removeExtra(KEY_ENTRY_HISTORY_POSITION)

                mEntryViewModel.loadEntry(mainEntryId, historyPosition)
            }
        } catch (_: ClassCastException) {
            Log.e(TAG, "Unable to retrieve the entry key")
        }

        titleIconView?.setOnClickListener {
            mEntryViewModel.sendToMagikeyboard()
        }

        titleIconView?.setOnLongClickListener {
            changeIcon()
            true
        }

        lockView?.setOnClickListener {
            lockAndExit()
        }

        editFab?.setOnClickListener {
            requestEdition()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mIconViewModel.state.collect { state ->
                        if (state is IconViewModel.State.Finished)
                            useDownloadedIcon(state)
                    }
                }
                launch {
                    mEntryViewModel.entryUIState.collect { entryState ->
                        // Define Loading
                        if (entryState.loaded)
                            loadingView?.hideByFading()
                        else
                            loadingView?.showByFading()
                        val entryInfo = entryState.entryInfo
                        // Assign title text
                        val entryTitle = entryInfo?.title?.ifEmpty { entryInfo.nodeId.toString() } ?: ""
                        collapsingToolbarLayout?.title = entryTitle
                        toolbar?.title = entryTitle
                        // Assign tags
                        val tags = entryInfo?.tags ?: Tags()
                        tagsListView?.visibility = if (tags.isEmpty()) View.GONE else View.VISIBLE
                        tagsAdapter?.setTags(tags)
                        // Icon
                        titleIconView?.background?.colorFilter = BlendModeColorFilterCompat
                            .createBlendModeColorFilterCompat(entryState.iconBackgroundColor, BlendModeCompat.SRC_IN)
                        entryInfo?.icon?.let { icon ->
                            titleIconView?.let { iconView ->
                                mDatabase?.let { database ->
                                    CircleIcon.assign(iconView, database, icon, entryState.iconColor)
                                }
                            }
                        }
                        // Toolbar customization
                        val toolbarColor = entryState.toolbarColor
                        val onToolbarColor = entryState.onToolbarColor
                        collapsingToolbarLayout?.setBackgroundColor(toolbarColor)
                        collapsingToolbarLayout?.contentScrim = (toolbarColor).toDrawable()
                        toolbar?.changeControlColor(onToolbarColor)
                        collapsingToolbarLayout?.changeTitleColor(onToolbarColor)
                        // Manage FAB visibility
                        editFab?.visibility = if (!entryState.isReadOnly
                            && entryState.showFloatingActionButton) View.VISIBLE else View.GONE
                        // Assign history dedicated view
                        historyView?.visibility = if (entryState.showHistoryView) View.VISIBLE else View.GONE
                        // Refresh Menu
                        invalidateOptionsMenu()
                    }
                }
                launch {
                    mEntryViewModel.entryEvents.collect { event ->
                        when (event) {
                            is EntryViewModel.EntryEvent.EntryLoaded -> {
                                // To sort by access
                                touchEntry(event.entryInfo)
                                warnIfBreached(event.entryInfo.password.copyOf())
                            }
                            is EntryViewModel.EntryEvent.SectionSelected -> {
                                // Update section selection
                                entryContentTab?.getTabAt(event.section.position)?.select()
                            }
                            is EntryViewModel.EntryEvent.AddToMagikeyboard -> {
                                MagikeyboardService.addEntry(
                                    context = this@EntryActivity,
                                    entry = event.entryInfo,
                                    autoSwitchKeyboard = event.autoSwitch,
                                    notify = true
                                )
                            }
                            is EntryViewModel.EntryEvent.AttachmentSelected -> {
                                mAttachmentSelected = event.attachment
                                createFile(
                                    createFileResultLauncher = createAttachmentResultLauncher,
                                    titleString = event.attachment.name
                                )
                            }
                            is EntryViewModel.EntryEvent.HistorySelected -> {
                                mDatabase?.let { database ->
                                    launch(
                                        activity = this@EntryActivity,
                                        database = database,
                                        entryId = event.entryHistory.nodeId,
                                        historyPosition = event.entryHistory.historyPosition,
                                        activityResultLauncher = mEntryActivityResultLauncher
                                    )
                                }
                            }
                            is EntryViewModel.EntryEvent.RequestCopyProtectedField -> {
                                // Only request the User Verification if the field is protected and not shown
                                if (mDatabaseAllowUserVerification
                                    && event.fieldProtection.field.protectedValue.isProtected
                                    && event.fieldProtection.needUserVerificationToReveal
                                    && !event.fieldProtection.isRevealed) {
                                    mDatabase?.let { database ->
                                        checkUserVerification(
                                            userVerificationViewModel = mUserVerificationViewModel,
                                            dataToVerify = UserVerificationData(
                                                actionType = UserVerificationActionType.COPY_PROTECTED_FIELD,
                                                database = database,
                                                fieldProtection = event.fieldProtection,
                                            )
                                        )
                                    }
                                } else {
                                    // Copy field value directly without user verification
                                    copyToClipboard(event.fieldProtection.field)
                                }
                            }
                            is EntryViewModel.EntryEvent.RequestTypeField -> {
                                verifiedThen(event.fieldProtection,
                                    UserVerificationActionType.TYPE_PROTECTED_FIELD)
                            }
                            is EntryViewModel.EntryEvent.ChangeFieldProtectionRequested -> {
                                mDatabase?.let { database ->
                                    if (mDatabaseAllowUserVerification
                                        && event.fieldProtection.needUserVerificationToReveal
                                        && !event.fieldProtection.isRevealed) {
                                        checkUserVerification(
                                            userVerificationViewModel = mUserVerificationViewModel,
                                            dataToVerify = UserVerificationData(
                                                actionType = UserVerificationActionType.SHOW_PROTECTED_FIELD,
                                                database = database,
                                                fieldProtection = event.fieldProtection
                                            )
                                        )
                                    } else {
                                        // Toggle field protection directly without user verification
                                        mEntryViewModel.updateProtectionField(
                                            fieldProtection = event.fieldProtection,
                                            isRevealed = !event.fieldProtection.isRevealed
                                        )
                                    }
                                }
                            }
                            is EntryViewModel.EntryEvent.Close -> {
                                finish()
                            }
                        }
                    }
                }
                launch {
                    mEntryViewModel.onTotpProgressUpdated.collect { totpProgress ->
                        if (totpProgress != null) {
                            entryProgress?.apply {
                                if (max != totpProgress.max)
                                    max = totpProgress.max
                                setProgressCompat(totpProgress.progress, true)
                                showByFading()
                            }
                        } else {
                            entryProgress?.hideByFading()
                        }
                    }
                }
                launch {
                    mUserVerificationViewModel.onUserVerificationCanceled.collect { result ->
                        coordinatorLayout?.showError(result.error, R.id.entry_content_tab)
                    }
                }
                launch {
                    mUserVerificationViewModel.onUserVerificationSucceeded.collect { data ->
                        when (data.actionType) {
                            UserVerificationActionType.SHOW_PROTECTED_FIELD -> {
                                // Unprotect field by its view
                                data.fieldProtection?.let { field ->
                                    mEntryViewModel.updateProtectionField(
                                        fieldProtection = field,
                                        isRevealed = true
                                    )
                                }
                            }
                            UserVerificationActionType.COPY_PROTECTED_FIELD -> {
                                // Copy field value
                                copyToClipboard(data.fieldProtection?.field)
                            }
                            UserVerificationActionType.TYPE_PROTECTED_FIELD,
                            UserVerificationActionType.TYPE_LOGIN -> {
                                typeOut(data.fieldProtection, data.actionType)
                            }
                            UserVerificationActionType.EDIT_ENTRY -> {
                                // Edit Entry
                                editEntry(data.database, data.entryId)
                            }
                            UserVerificationActionType.DISABLE_USER_VERIFICATION -> {
                                setUserVerification(false)
                            }
                            else -> {}
                        }
                    }
                }
            }
        }
    }

    private fun warnIfBreached(password: CharArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M
            || !BreachCheck.isEnabled(this)
            || !BreachCheck.isCheckable(password)) return
        lifecycleScope.launch {
            val breached = try {
                withContext(Dispatchers.IO) { BreachCheck(applicationContext).isBreached(password) }
            } catch (e: Exception) {
                // Asked again the next time the entry is opened
                Log.e(TAG, "Unable to check the password", e)
                false
            } finally {
                password.fill('\u0000')
            }
            if (breached) {
                coordinatorLayout?.let {
                    Snackbar.make(it, R.string.breach_warning, Snackbar.LENGTH_INDEFINITE)
                        .setAction(android.R.string.ok) {}
                        .show()
                }
            }
        }
    }

    /** Typing a hidden value needs the same verification as copying it. */
    private fun verifiedThen(fieldProtection: FieldProtection, action: UserVerificationActionType) {
        if (mDatabaseAllowUserVerification
            && fieldProtection.field.protectedValue.isProtected
            && fieldProtection.needUserVerificationToReveal
            && !fieldProtection.isRevealed) {
            mDatabase?.let { database ->
                checkUserVerification(
                    userVerificationViewModel = mUserVerificationViewModel,
                    dataToVerify = UserVerificationData(
                        actionType = action,
                        database = database,
                        fieldProtection = fieldProtection,
                    )
                )
            }
        } else {
            typeOut(fieldProtection, action)
        }
    }

    private fun templateView(): TemplateView? = findViewById(R.id.entry_template)

    private fun typeOut(fieldProtection: FieldProtection?, action: UserVerificationActionType) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val field = fieldProtection?.field ?: return
        val value = field.protectedValue.toString().toCharArray()
        if (action == UserVerificationActionType.TYPE_LOGIN) {
            InputStickTyping.login(this, templateView()?.getUsername() ?: CharArray(0), value)
        } else {
            val otpElement = templateView()?.getOtpElement(field.name)
            if (otpElement != null) {
                InputStickTyping.code(this, field.name, otpElement,
                    PreferencesUtil.getOtpCopyNextSeconds(this))
            } else {
                InputStickTyping.field(this, field.name, value)
            }
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            InputStickTyping.cancel()
        }
        super.onDestroy()
    }

    private fun copyToClipboard(field: Field?) {
        field?.let {
            timeoutCopyToClipboard(
                label = TemplateField.getLocalizedName(this@EntryActivity, field.name),
                value = field.protectedValue.toString(),
                sensitive = field.protectedValue.isProtected
            )
        }
    }

    override fun finishActivityIfReloadRequested(): Boolean = false

    override fun viewToInvalidateTimeout(): View? = coordinatorLayout

    override fun watchesRemoteChanges(): Boolean = true

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        super.onDatabaseRetrieved(database)
        mEntryViewModel.loadDatabase(database)
    }

    private val mIconPickerLauncher = IconPickerActivity.registerIconSelectionForResult(this) { icon ->
        val entry = mEntryViewModel.mainEntryId?.let { mDatabase?.getEntryById(it) }
            ?: return@registerIconSelectionForResult
        // The picker also answers when nothing was chosen
        if (icon.standard.id != entry.icon.standard.id || icon.custom.uuid != entry.icon.custom.uuid)
            setEntryIcons(mapOf(entry.nodeId to icon))
    }

    /** Only for the current version of an entry which can be written */
    private fun changeIcon() {
        val database = mDatabase ?: return
        if (database.isReadOnly || mEntryViewModel.entryIsHistory) return
        val entry = mEntryViewModel.mainEntryId?.let { database.getEntryById(it) } ?: return
        IconPickerActivity.launch(this, IconImage(entry.icon), mIconPickerLauncher, entry.title, entry.url)
    }

    /** The icon pack first, then the site of the entry; the user is asked before anything is sent */
    private fun downloadIcon() {
        val database = mDatabase ?: return
        if (database.isReadOnly || mEntryViewModel.entryIsHistory) return
        val entry = mEntryViewModel.mainEntryId?.let { database.getEntryById(it) } ?: return
        mIconViewModel.startBulk(mapOf(entry.nodeId to IconTarget.of(entry)))
        IconDialogFragment.show(supportFragmentManager)
    }

    private fun useDownloadedIcon(finished: IconViewModel.State.Finished) {
        val database = mDatabase ?: return
        mIconViewModel.consume()
        val icons = FaviconIcons.addToDatabase(database, finished.images)
        if (icons.isNotEmpty())
            setEntryIcons(icons.mapValues { IconImage(it.value) })
        coordinatorLayout?.let {
            Snackbar.make(it, getString(R.string.favicon_result, icons.size, finished.total),
                Snackbar.LENGTH_LONG).show()
        }
    }

    fun newHotpCode() {
        mEntryViewModel.mainEntryId?.let { advanceHotp(it) }
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        super.onDatabaseActionFinished(database, actionTask, result)
        when (actionTask) {
            ACTION_DATABASE_ADVANCE_HOTP_TASK,
            ACTION_DATABASE_SET_ENTRY_ICONS_TASK -> {
                mEntryViewModel.loadEntry(mEntryViewModel.mainEntryId)
            }
            ACTION_DATABASE_RESTORE_ENTRY_HISTORY,
            ACTION_DATABASE_DELETE_ENTRY_HISTORY -> {
                // Close the current activity after a history action
                if (result.isSuccess)
                    finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()

        // Show the lock button
        lockView?.visibility = if (PreferencesUtil.showLockDatabaseButton(this)) {
            View.VISIBLE
        } else {
            View.GONE
        }

        // To show the attachment download progress
        mAttachmentFileBinderManager.apply {
            registerProgressTask(this@EntryActivity)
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

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        super.onCreateOptionsMenu(menu)
        if (mEntryViewModel.databaseActionsAllowed()) {
            val inflater = menuInflater
            inflater.inflate(R.menu.database, menu)

            if (mEntryViewModel.entryHistoryActionsAllowed()) {
                inflater.inflate(R.menu.entry_history, menu)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                menu.add(Menu.NONE, R.id.menu_type_login, Menu.NONE, R.string.inputstick_login)
                    .setIcon(R.drawable.ic_usb_stick_24dp)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            }

            // Show education views
            Handler(Looper.getMainLooper()).post {
                performedNextEducation(menu)
            }
        }
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu?): Boolean {
        if (!mEntryViewModel.saveDatabaseActionAllowed()) {
            menu?.findItem(R.id.menu_save_database)?.isVisible = false
        }
        if (!mEntryViewModel.mergeDatabaseActionAllowed()
            || !mEntryViewModel.mergeButtonNeeded()
            || mSpecialMode != SpecialMode.DEFAULT) {
            menu?.findItem(R.id.menu_merge_database)?.isVisible = false
        }
        if (!mEntryViewModel.reloadButtonNeeded(this)
            || !mEntryViewModel.reloadDatabaseActionAllowed()
            || mSpecialMode != SpecialMode.DEFAULT) {
            menu?.findItem(R.id.menu_reload_database)?.isVisible = false
        }
        // Only for the current version of an entry which can be written
        if (mDatabase?.isReadOnly != false || mEntryViewModel.entryIsHistory) {
            menu?.findItem(R.id.menu_download_icons)?.isVisible = false
        }
        menu?.findItem(R.id.menu_user_verification)?.let {
            showUserVerification(it)
            if (mDatabase?.isReadOnly != false) it.isVisible = false
        }
        mEntryViewModel.applyToolbarColors()
        return super.onPrepareOptionsMenu(menu)
    }

    private fun performedNextEducation(menu: Menu) {
        val entryFragment = supportFragmentManager.findFragmentByTag(ENTRY_FRAGMENT_TAG)
                as? EntryFragment?
        val entryFieldCopyView: View? = entryFragment?.firstEntryFieldCopyView()
        val entryCopyEducationPerformed = entryFieldCopyView != null
                && mEntryActivityEducation.checkAndPerformedEntryCopyEducation(
                entryFieldCopyView,
                {
                    val appNameString = getString(R.string.app_name)
                    timeoutCopyToClipboard(
                        label = appNameString,
                        value = appNameString,
                        sensitive = false
                    )
                },
                {
                    performedNextEducation(menu)
                })

        if (!entryCopyEducationPerformed) {
            val menuEditView = editFab
            // entryEditEducationPerformed
            menuEditView != null && mEntryActivityEducation.checkAndPerformedEntryEditEducation(
                    menuEditView,
                    {
                        requestEdition()
                    },
                    {
                        performedNextEducation(menu)
                    }
            )
        }
    }

    private fun requestEdition() {
        if (mDatabaseAllowUserVerification) {
            mDatabase?.let { database ->
                checkUserVerification(
                    userVerificationViewModel = mUserVerificationViewModel,
                    dataToVerify = UserVerificationData(
                        actionType = UserVerificationActionType.EDIT_ENTRY,
                        database = database,
                        entryId = mEntryViewModel.mainEntryId
                    )
                )
            }
        } else {
            editEntry(mDatabase, mEntryViewModel.mainEntryId)
        }
    }

    private fun editEntry(database: ContextualDatabase?, entryId: EntryId?) {
        database?.let { database ->
            entryId?.let { entryId ->
                EntryEditActivity.launch(
                    activity = this@EntryActivity,
                    database = database,
                    registrationType = EntryEditActivity.RegistrationType.UPDATE,
                    nodeId = entryId,
                    activityResultLauncher = mEntryActivityResultLauncher
                )
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_restore_entry_history -> {
                mEntryViewModel.mainEntryId?.let { mainEntryId ->
                    restoreEntryHistory(
                        mainEntryId,
                        mEntryViewModel.historyPosition
                    )
                }
            }
            R.id.menu_delete_entry_history -> {
                mEntryViewModel.mainEntryId?.let { mainEntryId ->
                    deleteEntryHistory(
                        mainEntryId,
                        mEntryViewModel.historyPosition
                    )
                }
            }
            R.id.menu_type_login -> {
                val password = templateView()?.getPasswordProtection()
                if (password == null) {
                    Toast.makeText(this, R.string.inputstick_no_password, Toast.LENGTH_LONG).show()
                } else {
                    verifiedThen(password, UserVerificationActionType.TYPE_LOGIN)
                }
            }
            R.id.menu_user_verification -> {
                // Turning it off asks for the verification once, turning it on asks nothing
                val database = mDatabase
                if (database != null && mDatabaseAllowUserVerification) {
                    checkUserVerification(
                        userVerificationViewModel = mUserVerificationViewModel,
                        dataToVerify = UserVerificationData(
                            actionType = UserVerificationActionType.DISABLE_USER_VERIFICATION,
                            database = database
                        )
                    )
                } else {
                    setUserVerification(true)
                }
            }
            R.id.menu_download_icons -> downloadIcon()
            R.id.menu_save_database -> {
                saveDatabase()
            }
            R.id.menu_merge_database -> {
                mergeDatabase()
            }
            R.id.menu_reload_database -> {
                reloadDatabase()
            }
            android.R.id.home -> finish() // close this activity and return to preview activity (if there is any)
        }
        return super.onOptionsItemSelected(item)
    }

    override fun finish() {
        // Transit data in previous Activity after an update
        Intent().apply {
            putExtra(EntryEditActivity.ADD_OR_UPDATE_ENTRY_KEY, mEntryViewModel.mainEntryId)
            setResult(RESULT_OK, this)
        }
        super.finish()
    }

    companion object {
        private val TAG = EntryActivity::class.java.name

        const val KEY_ENTRY = "KEY_ENTRY"
        const val KEY_ENTRY_HISTORY_POSITION = "KEY_ENTRY_HISTORY_POSITION"

        const val ENTRY_FRAGMENT_TAG = "ENTRY_FRAGMENT_TAG"

        /**
         * Open standard or history Entry activity
         */
        fun launch(
            activity: Activity,
            database: ContextualDatabase,
            entryId: EntryId,
            historyPosition: Int? = null,
            activityResultLauncher: ActivityResultLauncher<Intent>
        ) {
            if (database.loaded) {
                if (TimeoutHelper.checkTimeAndLockIfTimeout(activity)) {
                    val intent = Intent(activity, EntryActivity::class.java)
                    intent.putExtra(KEY_ENTRY, entryId)
                    historyPosition?.let {
                        intent.putExtra(KEY_ENTRY_HISTORY_POSITION, historyPosition)
                    }
                    activityResultLauncher.launch(intent)
                }
            }
        }
    }
}
