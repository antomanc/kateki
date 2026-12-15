package dev.antomanc.kateki.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.antomanc.kateki.KatekiApplication
import dev.antomanc.kateki.core.data.sync.RemoteSyncResult
import java.util.concurrent.TimeUnit

/** Periodically syncs Kateki's snapshot and MCP inbox in the background when enabled and online. */
class RemoteSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val engine = (applicationContext as KatekiApplication).graph.remoteSync
        return when (engine.syncNow()) {
            is RemoteSyncResult.Failed -> Result.retry()
            RemoteSyncResult.Skipped, is RemoteSyncResult.Synced -> Result.success()
        }
    }

    companion object {
        private const val WORK_NAME = "kateki-remote-sync"
        private const val INTERVAL_MINUTES = 30L

        fun schedule(
            context: Context,
            enabled: Boolean,
        ) {
            val manager = WorkManager.getInstance(context)
            if (!enabled) {
                manager.cancelUniqueWork(WORK_NAME)
                return
            }
            val request =
                PeriodicWorkRequestBuilder<RemoteSyncWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
            manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
