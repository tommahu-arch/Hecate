package io.hecate.auth.breach

import java.io.IOException

/** Says whether a password is in known breaches, without being told the password. */
interface BreachSource {
    /** How many times the password was seen, 0 when it was not. */
    @Throws(IOException::class)
    fun count(password: CharArray): Long
}
