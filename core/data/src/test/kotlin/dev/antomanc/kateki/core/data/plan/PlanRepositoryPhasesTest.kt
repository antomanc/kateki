package dev.antomanc.kateki.core.data.plan

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.core.model.GuardrailSnapshot
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** The phase and check-in contract, which the Room repository and the in-memory one both keep. */
abstract class PlanRepositoryPhasesContract {
    protected abstract val plan: PlanRepository

    private val start = LocalDate.of(2026, 9, 7)

    private val cut =
        Phase(
            id = "cut-1",
            kind = PhaseKind.CUT,
            strategy = PhaseStrategy.INVERSE_CUT,
            startDate = start,
            startWeightKg = 82.4,
            targetWeightKg = 76.0,
            plannedWeeks = 16,
            startRatePct = 0.9,
            endRatePct = 0.35,
            startTdeeKcal = 2650,
            maxProgressRatio = 0.25,
            scheduledBreakEveryWeeks = 8,
            scheduledBreakWeeks = 2,
        )

    private val maintenance =
        Phase(
            id = "maintain-1",
            kind = PhaseKind.MAINTAIN,
            strategy = PhaseStrategy.DYNAMIC_MAINTENANCE,
            startDate = start.plusWeeks(16),
            startWeightKg = 76.3,
            bandPct = 1.0,
            startTdeeKcal = 2480,
        )

    private val closure =
        PhaseClosure(
            endDate = start.plusWeeks(16),
            reason = PhaseCloseReason.TARGET_REACHED,
            endWeightKg = 76.3,
            endTdeeKcal = 2480,
            avgAdherencePct = 91,
            avgKcal = 2010,
        )

    private fun log(
        id: String,
        date: LocalDate,
    ) = WeeklyCheckInLog(
        id = id,
        date = date,
        phaseId = cut.id,
        trendWeightKg = 81.2,
        estimatedTdeeKcal = 2600,
        previousKcal = 2000,
        proposedKcal = 1950,
        appliedKcal = 1950,
        appliedProteinG = 165,
        appliedCarbsG = 190,
        appliedFatG = 57,
        decision = CheckInDecision.APPLIED,
    )

    @Test
    fun `starting a phase closes the active one with its figures and saves the first budget, in one go`() =
        runTest {
            plan.startPhase(cut)
            assertThat(plan.observeActivePhase().first()).isEqualTo(cut)
            assertThat(plan.observePhaseHistory().first()).isEmpty()

            val budget = PlanBudget(maintenance.startDate, Targets(2480, 150, 290, 80), origin = BudgetOrigin.PHASE_START)
            plan.startPhase(maintenance, closePrevious = closure, initialBudget = budget)

            val archived =
                cut.copy(
                    endDate = closure.endDate,
                    endWeightKg = 76.3,
                    endTdeeKcal = 2480,
                    avgAdherencePct = 91,
                    avgKcal = 2010,
                    closeReason = PhaseCloseReason.TARGET_REACHED,
                )
            assertThat(plan.observeActivePhase().first()).isEqualTo(maintenance)
            assertThat(plan.observePhaseHistory().first()).containsExactly(archived)
            assertThat(plan.observeAllPhases().first()).containsExactly(archived, maintenance).inOrder()
            assertThat(plan.budgets.first()).containsExactly(budget)
        }

    @Test
    fun `starting a phase without a closure archives the old one as changed on the new start`() =
        runTest {
            plan.startPhase(cut)
            plan.startPhase(maintenance)

            val archived = plan.observePhaseHistory().first().single()
            assertThat(archived.id).isEqualTo(cut.id)
            assertThat(archived.endDate).isEqualTo(maintenance.startDate)
            assertThat(archived.closeReason).isEqualTo(PhaseCloseReason.USER_CHANGED)
            assertThat(plan.budgets.first()).isEmpty()
        }

