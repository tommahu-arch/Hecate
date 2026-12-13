package io.hecate.auth.database.action.node

import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.database.element.Entry

/**
 * To call before touching an entry without adding a history item: if its last edit changed the
 * password, the date of that change is only known by the entry itself and would be lost.
 */
internal fun keepPasswordDate(database: ContextualDatabase, entry: Entry) {
    val previous = entry.getHistory().maxByOrNull { it.lastModificationTime.instant }
    if (previous != null && !previous.password.contentEquals(entry.password)) {
        entry.addEntryToHistory(Entry(entry, copyHistory = false))
        database.removeOldestEntryHistory(entry, database.attachmentPool)
    }
}
