package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.CoachContextBuilder
import dev.antomanc.kateki.core.model.CoachContextSource
import dev.antomanc.kateki.core.model.CoachInput
import dev.antomanc.kateki.core.model.CoachSummary
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.WeightEntry
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** One meal in the effective overlay view (either confirmed on the phone or pending in inbox). */
data class OverlayMeal(
    val mealId: String?,
    val commandId: String?,
    val date: LocalDate,
    val meal: Meal,
    val fingerprint: String,
    val pendingSync: Boolean,
)

/** Recomputed day view combining the latest phone snapshot with unacknowledged inbox commands. */
data class OverlayDayView(
    val date: LocalDate,
    val isFuture: Boolean,
    val targets: DayTargets,
    val meals: List<OverlayMeal>,
    val summary: DaySummary,
)

/**
 * In-memory deterministic view of a [SyncSnapshotV1] with unacknowledged [SyncCommand]s overlaid.
 * Keeps confirmed snapshot meals separate from future pre-logs when building coaching/TDEE stats,
 * while immediately reflecting queued meals and edits in day-level remaining macros.
 */
class SyncOverlayState(
    val snapshot: SyncSnapshotV1,
    val meals: List<OverlayMeal>,
    val dayKinds: Map<LocalDate, DayKind>,
    val weights: List<WeightEntry>,
    val budgets: List<PlanBudget>,
) {
    val zoneId: ZoneId = runCatching { ZoneId.of(snapshot.zoneId) }.getOrDefault(ZoneId.systemDefault())

    fun dayView(
        date: LocalDate,
        today: LocalDate,
    ): OverlayDayView {
        val dayMeals = meals.filter { it.date == date }.sortedBy { it.meal.time }
        val dayTargets = PlanBudget.on(budgets, date).on(date, dayKinds[date])
        val summary = NutritionCalculator.summary(dayMeals.map { it.meal }, dayTargets.targets)
        return OverlayDayView(
            date = date,
            isFuture = date.isAfter(today),
            targets = dayTargets,
            meals = dayMeals,
            summary = summary,
        )
    }

    /**
     * Builds the full [CoachInput] (28-day metabolic window, 14-day or custom daily table,
     * guardrails, and micronutrients) using confirmed + today's overlaid meals up to [today].
     * Future pre-logged days are strictly excluded (SPEC §3.1).
     */
    fun coachInput(
        today: LocalDate,
        daysWindow: Int = CoachSummary.DAYS,
        includePendingOverlay: Boolean = true,
        throughTime: LocalTime = LocalTime.MAX,
    ): CoachInput {
        val effectiveMeals =
            if (includePendingOverlay) {
                meals
            } else {
                snapshot.meals.map { it.toOverlayMeal() }
            }
        val mealsByDate =
            effectiveMeals
                .filter { it.date < today || (it.date == today && it.meal.time <= throughTime) }
                .groupBy { it.date }
                .mapValues { (_, list) -> list.sortedBy { it.meal.time }.map { it.meal } }
        val phases = snapshot.phases.map { it.toDomain() }
        val source =
            CoachContextSource(
                today = today,
                daysWindow = daysWindow,
                mealsByDate = mealsByDate,
                weights = weights,
                budgets = budgets,
                dayKinds = dayKinds,
                plan = snapshot.settings.plan.toDomain(),
                diet = snapshot.settings.dietPreferences(),
                supplements = snapshot.settings.supplements.map { it.toDomain() },
                activePhase = phases.firstOrNull { it.isActive },
                pastPhases = phases.filterNot { it.isActive }.sortedByDescending { it.startDate },
                checkInLogs = snapshot.checkInLogs.map { it.toDomain() }.sortedBy { it.date },
            )
        return CoachContextBuilder.build(source)
    }
}

object SyncOverlay {
    /** Applies [pendingCommands] in order on top of [snapshot] without mutating [snapshot]. */
    fun apply(
        snapshot: SyncSnapshotV1,
        pendingCommands: List<SyncCommand>,
        resolvedMealId: (String) -> String? = { null },
    ): SyncOverlayState {
        val state =
            MutableOverlay(
                resolvedMealId = resolvedMealId,
                meals = snapshot.meals.map { it.toOverlayMeal() }.toMutableList(),
                dayKinds = snapshot.dayKinds.associate { LocalDate.parse(it.date) to it.kind }.toMutableMap(),
                weights =
                    snapshot.weightLogs
                        .map { it.toDomain() }
                        .associateBy { it.date }
                        .toMutableMap(),
            )
        val memory = snapshot.agentMemory.toMutableMap()
        for (command in pendingCommands) {
            if (command is SyncCommand.Memory && command.syncEpoch == snapshot.syncEpoch && memory[command.key] == command.expected) {
                val value = command.value
                if (value == null) memory.remove(command.key) else memory[command.key] = value
            }
            if (command.syncEpoch == snapshot.syncEpoch) applyCommand(state, command)
        }
        val budgets = snapshot.planBudgets.map { it.toDomain() }.sortedBy { it.effectiveFrom }
        return SyncOverlayState(
            snapshot = snapshot.copy(agentMemory = memory),
            meals = state.meals,
            dayKinds = state.dayKinds,
            weights = state.weights.values.sortedBy { it.date },
            budgets = budgets,
        )
    }

