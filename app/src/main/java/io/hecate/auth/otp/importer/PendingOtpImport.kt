package io.hecate.auth.otp.importer

import io.hecate.auth.database.element.EntryId

/**
 * What the database service has to write. Kept in memory rather than put in its intent,
 * which would take the secrets through the system.
 */
object PendingOtpImport {

    /** [target] is null for a new entry */
    class Item(val target: EntryId?, val code: ImportedCode)

    class Request(val items: List<Item>, val groupTitle: String)

    private var request: Request? = null

    @Synchronized
    fun put(value: Request) {
        request = value
    }

    @Synchronized
    fun take(): Request? = request.also { request = null }
}
