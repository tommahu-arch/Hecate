package io.hecate.auth.breach

import java.io.IOException

/** Says whether a password is in known breaches, without being told the password. */
interface BreachSource {
    /** How many times the password was seen, 0 when it was not. */
    @Throws(IOException::class)
    fun count(password: CharArray): Long
}

/** For how long an answer stands: a whole database is not sent again more than twice a day. */
const val ANSWER_LIFETIME = 12 * 60 * 60 * 1000L

/** Whether an answer received at [asked] still stands at [now]. One from the future does not: the clock moved. */
fun isRecent(asked: Long, now: Long): Boolean = now - asked in 0 until ANSWER_LIFETIME
