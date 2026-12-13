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
package io.hecate.auth.activities.dialogs

import android.os.Build
import io.hecate.auth.otp.ScreenshotPicker
import io.hecate.auth.otp.QrScannerDialogFragment
import android.content.pm.PackageManager
import android.content.ActivityNotFoundException
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.otp.OtpEntryFields
import io.hecate.auth.otp.QrImage
import io.hecate.auth.otp.ScreenshotListDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.annotation.SuppressLint
import android.app.Dialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.activityViewModels
import com.google.android.material.textfield.TextInputLayout
import io.hecate.auth.R
import io.hecate.auth.model.OtpModel
import io.hecate.auth.otp.OtpElement
import io.hecate.auth.otp.OtpElement.Companion.MAX_HOTP_COUNTER
import io.hecate.auth.otp.OtpElement.Companion.MAX_OTP_DIGITS
import io.hecate.auth.otp.OtpElement.Companion.MAX_TOTP_PERIOD
import io.hecate.auth.otp.OtpElement.Companion.MIN_HOTP_COUNTER
import io.hecate.auth.otp.OtpElement.Companion.MIN_OTP_DIGITS
import io.hecate.auth.otp.OtpElement.Companion.MIN_OTP_SECRET
import io.hecate.auth.otp.OtpElement.Companion.MIN_TOTP_PERIOD
import io.hecate.auth.otp.OtpTokenType
import io.hecate.auth.otp.OtpType
import io.hecate.auth.otp.TokenCalculator
import io.hecate.auth.utils.UriUtil.openUrl
import io.hecate.auth.utils.getParcelableCompat
import io.hecate.auth.viewmodels.EntryEditViewModel
import java.util.Locale

class SetOTPDialogFragment : DatabaseDialogFragment() {

    private val entryEditViewModel: EntryEditViewModel by activityViewModels()

    private var mOtpElement: OtpElement = OtpElement()

    private var otpTypeMessage: TextView? = null
    private var otpTypeSpinner: Spinner? = null
    private var otpTokenTypeSpinner: Spinner? = null
    private var otpSecretContainer: TextInputLayout? = null
    private var otpSecretTextView: EditText? = null
    private var otpPeriodContainer: TextInputLayout? = null
    private var otpPeriodTextView: EditText? = null
    private var otpCounterContainer: TextInputLayout? = null
    private var otpCounterTextView: EditText? = null
    private var otpDigitsContainer: TextInputLayout? = null
    private var otpDigitsTextView: EditText? = null
    private var otpAlgorithmSpinner: Spinner? = null

    private var otpTypeAdapter: ArrayAdapter<OtpType>? = null
    private var otpTokenTypeAdapter: ArrayAdapter<OtpTokenType>? = null
    private var totpTokenTypeAdapter: ArrayAdapter<OtpTokenType>? = null
    private var hotpTokenTypeAdapter: ArrayAdapter<OtpTokenType>? = null
    private var otpAlgorithmAdapter: ArrayAdapter<TokenCalculator.HashAlgorithm>? = null
    private var mHotpTokenTypeArray: Array<OtpTokenType>? = null
    private var mTotpTokenTypeArray: Array<OtpTokenType>? = null

