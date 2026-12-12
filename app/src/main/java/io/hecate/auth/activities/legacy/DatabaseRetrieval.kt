package io.hecate.auth.activities.legacy

import io.hecate.auth.database.ContextualDatabase
import io.hecate.auth.tasks.ActionRunnable

interface DatabaseRetrieval {
    fun onDatabaseRetrieved(database: ContextualDatabase)

    fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    )
}