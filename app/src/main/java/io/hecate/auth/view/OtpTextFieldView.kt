/*
 * Copyright 2024 Jeremy Jamet / Kunzisoft.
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
package io.hecate.auth.view

import io.hecate.auth.otp.OtpType
import androidx.appcompat.widget.AppCompatButton
import io.hecate.auth.model.FieldProtection
import io.hecate.auth.timeout.copyOtpToClipboard
import androidx.core.content.ContextCompat
import androidx.appcompat.widget.AppCompatImageButton
import androidx.appcompat.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import androidx.appcompat.widget.AppCompatTextView
import android.widget.TextView
import android.content.Context
import android.util.AttributeSet
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import io.hecate.auth.R
import io.hecate.auth.model.OtpModel
import io.hecate.auth.otp.OtpElement
import io.hecate.auth.settings.PreferencesUtil
import io.hecate.auth.utils.clear

/**
 * Custom text field view for displaying and managing OTP (One-Time Password) fields.
 * Extends [TextFieldView] to include an [OtpProgressView] for time-based tokens.
 */
open class OtpTextFieldView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : TextFieldView(context, attrs, defStyle) {

    private var mShowOTP: Boolean = false
    private var mShowNextOTP: Boolean = false

    // Null while the parent class is still being built
    private var mNextTokenView: TextView? = null
    private var mNextCopyButton: View? = null

    private var mLastToken: CharArray = charArrayOf()

    private var mNewCodeButton: View? = null

    /** To move a counter based code to the next one, the button is hidden if null */
    var onNewCode: (() -> Unit)? = null
        set(value) {
            field = value
            updateNewCodeButton()
        }

    private fun updateNewCodeButton() {
        mNewCodeButton?.isVisible = onNewCode != null && otpElement?.type == OtpType.HOTP
    }

    val otpElement: OtpElement?
        get() = otpProgressView.otpElement

    private val otpToken: CharArray
        get() = otpProgressView.otpElement?.token ?: charArrayOf()

    // To retrieve the OTP value without space when necessary
    override var value: CharArray
        get() = if (otpToken.isNotEmpty()) otpToken else super.value
        set(value) {
            super.value = value
        }

    private var otpProgressViewId = ViewCompat.generateViewId()

    private var mExternalOtpUpdatedListener: ((OtpElement?) -> Unit)? = null

