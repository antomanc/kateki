package dev.antomanc.kateki.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.ZonedDateTime

/**
 * Turns the widget's page at midnight, when no process is around to notice the new day. While
 * the app runs, [todayWidgetStates] moves on by itself.
 */
class MidnightRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        TodayWidget().updateAll(applicationContext)
        // Chained after this run, so scheduling the next night does not cancel the current one.
        schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "widget-midnight"

        fun schedule(
            context: Context,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
        ) {
            val now = ZonedDateTime.now()
            val next =
                now
                    .toLocalDate()
                    .plusDays(1)
                    .atStartOfDay(now.zone)
                    .plusMinutes(1)
            val request =
                OneTimeWorkRequestBuilder<MidnightRefreshWorker>()
                    .setInitialDelay(Duration.between(now, next))
                    .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
