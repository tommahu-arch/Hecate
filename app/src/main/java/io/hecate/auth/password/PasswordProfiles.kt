package io.hecate.auth.password

import android.content.Context
import androidx.core.content.edit
import io.hecate.auth.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A named set of rules for the password generator. It holds no password. */
data class PasswordProfile(
    val name: String,
    val length: Int,
    val options: Set<String>,
    val considerChars: String,
    val ignoreChars: String
)

/** The built-in profiles, which the user can change and restore, and those saved on this device */
class PasswordProfiles(private val context: Context) {

    private val preferences = context.getSharedPreferences("password_profiles", Context.MODE_PRIVATE)

    // Apart, as every key of the other one is a profile name
    private val state = context.getSharedPreferences("password_profile_state", Context.MODE_PRIVATE)

    /**
     * For a Linux account or service. Its symbols mean nothing to a shell, so the password can be written
     * unquoted by mistake without harm, and starting with a letter it is not taken for a command option.
     */
    private val linux = PasswordProfile(
        name = "Linux",
        length = 24,
        options = listOf(
            R.string.value_password_uppercase,
            R.string.value_password_lowercase,
            R.string.value_password_digits,
            R.string.value_password_atLeastOne,
            R.string.value_password_excludeAmbiguous,
            R.string.value_password_startWithLetter
        ).map { context.getString(it) }.toSet(),
        considerChars = "_-.+=",
        ignoreChars = ""
    )

    /**
     * For Windows, both cmd and PowerShell: without `=`, which separates arguments in batch files, and `#`
     * only starts a comment at the start of a word, where the letter is.
     */
    private val windows = linux.copy(name = "Windows", length = 20, considerChars = "_-.+#")

    /**
     * For prompts whose keyboard layout is not known, such as at boot: letters only, without the five which
     * move between US QWERTY and French AZERTY.
     */
    private val anyKeyboard = PasswordProfile(
        name = "Keyboard agnostic",
        length = 24,
        options = listOf(
            R.string.value_password_uppercase,
            R.string.value_password_lowercase,
            R.string.value_password_atLeastOne
        ).map { context.getString(it) }.toSet(),
        considerChars = "",
        ignoreChars = "aqzwmAQZWM"
    )

    private fun originals() = listOf(linux, windows, anyKeyboard)

    /** The built-in profiles, as the user changed them */
    fun builtIn(): List<PasswordProfile> =
        originals().map { parse(it.name, preferences.getString(it.name, null)) ?: it }

    /** Those the user made */
    fun added(): List<PasswordProfile> =
        preferences.all.filterKeys { builtInName(it) == null }
            .mapNotNull { (name, value) -> parse(name, value as? String) }
            .sortedBy { it.name.lowercase() }

    fun all(): List<PasswordProfile> = builtIn() + added()

    /** The names of the built-in profiles which were changed */
    fun changed(): List<String> = originals().map { it.name }.filter { preferences.contains(it) }

    /** [name] as a built-in profile is written, if it is one */
    private fun builtInName(name: String) =
        originals().firstOrNull { it.name.equals(name, ignoreCase = true) }?.name

    /** The profile last applied or saved, if it still exists */
    var current: PasswordProfile?
        get() = state.getString(CURRENT, null)?.let { name -> all().firstOrNull { it.name == name } }
        set(profile) = state.edit { putString(CURRENT, profile?.name) }

    /** Replaces the profile of the same name, built-in ones included, and gives it back as saved */
    fun save(profile: PasswordProfile): PasswordProfile {
        val saved = profile.copy(name = builtInName(profile.name) ?: profile.name)
        preferences.edit {
            putString(saved.name, JSONObject()
                .put("length", profile.length)
                .put("options", JSONArray(profile.options.toList()))
                .put("consider", profile.considerChars)
                .put("ignore", profile.ignoreChars)
                .toString())
        }
        return saved
    }

    /** Removes a profile the user made, or gives a built-in one its first rules back */
    fun delete(name: String) {
        preferences.edit { remove(name) }
    }

    private companion object {
        const val CURRENT = "current"
    }

    private fun parse(name: String, value: String?): PasswordProfile? = try {
        value?.let {
            val json = JSONObject(it)
            val options = json.getJSONArray("options")
            PasswordProfile(
                name,
                json.getInt("length"),
                (0 until options.length()).map { index -> options.getString(index) }.toSet(),
                json.getString("consider"),
                json.getString("ignore")
            )
        }
    } catch (e: JSONException) {
        null
    }
}
