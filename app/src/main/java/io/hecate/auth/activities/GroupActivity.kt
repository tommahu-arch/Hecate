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

import io.hecate.auth.otp.importer.OtpMoveDialog
import io.hecate.auth.model.PasskeyMove
import io.hecate.auth.view.MoveTargetDialog
import androidx.appcompat.app.AlertDialog
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_IMPORT_OTP_TASK
import io.hecate.auth.otp.importer.PendingOtpImport
import io.hecate.auth.otp.importer.OtpImportViewModel
import io.hecate.auth.otp.importer.OtpImportDialogFragment
import io.hecate.auth.otp.importer.ExistingEntry
import io.hecate.auth.database.element.icon.IconImage
import io.hecate.auth.database.element.Group
import com.google.android.material.snackbar.Snackbar
import io.hecate.auth.favicon.IconViewModel
import io.hecate.auth.favicon.FaviconIcons
import io.hecate.auth.favicon.FaviconFetcher
import io.hecate.auth.favicon.IconDialogFragment
import io.hecate.auth.favicon.IconTarget
import io.hecate.auth.database.element.icon.IconImageStandard
import com.google.android.material.chip.Chip
import io.hecate.auth.filter.FilterController
import android.app.Activity
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.graphics.PorterDuff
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
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.viewModels
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.view.ActionMode
import androidx.appcompat.widget.Toolbar
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.GravityCompat
import androidx.core.view.isVisible
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.timepicker.MaterialTimePicker.Builder
import io.hecate.auth.R
import io.hecate.auth.activities.dialogs.GroupDialogFragment
import io.hecate.auth.activities.dialogs.GroupEditDialogFragment
import io.hecate.auth.activities.dialogs.MainCredentialDialogFragment
import io.hecate.auth.activities.dialogs.SortDialogFragment
import io.hecate.auth.activities.fragments.GroupFragment
import io.hecate.auth.activities.fragments.SearchFragment
import io.hecate.auth.activities.helpers.ExternalFileHelper
import io.hecate.auth.activities.helpers.ExternalFileHelper.createDatabaseFile
import io.hecate.auth.activities.helpers.ExternalFileHelper.openFile
import io.hecate.auth.activities.helpers.ExternalFileHelper.registerCreateDatabaseFile
import io.hecate.auth.activities.helpers.ExternalFileHelper.registerOpenFile
import io.hecate.auth.activities.legacy.DatabaseLockActivity
import io.hecate.auth.adapters.BreadcrumbAdapter
import io.hecate.auth.credentialprovider.EntrySelectionHelper
import io.hecate.auth.credentialprovider.EntrySelectionHelper.addSearchInfo
import io.hecate.auth.credentialprovider.EntrySelectionHelper.buildSpecialModeResponseAndSetResult
import io.hecate.auth.credentialprovider.EntrySelectionHelper.removeInfo
import io.hecate.auth.credentialprovider.EntrySelectionHelper.removeModes
import io.hecate.auth.credentialprovider.EntrySelectionHelper.retrieveSearchInfo
import io.hecate.auth.credentialprovider.SpecialMode
import io.hecate.auth.credentialprovider.TypeMode
import io.hecate.auth.credentialprovider.UserVerificationActionType
import io.hecate.auth.credentialprovider.UserVerificationData
import io.hecate.auth.credentialprovider.UserVerificationHelper.Companion.checkUserVerification
import io.hecate.auth.credentialprovider.passkey.util.PasskeyHelper.buildPasskeyResponseAndSetResult
import io.hecate.auth.credentialprovider.passkey.util.PasswordHelper.buildPasswordResponseAndSetResult
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.DateInstant
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.exception.AppOriginSignatureMismatchException
import io.hecate.auth.database.exception.RegisterInReadOnlyDatabaseException
import io.hecate.auth.database.helper.SearchHelper
import io.hecate.auth.education.GroupActivityEducation
import io.hecate.auth.model.DataTime
import io.hecate.auth.model.EntryInfo
import io.hecate.auth.model.GroupInfo
import io.hecate.auth.model.NodeInfo
import io.hecate.auth.model.RegisterInfo
import io.hecate.auth.model.SearchInfo
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_COPY_NODES_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_MOVE_NODES_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_TOUCH_ENTRY_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_TOUCH_GROUP_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_UPDATE_ENTRY_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_UPDATE_GROUP_TASK
import io.hecate.auth.services.DatabaseTaskNotificationService.Companion.getNewEntry
import io.hecate.auth.settings.PreferencesUtil
import io.hecate.auth.settings.SettingsActivity
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.timeout.TimeoutHelper
import io.hecate.auth.utils.KeyboardUtil.hideKeyboard
import io.hecate.auth.utils.TimeUtil.datePickerToDataDate
import io.hecate.auth.view.AddNodeButtonView
import io.hecate.auth.view.NavigationDatabaseView
import io.hecate.auth.view.ToolbarAction
import io.hecate.auth.view.WindowInsetPosition
import io.hecate.auth.view.applyWindowInsets
import io.hecate.auth.view.hideByFading
import io.hecate.auth.view.setTransparentNavigationBar
import io.hecate.auth.view.showByFading
import io.hecate.auth.view.showError
import io.hecate.auth.view.toastError
import io.hecate.auth.view.updateButtonPaddingStart
import io.hecate.auth.viewmodels.GroupEditViewModel
import io.hecate.auth.viewmodels.GroupViewModel
import io.hecate.auth.viewmodels.GroupViewModel.NodeActionMode
import io.hecate.auth.viewmodels.MainCredentialDialogViewModel
import io.hecate.auth.viewmodels.NodeEditViewModel
import io.hecate.auth.viewmodels.SearchViewModel
import io.hecate.auth.viewmodels.UserVerificationViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.util.EnumSet


class GroupActivity : DatabaseLockActivity(), OtpImportDialogFragment.Importer {

    // Views
    private var header: ViewGroup? = null
    private var footer: ViewGroup? = null
    private var drawerLayout: DrawerLayout? = null
    private var constraintLayout: ConstraintLayout? = null
    private var databaseNavView: NavigationDatabaseView? = null
    private var coordinatorLayout: CoordinatorLayout? = null
    private var coordinatorError: CoordinatorLayout? = null
    private var lockView: View? = null
    private var toolbar: Toolbar? = null
    private var databaseModifiedView: ImageView? = null
    private var databaseColorView: ImageView? = null
    private var databaseNameView: TextView? = null
    private var toolbarAction: ToolbarAction? = null
    private var numberChildrenView: TextView? = null
    private var addNodeButtonView: AddNodeButtonView? = null
    private var breadcrumbListView: RecyclerView? = null
    private var searchView: ViewGroup? = null
    private var loadingView: ProgressBar? = null

