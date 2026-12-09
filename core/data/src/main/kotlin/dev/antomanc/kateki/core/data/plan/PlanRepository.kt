package dev.antomanc.kateki.core.data.plan

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import dev.antomanc.kateki.core.data.db.DayKindEntity
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.PlanBudgetEntity
import dev.antomanc.kateki.core.data.db.toEntity
import dev.antomanc.kateki.core.data.db.toModel
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * How a phase ends: the day it stops (exclusive of the next phase's first day, which may be the
 * same date), where the weight and expenditure stood, how the phase went, and why it ended.
 */
data class PhaseClosure(
    val endDate: LocalDate,
    val reason: PhaseCloseReason,
    val endWeightKg: Double? = null,
    val endTdeeKcal: Int? = null,
    val avgAdherencePct: Int? = null,
    val avgKcal: Int? = null,
)

/** [phase] archived with [closure]'s end figures. */
fun Phase.closedWith(closure: PhaseClosure): Phase =
    copy(
        endDate = closure.endDate,
        endWeightKg = closure.endWeightKg,
        endTdeeKcal = closure.endTdeeKcal,
        avgAdherencePct = closure.avgAdherencePct,
        avgKcal = closure.avgKcal,
        closeReason = closure.reason,
    )

/**
 * The plan's numbers: dated budget versions, the days flipped between training and rest, the
 * phases (one active, the rest archived) and the weekly check-ins.
 */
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

    /** The phase in progress (no end date), or null between phases. */
    fun observeActivePhase(): Flow<Phase?>

    /** The archive: closed phases, the most recently ended first. */
    fun observePhaseHistory(): Flow<List<Phase>>

    /** Every phase, active included, oldest first: the charts' phase boundaries. */
    fun observeAllPhases(): Flow<List<Phase>>

    /**
     * Starts [phase] in one transaction: whatever phase is active is closed first (with
     * [closePrevious], or as [PhaseCloseReason.USER_CHANGED] on the new phase's start date when
     * null), then [phase] is saved and [initialBudget], when given, becomes a budget version.
     */
    suspend fun startPhase(
        phase: Phase,
        closePrevious: PhaseClosure? = null,
        initialBudget: PlanBudget? = null,
    )

    /**
     * Saves a change to the active phase (the inverse cut's progress, the maintenance band, a
     * diet break started, extended or ended). False, and nothing written, when [phase] is not the
     * active one.
     */
    suspend fun updateActivePhase(phase: Phase): Boolean

    /** Archives the active phase with [closure]; false when there is none. */
    suspend fun closeActivePhase(closure: PhaseClosure): Boolean

    /** The latest [limit] check-ins, newest first. */
    fun observeCheckInLogs(limit: Int = DEFAULT_CHECK_IN_LIMIT): Flow<List<WeeklyCheckInLog>>

    /**
     * Records a completed check-in in one transaction with what it changed: the new [budget]
     * version and the [phase] as updated (a diet break, the progress). The plan's settings
     * (`lastCheckIn`) live in the preferences, so the caller saves them through the settings.
     */
    suspend fun recordCheckIn(
        log: WeeklyCheckInLog,
        budget: PlanBudget? = null,
        phase: Phase? = null,
    )

    companion object {
        /** A year of weekly check-ins. */
        const val DEFAULT_CHECK_IN_LIMIT = 52
    }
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
    private val database: KatekiDatabase,
) : PlanRepository {
    private val dao = database.plan()
    private val phases = database.phases()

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

    override fun observeActivePhase(): Flow<Phase?> = phases.observeActive().map { it?.toModel() }.distinctUntilChanged()

    override fun observePhaseHistory(): Flow<List<Phase>> = phases.observeHistory().map { rows -> rows.map { it.toModel() } }

    override fun observeAllPhases(): Flow<List<Phase>> = phases.observeAll().map { rows -> rows.map { it.toModel() } }

    override suspend fun startPhase(
        phase: Phase,
        closePrevious: PhaseClosure?,
        initialBudget: PlanBudget?,
    ): Unit =
        inTransaction {
            val closure = closePrevious ?: PhaseClosure(phase.startDate, PhaseCloseReason.USER_CHANGED)
            phases
                .active()
                .filter { it.id != phase.id }
                .forEach { phases.upsert(it.toModel().closedWith(closure).toEntity()) }
            phases.upsert(phase.toEntity())
            if (initialBudget != null) dao.upsertBudget(initialBudget.toEntity())
        }

    override suspend fun updateActivePhase(phase: Phase): Boolean =
        inTransaction {
            val stored = phases.find(phase.id)
            val active = phase.isActive && stored != null && stored.endDate == null
            if (active) phases.upsert(phase.toEntity())
            active
        }

    override suspend fun closeActivePhase(closure: PhaseClosure): Boolean =
        inTransaction {
            val active = phases.active()
            active.forEach { phases.upsert(it.toModel().closedWith(closure).toEntity()) }
            active.isNotEmpty()
        }

    override fun observeCheckInLogs(limit: Int): Flow<List<WeeklyCheckInLog>> =
        phases.observeCheckInLogs(limit).map { rows -> rows.map { it.toModel() } }

    override suspend fun recordCheckIn(
        log: WeeklyCheckInLog,
        budget: PlanBudget?,
        phase: Phase?,
    ): Unit =
        inTransaction {
            phases.upsertCheckInLog(log.toEntity())
            if (budget != null) dao.upsertBudget(budget.toEntity())
            if (phase != null) phases.upsert(phase.toEntity())
        }

    private suspend fun <T> inTransaction(block: suspend () -> T): T =
        database.useWriterConnection { connection -> connection.immediateTransaction { block() } }
}

