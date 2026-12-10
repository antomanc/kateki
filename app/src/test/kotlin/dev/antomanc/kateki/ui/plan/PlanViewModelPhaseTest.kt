package dev.antomanc.kateki.ui.plan

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.InMemoryWeightRepository
import dev.antomanc.kateki.core.data.plan.InMemoryPlanRepository
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInAlternative
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModelPhaseTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-07T07:30:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 7)
    private val profile = BodyProfile(Sex.MALE, 1992, 178, ActivityLevel.MODERATE, TrainingExperience.INTERMEDIATE)
    private val settings =
        InMemorySettingsRepository(
            UserSettings(
                ThemePreference.WASHI,
                DietPreferences(DietaryProfile.VEGAN),
                plan = PlanSettings(mode = PlanMode.COLLABORATIVE, profile = profile, lastCheckIn = today.minusDays(7)),
            ),
        )
    private val plan = InMemoryPlanRepository()
    private val ids = SequentialIds(start = 2_000)
    private val diary = InMemoryDiaryRepository()
    private val weights = InMemoryWeightRepository()
    private lateinit var viewModel: PlanViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = PlanViewModel(PlanRepositories(settings, plan, weights, diary), ids, clock)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.subscribe() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
    }

    private suspend fun seedFortnight(
        kcal: Double = 2400.0,
        weightKg: Double = 78.0,
    ) {
        for (d in 14 downTo 1) {
            val date = today.minusDays(d.toLong())
            val item =
                MealItem(ids.next(), "base", "Meal", 100.0, Nutrients(kcal, 160.0, 260.0, 70.0), WeightState.COOKED, NutritionSource.CREA)
            diary.upsert(date, Meal(ids.next(), LocalTime.of(13, 0), "Meal", MealState.Ready(listOf(item))))
            weights.log(date, weightKg)
        }
    }

    @Test
    fun `starting an inverse cut via 3-step setup persists the active phase and phase-aware budget`() =
        runTest(dispatcher) {
            subscribe()
            seedFortnight()
            advanceUntilIdle()

            viewModel.phases.onOpenPhaseSetup()
            advanceUntilIdle()
            assertThat(viewModel.state.value.flow).isInstanceOf(PlanFlowOverlay.Setup::class.java)

            viewModel.phases.onPickStrategy(PhaseStrategy.INVERSE_CUT)
            advanceUntilIdle()
            val configuring = (viewModel.state.value.flow as PlanFlowOverlay.Setup).state as PhaseSetupState.Configuring
            viewModel.phases.onDraftChange(configuring.draft.copy(targetWeightKg = 72.0))
            viewModel.phases.onSetupNext()
            advanceUntilIdle()
            assertThat((viewModel.state.value.flow as PlanFlowOverlay.Setup).state).isInstanceOf(PhaseSetupState.Previewing::class.java)

            viewModel.phases.onStartPhase(today)
            advanceUntilIdle()

            val active = plan.observeActivePhase().first()
            assertThat(active).isNotNull()
            assertThat(active!!.strategy).isEqualTo(PhaseStrategy.INVERSE_CUT)
            assertThat(active.targetWeightKg).isEqualTo(72.0)
            assertThat(
                plan.budgets
                    .first()
                    .last()
                    .origin,
            ).isEqualTo(BudgetOrigin.PHASE_START)
            assertThat(viewModel.state.value.flow).isEqualTo(PlanFlowOverlay.None)
            assertThat(
                viewModel.state.value.toast
                    ?.message,
            ).isEqualTo(AppMessage.PhaseStarted(PhaseStrategy.INVERSE_CUT))
        }

    @Test
    fun `3-step check-in ritual records biofeedback and applies proposed target`() =
        runTest(dispatcher) {
            subscribe()
            seedFortnight(kcal = 2000.0, weightKg = 76.0)
            val cut = PhaseSetupDraft.defaults(PhaseStrategy.INVERSE_CUT, 78.0, profile).copy(targetWeightKg = 72.0)
            plan.startPhase(
                cut.toPhase("cut-1", today.minusWeeks(3), 2400),
                initialBudget = PlanBudget(today.minusWeeks(3), viewModel.state.value.budget.average),
            )
            advanceUntilIdle()

            viewModel.phases.onOpenCheckIn()
            advanceUntilIdle()
            val signals = (viewModel.state.value.flow as PlanFlowOverlay.CheckIn).state as CheckInRitualState.Signals
            assertThat(signals.biofeedback.isEmpty).isTrue()

            val filled =
                Biofeedback(
                    energy = SignalLevel.GOOD,
                    sleep = SignalLevel.MODERATE,
                    hunger = SignalLevel.MODERATE,
                    training = SignalLevel.GOOD,
                )
            viewModel.phases.onBiofeedbackChange(filled)
            viewModel.phases.onCheckInNext()
            advanceUntilIdle()
            assertThat((viewModel.state.value.flow as PlanFlowOverlay.CheckIn).state).isInstanceOf(CheckInRitualState.Ledger::class.java)

            viewModel.phases.onCheckInNext()
            advanceUntilIdle()
            assertThat((viewModel.state.value.flow as PlanFlowOverlay.CheckIn).state).isInstanceOf(CheckInRitualState.Proposal::class.java)

            viewModel.phases.onConfirmCheckIn()
            advanceUntilIdle()

            val logs = plan.observeCheckInLogs().first()
            assertThat(logs).hasSize(1)
            assertThat(logs.single().decision).isEqualTo(CheckInDecision.APPLIED)
            assertThat(logs.single().biofeedback).isEqualTo(filled)
            assertThat(viewModel.state.value.flow).isEqualTo(PlanFlowOverlay.None)
        }

    @Test
    fun `diet break starts, extends and ends cleanly while preserving the cut phase`() =
        runTest(dispatcher) {
            subscribe()
            seedFortnight(kcal = 2000.0, weightKg = 76.0)
            val cut = PhaseSetupDraft.defaults(PhaseStrategy.INVERSE_CUT, 78.0, profile).copy(targetWeightKg = 72.0)
            plan.startPhase(cut.toPhase("cut-1", today.minusWeeks(5), 2400))
            advanceUntilIdle()

            viewModel.phases.onOpenDietBreak()
            advanceUntilIdle()
            viewModel.phases.onDietBreakWeeksChange(2)
            viewModel.phases.onStartDietBreak()
            advanceUntilIdle()

            val onBreak = plan.observeActivePhase().first()!!
            assertThat(onBreak.isOnDietBreak(today)).isTrue()
            assertThat(onBreak.activeDietBreakOn(today)!!.plannedDays).isEqualTo(14)
            assertThat(viewModel.state.value.hero).isInstanceOf(PhaseHeroState.OnBreak::class.java)

            viewModel.phases.onExtendDietBreak()
            advanceUntilIdle()
            assertThat(
                plan
                    .observeActivePhase()
                    .first()!!
                    .activeDietBreakOn(today)!!
                    .plannedDays,
            ).isEqualTo(21)

            viewModel.phases.onEndDietBreak()
            advanceUntilIdle()
            assertThat(plan.observeActivePhase().first()!!.isOnDietBreak(today)).isFalse()
            assertThat(plan.observeActivePhase().first()!!.id).isEqualTo("cut-1")
        }

    @Test
    fun `dynamic maintenance anchor and band update in place without closing the phase`() =
        runTest(dispatcher) {
            subscribe()
            seedFortnight(kcal = 2400.0, weightKg = 72.0)
            val maint = PhaseSetupDraft.defaults(PhaseStrategy.DYNAMIC_MAINTENANCE, 72.0, profile)
            plan.startPhase(maint.toPhase("maint-1", today.minusWeeks(2), 2400))
            advanceUntilIdle()

            viewModel.phases.onMaintenanceChange(anchorKg = 73.0, bandPct = 1.5)
            advanceUntilIdle()

            val active = plan.observeActivePhase().first()!!
            assertThat(active.id).isEqualTo("maint-1")
            assertThat(active.targetWeightKg).isEqualTo(73.0)
            assertThat(active.bandPct).isEqualTo(1.5)
            assertThat(plan.observePhaseHistory().first()).isEmpty()
        }

    @Test
    fun `hand-editing protein turns off auto macros and restoring turns it back on`() =
        runTest(dispatcher) {
            subscribe()
            seedFortnight()
            val cut = PhaseSetupDraft.defaults(PhaseStrategy.INVERSE_CUT, 78.0, profile).copy(targetWeightKg = 72.0)
            plan.startPhase(cut.toPhase("cut-1", today.minusWeeks(1), 2400))
            advanceUntilIdle()

            viewModel.onProteinPerKgChange(2.4)
            advanceUntilIdle()
            assertThat(
                settings.settings
                    .first()
                    .plan.autoMacros,
            ).isFalse()

            viewModel.onRestoreAutoMacros()
            advanceUntilIdle()
            assertThat(
                settings.settings
                    .first()
                    .plan.autoMacros,
            ).isTrue()
        }

    @Test
    fun `dismissing a guardrail persists its severity and hides it until severity rises`() =
        runTest(dispatcher) {
            subscribe()
            seedFortnight(kcal = 2000.0, weightKg = 75.0)
            val cut = PhaseSetupDraft.defaults(PhaseStrategy.INVERSE_CUT, 78.0, profile).copy(targetWeightKg = 70.0)
            plan.startPhase(cut.toPhase("cut-long", today.minusWeeks(12), 2400))
            advanceUntilIdle()

            val durationGuardrail =
                viewModel.state.value.guardrails.active
                    .first { it.kind == GuardrailKind.CUT_DURATION }
            viewModel.phases.onDismissGuardrail(durationGuardrail)
            advanceUntilIdle()

            assertThat(
                viewModel.state.value.guardrails.active
                    .none { it.kind == GuardrailKind.CUT_DURATION },
            ).isTrue()
        }

    private suspend fun seedInformalBreakFortnight() {
        for (d in 14 downTo 1) {
            val date = today.minusDays(d.toLong())
            val kcal = if (d <= 6) 2550.0 else 1900.0
            val weight = if (d <= 6) 77.2 else 76.2
            val item =
                MealItem(
                    ids.next(),
                    "base",
                    "Meal",
                    100.0,
                    Nutrients(kcal, 160.0, 260.0, 70.0),
                    WeightState.COOKED,
                    NutritionSource.CREA,
                )
            diary.upsert(date, Meal(ids.next(), LocalTime.of(13, 0), "Meal", MealState.Ready(listOf(item))))
            weights.log(date, weight)
        }
    }

    @Test
    fun `recording an informal break in check-in saves a completed break and resets cut timer`() =
        runTest(dispatcher) {
            subscribe()
            seedInformalBreakFortnight()
            val cutTargets = Targets(1900, 168, 172, 60)
            val cut = PhaseSetupDraft.defaults(PhaseStrategy.INVERSE_CUT, 78.0, profile).copy(targetWeightKg = 72.0)
            plan.startPhase(
                cut.toPhase("cut-1", today.minusWeeks(6), 2500),
                initialBudget = PlanBudget(today.minusWeeks(6), cutTargets),
            )
            advanceUntilIdle()

            viewModel.phases.onOpenCheckIn()
            advanceUntilIdle()
            viewModel.phases.onSkipSignals()
            advanceUntilIdle()
            viewModel.phases.onCheckInNext()
            advanceUntilIdle()

            val proposal = (viewModel.state.value.flow as PlanFlowOverlay.CheckIn).state as CheckInRitualState.Proposal
            val informal =
                proposal.plan.alternatives
                    .filterIsInstance<CheckInAlternative.RecordInformalBreak>()
                    .single()
            assertThat(informal.days).isEqualTo(6)
            assertThat(informal.startDate).isEqualTo(today.minusDays(6))
            assertThat(informal.endDate).isEqualTo(today)

            viewModel.phases.onCheckInChoice(CheckInChoice.Alternative(informal))
            viewModel.phases.onConfirmCheckIn()
            advanceUntilIdle()

            val active = plan.observeActivePhase().first()!!
            assertThat(active.dietBreaks).hasSize(1)
            val savedBreak = active.dietBreaks.single()
            assertThat(savedBreak.reason).isEqualTo(DietBreak.REASON_INFORMAL)
            assertThat(savedBreak.endDate).isEqualTo(today)
            assertThat(active.continuousCutDaysSinceLastBreak(today)).isEqualTo(0)
            assertThat(
                plan
                    .observeCheckInLogs()
                    .first()
                    .single()
                    .decision,
            ).isEqualTo(CheckInDecision.DIET_BREAK)
            assertThat(
                viewModel.state.value.toast
                    ?.message,
            ).isEqualTo(AppMessage.InformalBreakRecorded)
        }

    @Test
    fun `graceAnchor after a short informal break prefers pre-break check-in expenditure`() {
        val breakStart = today.minusDays(6)
        val phase =
            PhaseSetupDraft
                .defaults(PhaseStrategy.INVERSE_CUT, 78.0, profile)
                .toPhase("cut-1", today.minusWeeks(6), 2550)
                .copy(
                    dietBreaks =
                        listOf(
                            DietBreak(
                                startDate = breakStart,
                                plannedDays = 6,
                                endDate = today,
                                preBreakKcal = 1950,
                                reason = DietBreak.REASON_INFORMAL,
                            ),
                        ),
                )
        val preBreakLog =
            WeeklyCheckInLog(
                id = "log-pre",
                date = breakStart.minusDays(1),
                phaseId = phase.id,
                trendWeightKg = 76.2,
                estimatedTdeeKcal = 2510,
                previousKcal = 1950,
                proposedKcal = 1950,
                appliedKcal = 1950,
                appliedProteinG = 168,
                appliedCarbsG = 176,
                appliedFatG = 64,
                decision = CheckInDecision.APPLIED,
            )
        val noisyEndLog = preBreakLog.copy(id = "log-end", date = today, estimatedTdeeKcal = 2280, decision = CheckInDecision.DIET_BREAK)

        val anchor = graceAnchor(phase, listOf(noisyEndLog, preBreakLog), today.plusDays(1))

        assertThat(anchor).isEqualTo(GraceAnchor(today, 2510))
    }
}
