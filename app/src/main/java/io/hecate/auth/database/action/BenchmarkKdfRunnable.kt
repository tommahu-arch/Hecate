package io.hecate.auth.database.action

import android.content.Context
import android.os.Bundle
import io.hecate.auth.database.crypto.kdf.KdfBenchmark
import io.hecate.auth.database.element.Database
import io.hecate.auth.services.DatabaseTaskNotificationService
import io.hecate.auth.tasks.ActionRunnable
import io.hecate.auth.tasks.ProgressTaskUpdater
import io.hecate.auth.utils.AppUtil.getKdfLimits

class BenchmarkKdfRunnable(
    private val context: Context,
    private val database: Database,
    private val targetTime: Long,
    private val progressTaskUpdater: ProgressTaskUpdater?
): ActionRunnable() {

    override fun onStartRun() {
        progressTaskUpdater?.benchmarking()
    }

    override fun onActionRun() {
        val engine = database.kdfEngine
            ?: throw IllegalStateException("No KDF engine found")
        val masterKey = database.masterKey

        val oldBenchmark = KdfBenchmark(
            iterations = database.kdfEngine?.getKeyRounds(),
            memory = database.kdfEngine?.getMemoryUsage(),
            parallelism = database.kdfEngine?.getParallelism()
        )
        val newBenchmark = engine.calculateBenchmark(
            masterKey = masterKey,
            targetTime = targetTime,
            limits = context.getKdfLimits()
        )
        result.data = Bundle().apply {
            putParcelable(DatabaseTaskNotificationService.OLD_ELEMENT_KEY, oldBenchmark)
            putParcelable(DatabaseTaskNotificationService.NEW_ELEMENT_KEY, newBenchmark)
        }
    }

    override fun onFinishRun() {}
}