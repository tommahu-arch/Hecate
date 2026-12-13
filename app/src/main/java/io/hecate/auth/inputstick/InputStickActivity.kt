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
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import io.hecate.auth.R
import io.hecate.auth.activities.stylish.StylishActivity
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

    class ListFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
        }

        override fun onResume() {
            super.onResume()
            (activity as InputStickActivity).show(this)
        }
    }

    private fun show(fragment: PreferenceFragmentCompat) {
        val screen = fragment.preferenceScreen
        screen.removeAll()
        fun row(title: String, summary: String?, onClick: (() -> Unit)?) {
            screen.addPreference(Preference(screen.context).apply {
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
        row(getString(R.string.inputstick_layouts),
            layouts.enabled.joinToString { KeyboardLayouts.NAMES.getValue(it) }) { chooseLayouts() }
        row(getString(R.string.inputstick_layout_default), KeyboardLayouts.NAMES.getValue(layouts.default)) {
            chooseDefaultLayout()
        }
        // Never written over when it cannot be read
        val registered = try {
            devices.list()
        } catch (e: Exception) {
            Log.e(TAG, "Unable to read the keys", e)
            row(getString(R.string.inputstick_unreadable), null, null)
            return
        }
        registered.sortedBy { it.label.lowercase() }.forEach { device ->
            val summary = if (device.key != null) device.address
            else getString(R.string.inputstick_no_password_row, device.address)
            row(device.label, summary) { edit(device, device.address, device.lowEnergy) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            row(getString(R.string.inputstick_search), getString(R.string.inputstick_search_summary)) {
                withPermissions { search() }
            }
        }
        row(getString(R.string.inputstick_add_address), null) { edit(null, "", true) }
    }

    private fun refresh() {
        (supportFragmentManager.findFragmentById(R.id.inputstick_list) as? PreferenceFragmentCompat)
            ?.let { show(it) }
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

    private fun chooseLayouts() {
        val current = KeyboardLayouts.load(this)
        val codes = KeyboardLayouts.NAMES.keys.toTypedArray()
        val checked = BooleanArray(codes.size) { codes[it] in current.enabled }
        AlertDialog.Builder(this)
            .setTitle(R.string.inputstick_layouts)
            .setMultiChoiceItems(KeyboardLayouts.NAMES.values.toTypedArray(), checked) { _, index, value ->
                checked[index] = value
            }
            .setPositiveButton(R.string.inputstick_save) { _, _ ->
                KeyboardLayouts.of(codes.filterIndexed { index, _ -> checked[index] }, current.default)
                    .save(this)
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseDefaultLayout() {
        val current = KeyboardLayouts.load(this)
        val names = current.enabled.map { KeyboardLayouts.NAMES.getValue(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.inputstick_layout_default)
            .setSingleChoiceItems(names, current.enabled.indexOf(current.default)) { dialog, index ->
                current.copy(default = current.enabled[index]).save(this)
                dialog.dismiss()
                refresh()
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
    }
}