    @Test
    fun `diet breaks round-trip through the active phase, and only the active phase can be updated`() =
        runTest {
            plan.startPhase(cut)
            val ended =
                DietBreak(start.plusWeeks(8), plannedDays = 14, endDate = start.plusWeeks(10), preBreakKcal = 1900, reason = "SCHEDULED")
            val ongoing = DietBreak(start.plusWeeks(14), plannedDays = 7, preBreakKcal = 1800)
            val onBreak = cut.copy(maxProgressRatio = 0.6, dietBreaks = listOf(ended, ongoing))

            assertThat(plan.updateActivePhase(onBreak)).isTrue()
            assertThat(plan.observeActivePhase().first()).isEqualTo(onBreak)

            assertThat(plan.closeActivePhase(closure)).isTrue()
            assertThat(plan.observeActivePhase().first()).isNull()
            assertThat(plan.closeActivePhase(closure)).isFalse()
            val archived = plan.observePhaseHistory().first().single()
            assertThat(archived.dietBreaks).containsExactly(ended, ongoing).inOrder()
            assertThat(archived.closeReason).isEqualTo(PhaseCloseReason.TARGET_REACHED)

            // An archived phase stays as it was closed.
            assertThat(plan.updateActivePhase(onBreak.copy(maxProgressRatio = 0.9))).isFalse()
            assertThat(plan.updateActivePhase(maintenance)).isFalse()
            assertThat(plan.observePhaseHistory().first().single()).isEqualTo(archived)
        }

    @Test
    fun `check-ins come back newest first with their biofeedback and guardrails, up to the limit`() =
        runTest {
            val first = log("w1", start.plusWeeks(1))
            val second =
                log("w2", start.plusWeeks(2)).copy(
                    decision = CheckInDecision.DIET_BREAK,
                    biofeedback = Biofeedback(SignalLevel.LOW, SignalLevel.MODERATE, null, SignalLevel.GOOD, CycleStatus.IRREGULAR),
                    guardrails =
                        listOf(
                            GuardrailSnapshot(GuardrailKind.CUT_DURATION, GuardrailLevel.ADVISORY),
                            GuardrailSnapshot(GuardrailKind.CYCLE_SIGNAL, GuardrailLevel.LIMIT),
                        ),
                )
            val third = log("w3", start.plusWeeks(3)).copy(trendWeightKg = null, estimatedTdeeKcal = null, phaseId = null)
            plan.startPhase(cut)
            val budget = PlanBudget(start.plusWeeks(2), Targets(2100, 165, 230, 60), origin = BudgetOrigin.DIET_BREAK)
            val onBreak = cut.copy(dietBreaks = listOf(DietBreak(start.plusWeeks(2), plannedDays = 14, preBreakKcal = 1950)))

            plan.recordCheckIn(second, budget, onBreak)
            plan.recordCheckIn(first)
            plan.recordCheckIn(third)

            assertThat(plan.observeCheckInLogs().first()).containsExactly(third, second, first).inOrder()
            assertThat(plan.observeCheckInLogs(limit = 2).first()).containsExactly(third, second).inOrder()
            assertThat(plan.budgets.first()).containsExactly(budget)
            assertThat(plan.observeActivePhase().first()).isEqualTo(onBreak)

            // A check-in saved again under its id replaces the first save.
            plan.recordCheckIn(first.copy(appliedKcal = 2000))
            assertThat(
                plan
                    .observeCheckInLogs()
                    .first()
                    .last()
                    .appliedKcal,
            ).isEqualTo(2000)
        }
}

@RunWith(RobolectricTestRunner::class)
class RoomPlanRepositoryPhasesTest : PlanRepositoryPhasesContract() {
    private val database = KatekiDatabase.inMemory()
    override val plan: PlanRepository = RoomPlanRepository(database)

    @After
    fun close() = database.close()
}

class InMemoryPlanRepositoryPhasesTest : PlanRepositoryPhasesContract() {
    override val plan: PlanRepository = InMemoryPlanRepository()
}
