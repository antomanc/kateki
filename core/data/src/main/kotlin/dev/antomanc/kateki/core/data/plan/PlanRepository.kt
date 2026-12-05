package dev.antomanc.kateki.core.data.plan

import dev.antomanc.kateki.core.data.db.DayKindEntity
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.PlanBudgetEntity
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingSplit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.DayOfWeek
import java.time.LocalDate

/** The plan's numbers: dated budget versions, and the days flipped between training and rest. */
interface PlanRepository {
    /** Every version, oldest first. Empty until the first plan is saved. */
    val budgets: Flow<List<PlanBudget>>

    /** Saves [budget], replacing a version that starts the same day. */
    suspend fun put(budget: PlanBudget)

    /** Per-day picks across the inclusive range `[from, to]`. */
    fun dayKinds(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, DayKind>>

    /** Picks [kind] for [date]; null goes back to the schedule. */
    suspend fun setDayKind(
        date: LocalDate,
        kind: DayKind?,
    )
}

/** The targets of [date]: its version of the budget, and its pick if the user made one. */
fun PlanRepository.targetsOn(date: LocalDate): Flow<DayTargets> =
    combine(budgets, dayKinds(date, date)) { all, kinds -> PlanBudget.on(all, date).on(date, kinds[date]) }
        .distinctUntilChanged()

/** Each day's kcal target across `[from, to]`, for the trend's averages. */
fun PlanRepository.targetKcalIn(
    from: LocalDate,
    to: LocalDate,
): Flow<(LocalDate) -> Int> =
    combine(budgets, dayKinds(from, to)) { all, kinds ->
        { date: LocalDate ->
            PlanBudget
                .on(all, date)
                .on(date, kinds[date])
                .targets.kcal
        }
    }

class RoomPlanRepository(
    database: KatekiDatabase,
) : PlanRepository {
    private val dao = database.plan()

    override val budgets: Flow<List<PlanBudget>> = dao.observeBudgets().map { rows -> rows.map { it.toModel() } }

    override suspend fun put(budget: PlanBudget) = dao.upsertBudget(budget.toEntity())

    override fun dayKinds(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, DayKind>> =
        dao.observeDayKinds(from.toString(), to.toString()).map { rows ->
            rows.associate { LocalDate.parse(it.dateKey) to it.kind }
        }

    override suspend fun setDayKind(
        date: LocalDate,
        kind: DayKind?,
    ) {
        if (kind == null) dao.deleteDayKind(date.toString()) else dao.upsertDayKind(DayKindEntity(date.toString(), kind))
    }
}

/** For previews and tests. */
class InMemoryPlanRepository(
    budgets: List<PlanBudget> = emptyList(),
) : PlanRepository {
    private val stored = MutableStateFlow(budgets.sortedBy { it.effectiveFrom })
    private val kinds = MutableStateFlow<Map<LocalDate, DayKind>>(emptyMap())

    override val budgets: Flow<List<PlanBudget>> = stored

    override suspend fun put(budget: PlanBudget) =
        stored.update { all -> (all.filterNot { it.effectiveFrom == budget.effectiveFrom } + budget).sortedBy { it.effectiveFrom } }

    override fun dayKinds(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, DayKind>> =
        kinds
            .map { all -> all.filterKeys { !it.isBefore(from) && !it.isAfter(to) } }
            .distinctUntilChanged()

    override suspend fun setDayKind(
        date: LocalDate,
        kind: DayKind?,
    ) = kinds.update { if (kind == null) it - date else it + (date to kind) }
}

internal fun PlanBudget.toEntity() =
    PlanBudgetEntity(
        effectiveFrom = effectiveFrom.toString(),
        kcal = average.kcal,
        proteinG = average.protein,
        carbsG = average.carbs,
        fatG = average.fat,
        trainingEnabled = training.enabled,
        trainingDays =
            training.days
                .map { it.value }
                .sorted()
                .joinToString(","),
        trainingBonusPct = training.bonusPct,
        origin = origin,
    )

internal fun PlanBudgetEntity.toModel() =
    PlanBudget(
        effectiveFrom = LocalDate.parse(effectiveFrom),
        average = Targets(kcal, proteinG, carbsG, fatG),
        training = TrainingSplit(trainingEnabled, parseWeekdays(trainingDays), trainingBonusPct),
        origin = origin,
    )

internal fun parseWeekdays(text: String): Set<DayOfWeek> =
    text
        .split(",")
        .mapNotNull { it.trim().toIntOrNull()?.let { day -> DayOfWeek.entries.getOrNull(day - 1) } }
        .toSet()
