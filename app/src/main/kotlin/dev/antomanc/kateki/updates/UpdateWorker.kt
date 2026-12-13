package dev.antomanc.kateki.updates

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.antomanc.kateki.KatekiApplication
import java.time.Duration

private const val WORK = "kateki-github-stable"

/** A missed check waits for the next window. Do not retry-loop on a shared GitHub IP rate limit. */
class UpdateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as KatekiApplication).graph.updates.checkForUpdates(manual = false)
        return Result.success()
    }
}

internal fun scheduleChecks(context: Context, on: Boolean) {
    val manager = WorkManager.getInstance(context)
    if (on) {
        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(Duration.ofDays(1)).setConstraints(constraints).build()
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    } else {
        manager.cancelUniqueWork(WORK)
    }
}
