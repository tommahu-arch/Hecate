package io.hecate.auth.inputstick

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.MenuItem
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceFragmentCompat
import io.hecate.auth.R
import io.hecate.auth.activities.stylish.StylishActivity
import io.hecate.auth.cloud.CloudService
import io.hecate.auth.cloud.CloudServices
import io.hecate.auth.typeout.InputStickSession
import java.util.UUID

/** Registers, amends and deletes the InputStick keys. */
@RequiresApi(Build.VERSION_CODES.M)
class InputStickActivity : StylishActivity() {

    private lateinit var devices: InputStickDevices
    private var search: InputStickSearch? = null
    private var check: InputStickSession? = null

    private val bluetooth by lazy { getSystemService(BluetoothManager::class.java)?.adapter }

    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.all { it }) pendingAction?.invoke()
            else toast(getString(R.string.inputstick_permission_needed))
            pendingAction = null
        }
    private var pendingAction: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_inputstick)
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        toolbar.title = getString(R.string.inputstick_title)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        devices = InputStickDevices(this)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.inputstick_list, ListFragment())
                .commitNow()
        }
    }

    override fun onStop() {
        check?.cancel()
        check = null
        super.onStop()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    /** The settings, then the registered keys, last, in a frame. */
    class ListFragment : PreferenceFragmentCompat() {
        /** Position of the first row inside the frame. */
        var framedFrom = Int.MAX_VALUE

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
        }

        override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            val density = resources.displayMetrics.density
            listView.clipToPadding = false
            listView.setPadding(listView.paddingLeft, listView.paddingTop, listView.paddingRight, (16 * density).toInt())
            listView.addItemDecoration(FrameDecoration(requireContext()) { framedFrom })
        }

        override fun onResume() {
            super.onResume()
            (activity as InputStickActivity).show(this)
        }
    }

    /** Draws one outline around the rows from [from] to the end of the list. */
    private class FrameDecoration(context: android.content.Context, val from: () -> Int) :
        androidx.recyclerview.widget.RecyclerView.ItemDecoration() {
        private val density = context.resources.displayMetrics.density
        private val radius = 12 * density
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = com.google.android.material.color.MaterialColors.getColor(
                context, com.google.android.material.R.attr.colorOutline, android.graphics.Color.GRAY
            )
        }

        override fun onDrawOver(
            canvas: android.graphics.Canvas,
            parent: androidx.recyclerview.widget.RecyclerView,
            state: androidx.recyclerview.widget.RecyclerView.State
        ) {
            val first = from()
            val last = state.itemCount - 1
            val inside = (0 until parent.childCount).map { parent.getChildAt(it) }
                .filter { parent.getChildAdapterPosition(it) in first..last }
            if (inside.isEmpty()) return
            val top = inside.firstOrNull { parent.getChildAdapterPosition(it) == first }?.top?.toFloat()
                ?: (-2 * radius)
            val bottom = inside.firstOrNull { parent.getChildAdapterPosition(it) == last }?.bottom?.toFloat()
                ?: (parent.height + 2 * radius)
            val margin = 8 * density
            canvas.drawRoundRect(margin, top, parent.width - margin, bottom, radius, radius, paint)
        }
    }

    private fun show(fragment: ListFragment) {
        val screen = fragment.preferenceScreen
        screen.removeAll()
        fun row(group: PreferenceGroup, title: String, summary: String?, onClick: (() -> Unit)?) {
            group.addPreference(Preference(screen.context).apply {
                this.title = title
                this.summary = summary
                isIconSpaceReserved = false
                isPersistent = false
                setOnPreferenceClickListener {
                    onClick?.invoke()
                    true
                }
            })
        }
        val layouts = KeyboardLayouts.load(this)
        row(screen, getString(R.string.inputstick_layouts),
            layouts.enabled.joinToString { KeyboardLayouts.NAMES.getValue(it) }
                + "\n" + getString(R.string.inputstick_layouts_summary), { chooseLayouts() })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            row(screen, getString(R.string.inputstick_search), getString(R.string.inputstick_search_summary),
                { withPermissions { search() } })
        }
        row(screen, getString(R.string.inputstick_add_address), null, { edit(null, "", true) })
        row(screen, getString(R.string.inputstick_export), getString(R.string.inputstick_export_summary),
            { askExport() })
        row(screen, getString(R.string.inputstick_import), getString(R.string.inputstick_import_summary),
            { askImport() })

        // The keys come last, under a heading, all of it inside the frame
        fragment.framedFrom = screen.preferenceCount
        val category = PreferenceCategory(screen.context).apply {
            title = getString(R.string.inputstick_keys_frame)
            isIconSpaceReserved = false
        }
        screen.addPreference(category)
        // Never written over when it cannot be read
        val registered = try {
            devices.list()
        } catch (e: Exception) {
            Log.e(TAG, "Unable to read the keys", e)
            row(category, getString(R.string.inputstick_unreadable), null, null)
            return
        }
        if (registered.isEmpty()) row(category, getString(R.string.inputstick_no_keys), null, null)
        registered.sortedBy { it.label.lowercase() }.forEach { device ->
            val summary = if (device.key != null) device.address
            else getString(R.string.inputstick_no_password_row, device.address)
            row(category, device.label, summary, { edit(device, device.address, device.lowEnergy) })
        }
    }

    private fun refresh() {
        (supportFragmentManager.findFragmentById(R.id.inputstick_list) as? ListFragment)?.let { show(it) }
    }

    private fun withPermissions(action: () -> Unit) {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else emptyArray()
        if (needed.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            action()
        } else {
            pendingAction = action
            askPermissions.launch(needed)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun search() {
        val adapter = bluetooth?.takeIf { it.isEnabled }
            ?: return toast(getString(R.string.inputstick_bluetooth_off))
        val registered = try {
            devices.list().associate { it.address to it.label }
        } catch (e: Exception) {
            return toast(getString(R.string.inputstick_unreadable))
        }
        class Found(val name: String, val address: String, val lowEnergy: Boolean) {
            override fun toString() =
                "$name   $address" + (registered[address]?.let { "   ($it)" } ?: "")
        }
        val found = ArrayAdapter<Found>(this, android.R.layout.simple_list_item_1)
        val addresses = mutableSetOf<String>()
        search = InputStickSearch(this, adapter) { name, address, lowEnergy ->
            if (addresses.add(address)) {
                val item = Found(name, address, lowEnergy)
                // Keys first among everything around
                if (name.contains("InputStick", ignoreCase = true)) found.insert(item, 0)
                else found.add(item)
            }
        }.also { it.start() }
        AlertDialog.Builder(this)
            .setTitle(R.string.inputstick_searching)
            .setAdapter(found) { _, index ->
                found.getItem(index)?.let { item ->
                    val device = devices.list().firstOrNull { it.address == item.address }
                    edit(device, item.address, item.lowEnergy)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener {
                search?.stop()
                search = null
            }
            .show()
    }

    private fun edit(device: InputStickDevice?, address: String, lowEnergy: Boolean) {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding / 2, padding, 0)
        }
        fun field(hint: Int, text: String, type: Int) = EditText(this).apply {
            setHint(hint)
            inputType = type
            setText(text)
            isSaveEnabled = false
            form.addView(this)
        }
        fun box(text: Int, checked: Boolean) = CheckBox(this).apply {
            setText(text)
            isChecked = checked
            form.addView(this)
        }
        val label = field(R.string.inputstick_label, device?.label ?: "", InputType.TYPE_CLASS_TEXT)
        val mac = field(
            R.string.inputstick_address, address,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                    or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )
        val password = field(
            if (device?.key != null) R.string.inputstick_password_kept else R.string.inputstick_password,
            "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        val noPassword = if (device?.key != null) box(R.string.inputstick_password_remove, false) else null
        val bluetooth4 = box(R.string.inputstick_bluetooth4, device?.lowEnergy ?: lowEnergy)

        /** What the form holds, or null after saying what is wrong. */
        fun read(): InputStickDevice? {
            val checkedAddress = InputStickDevice.address(mac.text.toString())
            if (checkedAddress == null) {
                mac.error = getString(R.string.inputstick_address_wrong)
                return null
            }
            val name = label.text.toString().trim()
            if (name.isEmpty()) {
                label.error = getString(R.string.inputstick_label_needed)
                return null
            }
            val typed = password.text.toString()
            val key = when {
                typed.isNotEmpty() -> InputStickSession.keyFromPassword(typed)
                noPassword?.isChecked == true -> null
                else -> device?.key
            }
            return InputStickDevice(
                device?.id ?: UUID.randomUUID().toString(),
                name, checkedAddress, bluetooth4.isChecked, key
            )
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (device == null) R.string.inputstick_register else R.string.inputstick_amend)
            .setView(form)
            .setPositiveButton(R.string.inputstick_save, null)
            .setNeutralButton(R.string.inputstick_test, null)
            .setNegativeButton(
                if (device == null) android.R.string.cancel else R.string.inputstick_delete
            ) { _, _ -> device?.let { confirmDelete(it) } }
            .create()
        dialog.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        // These two keep the dialog open
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val result = read() ?: return@setOnClickListener
            fun save() = attempt {
                devices.put(result)
                dialog.dismiss()
                refresh()
            }
            if (result.key != null) save()
            else AlertDialog.Builder(this)
                .setTitle(R.string.inputstick_no_password_title)
                .setMessage(R.string.inputstick_no_password_warning)
                .setPositiveButton(R.string.inputstick_save_anyway) { _, _ -> save() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val result = read() ?: return@setOnClickListener
            withPermissions { test(result) }
        }
    }

    private fun test(device: InputStickDevice) {
        if (bluetooth?.isEnabled != true) return toast(getString(R.string.inputstick_bluetooth_off))
        check?.cancel()
        toast(getString(R.string.inputstick_testing))
        attempt {
            check = InputStickSession(
                application, device.address, device.key, device.lowEnergy, emptyList(), "en-US", false
            ) { result ->
                check = null
                toast(InputStickTyping.message(this, result, R.string.inputstick_test_ok))
            }
        }
    }

    private fun confirmDelete(device: InputStickDevice) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.inputstick_delete_confirm, device.label))
            .setPositiveButton(R.string.inputstick_delete) { _, _ ->
                attempt {
                    devices.remove(device.id)
                    refresh()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The layouts in the order of use: the first one is the default. */
    private fun chooseLayouts() {
        val order = KeyboardLayouts.load(this).enabled.toMutableList()
        val density = resources.displayMetrics.density
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * density).toInt()
            setPadding(padding, padding / 2, padding / 2, 0)
        }
        lateinit var render: () -> Unit
        render = {
            list.removeAllViews()
            order.forEachIndexed { index, code ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                row.addView(TextView(this).apply {
                    text = KeyboardLayouts.NAMES.getValue(code) +
                            if (index == 0) "  (" + getString(R.string.inputstick_layout_first) + ")" else ""
                    textSize = 16f
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                fun tool(symbol: String, description: Int, enabled: Boolean, action: () -> Unit) =
                    row.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                        text = symbol
                        contentDescription = getString(description)
                        isEnabled = enabled
                        minWidth = 0
                        minimumWidth = (44 * density).toInt()
                        setOnClickListener {
                            action()
                            render()
                        }
                    })
                tool("▲", R.string.inputstick_layout_up, index > 0) { java.util.Collections.swap(order, index, index - 1) }
                tool("▼", R.string.inputstick_layout_down, index < order.size - 1) {
                    java.util.Collections.swap(order, index, index + 1)
                }
                tool("✕", R.string.inputstick_layout_remove, order.size > 1) { order.removeAt(index) }
                list.addView(row)
            }
            val missing = KeyboardLayouts.NAMES.keys.filter { it !in order }
            if (missing.isNotEmpty()) list.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.inputstick_layout_add)
                setOnClickListener {
                    AlertDialog.Builder(this@InputStickActivity)
                        .setTitle(R.string.inputstick_layout_add)
                        .setItems(missing.map { KeyboardLayouts.NAMES.getValue(it) }.toTypedArray()) { _, index ->
                            order += missing[index]
                            render()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            })
        }
        render()
        AlertDialog.Builder(this)
            .setTitle(R.string.inputstick_layouts)
            .setView(ScrollView(this).apply { addView(list) })
            .setPositiveButton(R.string.inputstick_save) { _, _ ->
                KeyboardLayouts.of(order).save(this)
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // Export and import: the file is sealed or opened with a password the user chooses

    private val exportFile =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val data = pendingExport
            pendingExport = null
            if (uri == null || data == null) return@registerForActivityResult
            attempt {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(data) }
                toast(getString(R.string.inputstick_exported))
            }
        }
    private var pendingExport: ByteArray? = null

    private val importFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readImport(uri)
        }

    private fun passwordDialog(title: Int, confirm: Boolean, message: Int?, onPassword: (CharArray) -> Unit) {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding / 2, padding, 0)
        }
        fun field(hint: Int) = EditText(this).apply {
            setHint(hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            form.addView(this)
        }
        val first = field(R.string.inputstick_backup_password)
        val second = if (confirm) field(R.string.inputstick_backup_password_again) else null
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .apply { message?.let { setMessage(it) } }
            .setView(form)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = first.text.toString()
            when {
                typed.isEmpty() -> first.error = getString(R.string.inputstick_backup_password_needed)
                confirm && typed.length < InputStickBackup.MIN_PASSWORD ->
                    first.error = getString(R.string.inputstick_backup_password_short, InputStickBackup.MIN_PASSWORD)
                second != null && second.text.toString() != typed ->
                    second.error = getString(R.string.inputstick_backup_password_differs)
                else -> {
                    dialog.dismiss()
                    onPassword(typed.toCharArray())
                }
            }
        }
    }

    /** Runs [work] away from the screen (the key derivation takes a moment), then [done] on it. */
    private fun <T> inBackground(work: () -> T, done: (Result<T>) -> Unit) {
        toast(getString(R.string.inputstick_working))
        Thread {
            val result = runCatching(work)
            runOnUiThread { if (!isFinishing) done(result) }
        }.start()
    }

    /** Asks where to export to or import from, when a cloud service is signed in: null stands for a file. */
    private fun choosePlace(title: Int, then: (CloudService?) -> Unit) {
        val services = CloudServices.enabled(this)
        if (services.isEmpty()) return then(null)
        val names = (listOf(getString(R.string.inputstick_place_file)) + services.map { it.name }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(names) { _, index -> then(if (index == 0) null else services[index - 1]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun cloudFailed(error: Throwable, service: CloudService) {
        Log.e(TAG, "Cloud service failed", error)
        // The messages of the cloud code never hold secrets or file names
        toast(getString(R.string.inputstick_cloud_failed, service.name, error.message ?: ""))
    }

    private fun askExport() {
        val registered = try {
            devices.list()
        } catch (e: Exception) {
            return toast(getString(R.string.inputstick_unreadable))
        }
        if (registered.isEmpty()) return toast(getString(R.string.inputstick_no_keys))
        choosePlace(R.string.inputstick_export_to) { service ->
            passwordDialog(R.string.inputstick_export, true, R.string.inputstick_export_warning) { password ->
                val app = applicationContext
                inBackground({
                    val sealed = InputStickBackup.seal(registered, password).also { password.fill('\u0000') }
                    service?.let {
                        (it.settingsFolder(app) ?: throw java.io.IOException("Not signed in"))
                            .write(BACKUP_NAME, sealed)
                    }
                    sealed
                }) { result ->
                    result.onSuccess {
                        if (service == null) {
                            pendingExport = it
                            exportFile.launch(BACKUP_NAME)
                        } else {
                            toast(getString(R.string.inputstick_exported_to, service.name))
                        }
                    }.onFailure {
                        if (service != null) cloudFailed(it, service)
                        else toast(getString(R.string.inputstick_failed))
                    }
                }
            }
        }
    }

    private fun askImport() {
        choosePlace(R.string.inputstick_import_from) { service ->
            if (service == null) return@choosePlace importFile.launch(arrayOf("*/*"))
            val app = applicationContext
            inBackground({
                val folder = service.settingsFolder(app) ?: throw java.io.IOException("Not signed in")
                folder to folder.files(BACKUP_SUFFIX)
            }) { result ->
                val (folder, files) = result.getOrElse { return@inBackground cloudFailed(it, service) }
                fun fetch(entry: io.hecate.auth.sync.RemoteEntry) = inBackground({
                    folder.read(entry, InputStickBackup.MAX_SIZE)
                }) { read ->
                    read.onSuccess { openBackup(it) }.onFailure { cloudFailed(it, service) }
                }
                when (files.size) {
                    0 -> toast(getString(R.string.inputstick_cloud_none, service.name))
                    1 -> fetch(files[0])
                    else -> AlertDialog.Builder(this)
                        .setTitle(R.string.inputstick_import_from)
                        .setItems(files.map { it.name }.toTypedArray()) { _, index -> fetch(files[index]) }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    private fun readImport(uri: android.net.Uri) {
        val data = try {
            contentResolver.openInputStream(uri)!!.use { it.readBytesUpTo(InputStickBackup.MAX_SIZE + 1) }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to read the file", e)
            return toast(getString(R.string.inputstick_failed))
        }
        openBackup(data)
    }

    private fun openBackup(data: ByteArray) {
        if (data.size > InputStickBackup.MAX_SIZE) return toast(getString(R.string.inputstick_import_damaged))
        passwordDialog(R.string.inputstick_import, false, null) { password ->
            inBackground({ InputStickBackup.open(data, password).also { password.fill('\u0000') } }) { result ->
                val opened = result.getOrElse {
                    Log.e(TAG, "Unable to open the keys", it)
                    return@inBackground toast(getString(R.string.inputstick_failed))
                }
                when (opened) {
                    is InputStickBackup.Opened.Ok -> confirmImport(opened.devices)
                    InputStickBackup.Opened.WrongPassword -> toast(getString(R.string.inputstick_import_wrong))
                    InputStickBackup.Opened.Newer -> toast(getString(R.string.inputstick_import_newer))
                    InputStickBackup.Opened.Damaged -> toast(getString(R.string.inputstick_import_damaged))
                }
            }
        }
    }

    private fun java.io.InputStream.readBytesUpTo(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun confirmImport(imported: List<InputStickDevice>) {
        val existing = try {
            devices.list()
        } catch (e: Exception) {
            return toast(getString(R.string.inputstick_unreadable))
        }
        val replaced = imported.count { new -> existing.any { it.id == new.id || it.address == new.address } }
        AlertDialog.Builder(this)
            .setTitle(R.string.inputstick_import)
            .setMessage(getString(R.string.inputstick_import_confirm, imported.size, replaced))
            .setPositiveButton(R.string.inputstick_import_do) { _, _ ->
                attempt {
                    InputStickBackup.merge(existing, imported).forEach { devices.put(it) }
                    refresh()
                    toast(getString(R.string.inputstick_imported, imported.size))
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun attempt(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.e(TAG, "InputStick action failed", e)
            toast(getString(R.string.inputstick_failed))
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val TAG = "InputStickActivity"
        private const val BACKUP_SUFFIX = ".hikb"
        private const val BACKUP_NAME = "hecate-inputstick-keys$BACKUP_SUFFIX"
    }
}
