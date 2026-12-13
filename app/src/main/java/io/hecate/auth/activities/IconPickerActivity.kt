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

import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.io.IOException
import androidx.appcompat.app.AlertDialog
import android.widget.ImageView
import android.graphics.BitmapFactory
import io.hecate.auth.database.element.node.NodeIdUUID
import io.hecate.auth.favicon.IconViewModel
import io.hecate.auth.favicon.IconSourceFragment
import io.hecate.auth.favicon.IconDialogFragment
import io.hecate.auth.favicon.FaviconIcons
import io.hecate.auth.favicon.FaviconFetcher
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.widget.Toolbar
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import io.hecate.auth.BuildConfig
import io.hecate.auth.R
import io.hecate.auth.activities.dialogs.IconEditDialogFragment
import io.hecate.auth.activities.fragments.IconPickerFragment
import io.hecate.auth.activities.helpers.ExternalFileHelper
import io.hecate.auth.activities.helpers.ExternalFileHelper.registerOpenFile
import io.hecate.auth.activities.helpers.ExternalFileHelper.setOpenFileClickListener
import io.hecate.auth.activities.legacy.DatabaseLockActivity
import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.icon.IconImage
import io.hecate.auth.database.element.icon.IconImageCustom
import io.hecate.auth.settings.PreferencesUtil
import io.hecate.auth.tasks.BinaryDatabaseManager
import io.hecate.auth.utils.UriUtil.getDocumentFile
import io.hecate.auth.utils.UriUtil.openUrl
import io.hecate.auth.utils.getParcelableCompat
import io.hecate.auth.utils.getParcelableExtraCompat
import io.hecate.auth.view.asError
import io.hecate.auth.view.updateButtonPaddingStart
import io.hecate.auth.viewmodels.IconPickerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


class IconPickerActivity : DatabaseLockActivity() {

    private lateinit var toolbar: Toolbar
    private lateinit var coordinatorLayout: CoordinatorLayout
    private lateinit var container: ViewGroup
    private lateinit var uploadButton: View
    private var lockView: View? = null

    private var mIconImage: IconImage = IconImage()

    private val mainScope = CoroutineScope(Dispatchers.Main)

    private val iconPickerViewModel: IconPickerViewModel by viewModels()
    private var mCustomIconsSelectionMode = false
    private var mIconsSelected: List<IconImageCustom> = emptyList()

    private var openIconFileResultLauncher: ExternalFileHelper.OpenFileResultLauncher = registerOpenFile { uri ->
        addCustomIcon(uri)
    }

    private val iconViewModel: IconViewModel by viewModels()
    private lateinit var faviconButton: FloatingActionButton
    private var previewDialog: AlertDialog? = null

    override fun manageDatabaseInfo(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_icon_picker)

        toolbar = findViewById(R.id.toolbar)
        toolbar.title = " "
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        updateIconsSelectedViews()

        coordinatorLayout = findViewById(R.id.icon_picker_coordinator)
        container = findViewById(R.id.icon_picker_container)

        uploadButton = findViewById(R.id.icon_picker_upload)

        faviconButton = findViewById(R.id.icon_picker_favicon)
        val site = intent.getStringExtra(IconSourceFragment.EXTRA_URL)?.let(FaviconFetcher::siteUrl)
        if (site == null) faviconButton.visibility = View.GONE
        faviconButton.setOnClickListener {
            // The identifier is a placeholder, only the address is used
            site?.let {
                iconViewModel.startSite(NodeIdUUID(), it)
                IconDialogFragment.show(supportFragmentManager)
            }
        }

        lockView = findViewById(R.id.lock_button)
        lockView?.setOnClickListener {
            lockAndExit()
        }

        intent?.getParcelableExtraCompat<IconImage>(EXTRA_ICON)?.let {
            mIconImage = it
        }

