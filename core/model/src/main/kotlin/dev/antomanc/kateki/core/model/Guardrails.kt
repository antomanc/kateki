package dev.antomanc.kateki.core.model

import java.time.LocalDate
import kotlin.math.roundToInt

/** How loud a guardrail is: a quiet note, a `MarginNote` with an action, or a hard limit. */
enum class GuardrailLevel { INFO, ADVISORY, LIMIT }

enum class GuardrailKind {
    CUT_DURATION,
    CUMULATIVE_LOSS,
    METABOLIC_ADAPTATION,
    LOW_ENERGY_BMR,
    LOW_FAT,
    BIOFEEDBACK_FATIGUE,
    CYCLE_SIGNAL,
    BULK_RATE_HIGH,
    BULK_CEILING_REACHED,
    SCHEDULED_DIET_BREAK,
    GOAL_BMI_LOW,
}

/** What a guardrail proposes. */
enum class GuardrailAction { START_DIET_BREAK, TRANSITION_MAINTENANCE, SLOW_BULK_RATE, RAISE_FAT, SWITCH_MANUAL, ACKNOWLEDGE }

/** The unit of [GuardrailMetrics.observed] and [GuardrailMetrics.threshold]. */
enum class GuardrailUnit { WEEKS, PERCENT, KCAL, G_PER_KG, PERCENT_PER_WEEK, KG, BMI, SIGNALS }

/**
 * The person's own numbers behind a guardrail, for its `Perché?` sheet: what was [observed]
 * against which [threshold]; [detail] adds a second figure where one helps (kcal beyond the
 * expected drop, the critical signals of the week before).
 */
data class GuardrailMetrics(
    val observed: Double,
    val threshold: Double,
    val unit: GuardrailUnit,
    val detail: Double? = null,
)

/**
 * One triggered guardrail. Pure data: the UI words it in each language. [stage] raises the
 * [severity] within a level (16 weeks of cutting is louder than 12), so an acknowledged one
 * comes back when it worsens.
 */
data class Guardrail(
    val kind: GuardrailKind,
    val level: GuardrailLevel,
    val primaryAction: GuardrailAction?,
    val metrics: GuardrailMetrics,
    val sourceCitation: String,
    val stage: Int = 0,
) {
    /** The key under which `Ho capito` is remembered in [PlanSettings.dismissedGuardrails]. */
    val key: String get() = kind.name

    val severity: Int get() = (level.ordinal + 1) * SEVERITY_PER_LEVEL + stage

    fun snapshot(): GuardrailSnapshot = GuardrailSnapshot(kind, level)

    private companion object {
        const val SEVERITY_PER_LEVEL = 10
    }
}

/**
 * The guardrails in force, after dismissals. [totalChecks] is how many checks apply to the phase
 * ([checked]); [checksPassed] those that found nothing, dismissed or not.
 */
data class GuardrailReport(
    val active: List<Guardrail>,
    val checksPassed: Int,
    val totalChecks: Int,
    val allClear: Boolean,
    val checked: List<GuardrailKind> = emptyList(),
) {
    val highestLevel: GuardrailLevel? get() = active.maxOfOrNull { it.level }

    companion object {
        val CLEAR = GuardrailReport(emptyList(), 0, 0, allClear = true)
    }
}

/** What the guardrails look at. [recentRatePct] is the trend's weekly change over two weeks (positive when gaining). */
data class GuardrailInputs(
    val today: LocalDate,
    val phase: Phase?,
    val profile: BodyProfile,
    val targets: Targets,
    val trendWeightKg: Double?,
    val estimatedTdeeKcal: Int? = null,
    val recentRatePct: Double? = null,
    val checkInLogs: List<WeeklyCheckInLog> = emptyList(),
    val dismissed: Map<String, Int> = emptyMap(),
)

