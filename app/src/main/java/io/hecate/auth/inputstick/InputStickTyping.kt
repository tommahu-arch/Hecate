package io.hecate.auth.inputstick

import io.hecate.auth.otp.OtpType
import io.hecate.auth.otp.OtpElement
import io.hecate.auth.model.OtpModel
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import io.hecate.auth.R
import io.hecate.auth.typeout.InputStickSession
import io.hecate.auth.typeout.TypeResult
import io.hecate.auth.typeout.TypeStep

/** Asks which key, what and with which layout, then types on the computer. */
@RequiresApi(Build.VERSION_CODES.M)
object InputStickTyping {

    private var session: InputStickSession? = null

    /** A choice of the dialog: its name and what gets typed. */
    class Way(val label: Int, val slowly: Boolean, val steps: List<TypeStep>)

    fun field(activity: Activity, name: String, value: CharArray) = choose(activity, name, steps(value))

    /**
     * Types the code of [otpElement] as it is when the key is ready. With fewer than
     * [minSeconds] left, waits for the next one instead.
     */
    fun code(activity: Activity, name: String, otpElement: OtpElement, minSeconds: Int) {
        // A copy: the screen may clear its own while the key connects
        val otp = OtpElement(OtpModel(otpElement.otpModel))
        val wait = {
            if (otp.type == OtpType.TOTP)
                waitMillis(System.currentTimeMillis(), otp.period, minSeconds)
            else 0L
        }
        choose(activity, name, listOf(TypeStep.Code(wait) { otp.token }))
    }

    /** Time to the next period if fewer than [minSeconds] are left of the current one, else 0. */
    fun waitMillis(now: Long, period: Int, minSeconds: Int): Long {
        val remaining = period - (now / 1000 % period)
        // A little past the change of period
        return if (remaining < minSeconds) period * 1000L - now % (period * 1000L) + 100 else 0
    }

    private fun choose(activity: Activity, name: String, text: List<TypeStep>) {
        val enter = text + TypeStep.Enter
        show(activity, name, listOf(
            Way(R.string.inputstick_type, false, text),
            Way(R.string.inputstick_type_enter, false, enter),
            Way(R.string.inputstick_type_slowly, true, text),
            Way(R.string.inputstick_type_slowly_enter, true, enter)
        ))
    }

    fun login(activity: Activity, username: CharArray, password: CharArray) {
        val steps = steps(username) + TypeStep.Tab + steps(password) + TypeStep.Enter
        show(activity, activity.getString(R.string.inputstick_login), listOf(
            Way(R.string.inputstick_type, false, steps),
            Way(R.string.inputstick_type_slowly, true, steps)
        ))
    }

    /** Line breaks and tabs become the keys of the same name. */
    fun steps(value: CharArray): List<TypeStep> {
        val steps = mutableListOf<TypeStep>()
        var start = 0
        fun text(end: Int) {
            if (end > start) steps.add(TypeStep.Text(value.copyOfRange(start, end)))
        }
        value.forEachIndexed { index, char ->
            if (char == '\n' || char == '\t' || char == '\r') {
                text(index)
                if (char == '\n') steps.add(TypeStep.Enter)
                if (char == '\t') steps.add(TypeStep.Tab)
                start = index + 1
            }
        }
        text(value.size)
        return steps
    }

    fun cancel() {
        session?.cancel()
        session = null
    }

    fun message(context: Context, result: TypeResult, done: Int): String = when (result) {
        TypeResult.Done -> context.getString(done)
        TypeResult.CapsLock -> context.getString(R.string.inputstick_caps_lock)
        TypeResult.NoAnswer -> context.getString(
            R.string.inputstick_test_failed, context.getString(R.string.inputstick_no_answer))
        is TypeResult.Failed -> context.getString(
            R.string.inputstick_test_failed, result.reason
        ) + if (result.mayBePartlyTyped) "\n" + context.getString(R.string.inputstick_partly_typed) else ""
    }

