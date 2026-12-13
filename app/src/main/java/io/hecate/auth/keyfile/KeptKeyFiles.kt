package io.hecate.auth.keyfile

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import io.hecate.auth.R
import io.hecate.auth.credentialprovider.UserVerificationHelper.Companion.ALLOWED_AUTHENTICATORS
import io.hecate.auth.credentialprovider.UserVerificationHelper.Companion.isAuthenticatorsAllowed
import java.text.DateFormat
import java.util.Date

/**
 * Choose one of the key files kept by the app, or delete one. Their content is never shown nor exported.
 */
object KeptKeyFiles {

    private fun label(context: Context, kept: KeyFileStore.Kept) = context.getString(
        R.string.keyfile_kept_item,
        kept.name ?: context.getString(R.string.keyfile_kept_unnamed),
        DateFormat.getDateInstance().format(Date(kept.added))
    )

    /** Offer the kept copies, or go straight to [other] if there is none. */
    fun choose(context: Context, chosen: (Uri) -> Unit, other: () -> Unit) {
        val kept = KeyFileStore.list(context)
        if (kept.isEmpty()) return other()
        val items = kept.map { label(context, it) } + context.getString(R.string.keyfile_kept_other)
        AlertDialog.Builder(context)
            .setTitle(R.string.keyfile_kept_title)
            .setItems(items.toTypedArray()) { _, position ->
                if (position < kept.size) chosen(KeyFileStore.uri(context, kept[position])) else other()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The list of the copies, each of which can be deleted after a fingerprint or screen lock check. */
    fun manage(fragment: Fragment) {
        val context = fragment.requireContext()
        val kept = KeyFileStore.list(context)
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.keyfile_kept_title)
            .setNegativeButton(android.R.string.cancel, null)
        if (kept.isEmpty()) dialog.setMessage(R.string.keyfile_kept_none)
        else dialog.setItems(kept.map { label(context, it) }.toTypedArray()) { _, position ->
            confirmDeletion(fragment, kept[position])
        }
        dialog.show()
    }

    private fun confirmDeletion(fragment: Fragment, kept: KeyFileStore.Kept) {
        val context = fragment.requireContext()
        AlertDialog.Builder(context)
            .setTitle(R.string.keyfile_kept_delete_title)
            .setMessage(context.getString(R.string.keyfile_kept_delete_message, label(context, kept)))
            .setPositiveButton(R.string.menu_delete) { _, _ -> authenticateThenDelete(fragment, kept) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun authenticateThenDelete(fragment: Fragment, kept: KeyFileStore.Kept) {
        val context = fragment.requireContext()
        if (!context.isAuthenticatorsAllowed()) {
            Toast.makeText(context, R.string.keyfile_kept_no_lock, Toast.LENGTH_LONG).show()
            return
        }
        val application = context.applicationContext
        BiometricPrompt(fragment, ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    KeyFileStore.delete(application, kept)
                }
            }
        ).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(context.getString(R.string.keyfile_kept_delete_auth))
                .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                .setConfirmationRequired(true)
                .build()
        )
    }
}