/** The science-based collaborative guardrails of SPEC §3.4, in three levels. */
object Guardrails {
    fun evaluate(inputs: GuardrailInputs): GuardrailReport {
        val checked = checkedKinds(inputs)
        val found =
            checked.mapNotNull { kind ->
                when (kind) {
                    GuardrailKind.CUT_DURATION -> CutRules.duration(inputs)
                    GuardrailKind.CUMULATIVE_LOSS -> CutRules.cumulativeLoss(inputs)
                    GuardrailKind.METABOLIC_ADAPTATION -> CutRules.adaptation(inputs)
                    GuardrailKind.SCHEDULED_DIET_BREAK -> CutRules.scheduledBreak(inputs)
                    GuardrailKind.GOAL_BMI_LOW -> CutRules.lowBmiTarget(inputs)
                    GuardrailKind.LOW_ENERGY_BMR -> BodyRules.energy(inputs)
                    GuardrailKind.LOW_FAT -> BodyRules.fat(inputs)
                    GuardrailKind.BIOFEEDBACK_FATIGUE -> BodyRules.fatigue(inputs)
                    GuardrailKind.CYCLE_SIGNAL -> BodyRules.cycle(inputs)
                    GuardrailKind.BULK_RATE_HIGH -> BodyRules.bulkRate(inputs)
                    GuardrailKind.BULK_CEILING_REACHED -> BodyRules.bulkCeiling(inputs)
                }
            }
        val active = found.filter { isVisible(it, inputs.dismissed) }.sortedByDescending { it.severity }
        return GuardrailReport(
            active = active,
            checksPassed = checked.size - found.size,
            totalChecks = checked.size,
            allClear = active.isEmpty(),
            checked = checked,
        )
    }

    /** A limit always shows; anything else stays quiet once dismissed until its severity rises. */
    fun isVisible(
        guardrail: Guardrail,
        dismissed: Map<String, Int>,
    ): Boolean {
        if (guardrail.level == GuardrailLevel.LIMIT) return true
        val silenced = dismissed[guardrail.key] ?: return true
        return guardrail.severity > silenced
    }

    /** The checks that apply to the phase: the five objective ones on a cut, the bulk's on a bulk, plus energy, fat and signals. */
    private fun checkedKinds(inputs: GuardrailInputs): List<GuardrailKind> {
        val phase = inputs.phase
        val cycleAsked = inputs.profile.sex == Sex.FEMALE || inputs.checkInLogs.any { it.biofeedback.cycle != null }
        return buildList {
            if (phase?.kind == PhaseKind.CUT) {
                add(GuardrailKind.CUT_DURATION)
                add(GuardrailKind.CUMULATIVE_LOSS)
                add(GuardrailKind.METABOLIC_ADAPTATION)
                if (phase.scheduledBreakEveryWeeks != null) add(GuardrailKind.SCHEDULED_DIET_BREAK)
            }
            if (phase?.kind == PhaseKind.BULK) {
                add(GuardrailKind.BULK_RATE_HIGH)
                if (phase.targetWeightKg != null) add(GuardrailKind.BULK_CEILING_REACHED)
            }
            add(GuardrailKind.LOW_ENERGY_BMR)
            add(GuardrailKind.LOW_FAT)
            if (phase?.kind != PhaseKind.BULK && phase?.targetWeightKg != null && inputs.profile.heightCm != null) {
                add(GuardrailKind.GOAL_BMI_LOW)
            }
            if (inputs.checkInLogs.isNotEmpty()) add(GuardrailKind.BIOFEEDBACK_FATIGUE)
            if (cycleAsked && inputs.checkInLogs.isNotEmpty()) add(GuardrailKind.CYCLE_SIGNAL)
        }
    }
}

/** The cut's own checks: duration, total loss, adaptation, scheduled breaks and the target's BMI. */
internal object CutRules {
    const val DURATION_INFO_WEEKS = 10.0
    const val DURATION_ADVISORY_WEEKS = 12.0
    const val DURATION_STRONG_WEEKS = 16.0
    const val CUMULATIVE_LOSS_PCT = 10.0
    const val ADAPTATION_PCT = 12.0

