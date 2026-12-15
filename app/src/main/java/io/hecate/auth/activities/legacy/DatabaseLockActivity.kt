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
package io.hecate.auth.activities.legacy

import io.hecate.auth.database.element.icon.IconImage
import java.util.UUID
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import io.hecate.auth.pcloud.PCloudSync
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.hecate.auth.R
import io.hecate.auth.activities.dialogs.DeleteNodesDialogFragment
import io.hecate.auth.credentialprovider.EntrySelectionHelper.removeModes
import io.hecate.auth.credentialprovider.SpecialMode
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.MainCredential
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.GroupId
import io.hecate.auth.database.element.node.Nodes
import io.hecate.auth.model.EntryInfo
import io.hecate.auth.model.GroupInfo
import io.hecate.auth.services.DatabaseTaskNotificationService
import io.hecate.auth.settings.PreferencesUtil
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.timeout.TimeoutHelper
import io.hecate.auth.utils.LOCK_ACTION
import io.hecate.auth.utils.LockReceiver
import io.hecate.auth.utils.closeDatabase
import io.hecate.auth.utils.registerLockReceiver
import io.hecate.auth.utils.unregisterLockReceiver
import io.hecate.auth.viewmodels.NodesViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

abstract class DatabaseLockActivity : DatabaseModeActivity() {

    private val mNodesViewModel: NodesViewModel by viewModels()

    protected var mTimeoutEnable: Boolean = true

