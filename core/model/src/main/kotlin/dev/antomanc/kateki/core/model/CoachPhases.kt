package dev.antomanc.kateki.core.model

import dev.antomanc.kateki.core.model.CoachFormat.metric
import dev.antomanc.kateki.core.model.CoachFormat.one
import dev.antomanc.kateki.core.model.CoachFormat.twoDigits
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** The coach export's phase sections: the active phase, guardrails, check-ins and past phases. */
internal object CoachPhases {
    const val CHECK_INS = 4
    const val PAST_PHASES = 5
    private const val PERCENT = 100.0
    private const val DAYS_IN_WEEK = 7.0

    /** Training experience and body fat, when set, for the person's facts line. */
    fun profileFacts(profile: BodyProfile): List<String> =
        listOfNotNull(
            profile.experience?.let { "training experience ${it.name.lowercase()}" },
            profile.bodyFatPct?.let { "body fat about ${one(it)} %" },
        )

    /** The active phase's lines under `## Person`. */
    fun activePhase(
        phase: Phase,
        trendKg: Double?,
        today: LocalDate,
    ): List<String> =
        buildList {
            val week = phase.effectiveActiveWeeks(today).toInt() + 1
            val planned = phase.plannedWeeks?.let { " of ~$it" }.orEmpty()
            val progress = (PhaseEngine.progress(phase, trendKg, today) * PERCENT).roundToInt()
            add("- Phase: ${phase.kind.label()} (${phase.strategy.label()}) since ${phase.startDate}, week $week$planned, $progress % done")
            add("- ${pace(phase, trendKg, today)}")
            phase.activeDietBreakOn(today)?.let { dietBreak ->
                add(
                    "- On a diet break: day ${dietBreak.actualDays(today)} of ${dietBreak.plannedDays}, " +
                        "at expenditure (cut average was ${dietBreak.preBreakKcal} kcal)",
                )
            }
            if (phase.kind == PhaseKind.CUT) {
                add(
                    "- Effective cut weeks ${one(phase.effectiveActiveWeeks(today))}, " +
                        "${one(phase.continuousCutWeeks(today))} since the last break, ${phase.dietBreaks.size} diet breaks so far",
                )
            }
        }

    fun StringBuilder.guardrails(report: GuardrailReport?) {
        val active = report?.active?.takeIf { it.isNotEmpty() } ?: return
        section("Guardrails")
        active.forEach { guardrail ->
            val action = guardrail.primaryAction?.let { ", suggests ${it.label()}" }.orEmpty()
            val metrics = guardrail.metrics
            appendLine(
                "- ${guardrail.level.name.lowercase()}: ${guardrail.kind.label()}, ${metric(metrics.observed)} against " +
                    "${metric(metrics.threshold)} ${metrics.unit.label()}$action (${guardrail.sourceCitation})",
            )
        }
    }

    fun StringBuilder.checkIns(logs: List<WeeklyCheckInLog>) {
        if (logs.isEmpty()) return
        section("Weekly check-ins & biofeedback")
        logs.sortedByDescending { it.date }.take(CHECK_INS).forEach { log ->
            val trend = log.trendWeightKg?.let { ", trend ${one(it)} kg" }.orEmpty()
            val tdee = log.estimatedTdeeKcal?.let { ", expenditure $it kcal" }.orEmpty()
            val signals =
                log.biofeedback
                    .describe()
                    ?.let { "; $it" }
                    .orEmpty()
            appendLine(
                "- ${log.date}: ${log.decision.label()}, ${log.previousKcal} → ${log.appliedKcal} kcal " +
                    "(P ${log.appliedProteinG} / C ${log.appliedCarbsG} / F ${log.appliedFatG} g)$trend$tdee$signals",
            )
        }
    }

    fun StringBuilder.pastPhases(phases: List<Phase>) {
        val closed = phases.filter { it.endDate != null }.sortedByDescending { it.endDate }.take(PAST_PHASES)
        if (closed.isEmpty()) return
        section("Past phases")
        closed.forEach { phase ->
            val end = phase.endDate ?: return@forEach
            val weeks = one(ChronoUnit.DAYS.between(phase.startDate, end) / DAYS_IN_WEEK)
            val startKg = phase.startWeightKg
            val endKg = phase.endWeightKg
            val weights = if (startKg != null && endKg != null) ", ${one(startKg)} → ${one(endKg)} kg" else ""
            val reason = phase.closeReason?.let { ", ${it.name.lowercase().replace('_', ' ')}" }.orEmpty()
            val adherence = phase.avgAdherencePct?.let { ", adherence $it %" }.orEmpty()
            appendLine(
                "- ${phase.strategy.label()} ${phase.startDate} to $end: $weeks weeks$weights, " +
                    "${phase.dietBreaks.size} diet breaks$adherence$reason",
            )
        }
    }

    private fun pace(
        phase: Phase,
        trendKg: Double?,
        today: LocalDate,
    ): String {
        val target = phase.targetWeightKg?.let { ", target ${one(it)} kg" }.orEmpty()
        val band = PhaseEngine.maintenanceBand(phase)
        if (band != null) {
            val inside = trendKg?.let { if (it in band) ", trend inside" else ", trend outside" }.orEmpty()
            return "Band ±${one(phase.bandPct ?: PhasePresets.DEFAULT_MAINTENANCE_BAND_PCT)} % around ${one(band.anchorKg)} kg " +
                "(${one(band.lowKg)}–${one(band.highKg)} kg)$inside"
        }
        val rate = PhaseEngine.currentRatePct(phase, PhaseEngine.progress(phase, trendKg, today))
        val taper =
            if (phase.strategy ==
                PhaseStrategy.INVERSE_CUT
            ) {
                " (tapering ${twoDigits(phase.startRatePct)} → ${twoDigits(phase.endRatePct)})"
            } else {
                ""
            }
        return "Current rate ${twoDigits(rate)} % of body weight per week$taper$target"
    }

    private fun Biofeedback.describe(): String? {
        if (isEmpty) return null
        return listOfNotNull(
            energy?.let { "energy ${it.name.lowercase()}" },
            sleep?.let { "sleep ${it.name.lowercase()}" },
            hunger?.let { "hunger ${it.name.lowercase()}" },
            training?.let { "training ${it.name.lowercase()}" },
            cycle?.let { "cycle ${it.name.lowercase()}" },
        ).joinToString(", ")
    }

    private fun Enum<*>.label(): String = name.lowercase().replace('_', ' ')

    private fun GuardrailUnit.label(): String =
        when (this) {
            GuardrailUnit.WEEKS -> "weeks"
            GuardrailUnit.PERCENT -> "%"
            GuardrailUnit.KCAL -> "kcal"
            GuardrailUnit.G_PER_KG -> "g/kg"
            GuardrailUnit.PERCENT_PER_WEEK -> "% per week"
            GuardrailUnit.KG -> "kg"
            GuardrailUnit.BMI -> "BMI"
            GuardrailUnit.SIGNALS -> "critical signals"
        }

    private fun StringBuilder.section(title: String) {
        appendLine()
        appendLine("## $title")
    }
}