    /** Expenditure expected to fall with weight alone, per kg lost. */
    const val EXPECTED_TDEE_DROP_PER_KG = 15.0
    private const val PERCENT = 100.0

    fun duration(inputs: GuardrailInputs): Guardrail? {
        val phase = inputs.phase ?: return null
        val weeks = phase.continuousCutWeeks(inputs.today)
        val source = "Helms et al. 2014; Byrne et al. 2018 (MATADOR); Peos et al. 2019"
        return when {
            weeks >= DURATION_STRONG_WEEKS -> {
                guardrail(GuardrailKind.CUT_DURATION, GuardrailLevel.ADVISORY, GuardrailAction.TRANSITION_MAINTENANCE, source, 1)
                    .with(weeks, DURATION_STRONG_WEEKS, GuardrailUnit.WEEKS)
            }

            weeks >= DURATION_ADVISORY_WEEKS -> {
                guardrail(GuardrailKind.CUT_DURATION, GuardrailLevel.ADVISORY, GuardrailAction.START_DIET_BREAK, source)
                    .with(weeks, DURATION_ADVISORY_WEEKS, GuardrailUnit.WEEKS)
            }

            weeks >= DURATION_INFO_WEEKS -> {
                guardrail(GuardrailKind.CUT_DURATION, GuardrailLevel.INFO, GuardrailAction.ACKNOWLEDGE, source)
                    .with(weeks, DURATION_INFO_WEEKS, GuardrailUnit.WEEKS)
            }

            else -> {
                null
            }
        }
    }

    fun cumulativeLoss(inputs: GuardrailInputs): Guardrail? {
        val start = inputs.phase?.startWeightKg?.takeIf { it > 0 } ?: return null
        val weight = inputs.trendWeightKg ?: return null
        val lossPct = (start - weight) / start * PERCENT
        if (lossPct < CUMULATIVE_LOSS_PCT) return null
        return guardrail(
            GuardrailKind.CUMULATIVE_LOSS,
            GuardrailLevel.ADVISORY,
            GuardrailAction.TRANSITION_MAINTENANCE,
            "Helms et al. 2014; Trexler et al. 2014",
        ).with(lossPct, CUMULATIVE_LOSS_PCT, GuardrailUnit.PERCENT, start - weight)
    }

    /** Expenditure fell more than 12 % of the start beyond what the lost weight explains. */
    fun adaptation(inputs: GuardrailInputs): Guardrail? {
        val phase = inputs.phase ?: return null
        val startTdee = phase.startTdeeKcal?.takeIf { it > 0 } ?: return null
        val tdee = inputs.estimatedTdeeKcal ?: return null
        val lostKg = ((phase.startWeightKg ?: return null) - (inputs.trendWeightKg ?: return null)).coerceAtLeast(0.0)
        val beyondKcal = (startTdee - tdee) - EXPECTED_TDEE_DROP_PER_KG * lostKg
        val pct = beyondKcal / startTdee * PERCENT
        if (pct <= ADAPTATION_PCT) return null
        return guardrail(
            GuardrailKind.METABOLIC_ADAPTATION,
            GuardrailLevel.ADVISORY,
            GuardrailAction.START_DIET_BREAK,
            "Trexler et al. 2014; Rosenbaum & Leibel 2010",
        ).with(pct, ADAPTATION_PCT, GuardrailUnit.PERCENT, beyondKcal)
    }

    fun scheduledBreak(inputs: GuardrailInputs): Guardrail? {
        val phase = inputs.phase ?: return null
        val every = phase.scheduledBreakEveryWeeks ?: return null
        val weeks = phase.continuousCutWeeks(inputs.today)
        if (weeks < every) return null
        return guardrail(
            GuardrailKind.SCHEDULED_DIET_BREAK,
            GuardrailLevel.ADVISORY,
            GuardrailAction.START_DIET_BREAK,
            "Byrne et al. 2018 (MATADOR); Peos et al. 2021 (ICECAP)",
        ).with(weeks, every.toDouble(), GuardrailUnit.WEEKS)
    }