    private val otpProgressView = OtpProgressView(context).apply {
        layoutParams = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT
        )
    }

    init {
        buildViews()
        containerView.addView(otpProgressView)
        val nextCopyButton = AppCompatImageButton(
            ContextThemeWrapper(context, R.style.KeepassDXStyle_ImageButton_Simple), null, 0
        ).apply {
            id = View.generateViewId()
            setImageDrawable(
                ContextCompat.getDrawable(context, R.drawable.ic_content_copy_white_24dp))
            contentDescription = context.getString(R.string.otp_copy_next_token)
            isVisible = false
            layoutParams = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT
            ).also {
                it.addRule(BELOW, valueViewId)
                it.addRule(ALIGN_PARENT_END)
                it.addRule(ALIGN_PARENT_RIGHT)
            }
            setOnClickListener { copyNextToken() }
        }
        addView(nextCopyButton)
        mNextCopyButton = nextCopyButton
        mNextTokenView = AppCompatTextView(context).apply {
            setTextAppearance(context, R.style.KeepassDXStyle_TextAppearance_TextNode)
            textSize = 12f
            alpha = 0.6f
            textDirection = TEXT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            isVisible = false
            layoutParams = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT
            ).also {
                it.addRule(ALIGN_TOP, nextCopyButton.id)
                it.addRule(ALIGN_BOTTOM, nextCopyButton.id)
                it.addRule(ALIGN_START, valueViewId)
                it.addRule(ALIGN_LEFT, valueViewId)
            }
        }.also { addView(it) }
        mNewCodeButton = AppCompatButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(R.string.otp_new_code)
            isVisible = false
            layoutParams = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT
            ).also {
                it.addRule(BELOW, valueViewId)
                it.addRule(ALIGN_START, valueViewId)
                it.addRule(ALIGN_LEFT, valueViewId)
            }
            setOnClickListener {
                // One code at a time: the view is filled again once the counter is saved
                isEnabled = false
                onNewCode?.invoke()
            }
        }.also { addView(it) }
        assignPreferences()
    }

    private fun assignPreferences() {
        mShowOTP = PreferencesUtil.showOTPToken(context)
        mShowNextOTP = PreferencesUtil.showNextOTPToken(context)
    }

    override fun changeProtectedValueParameters(shouldRequestFocus: Boolean) {
        super.changeProtectedValueParameters(shouldRequestFocus)
        // Masked or revealed along with the current token
        updateNextToken()
    }

    private fun updateNextToken() {
        val view = mNextTokenView ?: return
        val next = if (mShowNextOTP && (!isProtected || isRevealed()))
            otpProgressView.otpElement?.nextTokenFormatted else null
        view.isVisible = next != null
        mNextCopyButton?.isVisible = next != null
        next?.let {
            view.text = context.getString(R.string.otp_next_token, String(it))
            it.clear()
        }
    }

    private fun copyNextToken() {
        // Computed on the tap, the period may just have changed
        otpProgressView.otpElement?.let { context.copyOtpToClipboard(it, next = true) }
    }

    /** The copy button of the current code follows the same clipboard rule as the others */
    override fun setCopyButtonClickListener(
        onActionClickListener: ((fieldProtection: FieldProtection) -> Unit)?
    ) {
        super.setCopyButtonClickListener(onActionClickListener?.let { _ ->
            { _ -> otpProgressView.otpElement?.let { context.copyOtpToClipboard(it) } }
        })
    }

    /**
     * Sets the listener to be notified when the OTP token is updated.
     * @param onOtpUpdated The callback function.
     */
    fun setOnOtpUpdatedListener(onOtpUpdated: ((OtpElement?) -> Unit)? = null) {
        mExternalOtpUpdatedListener = onOtpUpdated
    }

    /**
     * Initializes the views and layout rules for the OTP progress indicator.
     */
    private fun buildViews() {
        otpProgressView.apply {
            id = otpProgressViewId
            layoutParams = (layoutParams as LayoutParams?)?.also {
                it.addRule(END_OF, labelViewId)
                it.addRule(RIGHT_OF, labelViewId)
            }
        }
    }

    /**
     * Sets the OTP model to be displayed and configures the protection settings.
     * @param otpModel The OTP model containing the secret and configuration.
     */
    fun setOtpModel(otpModel: OtpModel) {
        assignPreferences()
        clearData()
        val otpElement = OtpElement(otpModel)
        mNewCodeButton?.isEnabled = true
        mNewCodeButton?.isVisible = onNewCode != null && otpElement.type == OtpType.HOTP
        setProtection(
            isProtected = !mShowOTP,
            isRevealedByDefault = mShowOTP,
            needUserVerificationToReveal = false
        )
        if (otpElement.token.isEmpty()) {
            otpProgressView.isVisible = false
            setLabel(R.string.entry_otp)
            setValue(R.string.error_invalid_OTP)
        } else {
            label = otpElement.type.name
            otpProgressView.apply {
                onOtpUpdated = { updatedOtpElement ->
                    updatedOtpElement?.let {
                        val newToken = it.token
                        if (!mLastToken.contentEquals(newToken)) {
                            mLastToken.clear()
                            mLastToken = newToken
                            val formatted = it.tokenFormatted
                            value = formatted
                            formatted.clear()
                        } else {
                            newToken.clear()
                        }
                    }
                    mExternalOtpUpdatedListener?.invoke(updatedOtpElement)
                }
                this.otpElement = otpElement
                isVisible = true
            }
            textDirection = TEXT_DIRECTION_LTR
        }
    }

    /**
     * Clears all OTP data and stops progress updates.
     */
    fun clearData() {
        otpProgressView.clearData()
        mNextTokenView?.isVisible = false
        mNextCopyButton?.isVisible = false
        mLastToken.clear()
        mLastToken = charArrayOf()
    }
}
