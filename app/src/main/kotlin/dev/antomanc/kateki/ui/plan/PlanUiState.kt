package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.Guardrail
import dev.antomanc.kateki.core.model.GuardrailReport
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCheckInPlan
import dev.antomanc.kateki.core.model.PhaseProjection
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import java.time.DayOfWeek
import java.time.LocalDate

/** Things the plan should say out loud, one quiet line each. */
enum class PlanWarning {
    /** The target weight is under a body mass index of 18.5. */
    GOAL_BMI_LOW,

    /** Gaining faster than 0.5 % a week. */
    FAST_GAIN,

    /** The goal asked for less than resting energy; the plan stops at the floor. */
    AT_FLOOR,

    /** Without sex, age, height and activity there is no starting estimate. */
    PROFILE_INCOMPLETE,
}

/** The calorie plan as both tabs show it, and what the plan sheet edits. */
@Immutable
data class PlanUiState(
    val today: LocalDate,
    val settings: PlanSettings = PlanSettings(),
    /** The version in force today. */
    val budget: PlanBudget = PlanBudget.DEFAULT,
    val todayTargets: DayTargets = DayTargets(budget.average, null),
    /** The trend weight, or the last scale reading before there is a trend. */
    val weightKg: Double? = null,
    /** Expenditure solved from the weight trend and the diary. */
    val estimatedTdee: Int? = null,
    val confidence: TdeeConfidence = TdeeConfidence.INSUFFICIENT,
    /** Expenditure estimated from the profile alone. */
    val profileTdee: Int? = null,
    val floorKcal: Int = 0,
    /** What a guided plan would set today from these choices (the onboarding's result). */
    val guidedTargets: Targets? = null,
    val projectedDate: LocalDate? = null,
    /** Signed kg per week for the goal at the current weight. */
    val weeklyRateKg: Double? = null,
    val checkIn: CheckInStatus = CheckInStatus.Off,
    val warnings: ImmutableSet<PlanWarning> = persistentSetOf(),
    val onboardingDone: Boolean = true,
    val toast: Toast? = null,
    val isLoaded: Boolean = false,
    /** The phase in progress, or null between phases. */
    val phase: Phase? = null,
    /** Closed phases, the most recently ended first. */
    val phaseHistory: ImmutableList<Phase> = persistentListOf(),
    /** The latest weekly check-ins, newest first (the biofeedback strip reads them). */
    val checkInLogs: ImmutableList<WeeklyCheckInLog> = persistentListOf(),
    val hero: PhaseHeroState = PhaseHeroState.NoPhase,
    val timeline: PhaseTimelineModel? = null,
    /** The active phase from today to its end, for the trend's projection. */
    val projection: PhaseProjection? = null,
    /** This week's phase check-in, whether due or not; null without a phase or an expenditure estimate. */
    val phaseCheckIn: PhaseCheckInPlan? = null,
    /** A guided plan's check-in is due today (or overdue). */
    val checkInDue: Boolean = false,
    val guardrails: GuardrailReport = GuardrailReport.CLEAR,
    /** The adaptive expenditure is leaning on the value before a recent phase or break change. */
    val inGraceWindow: Boolean = false,
    /** The guided flow open over the tabs. */
    val flow: PlanFlowOverlay = PlanFlowOverlay.None,
    /** The phase picked in the first-launch setup, started when it ends. */
    val onboardingPhase: PhaseSetupDraft? = null,
) {
    /** Training and rest targets side by side, when the split is on. */
    val splitTargets: Pair<Targets, Targets>?
        get() = if (budget.training.enabled) budget.targetsFor(DayKind.TRAINING) to budget.targetsFor(DayKind.REST) else null

    val isGuided: Boolean get() = settings.mode == PlanMode.COLLABORATIVE
}

/** What a guided phase's check-in, ritual and guardrails do: Phase Setup, the check-in, breaks, milestones. */
interface PhaseFlowActions {
    /** Opens Phase Setup at its first step (`Cambia fase`). */
    fun onOpenPhaseSetup()

    /** Step 1 → step 2 with [strategy]'s defaults (or the draft already made for it). */
    fun onPickStrategy(strategy: PhaseStrategy)

    fun onDraftChange(draft: PhaseSetupDraft)

    /** Step 2 → step 3. */
    fun onSetupNext()

    /** A week picked on the trajectory chart. */
    fun onSelectWeek(week: Int)

    /** Starts the previewed phase on [startDate] (today or the next check-in day). */
    fun onStartPhase(startDate: LocalDate)