    fun lowBmiTarget(inputs: GuardrailInputs): Guardrail? {
        val target = inputs.phase?.targetWeightKg ?: return null
        val height = inputs.profile.heightCm ?: return null
        val bmi = EnergyMath.bmi(target, height)
        if (bmi >= EnergyMath.MIN_HEALTHY_BMI) return null
        return guardrail(GuardrailKind.GOAL_BMI_LOW, GuardrailLevel.ADVISORY, GuardrailAction.ACKNOWLEDGE, "WHO BMI classification")
            .with(bmi, EnergyMath.MIN_HEALTHY_BMI, GuardrailUnit.BMI)
    }
}

/** Checks for every phase: energy, fat, the weekly signals, and the bulk's rate and ceiling. */
internal object BodyRules {
    /** An inverse cut may sit under resting energy for its first weeks with only a note. */
    const val INVERSE_UNDER_BMR_WEEKS = 4.0
    const val FATIGUE_SIGNALS = 2
    const val FATIGUE_WEEKS = 2

    /** Check-ins older than this no longer speak for how the person feels. */
    const val RECENT_LOG_DAYS = 21L
    private const val REDS = "IOC REDs consensus 2023 (Mountjoy et al.)"
    private const val KCAL_PER_G_FAT = 9.0
    private const val PERCENT = 100.0

    fun energy(inputs: GuardrailInputs): Guardrail? {
        val kcal = inputs.targets.kcal
        val floor = EnergyMath.hardFloorKcal(inputs.profile, inputs.trendWeightKg)
        if (kcal <= floor) {
            return guardrail(GuardrailKind.LOW_ENERGY_BMR, GuardrailLevel.LIMIT, GuardrailAction.SWITCH_MANUAL, REDS)
                .with(kcal.toDouble(), floor.toDouble(), GuardrailUnit.KCAL)
        }
        val phase = inputs.phase?.takeIf { it.kind == PhaseKind.CUT } ?: return null
        val bmr = EnergyMath.bmr(inputs.profile, inputs.trendWeightKg, inputs.today.year)?.roundToInt() ?: return null
        if (kcal >= bmr) return null
        val early = phase.strategy == PhaseStrategy.INVERSE_CUT && phase.effectiveActiveWeeks(inputs.today) <= INVERSE_UNDER_BMR_WEEKS
        val level = if (early) GuardrailLevel.INFO else GuardrailLevel.ADVISORY
        val action = if (early) GuardrailAction.ACKNOWLEDGE else GuardrailAction.START_DIET_BREAK
        return guardrail(GuardrailKind.LOW_ENERGY_BMR, level, action, REDS).with(kcal.toDouble(), bmr.toDouble(), GuardrailUnit.KCAL)
    }

    fun fat(inputs: GuardrailInputs): Guardrail? {
        val fat = inputs.targets.fat
        val weight = inputs.trendWeightKg
        val source = "Whittaker & Wu 2021"
        val perKg = weight?.let { fat / it } ?: 0.0
        if (weight != null && fat < (MacroPlanner.FAT_HARD_FLOOR_G_PER_KG * weight).roundToInt()) {
            return guardrail(GuardrailKind.LOW_FAT, GuardrailLevel.LIMIT, GuardrailAction.RAISE_FAT, source)
                .with(perKg, MacroPlanner.FAT_HARD_FLOOR_G_PER_KG, GuardrailUnit.G_PER_KG)
        }
        if (weight != null && fat < (MacroPlanner.FAT_FLOOR_G_PER_KG * weight).roundToInt()) {
            return guardrail(GuardrailKind.LOW_FAT, GuardrailLevel.ADVISORY, GuardrailAction.RAISE_FAT, source)
                .with(perKg, MacroPlanner.FAT_FLOOR_G_PER_KG, GuardrailUnit.G_PER_KG)
        }
        val kcal = inputs.targets.kcal
        if (kcal <= 0 || fat >= (kcal * MacroPlanner.FAT_MIN_SHARE / KCAL_PER_G_FAT).roundToInt()) return null
        return guardrail(GuardrailKind.LOW_FAT, GuardrailLevel.ADVISORY, GuardrailAction.RAISE_FAT, source)
            .with(fat * KCAL_PER_G_FAT / kcal * PERCENT, MacroPlanner.FAT_MIN_SHARE * PERCENT, GuardrailUnit.PERCENT)
    }

