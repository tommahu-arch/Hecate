package io.hecate.auth.inputstick

import android.content.Context
import androidx.core.content.edit

/**
 * The layouts of the computers typed into, in the order the user chose: the first is the default.
 * A layout is known by the code of the InputStick library.
 */
data class KeyboardLayouts(val enabled: List<String>) {

    val default: String get() = enabled.first()

    /** The other choices: when there are several, the user picks one. */
    val alternates: List<String> get() = enabled.drop(1)

    fun save(context: Context) = preferences(context).edit {
        putString(ORDER, enabled.joinToString(","))
        // The set and the default of earlier versions
        remove(ENABLED)
        remove(DEFAULT)
    }

    companion object {
        private const val ORDER = "order"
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

        /** Anything unknown or repeated is dropped; there is always at least one layout. */
        fun of(order: List<String>?): KeyboardLayouts =
            KeyboardLayouts((order ?: listOf("fr-FR-linux", "en-US")).filter { it in NAMES }.distinct()
                .ifEmpty { listOf("fr-FR-linux") })

        fun load(context: Context): KeyboardLayouts = preferences(context).let { preferences ->
            preferences.getString(ORDER, null)?.let { return of(it.split(',')) }
            // Earlier versions kept a set and a default: the default comes first, the others as listed
            val old = preferences.getStringSet(ENABLED, null)?.let { set -> NAMES.keys.filter { it in set } }
            val default = preferences.getString(DEFAULT, null)
            of(old?.let { list -> listOfNotNull(default?.takeIf { it in list }) + list })
        }

        private fun preferences(context: Context) =
            context.getSharedPreferences("keyboard_layouts", Context.MODE_PRIVATE)
    }
}