    private fun show(activity: Activity, title: String, ways: List<Way>) {
        val devices = try {
            InputStickDevices(activity).list()
        } catch (e: Exception) {
            return toast(activity, activity.getString(R.string.inputstick_unreadable))
        }
        if (devices.isEmpty()) return toast(activity, activity.getString(R.string.inputstick_none))
        val preferences = activity.getSharedPreferences("inputstick_use", Context.MODE_PRIVATE)
        val last = preferences.getString(LAST, null)
        // The last used first
        val sorted = devices.sortedWith(compareBy({ it.id != last }, { it.label.lowercase() }))
        val layouts = KeyboardLayouts.load(activity)
        val padding = (16 * activity.resources.displayMetrics.density).toInt()
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, 0)
        }
        val keys = Spinner(activity).apply {
            adapter = ArrayAdapter(
                activity, android.R.layout.simple_spinner_dropdown_item, sorted.map { it.label })
        }
        content.addView(keys)
        lateinit var dialog: AlertDialog
        // Up to three layouts side by side; from four, the third column is "Other…", a list of the rest
        val screen = activity.resources.configuration.screenWidthDp
        val shown = shownLayouts(layouts.enabled)
        val others = layouts.enabled - shown.toSet()

        fun send(way: Way, layout: String) {
            val device = sorted[keys.selectedItemPosition]
            preferences.edit { putString(LAST, device.id) }
            dialog.dismiss()
            type(activity, device, way, layout)
        }

        fun button(row: LinearLayout, text: String, onClick: () -> Unit) {
            row.addView(Button(activity).apply {
                this.text = text
                isAllCaps = false
                // Two lines on a phone: the name, then what is in brackets
                textSize = 12f
                maxLines = 3
                minWidth = 0
                minimumWidth = 0
                val small = (4 * activity.resources.displayMetrics.density).toInt()
                setPadding(small, 0, small, 0)
                setOnClickListener { onClick() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        ways.forEach { way ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(activity).apply { setText(way.label) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, LABEL_WEIGHT))
            shown.forEach { layout ->
                button(row, buttonText(layout)) { send(way, layout) }
            }
            if (others.isNotEmpty()) {
                button(row, activity.getString(R.string.inputstick_other_layout)) {
                    AlertDialog.Builder(activity)
                        .setItems(others.map { KeyboardLayouts.NAMES.getValue(it) }.toTypedArray()) { _, index ->
                            send(way, others[index])
                        }
                        .show()
                }
            }
            content.addView(row)
        }
        dialog = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(ScrollView(activity).apply { addView(content as View) })
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        val width = dialogWidth(screen, shown.size + if (others.isEmpty()) 0 else 1)
        dialog.window?.setLayout(
            (width * activity.resources.displayMetrics.density).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    /** At most [MAX_SHOWN] buttons per row: all the layouts if that many or fewer, else two and "Other…". */
    fun shownLayouts(enabled: List<String>): List<String> =
        if (enabled.size <= MAX_SHOWN) enabled else enabled.take(MAX_SHOWN - 1)

    /** The name on two lines when it has a qualifier: "French (Linux)" is "French", "(Linux)". */
    fun buttonText(layout: String): String = KeyboardLayouts.NAMES.getValue(layout).replace(" (", "\n(")

    private fun dialogWidth(screenWidthDp: Int, buttons: Int): Int =
        (LABEL_DP + buttons * BUTTON_DP).coerceAtLeast(MINIMUM_DP).coerceAtMost(screenWidthDp * 95 / 100)

    private fun type(activity: Activity, device: InputStickDevice, way: Way, layout: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 0)
            return toast(activity, activity.getString(R.string.inputstick_permission_again))
        }
        val bluetooth = activity.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        if (bluetooth?.isEnabled != true) {
            return toast(activity, activity.getString(R.string.inputstick_bluetooth_off))
        }
        // Refused as a whole rather than typed with holes. Which characters is not said: it may be a password
        if (way.steps.any {
                when (it) {
                    is TypeStep.Text -> !InputStickSession.canType(it.value, layout)
                    is TypeStep.Code -> !InputStickSession.canType(it.value(), layout)
                    else -> false
                }
            }) {
            return toast(activity, activity.getString(
                R.string.inputstick_cannot_type, KeyboardLayouts.NAMES.getValue(layout)))
        }
        cancel()
        toast(activity, activity.getString(R.string.inputstick_testing))
        val context = activity.applicationContext
        try {
            session = InputStickSession(
                activity.application, device.address, device.key, device.lowEnergy,
                way.steps, layout, way.slowly
            ) { result ->
                session = null
                toast(context, message(context, result, R.string.inputstick_typed))
            }
        } catch (e: Exception) {
            android.util.Log.e("InputStickTyping", "Unable to type", e)
            toast(activity, activity.getString(R.string.inputstick_failed))
        }
    }

    private fun toast(context: Context, message: String) =
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    private const val LAST = "last_key"
    private const val MAX_SHOWN = 3
    private const val LABEL_DP = 220
    private const val BUTTON_DP = 140
    private const val LABEL_WEIGHT = LABEL_DP / BUTTON_DP.toFloat()
    private const val MINIMUM_DP = 500
}
