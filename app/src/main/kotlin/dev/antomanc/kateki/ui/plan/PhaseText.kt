package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.CheckInAlternative
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.InverseCutPreset
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.shared.badgeRes
import dev.antomanc.kateki.ui.shared.nameRes
import kotlin.math.abs

@Composable
internal fun phaseName(strategy: PhaseStrategy): String = stringResource(strategy.nameRes())

@Composable
internal fun phaseBadge(strategy: PhaseStrategy): String = stringResource(strategy.badgeRes())

/** One line on what the strategy does, for Phase Setup's first step. */
@Composable
internal fun phaseDescription(strategy: PhaseStrategy): String =
    stringResource(
        when (strategy) {
            PhaseStrategy.INVERSE_CUT -> R.string.phase_inverse_cut_body
            PhaseStrategy.LINEAR_CUT -> R.string.phase_linear_cut_body
            PhaseStrategy.MINI_CUT -> R.string.phase_mini_cut_body
            PhaseStrategy.DYNAMIC_MAINTENANCE -> R.string.phase_dynamic_maintenance_body
            PhaseStrategy.LEAN_BULK -> R.string.phase_lean_bulk_body
            PhaseStrategy.MODERATE_BULK -> R.string.phase_moderate_bulk_body
        },
    )

/** The kind's short word for the macro badge (`AUTO · CUT`). */
@Composable
internal fun kindBadge(kind: PhaseKind): String =
    stringResource(
        when (kind) {
            PhaseKind.CUT -> R.string.phase_kind_cut
            PhaseKind.MAINTAIN -> R.string.phase_kind_maintain
            PhaseKind.BULK -> R.string.phase_kind_bulk
        },
    )

@Composable
internal fun presetLabel(preset: InverseCutPreset): String =
    stringResource(
        when (preset) {
            InverseCutPreset.GENTLE -> R.string.setup_preset_gentle
            InverseCutPreset.BALANCED -> R.string.setup_preset_balanced
            InverseCutPreset.DECISIVE -> R.string.setup_preset_decisive
        },
    )

@Composable
internal fun experienceLabel(experience: TrainingExperience): String =
    stringResource(
        when (experience) {
            TrainingExperience.BEGINNER -> R.string.experience_beginner
            TrainingExperience.INTERMEDIATE -> R.string.experience_intermediate
            TrainingExperience.ADVANCED -> R.string.experience_advanced
        },
    )

@Composable
internal fun signalLabel(level: SignalLevel): String =
    stringResource(
        when (level) {
            SignalLevel.GOOD -> R.string.signal_good
            SignalLevel.MODERATE -> R.string.signal_moderate
            SignalLevel.LOW -> R.string.signal_low
        },
    )

@Composable
internal fun cycleLabel(status: CycleStatus): String =
    stringResource(
        when (status) {
            CycleStatus.REGULAR -> R.string.cycle_regular
            CycleStatus.IRREGULAR -> R.string.cycle_irregular
            CycleStatus.ABSENT -> R.string.cycle_absent
        },
    )

@Composable
internal fun nextPhaseLabel(choice: NextPhaseChoice): String =
    when (choice) {
        NextPhaseChoice.LATER -> stringResource(R.string.milestone_next_later)
        else -> phaseName(choice.strategy ?: PhaseStrategy.DYNAMIC_MAINTENANCE)
    }

/** What the check-in's primary button says for [choice]. */
@Composable
internal fun choiceAction(choice: CheckInChoice): String =
    when (choice) {
        CheckInChoice.Apply -> {
            stringResource(R.string.checkin_apply)
        }

        is CheckInChoice.Alternative -> {
            stringResource(
                when (choice.alternative) {
                    is CheckInAlternative.StartDietBreak -> R.string.diet_break_start
                    is CheckInAlternative.RecordInformalBreak -> R.string.checkin_record_break
                    is CheckInAlternative.ExtendDietBreak -> R.string.diet_break_extend
                    is CheckInAlternative.ResumeCut -> R.string.diet_break_resume
                    is CheckInAlternative.TransitionToMaintenance -> R.string.checkin_to_maintenance
                    is CheckInAlternative.SlowBulk -> R.string.checkin_slow_bulk
                },
            )
        }
    }

/** An alternative under `Oppure`, in a line with its numbers. */
@Composable
internal fun alternativeLine(
    alternative: CheckInAlternative,
    formats: Formats,
): String =
    when (alternative) {
        is CheckInAlternative.StartDietBreak -> {
            stringResource(
                R.string.checkin_alt_break,
                pluralStringResource(R.plurals.weeks, alternative.weeks, alternative.weeks),
                formats.integer(alternative.targets.kcal),
            )
        }

        is CheckInAlternative.RecordInformalBreak -> {
            stringResource(
                R.string.checkin_alt_informal_break,
                pluralStringResource(R.plurals.days, alternative.days, alternative.days),
                formats.integer(alternative.targets.kcal),
            )
        }

        is CheckInAlternative.ExtendDietBreak -> {
            stringResource(R.string.checkin_alt_extend, pluralStringResource(R.plurals.weeks, alternative.weeks, alternative.weeks))
        }

        is CheckInAlternative.ResumeCut -> {
            stringResource(R.string.checkin_alt_resume, formats.integer(alternative.targets.kcal))
        }

        is CheckInAlternative.TransitionToMaintenance -> {
            stringResource(R.string.checkin_alt_maintenance, formats.integer(alternative.targets.kcal))
        }

        is CheckInAlternative.SlowBulk -> {
            stringResource(
                R.string.checkin_alt_slow_bulk,
                formats.decimal2(alternative.newRatePct),
                formats.integer(alternative.targets.kcal),
            )
        }
    }

/** A signed kcal change: "+120", "−80", "0". */
internal fun signedKcal(
    delta: Int,
    formats: Formats,
): String =
    when {
        delta > 0 -> "+" + formats.integer(delta)
        delta < 0 -> "−" + formats.integer(abs(delta))
        else -> formats.integer(0)
    }

/** A signed weight change with two decimals: "−0,42". */
internal fun signedKg(
    kg: Double,
    formats: Formats,
): String = if (kg < 0) "−" + formats.decimal2(abs(kg)) else "+" + formats.decimal2(kg)
