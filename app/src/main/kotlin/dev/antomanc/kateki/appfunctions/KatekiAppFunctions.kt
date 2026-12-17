package dev.antomanc.kateki.appfunctions

import androidx.appfunctions.AppFunctionDisabledException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.data.plan.targetsOn
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.estimation.MealEstimator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Pure domain implementation behind Kateki's Android AppFunctions: reads today's diary and targets
 * and logs quick text meals through [MealEstimator]. Every call enforces the user's opt-in toggle
 * in [SettingsRepository] before touching diary data.
 */
class KatekiAppFunctions(
    private val diary: DiaryRepository,
    private val plan: PlanRepository,
    private val settings: SettingsRepository,
    private val estimator: MealEstimator,
    private val ids: IdSource,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Returns today's remaining calories and macros, computed as target minus ready meals. */
    suspend fun getRemainingMacros(): RemainingMacrosResult =
        withContext(ioDispatcher) {
            requireEnabled()
            val today = LocalDate.now(clock)
            val meals = diary.meals(today).first()
            val dayTargets = plan.targetsOn(today).first()
            val summary = NutritionCalculator.summary(meals, dayTargets.targets)
            RemainingMacrosResult(
                date = today.toString(),
                remaining = summary.remainingMacros(),
                consumed = summary.consumed.toMacroTotals(),
                target = summary.targets.toMacroTotals(),
                dayKind = dayTargets.kind?.name?.lowercase(),
                pendingMealCount = meals.count { it.status in setOf(MealStatus.PENDING, MealStatus.QUEUED, MealStatus.REVIEW) },
            )
        }

    /** Returns today's complete nutrition summary, active phase, and logged meals. */
    suspend fun getTodaySummary(): TodaySummaryResult =
        withContext(ioDispatcher) {
            requireEnabled()
            val today = LocalDate.now(clock)
            val meals = diary.meals(today).first()
            val dayTargets = plan.targetsOn(today).first()
            val activePhase = plan.observeActivePhase().first()
            val summary = NutritionCalculator.summary(meals, dayTargets.targets)
            TodaySummaryResult(
                date = today.toString(),
                consumed = summary.consumed.toMacroTotals(),
                target = summary.targets.toMacroTotals(),
                remaining = summary.remainingMacros(),
                dayKind = dayTargets.kind?.name?.lowercase(),
                activePhase = activePhase?.strategy?.name?.lowercase(),
                meals = meals.map { it.toLoggedSummary() },
            )
        }

    /**
     * Logs a natural-language meal on today's diary through [MealEstimator]. Estimation runs on
     * [scope] so an IPC timeout or cancellation on the caller side does not leave the meal stuck
     * in PENDING in Kateki.
     */
    suspend fun quickLogMeal(description: String): QuickLogMealResult =
        withContext(ioDispatcher) {
            requireEnabled()
            val cleaned = description.trim()
            if (cleaned.isEmpty()) {
                throw AppFunctionInvalidArgumentException("Meal description must not be blank.")
            }
            val today = LocalDate.now(clock)
            val time = LocalTime.now(clock).truncatedTo(ChronoUnit.MINUTES)
            val pending =
                Meal(
                    id = ids.next(),
                    time = time,
                    title = cleaned,
                    state = MealState.Pending(MealInput(cleaned)),
                )
            val outcome = scope.async { estimator.submit(today, pending) }.await()
            val saved = diary.find(pending.id)?.meal ?: pending
            val meals = diary.meals(today).first()
            val targets = plan.targetsOn(today).first().targets
            val remainingKcal = NutritionCalculator.summary(meals, targets).remainingKcal
            when (outcome) {
                EstimateOutcome.Ready, EstimateOutcome.AlreadyInFlight, EstimateOutcome.Settled -> {
                    QuickLogMealResult(
                        mealId = saved.id,
                        date = today.toString(),
                        time = saved.time.format(TIME_FORMAT),
                        title = saved.title,
                        status = saved.status.name.lowercase(),
                        macros = saved.totals.toMacroTotals().takeIf { saved.status == MealStatus.READY },
                        remainingKcal = remainingKcal,
                    )
                }

                EstimateOutcome.Queued -> {
                    QuickLogMealResult(
                        mealId = saved.id,
                        date = today.toString(),
                        time = saved.time.format(TIME_FORMAT),
                        title = saved.title,
                        status = MealStatus.QUEUED.name.lowercase(),
                        macros = null,
                        remainingKcal = remainingKcal,
                        message = "Saved offline and queued for estimation when back online.",
                    )
                }

                is EstimateOutcome.Failed -> {
                    QuickLogMealResult(
                        mealId = saved.id,
                        date = today.toString(),
                        time = saved.time.format(TIME_FORMAT),
                        title = saved.title,
                        status = MealStatus.ERROR.name.lowercase(),
                        macros = null,
                        remainingKcal = remainingKcal,
                        message = errorMessage(outcome.error.reason),
                    )
                }
            }
        }

    private suspend fun requireEnabled() {
        if (!settings.settings.first().appFunctions) {
            throw AppFunctionDisabledException("Enable On-device assistant in Kateki Settings to use AppFunctions.")
        }
    }

    private fun DaySummary.remainingMacros() =
        MacroTotals(
            kcal = remainingKcal,
            proteinGrams = targets.protein - consumed.protein,
            carbsGrams = targets.carbs - consumed.carbs,
            fatGrams = targets.fat - consumed.fat,
        )

    private fun RoundedNutrients.toMacroTotals() = MacroTotals(kcal, protein, carbs, fat)

    private fun Targets.toMacroTotals() = MacroTotals(kcal, protein, carbs, fat)

    private fun Meal.toLoggedSummary() =
        LoggedMealSummary(
            id = id,
            time = time.format(TIME_FORMAT),
            title = title,
            status = status.name.lowercase(),
            macros = if (status == MealStatus.READY) totals.toMacroTotals() else ZERO_MACROS,
        )

    private fun errorMessage(reason: EstimationErrorReason): String =
        when (reason) {
            EstimationErrorReason.NOT_CONFIGURED -> {
                "No AI provider is configured in Kateki Settings. Open Kateki to set one up and tap the meal to retry."
            }

            EstimationErrorReason.AUTH -> {
                "Kateki's AI API key was rejected. Check Settings and tap the meal to retry."
            }

            EstimationErrorReason.RATE_LIMIT -> {
                "The AI provider rate-limited this request. Tap the meal in Kateki to retry."
            }

            EstimationErrorReason.OFFLINE -> {
                "No network connection. The meal was saved in Kateki and can be retried when online."
            }

            EstimationErrorReason.TIMEOUT -> {
                "The AI provider timed out. Tap the meal in Kateki to retry."
            }

            EstimationErrorReason.PROVIDER -> {
                "The AI provider returned an error. Tap the meal in Kateki to retry."
            }

            EstimationErrorReason.UNREADABLE -> {
                "Could not identify a food or meal from that description."
            }
        }

    private companion object {
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        val ZERO_MACROS = MacroTotals(0, 0, 0, 0)
    }
}