    /** Two or more critical signals in each of the last two check-ins. */
    fun fatigue(inputs: GuardrailInputs): Guardrail? {
        val latest = recentLogs(inputs).take(FATIGUE_WEEKS)
        if (latest.size < FATIGUE_WEEKS || latest.any { it.biofeedback.criticalCount < FATIGUE_SIGNALS }) return null
        return guardrail(GuardrailKind.BIOFEEDBACK_FATIGUE, GuardrailLevel.ADVISORY, breakOrNote(inputs), REDS).with(
            latest[0].biofeedback.criticalCount.toDouble(),
            FATIGUE_SIGNALS.toDouble(),
            GuardrailUnit.SIGNALS,
            latest[1].biofeedback.criticalCount.toDouble(),
        )
    }

    /** An irregular or absent cycle in the latest check-in. */
    fun cycle(inputs: GuardrailInputs): Guardrail? {
        val latest = recentLogs(inputs).firstOrNull() ?: return null
        if (!latest.biofeedback.hasCycleFlag) return null
        return guardrail(GuardrailKind.CYCLE_SIGNAL, GuardrailLevel.ADVISORY, breakOrNote(inputs), REDS)
            .with(1.0, 1.0, GuardrailUnit.SIGNALS)
    }

    fun bulkRate(inputs: GuardrailInputs): Guardrail? {
        val rate = inputs.recentRatePct ?: return null
        val threshold = PhasePresets.bulkWarningRatePct(inputs.profile.experience)
        if (rate <= threshold) return null
        return guardrail(GuardrailKind.BULK_RATE_HIGH, GuardrailLevel.ADVISORY, GuardrailAction.SLOW_BULK_RATE, "Helms et al. 2023")
            .with(rate, threshold, GuardrailUnit.PERCENT_PER_WEEK)
    }

    fun bulkCeiling(inputs: GuardrailInputs): Guardrail? {
        val ceiling = inputs.phase?.targetWeightKg ?: return null
        val weight = inputs.trendWeightKg ?: return null
        if (weight < ceiling) return null
        return guardrail(
            GuardrailKind.BULK_CEILING_REACHED,
            GuardrailLevel.ADVISORY,
            GuardrailAction.TRANSITION_MAINTENANCE,
            "Helms et al. 2023",
        ).with(weight, ceiling, GuardrailUnit.KG)
    }

    private fun recentLogs(inputs: GuardrailInputs): List<WeeklyCheckInLog> {
        val since = inputs.today.minusDays(RECENT_LOG_DAYS)
        return inputs.checkInLogs.filter { !it.date.isBefore(since) && !it.date.isAfter(inputs.today) }.sortedByDescending { it.date }
    }

    private fun breakOrNote(inputs: GuardrailInputs): GuardrailAction =
        if (inputs.phase?.kind == PhaseKind.CUT) GuardrailAction.START_DIET_BREAK else GuardrailAction.ACKNOWLEDGE
}

/** A guardrail still missing its numbers; [with] completes it. */
internal class PendingGuardrail(
    private val kind: GuardrailKind,
    private val level: GuardrailLevel,
    private val action: GuardrailAction?,
    private val source: String,
    private val stage: Int,
) {
    fun with(
        observed: Double,
        threshold: Double,
        unit: GuardrailUnit,
        detail: Double? = null,
    ): Guardrail = Guardrail(kind, level, action, GuardrailMetrics(observed, threshold, unit, detail), source, stage)
}

internal fun guardrail(
    kind: GuardrailKind,
    level: GuardrailLevel,
    action: GuardrailAction?,
    source: String,
    stage: Int = 0,
): PendingGuardrail = PendingGuardrail(kind, level, action, source, stage)
