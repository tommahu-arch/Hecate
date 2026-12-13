package io.hecate.auth.typeout

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.inputstick.api.ConnectionManager
import com.inputstick.api.InputStickError
import com.inputstick.api.InputStickStateListener
import com.inputstick.api.OnEmptyBufferListener
import com.inputstick.api.Util
import com.inputstick.api.basic.InputStickHID
import com.inputstick.api.basic.InputStickKeyboard
import com.inputstick.api.hid.HIDKeycodes
import com.inputstick.api.layout.KeyboardLayout

sealed class TypeStep {
    class Text(val value: CharArray) : TypeStep()
    /**
     * A one-time code, computed once the key is ready and not before: connecting takes seconds.
     * [waitMillis] is how long to hold on so that it does not expire while being typed.
     */
    class Code(val waitMillis: () -> Long, val value: () -> CharArray) : TypeStep()
    object Tab : TypeStep()
    object Enter : TypeStep()
}

sealed class TypeResult {
    object Done : TypeResult()
    object CapsLock : TypeResult()
    object NoAnswer : TypeResult()
    /** [mayBePartlyTyped]: some of the text may already be on the computer. */
    class Failed(val reason: String, val mayBePartlyTyped: Boolean) : TypeResult()
}

/**
 * One connection to a key, directly over Bluetooth: connect, type [steps] (none to test the key), disconnect.
 * The key is never held, it takes a single connection at a time. One session at a time.
 */
class InputStickSession(
    application: Application,
    private val address: String,
    key: ByteArray?,
    lowEnergy: Boolean,
    private val steps: List<TypeStep>,
    private val layout: String,
    private val slowly: Boolean,
    /** Called once, on the main thread. */
    private var onResult: ((TypeResult) -> Unit)?
) : InputStickStateListener, OnEmptyBufferListener {

    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finish(TypeResult.NoAnswer) }
    private var typing = false
    private var waited = false
    private var finished = false
    private var connected = false
    private val secret = key?.copyOf()
    private val connect = Runnable {
        connected = true
        handler.postDelayed(timeout, CONNECT_TIMEOUT_MS)
        InputStickHID.connect(application, address, secret, lowEnergy)
    }

    init {
        InputStickHID.addStateListener(this)
        InputStickHID.addBufferEmptyListener(this)
        // Android keeps the link a few seconds after a disconnection: connecting again over it fails, and the
        // retries of the library then hold it open for good
        val since = SystemClock.elapsedRealtime() - (disconnections[address] ?: -LINK_DROP_MS)
        handler.postDelayed(connect, (LINK_DROP_MS - since).coerceAtLeast(0))
    }

    override fun onStateChanged(state: Int) {
        when (state) {
            ConnectionManager.STATE_READY -> {
                handler.removeCallbacks(timeout)
                if (steps.isEmpty()) finish(TypeResult.Done)
                // The computer says whether Caps Lock is on shortly after
                else handler.postDelayed(::type, LED_DELAY_MS)
            }
            ConnectionManager.STATE_FAILURE ->
                finish(TypeResult.Failed(InputStickError.getFullErrorMessage(InputStickHID.getErrorCode()), typing))
            ConnectionManager.STATE_DISCONNECTED ->
                if (typing) finish(TypeResult.Failed("Connection lost", true))
        }
    }

    private fun type() {
        if (finished) return
        if (InputStickKeyboard.isCapsLock()) return finish(TypeResult.CapsLock)
        if (!InputStickHID.isReady()) return finish(TypeResult.Failed("Connection lost", false))
        val wait = steps.filterIsInstance<TypeStep.Code>().maxOfOrNull { it.waitMillis() } ?: 0L
        if (wait > 0 && !waited) {
            waited = true
            handler.postDelayed(::type, wait)
            return
        }
        typing = true
        val speed = if (slowly) InputStickKeyboard.TYPING_SPEED_025X else InputStickKeyboard.TYPING_SPEED_NORMAL
        val keyboard = KeyboardLayout.getLayout(layout)
        var characters = 0
        steps.forEach { step ->
            when (step) {
                is TypeStep.Text -> {
                    characters += step.value.size
                    keyboard.type(String(step.value), speed)
                }
                is TypeStep.Code -> {
                    val code = step.value()
                    characters += code.size
                    keyboard.type(String(code), speed)
                    code.fill('\u0000')
                }
                TypeStep.Tab -> InputStickKeyboard.pressAndRelease(NONE, HIDKeycodes.KEY_TAB, speed)
                TypeStep.Enter -> InputStickKeyboard.pressAndRelease(NONE, HIDKeycodes.KEY_ENTER, speed)
            }
        }
        InputStickHID.flushKeyboardBuffer()
        handler.postDelayed(timeout, CONNECT_TIMEOUT_MS + characters * speed * 200L)
    }

    override fun onLocalBufferEmpty(interfaceId: Int) {}

    /** The key has passed everything to the computer. */
    override fun onRemoteBufferEmpty(interfaceId: Int) {
        if (typing && interfaceId == InputStickHID.INTERFACE_KEYBOARD) finish(TypeResult.Done)
    }

    fun cancel() {
        onResult = null
        InputStickHID.clearKeyboardBuffer()
        finish(TypeResult.Done)
    }

    private fun finish(result: TypeResult) {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        // Recorded now: a session started right after this one must already wait for the link to drop
        if (connected) disconnections[address] = SystemClock.elapsedRealtime()
        // Posted: the library is iterating over its listeners
        handler.post {
            InputStickHID.removeStateListener(this)
            InputStickHID.removeBufferEmptyListener(this)
            if (connected) {
                InputStickHID.disconnect()
                disconnections[address] = SystemClock.elapsedRealtime()
            }
            onResult?.invoke(result)
            onResult = null
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val LED_DELAY_MS = 500L
        /** The link was seen to drop a little over 4 seconds after a disconnection. */
        private const val LINK_DROP_MS = 6_000L
        private val disconnections = mutableMapOf<String, Long>()
        private const val NONE: Byte = 0

        /** What a key asks for instead of its password. */
        fun keyFromPassword(password: String): ByteArray = Util.getPasswordBytes(password)

        /** The library silently skips what a layout cannot produce: ask first. */
        fun canType(text: CharArray, layout: String): Boolean {
            val table = KeyboardLayout.getLayout(layout).fastLUT
            return text.all { char -> table.any { it[0] == char.code } }
        }
    }
}
