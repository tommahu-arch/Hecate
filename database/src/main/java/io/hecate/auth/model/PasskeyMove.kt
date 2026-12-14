package io.hecate.auth.model

import io.hecate.auth.database.element.Field
import io.hecate.auth.database.element.security.ProtectedString
import io.hecate.auth.model.AppOriginEntryField.APPLICATION_ID_FIELD_NAME
import io.hecate.auth.model.AppOriginEntryField.APPLICATION_SIGNATURE_FIELD_NAME
import io.hecate.auth.model.EntryInfo.Companion.suffixFieldNamePosition

/** What goes with a passkey when it is moved from an entry to another one */
object PasskeyMove {

    private const val PREFIX = "KPEX_PASSKEY_"

    /** Every field of a passkey, those added by other programs included */
    fun isPasskeyField(name: String) = name.startsWith(PREFIX) || name == PasskeyEntryFields.PASSKEY_FIELD

    fun isAppField(name: String) =
        name.startsWith(APPLICATION_ID_FIELD_NAME) || name.startsWith(APPLICATION_SIGNATURE_FIELD_NAME)

    /**
     * The Android apps of [source] which [target] does not know, named to be added to it without writing over
     * anything: an app using the passkey is recognized by them.
     */
    fun appFieldsToAdd(source: List<Field>, target: List<Field>): List<Field> {
        val known = target.associateBy { it.name }.toMutableMap()
        val added = mutableListOf<Field>()
        fun add(name: String, field: Field) {
            val copy = Field(name, ProtectedString(field.protectedValue))
            known[name] = copy
            added.add(copy)
        }
        fun value(field: Field?) = field?.protectedValue?.toString()
        val from = source.associateBy { it.name }
        var index = 0
        while (true) {
            val app = from[APPLICATION_ID_FIELD_NAME + suffixFieldNamePosition(index)] ?: break
            val signature = from[APPLICATION_SIGNATURE_FIELD_NAME + suffixFieldNamePosition(index)]
            index++
            var position = 0
            while (true) {
                val suffix = suffixFieldNamePosition(position)
                val there = known[APPLICATION_ID_FIELD_NAME + suffix]
                val signed = known[APPLICATION_SIGNATURE_FIELD_NAME + suffix]
                if (there == null) {
                    add(APPLICATION_ID_FIELD_NAME + suffix, app)
                    signature?.let { add(APPLICATION_SIGNATURE_FIELD_NAME + suffix, it) }
                    break
                }
                if (value(there) == value(app)) {
                    if (signature == null || value(signed) == value(signature)) break
                    if (signed == null) {
                        add(APPLICATION_SIGNATURE_FIELD_NAME + suffix, signature)
                        break
                    }
                }
                position++
            }
        }
        return added
    }

    /** Whether [host] is the website of the relying party, or one under it */
    fun isSiteOf(host: String?, relyingParty: String): Boolean =
        host != null && relyingParty.isNotEmpty()
                && (host.equals(relyingParty, ignoreCase = true)
                || host.endsWith(".$relyingParty", ignoreCase = true))
}
