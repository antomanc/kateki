package dev.antomanc.kateki.estimation

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.antomanc.kateki.KatekiApplication
import java.time.Duration

/** Estimates queued meals in the background, once the device is online. */
class EstimateQueueWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val estimator = (applicationContext as KatekiApplication).graph.estimator
        return if (estimator.drainQueue()) Result.success() else Result.retry()
    }
}

/**
 * Hands the queue to WorkManager: it runs when a network is available, survives restarts, and
 * backs off while the provider (or the user's own server) stays unreachable.
 */
class WorkManagerQueueScheduler(
    private val context: Context,
) : QueueScheduler {
    override fun schedule() {
        val request =
            OneTimeWorkRequestBuilder<EstimateQueueWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF)
                .build()
        // Appended, not kept: a meal queued while a run is draining gets a run of its own after it.
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val NAME = "estimate-queue"
        val BACKOFF: Duration = Duration.ofSeconds(30)
    }
}