    private var mLockReceiver: LockReceiver? = null
    private var mExitLock: Boolean = false
    /** Read from the open database each time: the user can change it during the session */
    protected val mDatabaseAllowUserVerification: Boolean
        get() = mDatabase?.allowUserVerification ?: true
    protected var mAutoSaveEnable: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null
            && savedInstanceState.containsKey(TIMEOUT_ENABLE_KEY)
        ) {
            mTimeoutEnable = savedInstanceState.getBoolean(TIMEOUT_ENABLE_KEY)
        } else {
            if (intent != null)
                mTimeoutEnable =
                    intent.getBooleanExtra(TIMEOUT_ENABLE_KEY, TIMEOUT_ENABLE_KEY_DEFAULT)
        }

        if (watchesRemoteChanges()) watchRemoteChanges()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mNodesViewModel.nodesToPermanentlyDelete.collect { nodes ->
                        deleteDatabaseNodes(nodes)
                    }
                }
                launch {
                    mNodesViewModel.shouldShowDeleteDialog.collect { recycleBin ->
                        DeleteNodesDialogFragment.getInstance(recycleBin)
                            .show(supportFragmentManager, "deleteNodesDialogFragment")
                    }
                }
            }
        }

        mExitLock = false

        // Start timeout for database retrieval
        lifecycleScope.launch {
            if (finishActivityIfReloadRequested()) {
                delay(3000)
                if (mDatabase?.loaded != true) {
                    Log.w(TAG, "Database not loaded after 3 seconds, finishing activity")
                    finish()
                }
            }
        }
    }

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        // End activity if database not loaded
        if (database.loaded.not())
            finish()

        // Focus view to reinitialize timeout,
        // view is not necessary loaded so retry later in resume
        viewToInvalidateTimeout()
            ?.resetAppTimeoutWhenViewTouchedOrFocused(this, database.loaded)

        // check timeout
        if (mTimeoutEnable) {
            if (mLockReceiver == null) {
                mLockReceiver = LockReceiver {
                    closeDatabase(database)
                    mExitLock = true
                    closeOptionsMenu()
                    finish()
                }
                registerLockReceiver(mLockReceiver)
            }

            // After the first creation
            // or If simply swipe with another application
            // If the time is out -> close the Activity
            TimeoutHelper.checkTimeAndLockIfTimeout(this)
            // If onCreate already record time
            if (!mExitLock)
                TimeoutHelper.recordTime(this, database.loaded)
        }

        checkRegister()
    }

    override fun finish() {
        // To fix weird crash
        try {
            super.finish()
        } catch (e: Exception) {
            Log.e(TAG, "Unable to finish the activity", e)
        }
    }

    abstract fun viewToInvalidateTimeout(): View?

    private fun showDatabaseAction(@StringRes stringId: Int) {
        if (PreferencesUtil.showDatabaseActionMessages(this).not())
            return
        Toast.makeText(
            this,
            stringId,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        when (actionTask) {
            DatabaseTaskNotificationService.ACTION_DATABASE_MERGE_TASK,
            DatabaseTaskNotificationService.ACTION_DATABASE_RELOAD_TASK -> {
                // TODO Harmonize success and error
                // Reload the current activity
                if (result.isSuccess) {
                    reloadActivity()
                    showDatabaseAction(
                        when (actionTask) {
                            DatabaseTaskNotificationService.ACTION_DATABASE_MERGE_TASK ->
                                if (database.isReadOnly || !PreferencesUtil.isAutoSaveDatabaseEnabled(this))
                                    R.string.temporary_merge_success
                                else
                                    R.string.merge_success
                            else ->
                                R.string.reload_success
                        }
                    )
                } else {
                    lockAndExit()
                }
            }
            else -> {
                if (result.isSuccess
                    && result.data?.getBoolean(DatabaseTaskNotificationService.SAVE_DATABASE_KEY, false) == true) {
                    showDatabaseAction(R.string.save_success)
                }
            }
        }
    }

    fun assignMainCredential(mainCredential: MainCredential) {
        mDatabaseViewModel.assignMainCredential(mainCredential)
    }

    fun saveDatabase() {
        mDatabaseViewModel.saveDatabase(save = true)
    }

    fun saveDatabaseTo(uri: Uri) {
        mDatabaseViewModel.saveDatabase(save = true, saveToUri = uri)
    }

    fun mergeDatabase() {
        mDatabaseViewModel.mergeDatabase(save = mAutoSaveEnable)
    }

    fun mergeDatabaseFrom(uri: Uri, mainCredential: MainCredential) {
        mDatabaseViewModel.mergeDatabase(mAutoSaveEnable, uri, mainCredential)
    }

    fun reloadDatabase() {
        mDatabaseViewModel.reloadDatabase(fixDuplicateUuid = false)
    }

    fun createGroup(
        parentId: GroupId,
        groupInfo: GroupInfo
    ) {
        mDatabaseViewModel.createGroup(parentId, groupInfo, mAutoSaveEnable)
    }

    fun updateGroup(
        groupInfo: GroupInfo
    ) {
        mDatabaseViewModel.updateGroup(groupInfo, mAutoSaveEnable)
    }

    fun touchGroup(
        groupInfo: GroupInfo
    ) {
        mDatabaseViewModel.touchGroup(groupInfo)
    }

    fun createEntry(
        parentId: GroupId,
        entryInfo: EntryInfo
    ) {
        mDatabaseViewModel.createEntry(parentId, entryInfo, mAutoSaveEnable)
    }

    fun moveOtp(sourceId: EntryId, targetId: EntryId) {
        mDatabaseViewModel.moveOtp(sourceId, targetId, mAutoSaveEnable)
    }

    fun movePasskey(sourceId: EntryId, targetId: EntryId) {
        mDatabaseViewModel.movePasskey(sourceId, targetId, mAutoSaveEnable)
    }

    fun importOtp() {
        mDatabaseViewModel.importOtp(mAutoSaveEnable)
    }

    /** Turns the verification of sensitive actions on or off, until the database is locked */
    fun toggleUserVerification(item: MenuItem?) {
        val database = mDatabase ?: return
        database.allowUserVerification = !database.allowUserVerification
        showUserVerification(item)
        Toast.makeText(
            this,
            if (database.allowUserVerification) R.string.user_verification_session_on
            else R.string.user_verification_session_off,
            Toast.LENGTH_LONG
        ).show()
    }

    /** The icon and title of the toolbar switch follow the state of the open database */
    fun showUserVerification(item: MenuItem?) {
        item ?: return
        val on = mDatabase?.allowUserVerification ?: true
        item.setTitle(if (on) R.string.menu_user_verification_enabled else R.string.menu_user_verification_disabled)
        item.setIcon(
            if (on) R.drawable.ic_user_verification_enabled_white_24dp
            else R.drawable.ic_user_verification_disabled_white_24dp
        )
    }

    fun advanceHotp(entryId: EntryId) {
        mDatabaseViewModel.advanceHotp(entryId, mAutoSaveEnable)
    }

    fun setEntryIcons(icons: Map<EntryId, IconImage>) {
        mDatabaseViewModel.setEntryIcons(icons, mAutoSaveEnable)
    }

    fun updateEntry(
        entryInfo: EntryInfo
    ) {
        mDatabaseViewModel.updateEntry(entryInfo, mAutoSaveEnable)
    }

    fun touchEntry(
        entryInfo: EntryInfo
    ) {
        mDatabaseViewModel.touchEntry(entryInfo)
    }

    fun restoreEntryHistory(
        mainEntryId: EntryId,
        entryHistoryPosition: Int
    ) {
        mDatabaseViewModel.restoreEntryHistory(mainEntryId, entryHistoryPosition, mAutoSaveEnable)
    }

    fun deleteEntryHistory(
        mainEntryId: EntryId,
        entryHistoryPosition: Int
    ) {
        mDatabaseViewModel.deleteEntryHistory(mainEntryId, entryHistoryPosition, mAutoSaveEnable)
    }

    fun copyNodes(
        newParentId: GroupId,
        nodesToCopy: Nodes
    ) {
        mDatabaseViewModel.copyNodes(newParentId, nodesToCopy, mAutoSaveEnable)
    }

    fun moveNodes(
        newParentId: GroupId,
        nodesToMove: Nodes
    ) {
        mDatabaseViewModel.moveNodes(newParentId, nodesToMove, mAutoSaveEnable)
    }

    fun deleteNodes(nodes: Nodes, recycleBin: Boolean = false) {
        mDatabase?.let { database ->
            mNodesViewModel.requestNodesDeletion(
                database = database,
                nodes = nodes,
                recycleBinName = resources.getString(R.string.recycle_bin),
                recycleBin = recycleBin
            )
        }
    }

    private fun deleteDatabaseNodes(nodes: Nodes) {
        mDatabaseViewModel.deleteNodes(nodes, mAutoSaveEnable)
    }

    private fun checkRegister() {
        // If in registration mode, don't allow read only
        if (mSpecialMode == SpecialMode.REGISTRATION && mDatabase?.isReadOnly != false) {
            Toast.makeText(this, R.string.error_registration_read_only , Toast.LENGTH_LONG).show()
            intent.removeModes()
            finish()
        }
    }

    private var mCheckingRemote = false

    /** Whether this screen looks for changes made elsewhere while it is shown. */
    protected open fun watchesRemoteChanges(): Boolean = false

    /** Like KeePassXC does with a file: merges what changed in pCloud, on return and then regularly. */
    private fun watchRemoteChanges() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    mergeRemoteChanges()
                    delay(REMOTE_CHECK_PERIOD_MS)
                }
            }
        }
    }

    private suspend fun mergeRemoteChanges() {
        val database = mDatabase ?: return
        // No focus: a dialog or a running task, not to be disturbed
        fun idle() = database.loaded && mSpecialMode == SpecialMode.DEFAULT && hasWindowFocus()
        if (mCheckingRemote || !idle()) return
        mCheckingRemote = true
        try {
            val changed = withContext(Dispatchers.IO) { PCloudSync.changed(applicationContext, database) }
            if (changed && idle()) {
                mDatabaseViewModel.mergeDatabase(save = false)
            }
        } finally {
            mCheckingRemote = false
        }
    }

    // The window has no focus yet when the screen resumes
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && watchesRemoteChanges()
            && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleScope.launch { mergeRemoteChanges() }
        }
    }

    override fun onResume() {
        super.onResume()

        // To refresh when back to normal workflow from selection workflow
        mAutoSaveEnable = PreferencesUtil.isAutoSaveDatabaseEnabled(this)

        // Invalidate timeout by touch
        mDatabase?.let { database ->
            viewToInvalidateTimeout()
                ?.resetAppTimeoutWhenViewTouchedOrFocused(this, database.loaded)
        }

        invalidateOptionsMenu()
    }

    protected fun checkTimeAndLockIfTimeoutOrResetTimeout(action: (() -> Unit)? = null) {
        TimeoutHelper.checkTimeAndLockIfTimeoutOrResetTimeout(this,
            mDatabase?.loaded == true,
            action)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(TIMEOUT_ENABLE_KEY, mTimeoutEnable)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        super.onPause()

        if (mTimeoutEnable) {
            // If the time is out during our navigation in activity -> close the Activity
            TimeoutHelper.checkTimeAndLockIfTimeout(this)
        }
    }

    override fun onDestroy() {
        unregisterLockReceiver(mLockReceiver)
        super.onDestroy()
    }

    protected fun lockAndExit() {
        // Ask confirmation if modification not saved
        // TODO In ViewModel
        if (mDatabase?.dataModifiedSinceLastLoading == true) {
            AlertDialog.Builder(this)
                .setMessage(R.string.discard_changes)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.lock) { _, _ ->
                    sendBroadcast(Intent(LOCK_ACTION))
                    finish()
                }.create().show()
        } else {
            sendBroadcast(Intent(LOCK_ACTION))
            finish()
        }
    }

    fun resetAppTimeout() {
        TimeoutHelper.checkTimeAndLockIfTimeoutOrResetTimeout(this,
            mDatabase?.loaded ?: false)
    }

    override fun onDatabaseBackPressed() {
        if (mTimeoutEnable) {
            TimeoutHelper.checkTimeAndLockIfTimeoutOrResetTimeout(this,
                mDatabase?.loaded == true) {
                super.onDatabaseBackPressed()
            }
        } else {
            super.onDatabaseBackPressed()
        }
    }

    companion object {

        const val TAG = "LockingActivity"

        const val TIMEOUT_ENABLE_KEY = "TIMEOUT_ENABLE_KEY"
        const val TIMEOUT_ENABLE_KEY_DEFAULT = true
        private const val REMOTE_CHECK_PERIOD_MS = 30_000L
    }
}

/**
 * To reset the app timeout when a view is focused or changed
 */
@SuppressLint("ClickableViewAccessibility")
fun View.resetAppTimeoutWhenViewTouchedOrFocused(context: Context, databaseLoaded: Boolean?) {
    try {
        // Log.d(DatabaseLockActivity.TAG, "View prepared to reset app timeout")
        setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    // Log.d(DatabaseLockActivity.TAG, "View touched, try to reset app timeout")
                    TimeoutHelper.checkTimeAndLockIfTimeoutOrResetTimeout(
                        context,
                        databaseLoaded ?: false
                    )
                }
            }
            false
        }
        setOnFocusChangeListener { _, _ ->
            // Log.d(DatabaseLockActivity.TAG, "View focused, try to reset app timeout")
            TimeoutHelper.checkTimeAndLockIfTimeoutOrResetTimeout(
                context,
                databaseLoaded ?: false
            )
        }
        if (this is ViewGroup) {
            for (i in 0..childCount) {
                getChildAt(i)?.resetAppTimeoutWhenViewTouchedOrFocused(context, databaseLoaded)
            }
        }
    } catch (e: Exception) {
        Log.e("AppTimeout", "Unable to reset app timeout", e)
    }
}
