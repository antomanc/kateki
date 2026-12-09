package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.data.plan.PhaseClosure
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.CheckInAlternative
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.Guardrail
import dev.antomanc.kateki.core.model.MaintenanceBand
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCheckInPlan
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseProjection
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrajectoryStart
import kotlinx.collections.immutable.ImmutableSet
import java.time.DayOfWeek
import java.time.LocalDate

/** The guided flows the plan opens over every tab: one at a time, each holding only its own data. */
@Immutable
sealed interface PlanFlowOverlay {
    data object None : PlanFlowOverlay

    /** Phase Setup: `Scegli → Imposta → Anteprima`, projected from [context]. */
    data class Setup(
        val state: PhaseSetupState,
        val context: SetupContext,
    ) : PlanFlowOverlay

    /** The weekly check-in ritual: `Come è andata? → Il conto → La proposta`. */
    data class CheckIn(
        val state: CheckInRitualState,
    ) : PlanFlowOverlay

    /** Starting a diet break, or managing the one running. */
    data class Break(
        val draft: DietBreakDraft,
    ) : PlanFlowOverlay

    /** A phase complete: `Traguardo → Cosa viene ora`. */
    data class Milestone(
        val state: MilestoneState,
    ) : PlanFlowOverlay

    /** Why a guardrail speaks, over the flow it was opened from ([returnTo]), which closing it brings back. */
    data class GuardrailWhy(
        val guardrail: Guardrail,
        val returnTo: PlanFlowOverlay,
    ) : PlanFlowOverlay
}

/**
 * What Phase Setup projects from, read once when it opens: the start of the trajectory (today,
 * the trend weight, the expenditure, the profile), the strategy marked `CONSIGLIATO`, and how
 * the phase in force will be archived.
 */
@Immutable
data class SetupContext(
    val start: TrajectoryStart,
    val recommended: PhaseStrategy,
    val checkInDay: DayOfWeek,
    val closeReason: PhaseCloseReason = PhaseCloseReason.USER_CHANGED,
)

/** Phase Setup's three steps. The projection follows every change of the draft. */
@Immutable
sealed interface PhaseSetupState {
    /** Step 1: the six strategies; [previous] is the draft made before coming back from step 2. */
    data class Choosing(
        val previous: PhaseSetupDraft? = null,
    ) : PhaseSetupState

    /** Step 2: the strategy's controls; [projection] is the live preview beside them on the inner display. */
    data class Configuring(
        val draft: PhaseSetupDraft,
        val projection: PhaseProjection,
        val selectedWeek: Int? = null,
    ) : PhaseSetupState

    /** Step 3: the whole phase week by week, and the start. */
    data class Previewing(
        val draft: PhaseSetupDraft,
        val projection: PhaseProjection,
        val selectedWeek: Int? = null,
    ) : PhaseSetupState
}

/** The check-in ritual's three steps; [biofeedback] is what step 1 collected, empty when skipped. */
@Immutable
sealed interface CheckInRitualState {
    val biofeedback: Biofeedback

    /** Step 1: nothing selected until the person answers. */
    data class Signals(
        override val biofeedback: Biofeedback = Biofeedback(),
    ) : CheckInRitualState

    /** Step 2: [plan] already counts this week's answers. */
    data class Ledger(
        override val biofeedback: Biofeedback,
        val plan: PhaseCheckInPlan,
    ) : CheckInRitualState

    /** Step 3: the proposal and its alternatives; the primary button does [selectedChoice]. */
    data class Proposal(
        override val biofeedback: Biofeedback,
        val plan: PhaseCheckInPlan,
        val selectedChoice: CheckInChoice = CheckInChoice.Apply,
    ) : CheckInRitualState
}

/** What the check-in's primary button does: apply the proposal, or one of the alternatives under `Oppure`. */
@Immutable
sealed interface CheckInChoice {
    data object Apply : CheckInChoice

    data class Alternative(
        val alternative: CheckInAlternative,
    ) : CheckInChoice
}

/** The diet break sheet: planning one, or the one already running. */
@Immutable
sealed interface DietBreakDraft {
    /** A break of [weeks] from [startDate] at [targets], the cut's [cutTargets] plus carbs. */
    data class Planning(
        val weeks: Int,
        val startDate: LocalDate,
        val targets: Targets,
        val cutTargets: Targets,
    ) : DietBreakDraft {
        val resumeDate: LocalDate get() = startDate.plusWeeks(weeks.toLong())
    }

    /** The break in progress on [today]. */
    data class Running(
        val dietBreak: DietBreak,
        val today: LocalDate,
    ) : DietBreakDraft
}

/** The completion ritual's two steps. */
@Immutable
sealed interface MilestoneState {
    /** Step 1: the seal, the phase as it went, and its numbers; [closure] is what archiving will write. */
    data class Recap(
        val phase: Phase,
        val closure: PhaseClosure,
        val trajectory: PhaseProjection,
    ) : MilestoneState

    /** Step 2: what follows [recap]'s phase. */
    data class NextPhase(
        val recap: Recap,
        val selected: NextPhaseChoice,
    ) : MilestoneState {
        val completed: Phase get() = recap.phase
    }
}

/** What can follow a completed phase. [LATER] closes it and keeps eating at expenditure, without a phase. */
enum class NextPhaseChoice(
    val strategy: PhaseStrategy?,
) {
    MAINTENANCE(PhaseStrategy.DYNAMIC_MAINTENANCE),
    LEAN_BULK(PhaseStrategy.LEAN_BULK),
    CUT(PhaseStrategy.INVERSE_CUT),
    LATER(null),
    ;

    companion object {
        /** The choices after a phase of [kind], the recommended one first. */
        fun after(kind: PhaseKind): List<NextPhaseChoice> =
            when (kind) {
                PhaseKind.CUT -> listOf(MAINTENANCE, LEAN_BULK, LATER)
                PhaseKind.BULK -> listOf(MAINTENANCE, CUT, LATER)
                PhaseKind.MAINTAIN -> listOf(CUT, LEAN_BULK, LATER)
            }
    }
}

/**
 * The active phase as the heroes show it. Weeks are 1-based weeks of the phase proper (diet
 * breaks not counted); [Cutting.changeKg] and [Bulking.changeKg] are signed changes since the start.
 */
@Immutable
sealed interface PhaseHeroState {
    data object NoPhase : PhaseHeroState

    data class Cutting(
        val phase: Phase,
        val week: Int,
        val totalWeeks: Int?,
        val changeKg: Double?,
        val goalChangeKg: Double?,
        val ratePct: Double,
    ) : PhaseHeroState

    data class OnBreak(
        val phase: Phase,
        val dietBreak: DietBreak,
        val day: Int,
        val totalDays: Int,
    ) : PhaseHeroState {
        val resumeDate: LocalDate get() = dietBreak.plannedEndDate
    }

    data class Maintaining(
        val phase: Phase,
        val week: Int,
        val band: MaintenanceBand?,
        val trendKg: Double?,
    ) : PhaseHeroState {
        val insideBand: Boolean? get() = trendKg?.let { weight -> band?.let { weight in it } }
    }

    data class Bulking(
        val phase: Phase,
        val week: Int,
        val totalWeeks: Int?,
        val changeKg: Double?,
        val ceilingKg: Double?,
        val ratePct: Double,
    ) : PhaseHeroState
}

/** The active phase's calendar weeks for `PhaseTimeline`: 0-based, diet-break weeks included. */
@Immutable
data class PhaseTimelineModel(
    val totalWeeks: Int,
    val currentWeek: Int,
    val dietBreakWeeks: ImmutableSet<Int>,
    val next: PhaseStrategy?,
)
