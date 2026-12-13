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
    ONE_TIME_CODE(R.string.filter_otp),
    PASSKEY(R.string.filter_passkey);

    companion object {
        /**
         * The entries grouped by password, the groups in random order: asking a source about each group once
         * tells it neither which passwords are used twice nor in which order the entries are.
         */
        fun <T> byPassword(entries: List<T>, password: (T) -> CharArray): List<List<T>> =
            entries.groupBy { CharBuffer.wrap(password(it)) }.values.shuffled(SecureRandom().asKotlinRandom())
    }
}
