package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.InverseCutPreset
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhasePresets
import dev.antomanc.kateki.core.model.PhaseProjection
import dev.antomanc.kateki.core.model.PhaseSetup
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.core.model.TrajectoryStart
import java.time.LocalDate
import kotlin.math.roundToInt

/** How a cut's end is set: by a target weight, or by a number of weeks. */
enum class CutGoal { TARGET_WEIGHT, DURATION }

/**
 * What Phase Setup's second step edits, before it becomes a [PhaseSetup]. [targetWeightKg] is the
 * cut's target, dynamic maintenance's anchor or the bulk's optional ceiling. [preset] is null once
 * the inverse cut's rates are customised.
 */
@Immutable
data class PhaseSetupDraft(
    val strategy: PhaseStrategy,
    val startWeightKg: Double,
    val goal: CutGoal = CutGoal.TARGET_WEIGHT,
    val targetWeightKg: Double? = null,
    val weeks: Int = DEFAULT_CUT_WEEKS,
    val preset: InverseCutPreset? = PhasePresets.DEFAULT_INVERSE_CUT,
    val startRatePct: Double = PhasePresets.DEFAULT_INVERSE_CUT.startRatePct,
    val endRatePct: Double = PhasePresets.DEFAULT_INVERSE_CUT.endRatePct,
    val bandPct: Double = PhasePresets.DEFAULT_MAINTENANCE_BAND_PCT,
    val experience: TrainingExperience? = null,
    val breakEveryWeeks: Int? = null,
) {
    val kind: PhaseKind get() = strategy.kind

    /** A cut aims below today's weight, a ceiling sits above it; everything else is always valid. */
    val isValid: Boolean
        get() {
            val target = targetWeightKg
            return when {
                kind == PhaseKind.CUT && goal == CutGoal.TARGET_WEIGHT -> target != null && target < startWeightKg
                kind == PhaseKind.BULK && target != null -> target > startWeightKg
                kind == PhaseKind.MAINTAIN -> target != null
                else -> true
            }
        }

    /** The draft with an inverse cut's [preset] and its rates. */
    fun withPreset(preset: InverseCutPreset): PhaseSetupDraft =
        copy(preset = preset, startRatePct = preset.startRatePct, endRatePct = preset.endRatePct)

    /** A lean bulk's rate follows [experience]. */
    fun withExperience(experience: TrainingExperience): PhaseSetupDraft =
        if (strategy == PhaseStrategy.LEAN_BULK) {
            copy(experience = experience, startRatePct = PhasePresets.leanBulkRatePct(experience))
        } else {
            copy(experience = experience)
        }

    fun toSetup(startTdeeKcal: Int?): PhaseSetup {
        val cut = kind == PhaseKind.CUT
        val byWeeks = cut && goal == CutGoal.DURATION
        return PhaseSetup(
            strategy = strategy,
            startWeightKg = startWeightKg,
            targetWeightKg = if (byWeeks) null else targetWeightKg,
            plannedWeeks = if (byWeeks || strategy == PhaseStrategy.MINI_CUT) weeks else null,
            startRatePct = startRatePct.takeIf { kind != PhaseKind.MAINTAIN },
            endRatePct = endRatePct.takeIf { strategy == PhaseStrategy.INVERSE_CUT },
            bandPct = bandPct,
            experience = experience,
            scheduledBreakEveryWeeks = breakEveryWeeks.takeIf { cut },
            scheduledBreakWeeks = breakEveryWeeks?.let { SCHEDULED_BREAK_WEEKS }.takeIf { cut },
            startTdeeKcal = startTdeeKcal,
        )
    }

    /** The phase this draft starts on [startDate]. */
    fun toPhase(
        id: String,
        startDate: LocalDate,
        startTdeeKcal: Int?,
    ): Phase = toSetup(startTdeeKcal).toPhase(id, startDate)

    companion object {
        const val DEFAULT_CUT_WEEKS = 12
        const val SCHEDULED_BREAK_WEEKS = 1
        val BREAK_EVERY_WEEKS = listOf(6, 8)

        /** Cuts longer than this offer a scheduled diet break. */
        const val BREAK_OFFER_WEEKS = 8
        val CUT_WEEKS_RANGE = 4..30
        private const val INVERSE_CUT_LOSS = 0.92
        private const val LINEAR_CUT_LOSS = 0.95
        private const val KG_STEP = 2.0

        /** A fresh draft of [strategy] from today's weight, with its defaults. */
        fun defaults(
            strategy: PhaseStrategy,
            weightKg: Double,
            profile: BodyProfile,
        ): PhaseSetupDraft {
            val base = PhaseSetupDraft(strategy, weightKg, experience = profile.experience)
            return when (strategy) {
                PhaseStrategy.INVERSE_CUT -> {
                    base.copy(targetWeightKg = halfKg(weightKg * INVERSE_CUT_LOSS))
                }

                PhaseStrategy.LINEAR_CUT -> {
                    val rate = PhasePresets.DEFAULT_LINEAR_CUT_RATE_PCT
                    base.copy(targetWeightKg = halfKg(weightKg * LINEAR_CUT_LOSS), startRatePct = rate, endRatePct = rate)
                }

                PhaseStrategy.MINI_CUT -> {
                    val rate = PhasePresets.DEFAULT_MINI_CUT_RATE_PCT
                    base.copy(goal = CutGoal.DURATION, weeks = PhasePresets.DEFAULT_MINI_CUT_WEEKS, startRatePct = rate, endRatePct = rate)
                }

                PhaseStrategy.DYNAMIC_MAINTENANCE -> {
                    base.copy(targetWeightKg = (weightKg * TENTHS).roundToInt() / TENTHS, startRatePct = 0.0, endRatePct = 0.0)
                }

                PhaseStrategy.LEAN_BULK -> {
                    val rate = PhasePresets.leanBulkRatePct(profile.experience)
                    base.copy(startRatePct = rate, endRatePct = rate)
                }

                PhaseStrategy.MODERATE_BULK -> {
                    val rate = PhasePresets.MODERATE_BULK_RATE_PCT
                    base.copy(startRatePct = rate, endRatePct = rate)
                }
            }
        }

        private const val TENTHS = 10.0

        private fun halfKg(kg: Double): Double = (kg * KG_STEP).roundToInt() / KG_STEP
    }
}

/** The draft projected week by week from [start], for the preview chart. */
internal fun PhaseSetupDraft.project(start: TrajectoryStart): PhaseProjection =
    PhaseEngine.projectTrajectory(toPhase(PREVIEW_ID, start.date, start.tdeeKcal), start.copy(weightKg = startWeightKg))

private const val PREVIEW_ID = "preview"

/** Phase Setup's `CONSIGLIATO`: maintenance after a cut, else the inverse cut. */
internal fun recommendedStrategy(
    active: Phase?,
    history: List<Phase>,
): PhaseStrategy {
    val last = active ?: history.firstOrNull()
    return if (last?.kind == PhaseKind.CUT) PhaseStrategy.DYNAMIC_MAINTENANCE else PhaseStrategy.INVERSE_CUT
}
