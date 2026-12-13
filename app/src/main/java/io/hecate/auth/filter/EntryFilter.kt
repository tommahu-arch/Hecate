package io.hecate.auth.filter

import io.hecate.auth.R
import java.nio.CharBuffer
import java.security.SecureRandom
import kotlin.random.asKotlinRandom

/** What the entries of a database can be filtered by. */
enum class EntryFilter(val label: Int) {
    WEAK(R.string.filter_weak),
    BREACHED(R.string.filter_breached),
    REUSED(R.string.filter_reused),
    EXPIRED(R.string.filter_expired),
    OLD_PASSWORD(R.string.filter_old_password),
    ONE_TIME_CODE(R.string.filter_otp),
    PASSKEY(R.string.filter_passkey);

    companion object {
        const val OLD_PASSWORD_DAYS = 365L

        /** A version of an entry: its password and when that version was last modified, in milliseconds */
        class Version(val password: CharArray, val modified: Long)

        /**
         * Since when the password of [current] is used, in milliseconds. Editing anything else of an entry
         * does not make its password recent: the history says when the password itself changed.
         */
        fun passwordSince(current: Version, created: Long, history: List<Version>): Long {
            val newestFirst = history.sortedByDescending { it.modified }
            val same = newestFirst.takeWhile { it.password.contentEquals(current.password) }
            return when {
                // Never changed, as far as is known
                same.size == newestFirst.size -> minOf(created, same.lastOrNull()?.modified ?: created)
                // Changed by the last edit
                same.isEmpty() -> current.modified
                else -> same.last().modified
            }
        }

        fun isOld(since: Long, now: Long): Boolean = now - since > OLD_PASSWORD_DAYS * 24 * 60 * 60 * 1000

        /**
         * The entries grouped by password, the groups in random order: asking a source about each group once
         * tells it neither which passwords are used twice nor in which order the entries are.
         */
        fun <T> byPassword(entries: List<T>, password: (T) -> CharArray): List<List<T>> =
            entries.groupBy { CharBuffer.wrap(password(it)) }.values.shuffled(SecureRandom().asKotlinRandom())
    }
}