        if (savedInstanceState == null) {
            supportFragmentManager.commit {
                setReorderingAllowed(true)
                add(R.id.icon_picker_fragment, IconPickerFragment.getInstance(
                        // Default selection tab
                        if (mIconImage.custom.isUnknown)
                            IconPickerFragment.IconTab.STANDARD
                        else
                            IconPickerFragment.IconTab.CUSTOM
                ), ICON_PICKER_FRAGMENT_TAG)
            }
        } else {
            mIconImage = savedInstanceState.getParcelableCompat(EXTRA_ICON) ?: mIconImage
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    iconViewModel.state.collect { state ->
                        if (state is IconViewModel.State.Finished)
                            useImage(state)
                    }
                }
                launch {
                    iconPickerViewModel.standardIconPicked.collect { iconStandard ->
                        mIconImage.standard = iconStandard
                        // Remove the custom icon if a standard one is selected
                        mIconImage.custom = IconImageCustom()
                        setResult()
                        finish()
                    }
                }
                launch {
                    iconPickerViewModel.customIconPicked.collect { iconCustom ->
                        // Keep the standard icon if a custom one is selected
                        mIconImage.custom = iconCustom
                        setResult()
                        finish()
                    }
                }
                launch {
                    iconPickerViewModel.customIconsSelected.collect { iconsSelected ->
                        mIconsSelected = iconsSelected
                        updateIconsSelectedViews()
                    }
                }
                launch {
                    iconPickerViewModel.customIconAdded.collect { iconCustomAdded ->
                        if (iconCustomAdded.error && !iconCustomAdded.errorConsumed) {
                            Snackbar.make(
                                coordinatorLayout,
                                iconCustomAdded.errorStringId,
                                Snackbar.LENGTH_LONG,
                            ).asError().show()
                            iconCustomAdded.errorConsumed = true
                        }
                        uploadButton.isEnabled = true
                    }
                }
                launch {
                    iconPickerViewModel.customIconRemoved.collect { iconCustomRemoved ->
                        if (iconCustomRemoved.error && !iconCustomRemoved.errorConsumed) {
                            Snackbar.make(
                                coordinatorLayout,
                                iconCustomRemoved.errorStringId,
                                Snackbar.LENGTH_LONG,
                            ).asError().show()
                            iconCustomRemoved.errorConsumed = true
                        }
                        uploadButton.isEnabled = true
                    }
                }
                launch {
                    iconPickerViewModel.customIconUpdated.collect { iconCustomUpdated ->
                        if (iconCustomUpdated.error && !iconCustomUpdated.errorConsumed) {
                            Snackbar.make(
                                coordinatorLayout,
                                iconCustomUpdated.errorStringId,
                                Snackbar.LENGTH_LONG,
                            ).asError().show()
                            iconCustomUpdated.errorConsumed = true
                        }
                        iconCustomUpdated.iconCustom?.let {
                            mDatabase?.updateCustomIcon(it)
                        }
                        iconPickerViewModel.deselectAllCustomIcons()
                    }
                }
            }
        }
    }

    override fun viewToInvalidateTimeout(): View = container

    override fun finishActivityIfReloadRequested(): Boolean = true

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        super.onDatabaseRetrieved(database)

        if (database.allowCustomIcons) {
            uploadButton.setOpenFileClickListener(this, openIconFileResultLauncher)
        } else {
            uploadButton.visibility = View.GONE
            faviconButton.visibility = View.GONE
        }
    }

    /** An image chosen in a pack is used at once, a downloaded one is shown first */
    private fun useImage(finished: IconViewModel.State.Finished) {
        val png = finished.images.values.firstOrNull()
        if (png == null) {
            iconViewModel.consume()
            Snackbar.make(coordinatorLayout, R.string.favicon_none, Snackbar.LENGTH_LONG).asError().show()
            return
        }
        if (finished.chosen) {
            pickImage(finished)
        } else if (previewDialog?.isShowing != true) {
            val image = ImageView(this).apply {
                setImageBitmap(BitmapFactory.decodeByteArray(png, 0, png.size))
                adjustViewBounds = true
                minimumHeight = (96 * resources.displayMetrics.density).toInt()
            }
            previewDialog = AlertDialog.Builder(this)
                .setTitle(R.string.icon_use)
                .setView(image)
                .setPositiveButton(android.R.string.ok) { _, _ -> pickImage(finished) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> iconViewModel.consume() }
                .setOnCancelListener { iconViewModel.consume() }
                .show()
        }
    }

    private fun pickImage(finished: IconViewModel.State.Finished) {
        val database = mDatabase ?: return
        iconViewModel.consume()
        FaviconIcons.addToDatabase(database, finished.images).values.firstOrNull()?.let {
            iconPickerViewModel.pickCustomIcon(it)
        }
    }

    private fun updateIconsSelectedViews() {
        if (mIconsSelected.isEmpty()) {
            mCustomIconsSelectionMode = false
            toolbar.title = " "
        } else {
            mCustomIconsSelectionMode = true
            toolbar.title = mIconsSelected.size.toString()
        }
        invalidateOptionsMenu()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putParcelable(EXTRA_ICON, mIconImage)
    }

    override fun onResume() {
        super.onResume()

        // Show the lock button
        lockView?.visibility = if (PreferencesUtil.showLockDatabaseButton(this)) {
            View.VISIBLE
        } else {
            View.GONE
        }

        // Padding if lock button visible
        toolbar.updateButtonPaddingStart()
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        super.onCreateOptionsMenu(menu)
        menuInflater.inflate(R.menu.icon, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu?): Boolean {
        menu?.findItem(R.id.menu_edit)?.apply {
            isEnabled = mIconsSelected.size == 1
            isVisible = isEnabled
        }
        menu?.findItem(R.id.menu_delete)?.apply {
            isEnabled = mCustomIconsSelectionMode
            isVisible = isEnabled
        }
        menu?.findItem(R.id.menu_external_icon)?.apply {
            isVisible = false
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                if (mCustomIconsSelectionMode) {
                    iconPickerViewModel.deselectAllCustomIcons()
                } else {
                    onDatabaseBackPressed()
                }
            }
            R.id.menu_edit -> {
                updateCustomIcon(mIconsSelected[0])
            }
            R.id.menu_delete -> {
                mIconsSelected.forEach { iconToRemove ->
                    removeCustomIcon(iconToRemove)
                }
            }
            R.id.menu_external_icon -> {
                this.openUrl(R.string.external_icon_url)
            }
        }

        return super.onOptionsItemSelected(item)
    }

    private fun addCustomIcon(iconToUploadUri: Uri?) {
        uploadButton.isEnabled = false
        mainScope.launch {
            withContext(Dispatchers.IO) {
                // on Progress with thread
                val asyncResult: Deferred<IconPickerViewModel.IconCustomState?> = async {
                    val iconCustomState = IconPickerViewModel.IconCustomState(null, true, R.string.error_upload_file)
                    iconToUploadUri?.getDocumentFile(this@IconPickerActivity)?.also { documentFile ->
                        if (documentFile.length() > MAX_ICON_SIZE) {
                            iconCustomState.errorStringId = R.string.error_file_to_big
                        } else {
                            mDatabase?.buildNewCustomIcon { customIcon, binary ->
                                if (customIcon != null) {
                                    iconCustomState.iconCustom = customIcon
                                    mDatabase?.let { database ->
                                        val svg = readSvg(iconToUploadUri)
                                        if (svg != null) {
                                            FaviconIcons.render(svg)?.let { png ->
                                                binary?.getGzipOutputDataStream(database.binaryCache)
                                                    ?.use { it.write(png) }
                                            }
                                        } else BinaryDatabaseManager.resizeBitmapAndStoreDataInBinaryFile(
                                            contentResolver,
                                            database,
                                            iconToUploadUri,
                                            binary
                                        )
                                        when {
                                            binary == null -> {
                                            }
                                            binary.getSize() <= 0 -> {
                                            }
                                            database.isCustomIconBinaryDuplicate(binary) -> {
                                                iconCustomState.errorStringId = R.string.error_duplicate_file
                                            }
                                            else -> {
                                                iconCustomState.error = false
                                            }
                                        }
                                    }
                                    if (iconCustomState.error) {
                                        mDatabase?.removeCustomIcon(customIcon)
                                    }
                                }
                            }
                        }
                    }
                    iconCustomState
                }
                withContext(Dispatchers.Main) {
                    asyncResult.await()?.let { customIcon ->
                        iconPickerViewModel.addCustomIcon(customIcon)
                    }
                }
            }
        }
    }

    /** The content of the file if it is a reasonably small SVG image */
    private fun readSvg(uri: Uri): ByteArray? = try {
        contentResolver.openInputStream(uri)?.use { input ->
            val bytes = ByteArray(FaviconFetcher.MAX_BYTES + 1)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count < 0) break
                size += count
            }
            bytes.copyOf(size).takeIf { size <= FaviconFetcher.MAX_BYTES && FaviconIcons.isSvg(it) }
        }
    } catch (e: IOException) {
        null
    }

    private fun updateCustomIcon(iconImageCustom: IconImageCustom) {
        IconEditDialogFragment.update(iconImageCustom)
            .show(supportFragmentManager, IconEditDialogFragment.TAG_UPDATE_ICON)
    }

    private fun removeCustomIcon(iconImageCustom: IconImageCustom) {
        uploadButton.isEnabled = false
        iconPickerViewModel.deselectAllCustomIcons()
        mDatabase?.removeCustomIcon(iconImageCustom)
        iconPickerViewModel.removeCustomIcon(
                IconPickerViewModel.IconCustomState(iconImageCustom, false, R.string.error_remove_file)
        )
    }

    private fun setResult() {
        setResult(RESULT_OK, Intent().apply {
            putExtra(EXTRA_ICON, mIconImage)
        })
    }

    override fun onDatabaseBackPressed() {
        setResult()
        super.onDatabaseBackPressed()
    }

    companion object {

        private const val ICON_PICKER_FRAGMENT_TAG = "ICON_PICKER_FRAGMENT_TAG"
        private const val EXTRA_ICON = "EXTRA_ICON"
        private const val MAX_ICON_SIZE = 5242880

        fun registerIconSelectionForResult(context: FragmentActivity,
                                           listener: (icon: IconImage) -> Unit): ActivityResultLauncher<Intent> {
            return context.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    listener.invoke(result.data?.getParcelableExtraCompat(EXTRA_ICON) ?: IconImage())
                }
            }
        }

        fun launch(context: FragmentActivity,
                   previousIcon: IconImage?,
                   resultLauncher: ActivityResultLauncher<Intent>,
                   entryTitle: String = "",
                   entryUrl: String = "") {
            // Create an instance to return the picker icon
            resultLauncher.launch(
                Intent(context, IconPickerActivity::class.java).apply {
                        if (previousIcon != null)
                            putExtra(EXTRA_ICON, previousIcon)
                        putExtra(IconSourceFragment.EXTRA_TITLE, entryTitle)
                        putExtra(IconSourceFragment.EXTRA_URL, entryUrl)
                    }
            )
        }
    }
}