/** For previews and tests. */
class InMemoryPlanRepository(
    budgets: List<PlanBudget> = emptyList(),
    phases: List<Phase> = emptyList(),
    checkInLogs: List<WeeklyCheckInLog> = emptyList(),
) : PlanRepository {
    private val stored = MutableStateFlow(budgets.sortedBy { it.effectiveFrom })
    private val kinds = MutableStateFlow<Map<LocalDate, DayKind>>(emptyMap())
    private val phases = MutableStateFlow(phases.associateBy { it.id })
    private val logs = MutableStateFlow(checkInLogs.associateBy { it.id })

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

    override fun observeActivePhase(): Flow<Phase?> =
        phases
            .map { all -> all.values.filter { it.isActive }.maxWithOrNull(compareBy<Phase> { it.startDate }.thenBy { it.id }) }
            .distinctUntilChanged()

    override fun observePhaseHistory(): Flow<List<Phase>> =
        phases.map { all ->
            all.values
                .filterNot { it.isActive }
                .sortedWith(compareByDescending<Phase> { it.endDate }.thenByDescending { it.startDate }.thenByDescending { it.id })
        }

    override fun observeAllPhases(): Flow<List<Phase>> =
        phases.map { all -> all.values.sortedWith(compareBy<Phase> { it.startDate }.thenBy { it.id }) }

    override suspend fun startPhase(
        phase: Phase,
        closePrevious: PhaseClosure?,
        initialBudget: PlanBudget?,
    ) {
        val closure = closePrevious ?: PhaseClosure(phase.startDate, PhaseCloseReason.USER_CHANGED)
        phases.update { all ->
            all.mapValues { (id, it) -> if (it.isActive && id != phase.id) it.closedWith(closure) else it } + (phase.id to phase)
        }
        initialBudget?.let { put(it) }
    }

    override suspend fun updateActivePhase(phase: Phase): Boolean {
        var updated = false
        phases.update { all ->
            updated = phase.isActive && all[phase.id]?.isActive == true
            if (updated) all + (phase.id to phase) else all
        }
        return updated
    }

    override suspend fun closeActivePhase(closure: PhaseClosure): Boolean {
        var closed = false
        phases.update { all ->
            closed = all.values.any { it.isActive }
            all.mapValues { (_, it) -> if (it.isActive) it.closedWith(closure) else it }
        }
        return closed
    }

    override fun observeCheckInLogs(limit: Int): Flow<List<WeeklyCheckInLog>> =
        logs.map { all ->
            all.values
                .sortedWith(compareByDescending<WeeklyCheckInLog> { it.date }.thenByDescending { it.id })
                .take(limit)
        }

    override suspend fun recordCheckIn(
        log: WeeklyCheckInLog,
        budget: PlanBudget?,
        phase: Phase?,
    ) {
        logs.update { it + (log.id to log) }
        budget?.let { put(it) }
        phase?.let { updated -> phases.update { it + (updated.id to updated) } }
    }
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
