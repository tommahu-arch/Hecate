package io.hecate.auth.inputstick

import android.content.Context
import androidx.core.content.edit

/**
 * The layouts of the computers typed into: those the user enabled, one of them by default.
 * A layout is known by the code of the InputStick library.
 */
data class KeyboardLayouts(val enabled: List<String>, val default: String) {

    /** The other choices: when there are several, the user picks one. */
    val alternates: List<String> get() = enabled - default

    fun save(context: Context) = preferences(context).edit {
        putStringSet(ENABLED, enabled.toSet())
        putString(DEFAULT, default)
    }

    companion object {
        private const val ENABLED = "enabled"
        private const val DEFAULT = "default"

        /** Every layout the library has, with its name, the most likely first. */
        val NAMES: Map<String, String> = linkedMapOf(
            "fr-FR-linux" to "French (Linux)",
            "fr-FR" to "French (Windows)",
            "en-US" to "English (US)",
            "en-US-int" to "English (US international)",
            "en-GB" to "English (UK)",
            "en-DV" to "English (Dvorak)",
            "fr-BE" to "French (Belgium)",
            "fr-CA" to "French (Canada)",
            "fr-CH" to "French (Switzerland)",
            "de-DE" to "German",
            "de-DE-mac" to "German (Mac)",
            "de-CH" to "German (Switzerland)",
            "es-ES" to "Spanish",
            "it-IT" to "Italian",
            "nl-NL" to "Dutch",
            "pt-PT" to "Portuguese",
            "pt-BR" to "Portuguese (Brazil)",
            "da-DK" to "Danish",
            "nb-NO" to "Norwegian",
            "sv-SE" to "Swedish",
            "fi-FI" to "Finnish",
            "pl-PL" to "Polish",
            "pl-PL-linux" to "Polish (Linux)",
            "cs-CZ" to "Czech",
            "cs-CZ-linux" to "Czech (Linux)",
            "cs-CZ-pro" to "Czech (programmers)",
            "sk-SK" to "Slovak",
            "hu-HU" to "Hungarian",
            "hr-HR" to "Croatian",
            "el-GR" to "Greek",
            "he-IL" to "Hebrew",
            "ru-RU" to "Russian",
        )

        /** Anything unknown is dropped; there is always one layout, and the default is one of them. */
        fun of(enabled: Collection<String>?, default: String?): KeyboardLayouts {
            val known = NAMES.keys.filter { it in (enabled ?: listOf("fr-FR-linux", "en-US")) }
                .ifEmpty { listOf("fr-FR-linux") }
            return KeyboardLayouts(known, default?.takeIf { it in known } ?: known.first())
        }

        fun load(context: Context): KeyboardLayouts = preferences(context).let {
            of(it.getStringSet(ENABLED, null), it.getString(DEFAULT, null))
        }

        private fun preferences(context: Context) =
            context.getSharedPreferences("keyboard_layouts", Context.MODE_PRIVATE)
    }
}
