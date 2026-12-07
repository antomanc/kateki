package dev.antomanc.kateki.estimation

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** Asks for [MealEstimator.drainQueue] to run once the network is back. */
fun interface QueueScheduler {
    fun schedule()
}

/** How an estimate ended for the meal. */
sealed interface EstimateOutcome {
    data object Ready : EstimateOutcome

    /** No network, or the user's own server unreachable: the meal waits as [MealStatus.QUEUED]. */
    data object Queued : EstimateOutcome

    data class Failed(
        val error: EstimationException,
    ) : EstimateOutcome
}

/**
 * Fills meals from the engine, for the day screen and the background queue alike. A meal that
 * cannot reach its provider waits as [MealStatus.QUEUED] and is estimated by [drainQueue] when
 * the network returns; a meal left [MealStatus.PENDING] by a killed process joins that queue at
 * the next start ([recoverInterrupted]).
 */
class MealEstimator(
    private val diary: DiaryRepository,
    private val settings: SettingsRepository,
    private val engine: MealEstimationEngine,
    private val scheduler: QueueScheduler,
) {
    /** Meals this process is estimating right now; the queue leaves them alone. */
    private val inFlight = ConcurrentHashMap.newKeySet<Long>()

    /** Saves [pending] and fills it. */
    suspend fun submit(
        day: LocalDate,
        pending: Meal,
    ): EstimateOutcome {
        inFlight += pending.id
        diary.upsert(day, pending)
        return fill(day, pending, scheduleWhenOffline = true)
    }

    /** Estimates a failed or queued meal again, now. */
    suspend fun retry(
        day: LocalDate,
        meal: Meal,
    ): EstimateOutcome {
        val input = meal.input
        if (input == null) {
            val error = nothingToEstimate()
            diary.updateMeal(day, meal.id) { it.markFailed(error.reason) }
            return EstimateOutcome.Failed(error)
        }
        val pending = meal.markPending(input)
        inFlight += meal.id
        diary.updateMeal(day, meal.id) { pending }
        return fill(day, pending, scheduleWhenOffline = true)
    }

    /**
     * Estimates every queued meal, oldest first, until none is left or the network fails again.
     * Returns false in the second case, for the caller to try later.
     */
    suspend fun drainQueue(): Boolean {
        val tried = mutableSetOf<Long>()
        while (true) {
            val next =
                diary.withStatus(MealStatus.QUEUED).firstOrNull { it.meal.id !in tried && it.meal.id !in inFlight } ?: return true
            tried += next.meal.id
            inFlight += next.meal.id
            val input = checkNotNull(next.meal.input) { "A queued meal holds its input" }
            val pending = next.meal.markPending(input)
            diary.updateMeal(next.date, pending.id) { pending }
            val outcome =
                try {
                    withTimeoutOrNull(QUEUED_ESTIMATE_MS) { fill(next.date, pending, scheduleWhenOffline = false) }
                } catch (e: CancellationException) {
                    // The worker was stopped mid-estimate: back in the queue for its next run.
                    withContext(NonCancellable) { diary.updateMeal(next.date, pending.id) { it.markQueued(input) } }
                    throw e
                }
            when (outcome) {
                null -> diary.updateMeal(next.date, pending.id) { it.markFailed(EstimationErrorReason.TIMEOUT) }
                EstimateOutcome.Queued -> return false
                else -> Unit
            }
        }
    }

    /** At start: meals still PENDING were cut off with the process that estimated them. */
    suspend fun recoverInterrupted() {
        val interrupted = diary.withStatus(MealStatus.PENDING).filter { it.meal.id !in inFlight }
        interrupted.forEach { (date, meal) ->
            val input = checkNotNull(meal.input) { "A pending meal holds its input" }
            diary.updateMeal(date, meal.id) { it.markQueued(input) }
        }
        if (interrupted.isNotEmpty() || diary.withStatus(MealStatus.QUEUED).isNotEmpty()) scheduler.schedule()
    }

    private suspend fun fill(
        day: LocalDate,
        pending: Meal,
        scheduleWhenOffline: Boolean,
    ): EstimateOutcome =
        try {
            val (meal, outcome) = estimated(pending)
            // Only if the meal is still there: the user may have deleted it meanwhile.
            diary.updateMeal(day, pending.id) { meal }
            if (outcome == EstimateOutcome.Queued && scheduleWhenOffline) scheduler.schedule()
            outcome
        } finally {
            inFlight -= pending.id
        }

    private suspend fun estimated(pending: Meal): Pair<Meal, EstimateOutcome> {
        val input = pending.input
        if (input == null) {
            val error = nothingToEstimate()
            return pending.markFailed(error.reason) to EstimateOutcome.Failed(error)
        }
        return try {
            val estimate = engine.estimate(input, settings.settings.first().diet)
            val ready =
                pending
                    .copy(title = estimate.title, photo = estimate.photo ?: pending.photo)
                    .markReady(estimate.items, estimate.clarification)
            ready to EstimateOutcome.Ready
        } catch (e: EstimationException) {
            if (e.reason == EstimationErrorReason.OFFLINE) {
                pending.markQueued(input) to EstimateOutcome.Queued
            } else {
                pending.markFailed(e.reason) to EstimateOutcome.Failed(e)
            }
        }
    }

    private companion object {
        /**
         * WorkManager stops a worker after 10 minutes; a queued meal gets 8, so a read, a re-read
         * and a match that each crawl up to the request timeout end in ERROR instead of being cut
         * off again at every run.
         */
        const val QUEUED_ESTIMATE_MS = 8 * 60_000L

        fun nothingToEstimate() = EstimationException("Nothing to estimate from")
    }
}