    /** Opens the weekly check-in ritual, or the milestone when the phase is complete. */
    fun onOpenCheckIn()

    fun onBiofeedbackChange(biofeedback: Biofeedback)

    /** `Avanti`: signals → ledger → proposal. */
    fun onCheckInNext()

    /** `Salta`: the ledger without this week's signals. */
    fun onSkipSignals()

    fun onCheckInChoice(choice: CheckInChoice)

    /** The primary button of `La proposta`: does the selected choice. */
    fun onConfirmCheckIn()

    /** `Tieni così`: the check-in is done and nothing changes. */
    fun onKeepProposal()

    /** Opens the diet break sheet: a new break on a cut, or the running one. */
    fun onOpenDietBreak()

    fun onDietBreakWeeksChange(weeks: Int)

    fun onStartDietBreak()

    /** The running break gets one more week. */
    fun onExtendDietBreak()

    /** The running break ends today and the cut resumes. */
    fun onEndDietBreak()

    /** Milestone step 1 → 2. */
    fun onMilestoneNext()

    fun onNextPhaseChoice(choice: NextPhaseChoice)

    /** Archives the completed phase and starts what was chosen. */
    fun onFinishMilestone()

    /** `Perché?` on a guardrail. */
    fun onOpenGuardrail(guardrail: Guardrail)

    /** The guardrail's own action (a break, maintenance, a slower bulk, more fat...). */
    fun onGuardrailAction(guardrail: Guardrail)

    /** `Ho capito`: quiet until the guardrail's severity rises. */
    fun onDismissGuardrail(guardrail: Guardrail)

    /** Dynamic maintenance's anchor and band, changed in place. */
    fun onMaintenanceChange(
        anchorKg: Double,
        bandPct: Double,
    )

    /** One step back in the open flow; from its first step, or from `Perché?`, back where it was opened. */
    fun onFlowBack()

    fun onCloseFlow()
}

/** Every change the plan sheet, the onboarding and the check-in card make. */
interface PlanActions {
    /** The guided phase flows, opened from the plan sheet, the heroes and the check-in card. */
    val phases: PhaseFlowActions

    /** The app came on screen: the day may have changed since. */
    fun onShown()

    fun onModeChange(mode: PlanMode)

    fun onProfileChange(profile: BodyProfile)

    /** A weigh-in for today, from the onboarding's ruler. */
    fun onWeightChange(weightKg: Double)

    fun onGoalChange(goal: PlanGoal)

    /** A guided plan's protein, set by hand: the macros stop following the phase. */
    fun onProteinPerKgChange(perKg: Double)

    /** A guided plan's style, set by hand: the macros stop following the phase. */
    fun onMacroStyleChange(style: MacroStyle)

    /** `Ripristina`: the macros follow the phase again. */
    fun onRestoreAutoMacros()

    /** Manual plan: the daily kcal; protein and fat stay, carbs take the difference. */
    fun onManualKcalChange(kcal: Int)

    fun onManualProteinChange(grams: Int)

    /** Manual plan: typed fat grams are kept until the style is picked again. */
    fun onManualFatChange(grams: Int)

    /** One change to the training split, applied to the split as saved, so rapid taps each build on the last. */
    fun onTrainingChange(change: TrainingChange)

    fun onCheckInDayChange(day: DayOfWeek)

    fun onApplyCheckIn()

    fun onKeepCheckIn()

    /** The phase the first-launch setup will start when it ends; null decides later. */
    fun onOnboardingPhaseChange(draft: PhaseSetupDraft?)

    /** The first-launch setup is done (or skipped): save the plan it describes. */
    fun onFinishOnboarding()

    fun onToastTimeout(toastId: Long)
}

/** One edit to the training split, as the user made it, not the whole split the screen showed. */
sealed interface TrainingChange {
    fun applyTo(split: TrainingSplit): TrainingSplit

    data class Enabled(
        val enabled: Boolean,
    ) : TrainingChange {
        override fun applyTo(split: TrainingSplit) = split.copy(enabled = enabled)
    }

    /** Adds [day] to the training days, or takes it out. */
    data class ToggleDay(
        val day: DayOfWeek,
    ) : TrainingChange {
        override fun applyTo(split: TrainingSplit) = split.copy(days = if (day in split.days) split.days - day else split.days + day)
    }

    data class Bonus(
        val pct: Int,
    ) : TrainingChange {
        override fun applyTo(split: TrainingSplit) = split.copy(bonusPct = pct)
    }
}
