package io.hecate.auth.otp.importer

import java.util.Locale

/** What of an existing entry is compared with an imported code */
class ExistingEntry<K>(
    val id: K,
    val title: String,
    val username: String,
    val host: String?,
    /** The secret of its one-time code, if it has one */
    val secret: ByteArray?,
    /** It has an `otp` field, readable or not: it must not be written over */
    val hasCode: Boolean
)

sealed class Proposal<K> {
    /** The vault already holds this secret */
    class Present<K>(val id: K) : Proposal<K>()
    /** Service and account match this entry only */
    class Add<K>(val id: K) : Proposal<K>()
    /** Only the user can tell which entry, if any */
    class Choose<K>(val candidates: List<K>) : Proposal<K>()
    /** The matching entry has another code: a new entry rather than losing one */
    class Conflict<K>(val id: K) : Proposal<K>()
    class New<K> : Proposal<K>()
}

object OtpMatcher {

    private const val MIN_WORD_LENGTH = 4
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

    private fun compact(text: String) = text.lowercase(Locale.ROOT).replace(SEPARATORS, "")

    private fun sameService(issuer: String, entry: ExistingEntry<*>): Boolean {
        val name = compact(issuer)
        if (name.isEmpty()) return false
        if (compact(entry.title) == name) return true
        // "paypal" for paypal.com, "google" for accounts.google.com, never the suffix
        if (entry.host?.split('.')?.dropLast(1)?.any { compact(it) == name } == true) return true
        if (entry.host?.lowercase(Locale.ROOT) == issuer.trim().lowercase(Locale.ROOT)) return true
        return name.length >= MIN_WORD_LENGTH &&
                entry.title.lowercase(Locale.ROOT).split(SEPARATORS).any { it == name }
    }

    private fun sameAccount(account: String, entry: ExistingEntry<*>): Boolean {
        val name = account.trim()
        if (name.isEmpty()) return false
        return entry.username.trim().equals(name, ignoreCase = true) ||
                (name.length >= MIN_WORD_LENGTH && entry.title.contains(name, ignoreCase = true))
    }

    /**
     * One proposal per code, in the same order. An entry is proposed for one code at most.
     * A code repeated in [codes] is [Proposal.Present] with a null place after its first time.
     */
    fun <K> match(codes: List<ImportedCode>, entries: List<ExistingEntry<K>>): List<Proposal<K>?> {
        val taken = mutableSetOf<K>()
        val seen = mutableListOf<ByteArray>()
        return codes.map { code ->
            if (seen.any { it.contentEquals(code.secret) }) return@map null
            seen.add(code.secret)
            entries.firstOrNull { it.secret?.contentEquals(code.secret) == true }
                ?.let { return@map Proposal.Present(it.id) }
            val services = entries.filter { sameService(code.issuer, it) }
            val both = services.filter { sameAccount(code.account, it) }
            val matching = both.ifEmpty { services }
            val free = matching.filter { !it.hasCode && it.id !in taken }
            when {
                matching.isEmpty() -> Proposal.New()
                // Taken by another account is no conflict, the code gets its own entry
                free.isEmpty() && (both.isNotEmpty() || code.account.isBlank()) ->
                    Proposal.Conflict(matching.first().id)
                free.isEmpty() -> Proposal.New()
                both.isNotEmpty() && free.size == 1 -> Proposal.Add<K>(free.first().id).also { taken.add(free.first().id) }
                else -> Proposal.Choose(free.map { it.id })
            }
        }
    }
}
