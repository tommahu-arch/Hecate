/*
 * Copyright 2026 Jeremy Jamet / Kunzisoft.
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

import io.hecate.auth.timeout.copyOtpToClipboard
import androidx.core.widget.TextViewCompat
import androidx.appcompat.content.res.AppCompatResources
import android.content.res.ColorStateList
import io.hecate.auth.utils.clear
import androidx.core.view.isVisible
import android.content.Context
import android.util.AttributeSet
import android.util.Log
import android.util.TypedValue
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.hecate.auth.R
import io.hecate.auth.model.OtpModel
import io.hecate.auth.otp.OtpElement
import io.hecate.auth.settings.PreferencesUtil

/**
 * View to display an OTP token and its progress.
 * It supports protection (masking) and copying to clipboard.
 */
class OtpDisplayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr), ProtectedFieldView {

    private val otpIcon: ImageView
    private val otpProgress: OtpProgressView
    private val otpTokenView: TextView
    private val otpNextTokenView: TextView

    private var mDefaultTextSize: Float = 0f
    private var mPrefSizeMultiplier: Float = 0f
    private var mShowOTP: Boolean = false
    private var mShowNextOTP: Boolean = false

    private var otpElement: OtpElement? = null
    private var mProtected = true
    private var mRevealed = mShowOTP
    private var mNeedUserVerificationToReveal = false

    override var onRevealChanged: ((isRevealed: Boolean) -> Unit)? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.view_otp_display, this, true)
        otpIcon = findViewById(R.id.otp_icon)
        otpProgress = findViewById(R.id.otp_progress)
        otpTokenView = findViewById(R.id.otp_token)
        otpNextTokenView = findViewById(R.id.otp_next_token)
        mDefaultTextSize = otpTokenView.textSize
        AppCompatResources.getDrawable(context, R.drawable.ic_content_copy_white_24dp)?.let {
            val size = (14 * resources.displayMetrics.density).toInt()
            it.setBounds(0, 0, size, size)
            otpNextTokenView.setCompoundDrawablesRelative(null, null, it, null)
        }
        otpNextTokenView.setOnClickListener {
            otpElement?.let { context.copyOtpToClipboard(it, next = true) }
        }
    }

    private fun assignPreferences() {
        mPrefSizeMultiplier = PreferencesUtil.getListTextSize(context)
        mShowOTP = PreferencesUtil.showOTPToken(context)
        mShowNextOTP = PreferencesUtil.showNextOTPToken(context)
    }

    /**
     * Copy the current OTP token to the clipboard.
     */
    fun copyTokenToClipboard() {
        otpElement?.let { context.copyOtpToClipboard(it) }
    }

    /**
     * Hide the token view (invisible).
     */
    fun hideToken() {
        otpIcon.visibility = VISIBLE
        otpTokenView.visibility = GONE
        otpNextTokenView.visibility = GONE
        otpProgress.visibility = INVISIBLE
    }

    /**
     * Show the token view (visible).
     */
    fun showToken() {
        otpIcon.visibility = INVISIBLE
        otpTokenView.showByFading()
        otpProgress.visibility = VISIBLE
    }

    /**
     * Reveal the token if it's protected.
     */
    fun revealToken() {
        if (mProtected) {
            reveal()
            populateOtpToken()
        }
    }

    /**
     * Mask the token if it's protected.
     */
    fun maskToken() {
        if (mProtected) {
            mask()
            populateOtpToken()
        }
    }

    /**
     * Set the OTP model and update the view.
     * @param otpModel The OTP model to display.
     */
    fun setOtpModel(otpModel: OtpModel?) {
        assignPreferences()
        otpModel?.let { model ->
            val otpElement = OtpElement(model)
            if (this.otpElement?.otpModel != model) {
                mRevealed = mShowOTP
            }
            this.otpElement = otpElement
            if (otpElement.token.isNotEmpty()) {
                otpProgress.apply {
                    this.onOtpUpdated = {
                        if (otpTokenView.text != String(otpElement.tokenFormatted)) {
                            if (!mShowOTP && mRevealed) {
                                mask()
                            }
                        }
                        populateOtpToken()
                    }
                    this.otpElement = otpElement
                    visibility = VISIBLE
                    otpIcon.visibility = GONE
                }
                visibility = VISIBLE
                populateOtpToken()
            } else {
                visibility = GONE
            }
        } ?: run {
            mRevealed = mShowOTP
            visibility = GONE
        }

        setOnClickListener {
            copyTokenToClipboard()
        }

        setOnLongClickListener {
            revealToken()
            true
        }
    }

    /**
     * Update the token view with the current OTP element.
     */
    private fun populateOtpToken() {
        otpElement?.let { otpElement ->
            otpTokenView.apply {
                if (if (mProtected) mRevealed else true) {
                    showToken()
                } else {
                    hideToken()
                }
                text = String(otpElement.tokenFormatted)
                setTextSize(
                    unit = TypedValue.COMPLEX_UNIT_PX,
                    defaultSize = mDefaultTextSize,
                    mPrefSizeMultiplier
                )
                textDirection = TEXT_DIRECTION_LTR
            }
            // Only along with the current one
            val next = if (mShowNextOTP && otpTokenView.isVisible)
                otpElement.nextTokenFormatted else null
            otpNextTokenView.isVisible = next != null
            next?.let {
                otpNextTokenView.text = context.getString(R.string.otp_next_token, String(it))
                it.clear()
            }
        }
    }
    
    /**
     * Set the text color of the OTP token.
     * @param color The color to set.
     */
    fun setTokenTextColor(color: Int) {
        otpTokenView.setTextColor(color)
        otpNextTokenView.setTextColor(color)
        TextViewCompat.setCompoundDrawableTintList(otpNextTokenView, ColorStateList.valueOf(color))
    }
    
    /**
     * Set the progress indicator color.
     * @param color The color to set.
     */
    fun setProgressIndicatorColor(color: Int) {
        otpIcon.setColorFilter(color)
        otpProgress.setProgressColor(color)
    }

    override fun setProtection(
        isProtected: Boolean,
        isRevealedByDefault: Boolean,
        needUserVerificationToReveal: Boolean
    ) {
        this.mProtected = isProtected
        this.mRevealed = isRevealedByDefault
        this.mNeedUserVerificationToReveal = needUserVerificationToReveal
    }

    override fun isRevealed(): Boolean {
        return mRevealed
    }

    override fun mask() {
        if (mRevealed) {
            mRevealed = false
            onRevealChanged?.invoke(false)
        }
    }

    override fun reveal() {
        if (!mRevealed) {
            mRevealed = true
            onRevealChanged?.invoke(true)
        }
    }

    companion object {
        private val TAG = OtpDisplayView::class.java.name
    }
}