    private val mGroupViewModel: GroupViewModel by viewModels()
    private val mIconViewModel: IconViewModel by viewModels()
    private val mOtpImportViewModel: OtpImportViewModel by viewModels()
    private var mImportedCount = 0
    private val mOtpExportPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        mPickedExport = uri
        openPickedExport()
    }
    private var mPickedExport: Uri? = null
    private val mGroupEditViewModel: GroupEditViewModel by viewModels()
    private val mSearchViewModel: SearchViewModel by viewModels()
    private val mMainCredentialDialogViewModel: MainCredentialDialogViewModel by viewModels()
    private val mUserVerificationViewModel: UserVerificationViewModel by viewModels()

    private val mGroupActivityEducation = GroupActivityEducation(this)

    private var mBreadcrumbAdapter: BreadcrumbAdapter? = null

    private var activeActionMode: ActionMode? = null

    // Manage "merge from" and "save to"
    private var openDatabaseToMergeFileResultLauncher: ExternalFileHelper.OpenFileResultLauncher = registerOpenFile { uri ->
        launchDialogToAskMainCredential(uri)
    }
    private var createDatabaseBackupFileResultLauncher: ActivityResultLauncher<String> = registerCreateDatabaseFile { uri ->
        uri?.let {
            saveDatabaseTo(it)
        }
    }

    private val mEntryActivityResultLauncher = EntryEditActivity.registerForEntryResult(this) { entryId ->
        entryId?.let {
            // Simply refresh the list when entry is updated
            loadGroup()
        } ?: Log.e(this.javaClass.name, "Entry cannot be retrieved in Activity Result")
    }

    private val actionModeCallback = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            mGroupViewModel.onActionCreated()
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            val database = mDatabase ?: return false
            val state = mGroupViewModel.nodeActionState.value
            val nodes = state.selectedNodes

            menu?.clear()
            when (state.nodeActionMode) {
                NodeActionMode.SELECTION -> {
                    mode?.menuInflater?.inflate(R.menu.node_menu, menu)

                    // Open and Edit for a single item
                    if (nodes.size == 1) {
                        // Edition
                        if (database.isReadOnly || mGroupViewModel.containsRecycleBin(
                                database, nodes.filterIsInstance<NodeInfo>())) {
                            menu?.removeItem(R.id.menu_edit)
                        }
                    } else {
                        menu?.removeItem(R.id.menu_open)
                        menu?.removeItem(R.id.menu_edit)
                    }

                    // Move
                    if (database.isReadOnly) {
                        menu?.removeItem(R.id.menu_move)
                    }

                    // Copy (not allowed for group)
                    if (database.isReadOnly
                        || nodes.any { it is GroupInfo }) {
                        menu?.removeItem(R.id.menu_copy)
                    }

                    // Its one-time code, for a single entry which has one
                    val single = (nodes.singleOrNull() as? EntryInfo)?.nodeId
                    if (database.isReadOnly
                        || mGroupViewModel.containsRecycleBin(database, nodes.filterIsInstance<NodeInfo>())
                        || single?.let { database.getEntryById(it)?.getOtpFields() }.isNullOrEmpty()
                    ) {
                        menu?.removeItem(R.id.menu_move_otp)
                    }

                    // Its passkey, for a single entry which has one
                    if (database.isReadOnly
                        || mGroupViewModel.containsRecycleBin(database, nodes.filterIsInstance<NodeInfo>())
                        || single?.let { database.getEntryById(it)?.getPasskey() } == null
                    ) {
                        menu?.removeItem(R.id.menu_move_passkey)
                    }

                    // Deletion
                    if (database.isReadOnly || mGroupViewModel.containsRecycleBin(
                            database, nodes.filterIsInstance<NodeInfo>())) {
                        menu?.removeItem(R.id.menu_delete)
                    }
                }
                NodeActionMode.PASTE_FROM_COPY,
                NodeActionMode.PASTE_FROM_MOVE -> {
                    mode?.menuInflater?.inflate(R.menu.node_paste_menu, menu)
                }
                null -> {}
            }

            // Add the number of items selected in title
            mode?.title = nodes.size.toString()
            return true
        }

        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
            return when (item?.itemId) {
                R.id.menu_open -> {
                    mGroupViewModel.onOpenNodeClicked()
                    true
                }
                R.id.menu_edit -> {
                    mGroupViewModel.onEditNodeClicked()
                    true
                }
                R.id.menu_copy -> {
                    mGroupViewModel.onCopyNodesClicked()
                    true
                }
                R.id.menu_move -> {
                    mGroupViewModel.onMoveNodesClicked()
                    true
                }
                R.id.menu_move_otp -> {
                    val selected = mGroupViewModel.nodeActionState.value.selectedNodes.singleOrNull()
                    (selected as? EntryInfo)?.nodeId?.let { showMoveOtp(it) }
                    mode?.finish()
                    true
                }
                R.id.menu_move_passkey -> {
                    val selected = mGroupViewModel.nodeActionState.value.selectedNodes.singleOrNull()
                    (selected as? EntryInfo)?.nodeId?.let { showMovePasskey(it) }
                    mode?.finish()
                    true
                }
                R.id.menu_delete -> {
                    mGroupViewModel.onDeleteNodesClicked()
                    true
                }
                R.id.menu_paste -> {
                    mGroupViewModel.onPasteNodesClicked()
                    true
                }
                else -> false
            }
        }

        override fun onDestroyActionMode(mode: ActionMode?) {
            mGroupViewModel.onActionDestroyed()
            activeActionMode = null
        }
    }

    private var mIconSelectionActivityResultLauncher = IconPickerActivity.registerIconSelectionForResult(this) { icon ->
        // To create tree dialog for icon
        mGroupEditViewModel.selectIcon(icon)
    }

    override fun manageDatabaseInfo(): Boolean = true

    override fun onDestroy() {
        mMoveOtpDialog?.dismiss()
        mMovePasskeyDialog?.dismiss()
        super.onDestroy()
    }

    override fun errorCoordinatorView(): View? = coordinatorError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Construct main view
        setContentView(layoutInflater.inflate(R.layout.activity_group, null))

        // Initialize views
        header = findViewById(R.id.activity_group_header)
        footer = findViewById(R.id.activity_group_footer)
        drawerLayout = findViewById(R.id.drawer_layout)
        constraintLayout = findViewById(R.id.activity_group_container_view)
        databaseNavView = findViewById(R.id.database_nav_view)
        coordinatorLayout = findViewById(R.id.group_coordinator)
        coordinatorError = findViewById(R.id.error_coordinator)
        numberChildrenView = findViewById(R.id.group_numbers)
        addNodeButtonView = findViewById(R.id.add_node_button)
        toolbar = findViewById(R.id.toolbar)
        databaseModifiedView = findViewById(R.id.database_modified)
        databaseColorView = findViewById(R.id.database_color)
        databaseNameView = findViewById(R.id.database_name)
        breadcrumbListView = findViewById(R.id.breadcrumb_list)
        searchView = findViewById(R.id.search_content_view)
        initFilterBar()
        toolbarAction = findViewById(R.id.toolbar_action)
        lockView = findViewById(R.id.lock_button)
        loadingView = findViewById(R.id.loading)

        // To apply fit window with transparency
        setTransparentNavigationBar(applyToStatusBar = true) {
            constraintLayout?.applyWindowInsets(EnumSet.of(
                WindowInsetPosition.TOP_MARGINS,
                WindowInsetPosition.BOTTOM_MARGINS,
                WindowInsetPosition.START_MARGINS,
                WindowInsetPosition.END_MARGINS,
            ))
            // The background of the drawer is meant to overlap system bars, so use padding
            databaseNavView?.applyWindowInsets(EnumSet.of(
                WindowInsetPosition.TOP_PADDING,
                WindowInsetPosition.BOTTOM_PADDING,
                // Only on the start side, since the drawer is anchored to one side of the screen
                WindowInsetPosition.START_PADDING,
            ))
        }

        lockView?.setOnClickListener {
            lockAndExit()
        }

        toolbar?.title = ""
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val toggle = ActionBarDrawerToggle(
            this, drawerLayout, toolbar,
            R.string.navigation_drawer_open, R.string.navigation_drawer_close
        )
        drawerLayout?.addDrawerListener(toggle)
        toggle.syncState()

        // Menu in drawer
        databaseNavView?.apply {
            inflateMenu(R.menu.settings)
            inflateMenu(R.menu.database_extra)
            inflateMenu(R.menu.about)
            setNavigationItemSelectedListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.menu_app_settings -> {
                        // To avoid flickering when launch settings in a LockingActivity
                        SettingsActivity.launch(this@GroupActivity, true)
                    }
                    R.id.menu_save_database -> {
                        saveDatabase()
                    }
                    R.id.menu_merge_from -> {
                        if (mDatabaseAllowUserVerification) {
                            checkUserVerification(
                                userVerificationViewModel = mUserVerificationViewModel,
                                dataToVerify = UserVerificationData(
                                    actionType = UserVerificationActionType.MERGE_FROM_DATABASE,
                                    database = mDatabase
                                )
                            )
                        } else {
                            // Open document picker directly without verification
                            openFile(openDatabaseToMergeFileResultLauncher)
                        }
                    }
                    R.id.menu_import_otp -> {
                        mOtpExportPicker.launch(arrayOf("*/*"))
                    }
                    R.id.menu_save_copy_to -> {
                        if (mDatabaseAllowUserVerification) {
                            checkUserVerification(
                                userVerificationViewModel = mUserVerificationViewModel,
                                dataToVerify = UserVerificationData(
                                    actionType = UserVerificationActionType.SAVE_DATABASE_COPY_TO,
                                    database = mDatabase
                                )
                            )
                        } else {
                            // Create document directly without verification
                            createDatabaseBackupFile()
                        }
                    }
                    R.id.menu_lock_all -> {
                        lockAndExit()
                    }
                    R.id.menu_about -> {
                        startActivity(Intent(this@GroupActivity, AboutActivity::class.java))
                    }
                }
                false
            }
        }

        mGroupViewModel.assignPreferences()
        // Retrieve group if defined at launch
        manageIntent(intent)

        // Breadcrumb
        mBreadcrumbAdapter = BreadcrumbAdapter(this)

        // Initialize the fragment with the list
        var groupFragment =
            supportFragmentManager.findFragmentByTag(GROUP_FRAGMENT_TAG) as GroupFragment?
        if (groupFragment == null)
            groupFragment = GroupFragment()
        // Attach fragment to content view
        supportFragmentManager.beginTransaction().replace(
            R.id.nodes_list_fragment_container,
            groupFragment,
            GROUP_FRAGMENT_TAG
        ).commit()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mIconViewModel.state.collect { state ->
                        if (state is IconViewModel.State.Finished)
                            useDownloadedIcons(state)
                    }
                }
                if (mSearchViewModel.isSearchActivated)
                    showSearch()
                launch {
                    mDatabaseViewModel.databaseMetadata.collect { metadata ->
                        if (metadata != null) {
                            val databaseName = metadata.name.let { name ->
                                if (name.isNullOrEmpty())
                                    getString(R.string.database) else name
                            }
                            databaseNavView?.setDatabaseName(databaseName)
                            databaseNameView?.text = databaseName

                            databaseNavView?.setDatabasePath(metadata.path)
                            databaseNavView?.setDatabaseVersion(metadata.version ?: "-")

                            val databaseIsModified = metadata.isModified
                            databaseNavView?.setDatabaseModifiedSinceLastLoading(databaseIsModified)
                            databaseModifiedView?.isVisible = databaseIsModified

                            val databaseColor = metadata.color
                            databaseNavView?.setDatabaseColor(databaseColor)
                            if (databaseColor != null) {
                                databaseColorView?.visibility = View.VISIBLE
                                databaseColorView?.setColorFilter(
                                    databaseColor,
                                    PorterDuff.Mode.SRC_IN
                                )
                            } else {
                                databaseColorView?.visibility = View.GONE
                            }
                        }
                    }
                }
                launch {
                    mGroupViewModel.groupUIState.collect { state ->
                        // Load
                        if (state.loaded)
                            loadingView?.hideByFading()
                        else
                            loadingView?.showByFading()
                        // Show Buttons
                        addNodeButtonView?.closeButtonIfOpen()
                        addNodeButtonView?.enableAddGroup(state.showAddGroupButton)
                        addNodeButtonView?.enableAddEntry(state.showAddGroupButton)
                        if (state.showAddNodeButton)
                            addNodeButtonView?.showButton()
                        else
                            addNodeButtonView?.hideButton()
                        invalidateOptionsMenu()
                    }
                }
                launch {
                    mGroupViewModel.groupUIState
                        .mapNotNull { it.breadcrumbs }
                        .distinctUntilChanged()
                        .collect { breadcrumbs ->
                            // Show BreadCrumbs
                            mBreadcrumbAdapter?.setNode(breadcrumbs)
                            breadcrumbListView?.scrollToPosition(breadcrumbs.size -1)
                        }
                }
                launch {
                    mGroupViewModel.groupUIState
                        .mapNotNull { it.group }
                        .distinctUntilChanged()
                        .collect { group ->
                            // Show current group
                            touchGroup(group)
                            mSearchViewModel.onMainGroupLoaded(mGroupViewModel.mainGroup)
                        }
                }
                launch {
                    mGroupViewModel.viewEvent.collect { event ->
                        when (event) {
                            is GroupViewModel.GroupEvent.OpenGroup -> {
                                mGroupViewModel.loadGroup(event.groupId)
                            }
                            is GroupViewModel.GroupEvent.OpenEntry -> {
                                mDatabase?.let { database ->
                                    val entry = event.entry
                                    EntrySelectionHelper.doSpecialAction(
                                        activity = this@GroupActivity,
                                        defaultAction = {
                                            EntryActivity.launch(
                                                activity = this@GroupActivity,
                                                database = database,
                                                entryId = entry.nodeId,
                                                activityResultLauncher = mEntryActivityResultLauncher
                                            )
                                            // Do not reload group here
                                        },
                                        searchAction = {
                                            // Nothing here, a search is simply performed
                                        },
                                        selectionAction = { _, typeMode, searchInfo ->
                                            if (!entry.isOriginSignatureMatching(searchInfo?.appOrigin)) {
                                                toastError(AppOriginSignatureMismatchException())
                                            } else {
                                                when (typeMode) {
                                                    TypeMode.DEFAULT -> {}
                                                    TypeMode.MAGIKEYBOARD -> {
                                                        if (!database.isReadOnly
                                                            && entry.allowedToSaveSearchInfo(searchInfo)
                                                            && PreferencesUtil.isKeyboardSaveSearchInfoEnable(
                                                                this@GroupActivity
                                                            )
                                                        ) {
                                                            updateEntryWithRegisterInfo(
                                                                database = database,
                                                                entry = entry,
                                                                registerInfo = searchInfo!!.toRegisterInfo()
                                                            )
                                                        } else {
                                                            entrySelectedForSelection(entry)
                                                        }
                                                    }

                                                    TypeMode.AUTOFILL -> {
                                                        if (!database.isReadOnly
                                                            && entry.allowedToSaveSearchInfo(searchInfo)
                                                            && PreferencesUtil.isAutofillSaveSearchInfoEnable(
                                                                this@GroupActivity
                                                            )
                                                        ) {
                                                            updateEntryWithRegisterInfo(
                                                                database = database,
                                                                entry = entry,
                                                                registerInfo = searchInfo!!.toRegisterInfo()
                                                            )
                                                        } else {
                                                            entrySelectedForSelection(entry)
                                                        }
                                                    }

                                                    TypeMode.PASSWORD -> {
                                                        entrySelectedForPasswordSelection(entry)
                                                    }

                                                    TypeMode.PASSKEY -> {
                                                        entrySelectedForPasskeySelection(entry)
                                                    }
                                                }
                                                loadGroup()
                                            }
                                        },
                                        registrationAction = { intentSenderMode, typeMode, registerInfo ->
                                            if (!database.isReadOnly) {
                                                entrySelectedForRegistration(
                                                    database = database,
                                                    entry = entry,
                                                    registerInfo = registerInfo,
                                                    typeMode = typeMode,
                                                    activityResultLauncher = if (intentSenderMode)
                                                        mCredentialActivityResultLauncher else null
                                                )
                                                loadGroup()
                                            } else
                                                finish()
                                        }
                                    )
                                }
                            }
                            is GroupViewModel.GroupEvent.EditGroup -> {
                                launchDialogForGroupUpdate(event.group)
                            }
                            is GroupViewModel.GroupEvent.EditEntry -> {
                                mDatabase?.let { database ->
                                    val entryId = event.entry.nodeId
                                    if (mDatabaseAllowUserVerification) {
                                        checkUserVerification(
                                            userVerificationViewModel = mUserVerificationViewModel,
                                            dataToVerify = UserVerificationData(
                                                actionType = UserVerificationActionType.EDIT_ENTRY,
                                                database = database,
                                                entryId = entryId
                                            )
                                        )
                                    } else {
                                        editEntry(database, entryId)
                                    }
                                }
                            }
                            is GroupViewModel.GroupEvent.ShowGroup -> {
                                launchDialogToShowGroupInfo(event.group)
                            }
                            is GroupViewModel.GroupEvent.CopyNodes -> {
                                loadGroup(clearSearch = true)
                            }
                            is GroupViewModel.GroupEvent.MoveNodes -> {
                                loadGroup(clearSearch = true)
                            }
                            is GroupViewModel.GroupEvent.DeleteNodes -> {
                                deleteNodes(event.deleteActionState.nodes, event.deleteActionState.isRecycleBin)
                            }
                            is GroupViewModel.GroupEvent.PasteNodes -> {
                                when (event.pasteActionState.pasteMode) {
                                    NodeActionMode.PASTE_FROM_COPY -> {
                                        copyNodes(
                                            newParentId = event.pasteActionState.parentId,
                                            nodesToCopy = event.pasteActionState.nodes
                                        )
                                    }
                                    NodeActionMode.PASTE_FROM_MOVE -> {
                                        moveNodes(
                                            newParentId = event.pasteActionState.parentId,
                                            nodesToMove = event.pasteActionState.nodes
                                        )
                                    }
                                    else -> {}
                                }
                            }
                            is GroupViewModel.GroupEvent.ScrollTo -> {
                                addNodeButtonView?.hideOrShowButtonOnScrollListener(event.dy)
                            }
                            is GroupViewModel.GroupEvent.HideKeyboard -> {
                                hideKeyboard()
                            }
                            is GroupViewModel.GroupEvent.ClearSearch -> {
                                hideKeyboard()
                                intent.removeAutoSearch()
                                if (Intent.ACTION_SEARCH == intent.action) {
                                    intent.action = Intent.ACTION_DEFAULT
                                    intent.removeExtra(SearchManager.QUERY)
                                }
                            }
                            else -> {}
                        }
                    }
                }
                launch {
                    mSearchViewModel.searchActivated.collect { state ->
                        showSearch(state)
                    }
                }
                launch {
                    mGroupViewModel.nodeActionState.collect { state ->
                        if (state.isActive) {
                            if (activeActionMode == null) {
                                activeActionMode = toolbarAction?.startSupportActionMode(actionModeCallback)
                            }
                            activeActionMode?.invalidate()
                        } else {
                            activeActionMode?.finish()
                        }
                    }
                }
                launch {
                    mGroupEditViewModel.nodeEditEvents.collect { event ->
                        when (event) {
                            is NodeEditViewModel.NodeEditEvent.RequestIconSelection -> {
                                IconPickerActivity.launch(
                                    context = this@GroupActivity,
                                    previousIcon = event.icon,
                                    resultLauncher = mIconSelectionActivityResultLauncher
                                )
                            }
                            is NodeEditViewModel.NodeEditEvent.OnBackgroundColorSelected -> {
                                // TODO Group background color
                            }
                            is NodeEditViewModel.NodeEditEvent.OnForegroundColorSelected -> {
                                // TODO Group foreground color
                            }
                            is NodeEditViewModel.NodeEditEvent.RequestDateTimeSelection -> {
                                if (event.dateInstant.type == DateInstant.Type.TIME) {
                                    // Launch the time picker
                                    Builder().build().apply {
                                        addOnPositiveButtonClickListener {
                                            mGroupEditViewModel.selectTime(DataTime(this.hour, this.minute))
                                        }
                                        show(supportFragmentManager, "TimePickerFragment")
                                    }
                                } else {
                                    // Launch the date picker
                                    MaterialDatePicker.Builder.datePicker().build().apply {
                                        addOnPositiveButtonClickListener {
                                            mGroupEditViewModel.selectDate(datePickerToDataDate(it))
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
                    mMainCredentialDialogViewModel.mainCredentialEvent.collect { credentialState ->
                        when (credentialState) {
                            is MainCredentialDialogViewModel.MainCredentialEvent.OnMainCredentialEntered -> {
                                mergeDatabaseFrom(credentialState.databaseUri, credentialState.mainCredential)
                            }
                            is MainCredentialDialogViewModel.MainCredentialEvent.OnMainCredentialCanceled -> {}
                        }
                    }
                }
                launch {
                    mGroupEditViewModel.onCreateGroup.collect { groupInfo ->
                        mGroupViewModel.mainGroup?.nodeId?.let { parentId ->
                            createGroup(parentId, groupInfo)
                        }
                    }
                }
                launch {
                    mGroupEditViewModel.onUpdateGroup.collect { groupInfo ->
                        updateGroup(groupInfo)
                    }
                }
                launch {
                    mUserVerificationViewModel.onUserVerificationCanceled.collect { result ->
                        coordinatorError?.showError(result.error)
                    }
                }
                launch {
                    mUserVerificationViewModel.onUserVerificationSucceeded.collect { data ->
                        when (data.actionType) {
                            UserVerificationActionType.EDIT_ENTRY -> {
                                editEntry(data.database, data.entryId)
                            }
                            UserVerificationActionType.MERGE_FROM_DATABASE -> {
                                openFile(openDatabaseToMergeFileResultLauncher)
                            }
                            UserVerificationActionType.SAVE_DATABASE_COPY_TO -> {
                                createDatabaseBackupFile()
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

        // Add listeners to the add buttons
        addNodeButtonView?.setAddGroupClickListener {
            launchDialogForGroupCreation()
        }
        addNodeButtonView?.setAddEntryClickListener {
            mDatabase?.let { database ->
                mGroupViewModel.mainGroup?.nodeId?.let { currentGroupId ->
                    EntrySelectionHelper.doSpecialAction(
                        activity = this@GroupActivity,
                        defaultAction = {
                            EntryEditActivity.launch(
                                activity = this@GroupActivity,
                                database = database,
                                registrationType = EntryEditActivity.RegistrationType.CREATE,
                                nodeId = currentGroupId,
                                activityResultLauncher = mEntryActivityResultLauncher
                            )
                        },
                        searchAction = {
                            // Search not used
                        },
                        selectionAction = { intentSenderMode, typeMode, searchInfo ->
                            EntryEditActivity.launchForSelection(
                                context = this@GroupActivity,
                                database = database,
                                typeMode = typeMode,
                                groupId = currentGroupId,
                                searchInfo = searchInfo,
                                activityResultLauncher = if (intentSenderMode)
                                    mCredentialActivityResultLauncher else null
                            )
                            onLaunchActivitySpecialMode()
                        },
                        registrationAction = { intentSenderMode, typeMode, registerInfo ->
                            EntryEditActivity.launchForRegistration(
                                context = this@GroupActivity,
                                database = database,
                                nodeId = currentGroupId,
                                registerInfo = registerInfo,
                                typeMode = typeMode,
                                registrationType = EntryEditActivity.RegistrationType.CREATE,
                                activityResultLauncher = if (intentSenderMode)
                                    mCredentialActivityResultLauncher else null
                            )
                            onLaunchActivitySpecialMode()
                        }
                    )
                }
            }
        }
    }

    private fun createDatabaseBackupFile() {
        createDatabaseFile(
            createDatabaseBackupFileResultLauncher,
            addCurrentDateToName = true,
            extension = mDatabase?.defaultFileExtension
        )
    }

    override fun viewToInvalidateTimeout(): View? = drawerLayout

    private fun loadGroup(clearSearch: Boolean = false) {
        if (clearSearch)
            mSearchViewModel.deactivateSearch()
        mGroupViewModel.loadGroup()
    }

    override fun watchesRemoteChanges(): Boolean = true

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        super.onDatabaseRetrieved(database)

        mGroupViewModel.onDatabaseLoaded(database)
        openPickedExport()

        mBreadcrumbAdapter?.apply {
            // Open group on breadcrumb click
            onItemClickListener = { group ->
                mGroupViewModel.onBreadcrumbClicked(group)
            }
            onLongItemClickListener = { group ->
                mGroupViewModel.onBreadcrumbLongClicked(group)
            }
        }
        breadcrumbListView?.apply {
            adapter = mBreadcrumbAdapter
        }

        mGroupEditViewModel.groupNamesNotAllowed = database.groupNamesNotAllowed

        loadGroup()

        // Update view
        mBreadcrumbAdapter?.iconDrawableFactory = database.iconDrawableFactory
        invalidateOptionsMenu()
        mFilterController.refresh()
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        super.onDatabaseActionFinished(database, actionTask, result)
        if (actionTask == ACTION_DATABASE_IMPORT_OTP_TASK && result.isSuccess) {
            showMessage(getString(R.string.otp_import_done, mImportedCount))
            offerToDeleteExport()
        }
        when (actionTask) {
            ACTION_DATABASE_UPDATE_ENTRY_TASK -> {
                if (result.isSuccess) {
                    EntrySelectionHelper.doSpecialAction(
                        activity = this,
                        defaultAction = {
                            // Standard not used after task
                        },
                        searchAction = {
                            // Search not used
                        },
                        selectionAction = { _, typeMode, _ ->
                            try {
                                result.data?.getNewEntry(database)?.let { entry ->
                                    when (typeMode) {
                                        TypeMode.DEFAULT -> {}
                                        TypeMode.MAGIKEYBOARD ->
                                            entrySelectedForSelection(entry)
                                        TypeMode.AUTOFILL ->
                                            entrySelectedForSelection(entry)
                                        TypeMode.PASSKEY ->
                                            entrySelectedForPasskeySelection(entry)
                                        TypeMode.PASSWORD ->
                                            entrySelectedForPasswordSelection(entry)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "Unable to retrieve entry action for selection", e)
                            }
                        },
                        registrationAction = { _, _, _ ->
                            // Save not used
                        }
                    )
                }
            }
        }
        if (actionTask != ACTION_DATABASE_TOUCH_GROUP_TASK
            && actionTask != ACTION_DATABASE_TOUCH_ENTRY_TASK) {
            // Too many special cases to make specific additions or deletions,
            // rebuilt the list works well.
            loadGroup()
        }
        if (actionTask == ACTION_DATABASE_UPDATE_GROUP_TASK
            || actionTask == ACTION_DATABASE_UPDATE_ENTRY_TASK
            || actionTask == ACTION_DATABASE_MOVE_NODES_TASK
            || actionTask == ACTION_DATABASE_COPY_NODES_TASK) {
            finishNodeAction()
        }
    }

    private fun showSearch(show: Boolean = true) {
        val searchFragment =
            supportFragmentManager.findFragmentByTag(SEARCH_FRAGMENT_TAGE) as? SearchFragment
                ?: SearchFragment()
        // Attach fragment to content view
        supportFragmentManager.beginTransaction().apply {
            setCustomAnimations(
                R.anim.slide_in_bottom,
                R.anim.slide_out_bottom,
                R.anim.slide_in_bottom,
                R.anim.slide_out_bottom
            )
            if (!searchFragment.isAdded && show) {
                add(
                    R.id.search_content_view,
                    searchFragment,
                    SEARCH_FRAGMENT_TAGE
                )
            } else if (searchFragment.isAdded && !show) {
                remove(searchFragment)
            }
        }.commit()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        Log.d(TAG, "setNewIntent: $intent")
        setIntent(intent)
        manageIntent(intent)
    }

    private fun manageIntent(intent: Intent?) {
        intent?.let {
            // Info search
            val searchInfo = if (it.retrieveAutoSearch()) it.retrieveSearchInfo() else null
            // External search
            val searchQuery = if (Intent.ACTION_SEARCH == it.action)
                it.getStringExtra(SearchManager.QUERY) else null
            mSearchViewModel.processSearchData(searchInfo, searchQuery)
            it.action = Intent.ACTION_DEFAULT
            it.removeExtra(SearchManager.QUERY)
        }
    }

    private fun entrySelectedForSelection(entry: EntryInfo) {
        mSearchViewModel.clearSearch()
        // Build response with the entry selected
        this.buildSpecialModeResponseAndSetResult(entry)
        onValidateSpecialMode()
    }

    private fun entrySelectedForPasswordSelection(entry: EntryInfo) {
        mSearchViewModel.clearSearch()
        // Build response with the entry selected
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            buildPasswordResponseAndSetResult(entryInfo = entry)
        }
        onValidateSpecialMode()
    }

    private fun entrySelectedForPasskeySelection(entry: EntryInfo) {
        mSearchViewModel.clearSearch()
        // Build response with the entry selected
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            buildPasskeyResponseAndSetResult(entryInfo = entry)
        }
        onValidateSpecialMode()
    }

    private fun entrySelectedForRegistration(
        database: ContextualDatabase,
        entry: EntryInfo,
        activityResultLauncher: ActivityResultLauncher<Intent>?,
        registerInfo: RegisterInfo?,
        typeMode: TypeMode
    ) {
        mSearchViewModel.clearSearch()
        // Registration to update the entry
        EntryEditActivity.launchForRegistration(
            context = this@GroupActivity,
            database = database,
            activityResultLauncher = activityResultLauncher,
            nodeId = entry.nodeId,
            registerInfo = registerInfo,
            typeMode = typeMode,
            registrationType = EntryEditActivity.RegistrationType.UPDATE
        )
        onLaunchActivitySpecialMode()
    }

    private fun updateEntryWithRegisterInfo(
        database: ContextualDatabase,
        entry: EntryInfo,
        registerInfo: RegisterInfo
    ) {
        database.saveRegisterInfoIn(entry, registerInfo)
        updateEntry(entry)
    }

    private fun editEntry(database: ContextualDatabase?, entryId: EntryId?) {
        database?.let {
            entryId?.let {
                EntryEditActivity.launch(
                    activity = this@GroupActivity,
                    database = database,
                    registrationType = EntryEditActivity.RegistrationType.UPDATE,
                    nodeId = entryId,
                    activityResultLauncher = mEntryActivityResultLauncher
                )
            }
        }
    }

    private fun finishNodeAction() {
        mGroupViewModel.finishNodeAction()
    }

    private fun launchDialogToShowGroupInfo(group: GroupInfo) {
        GroupDialogFragment.launch(group)
            .show(supportFragmentManager, GroupDialogFragment.TAG_SHOW_GROUP)
    }

    private fun launchDialogForGroupCreation() {
        GroupEditDialogFragment.create(GroupInfo().apply {
            // Init notes if available
            if (mDatabase?.allowAddNoteInEachGroup == true) { notes = "" }
        }).show(supportFragmentManager, GroupEditDialogFragment.TAG_CREATE_GROUP)
    }

    private fun launchDialogForGroupUpdate(group: GroupInfo) {
        GroupEditDialogFragment.update(group)
            .show(supportFragmentManager, GroupEditDialogFragment.TAG_CREATE_GROUP)
    }

    private fun launchDialogToAskMainCredential(uri: Uri?) {
        MainCredentialDialogFragment.getInstance(uri)
            .show(supportFragmentManager, MainCredentialDialogFragment.TAG_ASK_MAIN_CREDENTIAL)
    }

    private val mFilterController by lazy {
        FilterController(
            activity = this,
            database = { mDatabase },
            show = { title, entries -> mGroupViewModel.showFilter(title, entries) },
            clear = { mGroupViewModel.clearFilter() },
            filters = mGroupViewModel::filters
        )
    }

    private fun initFilterBar() {
        val bar = findViewById<Chip>(R.id.filter_bar)
        bar.setOnCloseIconClickListener { mGroupViewModel.clearFilter() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                mGroupViewModel.filterTitle.collect { title ->
                    bar.text = title
                    bar.isVisible = title != null
                    // Left by the bar, the back button or a group
                    if (title == null) mFilterController.stop()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // What was solved in an entry leaves the list
        mFilterController.refresh()

        // Show the lock button
        lockView?.visibility = if (PreferencesUtil.showLockDatabaseButton(this)) {
            View.VISIBLE
        } else {
            View.GONE
        }
        // Padding if lock button visible
        toolbarAction?.updateButtonPaddingStart()

        loadGroup()
    }

    private fun prepareDatabaseNavMenu() {
        // hide or show nav menu
        databaseNavView?.apply {
            //  depending on current mode
            val modeCondition = mSpecialMode == SpecialMode.DEFAULT
            menu.findItem(R.id.menu_app_settings)?.isVisible = modeCondition
            menu.findItem(R.id.menu_save_database)?.isVisible =
                mGroupViewModel.saveDatabaseActionAllowed() && modeCondition
            menu.findItem(R.id.menu_merge_from)?.isVisible = mGroupViewModel.mergeFromDatabaseActionAllowed() && modeCondition
            menu.findItem(R.id.menu_import_otp)?.isVisible =
                mDatabase?.allowOTP == true && mDatabase?.isReadOnly == false && modeCondition
            menu.findItem(R.id.menu_save_copy_to)?.isVisible = mGroupViewModel.copyToDatabaseActionAllowed() && modeCondition
            menu.findItem(R.id.menu_about)?.isVisible = modeCondition
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        super.onCreateOptionsMenu(menu)

        if (mGroupViewModel.databaseActionsAllowed()) {
            val inflater = menuInflater
            inflater.inflate(R.menu.search, menu)
            inflater.inflate(R.menu.tree, menu)
            inflater.inflate(R.menu.database, menu)
            // First of the overflow menu
            menu.add(Menu.NONE, R.id.menu_filter, 1, R.string.filter)
            if (!mGroupViewModel.mergeDatabaseActionAllowed()
                || !mGroupViewModel.mergeButtonNeeded()
                || mSpecialMode != SpecialMode.DEFAULT
            ) {
                menu.findItem(R.id.menu_merge_database)?.isVisible = false
            }
            if (!mGroupViewModel.reloadDatabaseActionAllowed()
                || !mGroupViewModel.reloadButtonNeeded(this)
                || mSpecialMode != SpecialMode.DEFAULT
            ) {
                menu.findItem(R.id.menu_reload_database)?.isVisible = false
            }
            if (mDatabase?.allowCustomIcons != true
                || mDatabase?.isReadOnly != false
                || mSpecialMode != SpecialMode.DEFAULT
            ) {
                menu.findItem(R.id.menu_download_icons)?.isVisible = false
            }
            menu.findItem(R.id.menu_user_verification)?.let {
                showUserVerification(it)
                if (mDatabase?.isReadOnly != false || mSpecialMode != SpecialMode.DEFAULT)
                    it.isVisible = false
            }
            // Menu for recycle bin
            if (mGroupViewModel.recycleBinActionsAllowed()) {
                inflater.inflate(R.menu.recycle_bin, menu)
            }

            prepareDatabaseNavMenu()

            // Launch education screen
            Handler(Looper.getMainLooper()).post {
                performedNextEducation(menu)
            }
        }

        return true
    }

    private var mMoveOtpDialog: AlertDialog? = null

    private fun showMoveOtp(sourceId: EntryId) {
        val entries = existingEntries()
        val source = entries.firstOrNull { it.id == sourceId } ?: return
        mMoveOtpDialog = OtpMoveDialog.show(this, source, entries) { moveOtp(sourceId, it) }
    }

    private var mMovePasskeyDialog: AlertDialog? = null

    /** The entries of the passkey's website come first */
    private fun showMovePasskey(sourceId: EntryId) {
        val database = mDatabase ?: return
        val relyingParty = database.getEntryById(sourceId)?.getPasskey()?.relyingParty ?: return
        val entries = existingEntries()
        fun label(entry: ExistingEntry<EntryId>) =
            listOf(entry.title, entry.username).filter { it.isNotEmpty() }.joinToString(" · ")
        val source = entries.firstOrNull { it.id == sourceId } ?: return
        val targets = entries
            .filter { entry ->
                entry.id != sourceId && database.getEntryById(entry.id)?.getExtraFields()
                    ?.none { PasskeyMove.isPasskeyField(it.name) } == true
            }
            .sortedWith(compareBy(
                { !PasskeyMove.isSiteOf(it.host, relyingParty) },
                { it.title.lowercase() }
            ))
            .map { MoveTargetDialog.Target(it.id, label(it)) }
        mMovePasskeyDialog = MoveTargetDialog.show(
            this,
            getString(R.string.passkey_move_title, label(source)),
            targets,
            { getString(R.string.passkey_move_confirm, label(source), it.toString()) }
        ) { movePasskey(sourceId, it) }
    }

    /** Once the database is there to compare with, the activity may have been made again meanwhile */
    private fun openPickedExport() {
        val uri = mPickedExport ?: return
        if (mDatabase?.rootGroup == null) return
        mPickedExport = null
        mOtpImportViewModel.open(uri, existingEntries())
        OtpImportDialogFragment.show(supportFragmentManager)
    }

    /** Every entry, to compare the imported codes with, without those of the bin and the templates */
    private fun existingEntries(): List<ExistingEntry<EntryId>> {
        val database = mDatabase ?: return emptyList()
        val entries = mutableListOf<ExistingEntry<EntryId>>()
        fun collect(group: Group) {
            group.getChildEntries().forEach { entry ->
                val secret = entry.getOtpElement()?.secret
                entries.add(ExistingEntry(
                    entry.nodeId, entry.title, entry.username,
                    FaviconFetcher.siteUrl(entry.url)?.host, secret,
                    secret != null || entry.getExtraFields().any { it.name.equals("otp", ignoreCase = true) }
                ))
            }
            group.getChildGroups()
                .filter { it != database.recycleBin && it != database.templatesGroup }
                .forEach(::collect)
        }
        database.rootGroup?.let(::collect)
        return entries
    }

    override fun importCodes(items: List<PendingOtpImport.Item>) {
        mImportedCount = items.size
        PendingOtpImport.put(PendingOtpImport.Request(items, getString(R.string.otp_import_group)))
        mOtpImportViewModel.handedOver()
        importOtp()
    }

    /** The export holds secrets: offer to remove it once they are in the database */
    private fun offerToDeleteExport() {
        val source = mOtpImportViewModel.source ?: return
        mOtpImportViewModel.cancel()
        AlertDialog.Builder(this)
            .setTitle(R.string.otp_import_delete_title)
            .setMessage(R.string.otp_import_delete_message)
            .setPositiveButton(R.string.menu_delete) { _, _ ->
                val deleted = runCatching { DocumentsContract.deleteDocument(contentResolver, source) }
                    .getOrDefault(false)
                showMessage(getString(
                    if (deleted) R.string.otp_import_deleted else R.string.otp_import_not_deleted))
            }
            .setNegativeButton(R.string.otp_import_keep, null)
            .show()
    }

    /**
     * Entries of the current group and of its subgroups which have an icon of the standard set, the
     * default one or another: a custom icon (from the database, a pack or a file) is never replaced
     */
    private fun downloadGroupIcons() {
        val database = mDatabase ?: return
        val group = mGroupViewModel.mainGroup?.nodeId?.let { database.getGroupById(it) } ?: return
        val targets = LinkedHashMap<EntryId, IconTarget>()
        fun collect(current: Group) {
            current.getChildEntries().forEach { entry ->
                if (entry.icon.custom.isUnknown)
                    targets[entry.nodeId] = IconTarget.of(entry)
            }
            current.getChildGroups()
                .filter { it != database.recycleBin && it != database.templatesGroup }
                .forEach(::collect)
        }
        collect(group)
        if (targets.isEmpty()) {
            showMessage(getString(R.string.favicon_nothing))
            return
        }
        mIconViewModel.startBulk(targets)
        IconDialogFragment.show(supportFragmentManager)
    }

    private fun useDownloadedIcons(finished: IconViewModel.State.Finished) {
        val database = mDatabase ?: return
        mIconViewModel.consume()
        val icons = FaviconIcons.addToDatabase(database, finished.images)
        if (icons.isNotEmpty())
            setEntryIcons(icons.mapValues { IconImage(it.value) })
        showMessage(getString(R.string.favicon_result, icons.size, finished.total))
    }

    private fun showMessage(message: String) {
        coordinatorLayout?.let { Snackbar.make(it, message, Snackbar.LENGTH_LONG).show() }
    }

    private fun performedNextEducation(menu: Menu) {

        // If no node, show education to add new one
        val addNodeButtonEducationPerformed = !mGroupViewModel.actionNodeInProgress()
                && addNodeButtonView?.addButtonView != null
                && addNodeButtonView!!.isEnable
                && mGroupActivityEducation.checkAndPerformedAddNodeButtonEducation(
            addNodeButtonView?.addButtonView!!,
            {
                addNodeButtonView?.openButtonIfClose()
            },
            {
                performedNextEducation(menu)
            }
        )
        if (!addNodeButtonEducationPerformed) {

            val searchMenuEducationPerformed = toolbar != null
                    && toolbar!!.findViewById<View>(R.id.menu_search) != null
                    && mGroupActivityEducation.checkAndPerformedSearchMenuEducation(
                toolbar!!.findViewById(R.id.menu_search),
                {
                    menu.findItem(R.id.menu_search).expandActionView()
                },
                {
                    performedNextEducation(menu)
                })

            if (!searchMenuEducationPerformed) {

                val sortMenuEducationPerformed = toolbar != null
                        && toolbar!!.findViewById<View>(R.id.menu_sort) != null
                        && mGroupActivityEducation.checkAndPerformedSortMenuEducation(
                    toolbar!!.findViewById(R.id.menu_sort),
                    {
                        onOptionsItemSelected(menu.findItem(R.id.menu_sort))
                    },
                    {
                        performedNextEducation(menu)
                    })

                if (!sortMenuEducationPerformed) {
                    // lockMenuEducationPerformed
                    val lockButtonView = findViewById<View>(R.id.lock_button)
                    lockButtonView != null
                            && mGroupActivityEducation.checkAndPerformedLockMenuEducation(
                        lockButtonView,
                        {
                            lockAndExit()
                        },
                        {
                            performedNextEducation(menu)
                        })
                }
            }
        }
    }

    override fun hideHomeButtonIfModeIsNotDefault(): Boolean {
        return false
    }

    private fun requestSort() {
        SortDialogFragment.getInstance()
            .show(supportFragmentManager, "sortDialog")
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                drawerLayout?.openDrawer(GravityCompat.START)
                return true
            }
            R.id.menu_search -> {
                mSearchViewModel.activateSearch()
                return true
            }
            R.id.menu_sort -> {
                requestSort()
                return true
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
                return true
            }
            R.id.menu_download_icons -> {
                downloadGroupIcons()
                return true
            }
            R.id.menu_merge_database -> {
                mergeDatabase()
                return true
            }
            R.id.menu_reload_database -> {
                reloadDatabase()
                return true
            }
            R.id.menu_filter -> {
                mFilterController.choose()
                return true
            }
            R.id.menu_empty_recycle_bin -> {
                mGroupViewModel.emptyRecycleBin()
                return true
            }
            else -> {
                return super.onOptionsItemSelected(item)
            }
        }
    }

    override fun onCancelSpecialMode() {
        super.onCancelSpecialMode()
        loadGroup(clearSearch = true)
    }

    override fun startActivity(intent: Intent) {
        // Get the intent, verify the action and get the query
        if (Intent.ACTION_SEARCH == intent.action) {
            // manually launch the same search activity
            val searchIntent = getIntent().apply {
                // add query to the Intent Extras
                action = Intent.ACTION_SEARCH
                putExtra(SearchManager.QUERY, intent.getStringExtra(SearchManager.QUERY))
            }
            setIntent(searchIntent)
            onNewIntent(searchIntent)
        } else {
            super.startActivity(intent)
        }
    }

    override fun onDatabaseBackPressed() {
        // Normal way when we are not in root
        when {
            Intent.ACTION_SEARCH == intent.action -> {
                // Load the main group after remove search
                loadGroup(clearSearch = true)
            }
            mSearchViewModel.isSearchActivated -> {
                mSearchViewModel.deactivateSearch()
            }
            mGroupViewModel.nodeActionState.value.nodeActionMode != null -> {
                // After isSearchActivated to permit search close
                finishNodeAction()
            }
            mGroupViewModel.filterTitle.value != null -> {
                mGroupViewModel.clearFilter()
            }
            mGroupViewModel.previousGroupExists() -> {
                // Load the previous group
                mGroupViewModel.loadPreviousGroup()
            }
            mGroupViewModel.isCurrentGroupIsRoot -> {
                // In root, lock if needed
                mSearchViewModel.clearSearch()
                intent.removeModes()
                intent.removeInfo()
                if (PreferencesUtil.isLockDatabaseWhenBackButtonOnRootClicked(this)) {
                    lockAndExit()
                } else {
                    backToTheAppCaller()
                }
            }
            else -> {
                super.onRegularBackPressed()
            }
        }
    }

    companion object {

        private val TAG = GroupActivity::class.java.name

        private const val GROUP_FRAGMENT_TAG = "GROUP_FRAGMENT_TAG"
        private const val SEARCH_FRAGMENT_TAGE = "SEARCH_FRAGMENT_TAGE"
        private const val AUTO_SEARCH_KEY = "AUTO_SEARCH_KEY"

        fun Intent.retrieveAutoSearch(): Boolean {
            return this.getBooleanExtra(AUTO_SEARCH_KEY, false)
        }

        fun Intent.addAutoSearch(autoSearch: Boolean) {
            this.putExtra(AUTO_SEARCH_KEY, autoSearch)
        }

        fun Intent.removeAutoSearch() {
            this.removeExtra(AUTO_SEARCH_KEY)
        }

        private fun buildIntent(
            context: Context,
            intentBuildLauncher: (Intent) -> Unit
        ) {
            intentBuildLauncher.invoke(
                Intent(context, GroupActivity::class.java)
            )
        }

        private fun checkTimeAndBuildIntent(
            context: Context,
            intentBuildLauncher: (Intent) -> Unit
        ) {
            if (TimeoutHelper.checkTimeAndLockIfTimeout(context)) {
                buildIntent(context, intentBuildLauncher)
            }
        }

        /*
         * -------------------------
         * 		Standard Launch
         * -------------------------
         */
        fun launch(
            context: Context,
            database: ContextualDatabase,
            autoSearch: Boolean = false
        ) {
            if (database.loaded) {
                checkTimeAndBuildIntent(context) { intent ->
                    intent.addAutoSearch(autoSearch)
                    context.startActivity(intent)
                }
            }
        }

        /*
         * -------------------------
         * 		Search Launch
         * -------------------------
         */
        fun launchForSearch(
            context: Context,
            database: ContextualDatabase,
            searchInfo: SearchInfo,
            autoSearch: Boolean = false
        ) {
            if (database.loaded) {
                checkTimeAndBuildIntent(context) { intent ->
                    intent.addAutoSearch(autoSearch)
                    intent.addSearchInfo(searchInfo)
                    context.startActivity(intent)
                }
            }
        }

        /*
         * -------------------------
         * 		Selection Launch
         * -------------------------
         */
        fun launchForSelection(
            context: Context,
            database: ContextualDatabase,
            typeMode: TypeMode,
            searchInfo: SearchInfo? = null,
            autoSearch: Boolean = false,
            activityResultLauncher: ActivityResultLauncher<Intent>?,
        ) {
            if (database.loaded) {
                checkTimeAndBuildIntent(context) { intent ->
                    intent.addAutoSearch(autoSearch)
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

        /*
         * -------------------------
         * 		Registration Launch
         * -------------------------
         */
        fun launchForRegistration(
            context: Context,
            database: ContextualDatabase,
            typeMode: TypeMode,
            registerInfo: RegisterInfo? = null,
            activityResultLauncher: ActivityResultLauncher<Intent>?,
        ) {
            if (database.loaded && !database.isReadOnly) {
                checkTimeAndBuildIntent(context) { intent ->
                    intent.putExtra(AUTO_SEARCH_KEY, false)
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

        /*
         * -------------------------
         * 		Global Launch
         * -------------------------
         */
        fun launch(
            activity: Activity,
            database: ContextualDatabase,
            onValidateSpecialMode: () -> Unit,
            onCancelSpecialMode: () -> Unit,
            onLaunchActivitySpecialMode: () -> Unit,
            activityResultLauncher: ActivityResultLauncher<Intent>?
        ) {
            EntrySelectionHelper.doSpecialAction(
                activity = activity,
                defaultAction = {
                    // Default action
                    launch(
                        activity,
                        database,
                        true
                    )
                },
                searchAction = { searchInfo ->
                    // Search action
                    if (database.loaded) {
                        launchForSearch(activity,
                            database,
                            searchInfo,
                            true)
                        onLaunchActivitySpecialMode()
                    } else {
                        // Simply close if database not opened
                        onCancelSpecialMode()
                    }
                },
                selectionAction = { intentSenderMode, typeMode, searchInfo ->
                    SearchHelper.checkAutoSearchInfo(
                        context = activity,
                        database = database,
                        searchInfo = searchInfo,
                        onItemsFound = { _, items ->
                            when (typeMode) {
                                TypeMode.DEFAULT -> {}
                                TypeMode.MAGIKEYBOARD -> {
                                    activity.buildSpecialModeResponseAndSetResult(items)
                                    onValidateSpecialMode()
                                }
                                TypeMode.AUTOFILL -> {
                                    // Response is build
                                    activity.buildSpecialModeResponseAndSetResult(items)
                                    onValidateSpecialMode()
                                }
                                TypeMode.PASSWORD -> {
                                    EntrySelectionHelper.performSelection(
                                        items = items,
                                        actionPopulateCredentialProvider = { entryInfo ->
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                activity.buildPasswordResponseAndSetResult(entryInfo)
                                            }
                                            onValidateSpecialMode()
                                        },
                                        actionEntrySelection = {
                                            launchForSelection(
                                                context = activity,
                                                database = database,
                                                typeMode = TypeMode.PASSWORD,
                                                searchInfo = searchInfo,
                                                activityResultLauncher = activityResultLauncher,
                                                autoSearch = true
                                            )
                                            onLaunchActivitySpecialMode()
                                        }
                                    )
                                }
                                TypeMode.PASSKEY -> {
                                    // Response is build
                                    EntrySelectionHelper.performSelection(
                                        items = items,
                                        actionPopulateCredentialProvider = { entryInfo ->
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                activity.buildPasskeyResponseAndSetResult(entryInfo)
                                            }
                                            onValidateSpecialMode()
                                        },
                                        actionEntrySelection = {
                                            launchForSelection(
                                                context = activity,
                                                database = database,
                                                typeMode = TypeMode.PASSKEY,
                                                searchInfo = searchInfo,
                                                activityResultLauncher = activityResultLauncher,
                                                autoSearch = true
                                            )
                                            onLaunchActivitySpecialMode()
                                        }
                                    )
                                }
                            }
                        },
                        onItemNotFound = {
                            // Here no search info found, disable auto search
                            launchForSelection(
                                context = activity,
                                database = database,
                                typeMode = typeMode,
                                searchInfo = searchInfo,
                                autoSearch = false,
                                activityResultLauncher = if (intentSenderMode)
                                    activityResultLauncher else null
                            )
                            onLaunchActivitySpecialMode()
                        },
                        onDatabaseClosed = {
                            // Simply close if database not opened, normally not happened
                            onCancelSpecialMode()
                        }
                    )
                },
                registrationAction = { intentSenderMode, typeMode, registerInfo ->
                    // Save info
                    if (database.loaded) {
                        if (!database.isReadOnly) {
                            launchForRegistration(
                                context = activity,
                                database = database,
                                registerInfo = registerInfo,
                                typeMode = typeMode,
                                activityResultLauncher = if (intentSenderMode)
                                    activityResultLauncher else null
                            )
                            onLaunchActivitySpecialMode()
                        } else {
                            activity.toastError(RegisterInReadOnlyDatabaseException())
                            onCancelSpecialMode()
                        }
                    } else {
                        onCancelSpecialMode()
                    }
                }
            )
        }
    }
}