    private fun applyBatch(state: MutableOverlay, command: SyncCommand.MealBatch) {
        val trial =
            MutableOverlay(state.resolvedMealId, state.meals.toMutableList(), state.dayKinds, state.weights, state.nextSyntheticId)
        for (change in command.changes) {
            if (change is SyncCommand.ReplaceMeal && trial.findTargetIndex(change.target) < 0) return
            if (change is SyncCommand.DeleteMeal && trial.findTargetIndex(change.target) < 0) return
            applyCommand(trial, change)
        }
        state.meals.clear()
        state.meals.addAll(trial.meals)
        state.nextSyntheticId = trial.nextSyntheticId
    }

    private fun applyCommand(
        state: MutableOverlay,
        command: SyncCommand,
    ) {
        when (command) {
            is SyncCommand.Memory -> {
                return
            }

            is SyncCommand.MealBatch -> {
                applyBatch(state, command)
            }

            is SyncCommand.QueueMeal -> {
                val draft = command.meal
                state.meals +=
                    OverlayMeal(
                        mealId = null,
                        commandId = command.commandId,
                        date = LocalDate.parse(draft.date),
                        meal = draft.toDomain(id = state.nextSyntheticId--),
                        fingerprint = SyncFingerprint.of(draft),
                        pendingSync = true,
                    )
            }

            is SyncCommand.ReplaceMeal -> {
                val idx = state.findTargetIndex(command.target)
                if (idx >= 0) {
                    val existing = state.meals[idx]
                    val draft = command.replacement
                    state.meals[idx] =
                        OverlayMeal(
                            mealId = existing.mealId,
                            commandId = command.commandId,
                            date = LocalDate.parse(draft.date),
                            meal = draft.toDomain(id = existing.meal.id),
                            fingerprint = SyncFingerprint.of(draft),
                            pendingSync = true,
                        )
                }
            }

            is SyncCommand.DeleteMeal -> {
                val idx = state.findTargetIndex(command.target)
                if (idx >= 0) state.meals.removeAt(idx)
            }

            is SyncCommand.SetDayKind -> {
                state.dayKinds[LocalDate.parse(command.date)] = command.kind
            }

            is SyncCommand.QueueWeight -> {
                val date = LocalDate.parse(command.date)
                val current = state.weights[date]
                if (current == null || command.measuredAtMs >= current.timestampMs) {
                    state.weights[date] = WeightEntry(date, command.weightKg, command.measuredAtMs)
                }
            }
        }
    }

    private class MutableOverlay(
        val resolvedMealId: (String) -> String?,
        val meals: MutableList<OverlayMeal>,
        val dayKinds: MutableMap<LocalDate, DayKind>,
        val weights: MutableMap<LocalDate, WeightEntry>,
        var nextSyntheticId: Long = SYNTHETIC_ID_START,
    )

    private fun MutableOverlay.findTargetIndex(
        target: SyncMealTarget,
    ): Int =
        when (target) {
            is SyncMealTarget.PendingCommand -> {
                // The original command may have synced while its follow-up was still queued.
                val confirmed = resolvedMealId(target.commandId)
                meals.indexOfFirst { entry ->
                    val original = entry.commandId == target.commandId
                    val synced = confirmed != null && entry.mealId == confirmed && entry.meal.status == MealStatus.READY
                    val matches = entry.fingerprint == target.expectedFingerprint || (original && target.expectedFingerprint.isEmpty())
                    (original || synced) && matches
                }
            }

            is SyncMealTarget.SyncedMeal -> {
                val expectedDate = runCatching { LocalDate.parse(target.expectedDate) }.getOrNull()
                meals.indexOfFirst { entry ->
                    entry.mealId == target.mealId &&
                        entry.meal.status == MealStatus.READY &&
                        entry.date == expectedDate &&
                        entry.fingerprint == target.expectedFingerprint
                }
            }
        }

    private const val SYNTHETIC_ID_START = -1L
}

private fun SyncMeal.toOverlayMeal(): OverlayMeal {
    val domain = toDomain()
    val parsedDate = LocalDate.parse(date)
    val fp = fingerprint.ifEmpty { SyncFingerprint.of(this) }
    return OverlayMeal(
        mealId = id,
        commandId = null,
        date = parsedDate,
        meal = domain,
        fingerprint = fp,
        pendingSync = false,
    )
}
