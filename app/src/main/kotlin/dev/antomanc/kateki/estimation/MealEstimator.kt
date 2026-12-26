package dev.antomanc.kateki.estimation

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealState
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

    /** The meal was already being estimated: nothing was done, the running estimate will land. */
    data object AlreadyInFlight : EstimateOutcome

    /** The saved meal had meanwhile been estimated or deleted: nothing was done. */
    data object Settled : EstimateOutcome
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
    /**
     * Meals this process is estimating right now: one estimate per meal at a time, and the queue
     * leaves them alone. An id is claimed with [claim] and always released, also when the
     * estimate fails, throws or is cancelled.
     */
    private val inFlight = ConcurrentHashMap.newKeySet<Long>()

    /** Runs [block] holding [mealId], or returns [EstimateOutcome.AlreadyInFlight] if another estimate holds it. */
    private suspend fun claim(
        mealId: Long,
        block: suspend () -> EstimateOutcome,
    ): EstimateOutcome {
        if (!inFlight.add(mealId)) return EstimateOutcome.AlreadyInFlight
        return try {
            block()
        } finally {
            inFlight -= mealId
        }
    }

    suspend fun enqueue(day: LocalDate, pending: Meal) {
        diary.upsert(day, pending.markQueued(checkNotNull(pending.input)))
        scheduler.schedule()
    }

    /** Saves [pending] and fills it. */
    suspend fun submit(
        day: LocalDate,
        pending: Meal,
    ): EstimateOutcome =
        claim(pending.id) {
            fillOrRequeueOnCancel(day, pending) {
                diary.upsert(day, pending)
            }
        }

    /**
     * Estimates a failed or queued meal again, now; does nothing while it is already being
     * estimated. [meal] may be a stale copy from the screen: the saved row decides, read once the
     * meal is claimed, so a tap on a meal another estimate has just finished changes nothing.
     */
    suspend fun retry(
        day: LocalDate,
        meal: Meal,
    ): EstimateOutcome =
        claim(meal.id) {
            val saved = savedIn(day, meal.id, RETRYABLE) ?: return@claim EstimateOutcome.Settled
            val input = saved.input
            if (input == null) {
                val error = nothingToEstimate()
                diary.updateMeal(day, saved.id) { it.markFailed(error.reason) }
                EstimateOutcome.Failed(error)
            } else {
                val pending = saved.markPending(input)
                fillOrRequeueOnCancel(day, pending) {
                    diary.updateMeal(day, saved.id) { it.markPending(input) }
                }
            }
        }

    /**
     * Persists the pending transition via [writePending] and runs [fill]; if the caller's scope
     * cancels mid-flight (including right after [writePending] commits), restores the row to
     * [MealStatus.QUEUED] and schedules the background worker so the meal is never stranded.
     */
    private suspend fun fillOrRequeueOnCancel(
        day: LocalDate,
        pending: Meal,
        writePending: suspend () -> Unit,
    ): EstimateOutcome =
        try {
            writePending()
            fill(day, pending, scheduleWhenOffline = true)
        } catch (e: CancellationException) {
            val input = pending.input
            if (input != null) {
                withContext(NonCancellable) {
                    diary.updateMeal(day, pending.id) { current ->
                        if (current.status == MealStatus.PENDING) current.markQueued(input) else current
                    }
                    scheduler.schedule()
                }
            }
            throw e
        }

    /**
     * The meal as saved on [day], if its status is still one of [eligible]. Read while holding
     * the claim, so no other estimate in this process can change it before this one writes.
     */
    private suspend fun savedIn(
        day: LocalDate,
        mealId: Long,
        eligible: Set<MealStatus>,
    ): Meal? =
        diary
            .find(mealId)
            ?.takeIf { it.date == day && it.meal.status in eligible }
            ?.meal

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
            if (drainOne(next.date, next.meal) == EstimateOutcome.Queued) return false
        }
    }

    /** One queued meal, within [QUEUED_ESTIMATE_MS]; a meal the day screen is estimating is skipped. */
    private suspend fun drainOne(
        date: LocalDate,
        meal: Meal,
    ): EstimateOutcome =
        claim(meal.id) {
            val saved = savedIn(date, meal.id, setOf(MealStatus.QUEUED)) ?: return@claim EstimateOutcome.Settled
            val input = checkNotNull(saved.input) { "A queued meal holds its input" }
            val pending = saved.markPending(input)
            diary.updateMeal(date, pending.id) { it.markPending(input) }
            val outcome =
                try {
                    withTimeoutOrNull(QUEUED_ESTIMATE_MS) { fill(date, pending, scheduleWhenOffline = false) }
                } catch (e: CancellationException) {
                    // The worker was stopped mid-estimate: back in the queue for its next run.
                    withContext(NonCancellable) { diary.updateMeal(date, pending.id) { it.markQueued(input) } }
                    throw e
                }
            if (outcome == null) {
                val error = EstimationException("Took too long", EstimationErrorReason.TIMEOUT)
                diary.updateMeal(date, pending.id) { it.markFailed(error.reason) }
                EstimateOutcome.Failed(error)
            } else {
                outcome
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
    ): EstimateOutcome {
        val (meal, outcome) = estimated(pending)
        // Apply only what the estimate owns onto the current row, preserving any groupId or time
        // changed while the meal was estimating (and skipping if the user deleted it meanwhile).
        diary.updateMeal(day, pending.id) { current ->
            val result = meal.state
            current.copy(
                title = meal.title,
                photo = meal.photo,
                state = if (result is MealState.Ready) MealState.Review(result) else result,
            )
        }
        if (outcome == EstimateOutcome.Queued && scheduleWhenOffline) scheduler.schedule()
        return outcome
    }

    internal suspend fun estimated(pending: Meal): Pair<Meal, EstimateOutcome> {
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
         * What a retry may estimate again. PENDING counts: with the claim held, no estimate in
         * this process is running for it, so it was cut off (cancelled, or a killed process).
         */
        val RETRYABLE = setOf(MealStatus.ERROR, MealStatus.QUEUED, MealStatus.PENDING)

        /**
         * WorkManager stops a worker after 10 minutes; a queued meal gets 8, so a read, a re-read
         * and a match that each crawl up to the request timeout end in ERROR instead of being cut
         * off again at every run.
         */
        const val QUEUED_ESTIMATE_MS = 8 * 60_000L

        fun nothingToEstimate() = EstimationException("Nothing to estimate from")
    }
}