    private var mManualEvent = false
    private var mOnFocusChangeListener = View.OnFocusChangeListener { _, isFocus ->
        if (!isFocus)
            mManualEvent = true
        else
            resetAppTimeout()
    }
    @SuppressLint("ClickableViewAccessibility")
    private var mOnTouchListener = View.OnTouchListener { _, event ->
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                mManualEvent = true
                resetAppTimeout()
            }
        }
        false
    }

    private var mSecretWellFormed = false
    private var mCounterWellFormed = false
    private var mPeriodWellFormed = false
    private var mDigitsWellFormed = false

    // Picture the current values were read from
    private var mScannedPicture: Uri? = null

    override fun overrideTimeoutTouchAndFocusEvents(): Boolean {
        return true
    }

    private val mPickPicture = registerForActivityResult(ScreenshotPicker()) { uri ->
        uri?.let { readQrCode(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        parentFragmentManager.setFragmentResultListener(
            ScreenshotListDialogFragment.REQUEST_KEY, this
        ) { _, result ->
            resetAppTimeout()
            result.getParcelableCompat<Uri>(ScreenshotListDialogFragment.KEY_URI)
                ?.let { readQrCode(it) }
        }
        parentFragmentManager.setFragmentResultListener(
            QrScannerDialogFragment.REQUEST_KEY, this
        ) { _, result ->
            resetAppTimeout()
            fillFromQrCode(result.getString(QrScannerDialogFragment.KEY_TEXT), null)
        }
    }

    override fun onDetach() {
        mOtpElement.clear()
        super.onDetach()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {

        // Retrieve OTP model from instance state
        if (savedInstanceState != null) {
            mScannedPicture = savedInstanceState.getParcelableCompat<Uri>(KEY_PICTURE)
            if (savedInstanceState.containsKey(KEY_OTP)) {
                savedInstanceState.getParcelableCompat<OtpModel>(KEY_OTP)?.let { otpModel ->
                    mOtpElement.clear()
                    mOtpElement = OtpElement(otpModel)
                }
                savedInstanceState.remove(KEY_OTP)
            }
        } else {
            arguments?.apply {
                if (containsKey(KEY_OTP)) {
                    getParcelableCompat<OtpModel>(KEY_OTP)?.let { otpModel ->
                        mOtpElement.clear()
                        mOtpElement = OtpElement(otpModel)
                    }
                    remove(KEY_OTP)
                }
            }
        }

        activity?.let { activity ->
            val root = activity.layoutInflater.inflate(R.layout.fragment_set_otp, null) as ViewGroup?
            otpTypeMessage = root?.findViewById(R.id.setup_otp_type_message)
            otpTypeSpinner = root?.findViewById(R.id.setup_otp_type)
            otpTokenTypeSpinner = root?.findViewById(R.id.setup_otp_token_type)
            otpSecretContainer = root?.findViewById(R.id.setup_otp_secret_label)
            otpSecretTextView = root?.findViewById(R.id.setup_otp_secret)
            otpAlgorithmSpinner = root?.findViewById(R.id.setup_otp_algorithm)
            otpPeriodContainer= root?.findViewById(R.id.setup_otp_period_label)
            otpPeriodTextView = root?.findViewById(R.id.setup_otp_period)
            otpCounterContainer= root?.findViewById(R.id.setup_otp_counter_label)
            otpCounterTextView = root?.findViewById(R.id.setup_otp_counter)
            otpDigitsContainer = root?.findViewById(R.id.setup_otp_digits_label)
            otpDigitsTextView = root?.findViewById(R.id.setup_otp_digits)

            // To fix init element
            // With tab keyboard selection
            otpSecretTextView?.onFocusChangeListener = mOnFocusChangeListener
            // With finger selection
            otpTypeSpinner?.setOnTouchListener(mOnTouchListener)
            otpTokenTypeSpinner?.setOnTouchListener(mOnTouchListener)
            otpSecretTextView?.setOnTouchListener(mOnTouchListener)
            otpAlgorithmSpinner?.setOnTouchListener(mOnTouchListener)
            otpPeriodTextView?.setOnTouchListener(mOnTouchListener)
            otpCounterTextView?.setOnTouchListener(mOnTouchListener)
            otpDigitsTextView?.setOnTouchListener(mOnTouchListener)

            // To manage focus
            otpPeriodTextView?.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_NEXT) {
                    otpDigitsTextView?.requestFocus()
                    true
                } else
                    false
            }
            otpCounterTextView?.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_NEXT) {
                    otpDigitsTextView?.requestFocus()
                    true
                } else
                    false
            }
            otpCounterTextView?.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_NEXT) {
                    root?.requestFocus(View.FOCUS_DOWN)
                    true
                } else
                    false
            }

            // HOTP / TOTP Type selection
            val otpTypeArray = OtpType.entries.toTypedArray()
            otpTypeAdapter = ArrayAdapter(activity,
                    android.R.layout.simple_spinner_item, otpTypeArray).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            otpTypeSpinner?.adapter = otpTypeAdapter

            // Otp Token type selection
            mHotpTokenTypeArray = OtpTokenType.getHotpTokenTypeValues()
            hotpTokenTypeAdapter = ArrayAdapter(activity,
                    android.R.layout.simple_spinner_item, mHotpTokenTypeArray!!).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            mTotpTokenTypeArray = OtpTokenType.getTotpTokenTypeValues(true)
            totpTokenTypeAdapter = ArrayAdapter(activity,
                    android.R.layout.simple_spinner_item, mTotpTokenTypeArray!!).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            otpTokenTypeAdapter = hotpTokenTypeAdapter
            otpTokenTypeSpinner?.adapter = otpTokenTypeAdapter

            // OTP Algorithm
            val otpAlgorithmArray = TokenCalculator.HashAlgorithm.entries.toTypedArray()
            otpAlgorithmAdapter = ArrayAdapter(activity,
                    android.R.layout.simple_spinner_item, otpAlgorithmArray).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            otpAlgorithmSpinner?.adapter = otpAlgorithmAdapter

            // Ensure that the UX does not prevent user from hiding/unhiding text
            otpSecretContainer?.errorIconDrawable = null

            // Set the default value of OTP element
            upgradeType()
            upgradeTokenType()
            upgradeParameters()

            attachListeners()

            root?.findViewById<View>(R.id.setup_otp_read_picture)?.setOnClickListener {
                resetAppTimeout()
                try {
                    mPickPicture.launch(arrayOf("image/*"))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(activity, R.string.otp_qr_no_picker, Toast.LENGTH_LONG).show()
                }
            }
            root?.findViewById<View>(R.id.setup_otp_read_camera)?.apply {
                visibility = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
                    && activity.packageManager
                        .hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) View.VISIBLE
                else View.GONE
                setOnClickListener {
                    resetAppTimeout()
                    QrScannerDialogFragment().show(parentFragmentManager, "qrScanner")
                }
            }
            root?.findViewById<View>(R.id.setup_otp_read_screenshot)?.setOnClickListener {
                resetAppTimeout()
                ScreenshotListDialogFragment().show(parentFragmentManager, "screenshotList")
            }

            val builder = AlertDialog.Builder(activity)
            builder.apply {
                setView(root)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            resetAppTimeout()
                        }
                        .setNegativeButton(android.R.string.cancel) { _, _ ->
                            resetAppTimeout()
                        }
            }

            root?.findViewById<View>(R.id.otp_information)?.setOnClickListener {
                activity.openUrl(R.string.otp_explanation_url)
            }

            return builder.create()
        }
        return super.onCreateDialog(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        (dialog as AlertDialog).getButton(Dialog.BUTTON_POSITIVE).setOnClickListener {
            if (mSecretWellFormed
                    && mCounterWellFormed
                    && mPeriodWellFormed
                    && mDigitsWellFormed) {
                entryEditViewModel.createOtp(mOtpElement)
                mScannedPicture?.let { entryEditViewModel.scannedPicture = it }
                dismiss()
            }
        }
    }

    private fun attachListeners() {
        // Set Type listener
        otpTypeSpinner?.onItemSelectedListener = object: AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}

            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (mManualEvent) {
                    (parent?.selectedItem as OtpType?)?.let {
                        mOtpElement.type = it
                        upgradeTokenType()
                    }
                }
            }
        }

        // Set type token listener
        otpTokenTypeSpinner?.onItemSelectedListener = object: AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}

            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (mManualEvent) {
                    (parent?.selectedItem as OtpTokenType?)?.let {
                        mOtpElement.tokenType = it
                        upgradeParameters()
                    }
                }
            }
        }

        // Set algorithm spinner
        otpAlgorithmSpinner?.onItemSelectedListener = object: AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}

            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (mManualEvent) {
                    (parent?.selectedItem as TokenCalculator.HashAlgorithm?)?.let {
                        mOtpElement.algorithm = it
                    }
                }
            }
        }

        // Set secret in OtpElement
        otpSecretTextView?.addTextChangedListener(object: TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                s?.toString()?.let { userString ->
                    if (userString.length >= MIN_OTP_SECRET) {
                        try {
                            mOtpElement.setBase32Secret(userString.uppercase(Locale.ENGLISH).toCharArray())
                            otpSecretContainer?.error = null
                        } catch (_: Exception) {
                            otpSecretContainer?.error = getString(R.string.error_otp_secret_key)
                        }
                    } else {
                        otpSecretContainer?.error = getString(R.string.error_otp_secret_length,
                            MIN_OTP_SECRET)
                    }
                    mSecretWellFormed = otpSecretContainer?.error == null
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // Set counter in OtpElement
        otpCounterTextView?.addTextChangedListener(object: TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (mManualEvent) {
                    s?.toString()?.toLongOrNull()?.let {
                        try {
                            mOtpElement.counter = it
                            otpCounterContainer?.error = null
                        } catch (_: Exception) {
                            otpCounterContainer?.error = getString(R.string.error_otp_counter,
                                    MIN_HOTP_COUNTER, MAX_HOTP_COUNTER)
                        }
                        mCounterWellFormed = otpCounterContainer?.error == null
                    }
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // Set period in OtpElement
        otpPeriodTextView?.addTextChangedListener(object: TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (mManualEvent) {
                    s?.toString()?.toIntOrNull()?.let {
                        try {
                            mOtpElement.period = it
                            otpPeriodContainer?.error = null
                        } catch (_: Exception) {
                            otpPeriodContainer?.error = getString(R.string.error_otp_period,
                                    MIN_TOTP_PERIOD, MAX_TOTP_PERIOD)
                        }
                        mPeriodWellFormed = otpPeriodContainer?.error == null
                    }
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // Set digits in OtpElement
        otpDigitsTextView?.addTextChangedListener(object: TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (mManualEvent) {
                    s?.toString()?.toIntOrNull()?.let {
                        try {
                            mOtpElement.digits = it
                            otpDigitsContainer?.error = null
                        } catch (_: Exception) {
                            otpDigitsContainer?.error = getString(R.string.error_otp_digits,
                                    MIN_OTP_DIGITS, MAX_OTP_DIGITS)
                        }
                        mDigitsWellFormed = otpDigitsContainer?.error == null
                    }
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    /** Fill the form from the QR code of the picture at [uri] */
    private fun readQrCode(uri: Uri) {
        val contentResolver = requireContext().applicationContext.contentResolver
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    QrImage.read(contentResolver, uri)
                } catch (e: Exception) {
                    // The class only: the message could quote the content
                    Log.w(TAG, "Unable to read the picture: ${e.javaClass.simpleName}")
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }
            }
            fillFromQrCode(text, uri)
        }
    }

    /** Fill the form from the [text] of a QR code, [picture] being the file it comes from */
    private fun fillFromQrCode(text: String?, picture: Uri?) {
        val otpElement = text?.let { OtpEntryFields.parseOTPUri(it) }
        if (otpElement?.secret != null) {
            // Selections set by code must not count as made by the user,
            // choosing a token type resets the digits, period and algorithm
            mManualEvent = false
            mOtpElement.clear()
            mOtpElement = otpElement
            upgradeType()
            upgradeTokenType()
            upgradeParameters()
            picture?.let { mScannedPicture = it }
        } else {
            val error = when {
                text == null -> R.string.otp_qr_not_found
                text.startsWith("otpauth-migration:") -> R.string.otp_qr_migration
                else -> R.string.otp_qr_not_otp
            }
            Toast.makeText(requireContext(), error, Toast.LENGTH_LONG).show()
        }
    }

    private fun upgradeType() {
        otpTypeSpinner?.setSelection(OtpType.entries.indexOf(mOtpElement.type))
    }

    private fun upgradeTokenType() {
        val tokenType = mOtpElement.tokenType
        when (mOtpElement.type) {
            OtpType.HOTP -> {
                otpPeriodContainer?.visibility = View.GONE
                otpCounterContainer?.visibility = View.VISIBLE
                otpTokenTypeSpinner?.adapter = hotpTokenTypeAdapter
                mHotpTokenTypeArray?.let { otpTokenTypeArray ->
                    defineOtpTokenTypeSpinner(otpTokenTypeArray, tokenType, OtpTokenType.RFC4226)
                }
            }
            OtpType.TOTP -> {
                otpPeriodContainer?.visibility = View.VISIBLE
                otpCounterContainer?.visibility = View.GONE
                otpTokenTypeSpinner?.adapter = totpTokenTypeAdapter
                mTotpTokenTypeArray?.let { otpTokenTypeArray ->
                    defineOtpTokenTypeSpinner(otpTokenTypeArray, tokenType, OtpTokenType.RFC6238)
                }
            }
        }
    }

    private fun defineOtpTokenTypeSpinner(
        otpTokenTypeArray: Array<OtpTokenType>,
        tokenType: OtpTokenType,
        defaultTokenType: OtpTokenType,
    ) {
        val formTokenType = if (otpTokenTypeArray.contains(tokenType)) {
            otpTypeMessage?.visibility = View.GONE
            tokenType
        } else {
            otpTypeMessage?.visibility = View.VISIBLE
            defaultTokenType
        }
        otpTokenTypeSpinner?.setSelection(otpTokenTypeArray.indexOf(formTokenType))
    }

    private fun upgradeParameters() {
        otpAlgorithmSpinner?.setSelection(
            TokenCalculator.HashAlgorithm.entries.indexOf(mOtpElement.algorithm))

        val secret = mOtpElement.getBase32Secret()
        otpSecretTextView?.apply {
            setText(secret, 0, secret.size)
            // Cursor at end
            setSelection(this.text.length)
        }
        mSecretWellFormed = OtpElement.isValidBase32(secret)

        val counter = mOtpElement.counter
        otpCounterTextView?.setText(counter.toString())
        mCounterWellFormed = OtpElement.isValidCounter(counter)

        val period = mOtpElement.period
        otpPeriodTextView?.setText(period.toString())
        mPeriodWellFormed = OtpElement.isValidPeriod(period)

        val digits = mOtpElement.digits
        otpDigitsTextView?.setText(digits.toString())
        mDigitsWellFormed = OtpElement.isValidDigits(digits)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(KEY_OTP, mOtpElement.otpModel)
        outState.putParcelable(KEY_PICTURE, mScannedPicture)
    }

    companion object {

        private val TAG = SetOTPDialogFragment::class.java.name
        private const val KEY_OTP = "KEY_OTP"
        private const val KEY_PICTURE = "KEY_PICTURE"

        fun build(otpModel: OtpModel? = null): SetOTPDialogFragment {
            return SetOTPDialogFragment().apply {
                if (otpModel != null) {
                    arguments = Bundle().apply {
                        putParcelable(KEY_OTP, otpModel)
                    }
                }
            }
        }
    }
}
