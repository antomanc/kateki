package dev.antomanc.kateki.core.model

import java.time.LocalDate

/** One weekly signal: how the week felt. [LOW] is the critical state. */
enum class SignalLevel { GOOD, MODERATE, LOW }

/** The menstrual cycle, asked only when sex is female. */
enum class CycleStatus { REGULAR, IRREGULAR, ABSENT }

/** The check-in's optional answers (step 1, `Come è andata?`); null where skipped. */
data class Biofeedback(
    val energy: SignalLevel? = null,
    val sleep: SignalLevel? = null,
    val hunger: SignalLevel? = null,
    val training: SignalLevel? = null,
    val cycle: CycleStatus? = null,
) {
    private val core: List<SignalLevel?> get() = listOf(energy, sleep, hunger, training)

    val isEmpty: Boolean get() = core.all { it == null } && cycle == null

    /** How many of the four core signals are [SignalLevel.LOW]. */
    val criticalCount: Int get() = core.count { it == SignalLevel.LOW }

    /** An irregular or absent cycle, a red flag for low energy availability (IOC REDs 2023). */
    val hasCycleFlag: Boolean get() = cycle == CycleStatus.IRREGULAR || cycle == CycleStatus.ABSENT
}

/** What the person did with a check-in. */
enum class CheckInDecision { APPLIED, KEPT, DIET_BREAK, PHASE_CHANGE, MILESTONE_COMPLETE }

/** A guardrail as it stood when a check-in was completed. */
data class GuardrailSnapshot(
    val kind: GuardrailKind,
    val level: GuardrailLevel,
)

/** One completed weekly check-in (table `check_in_logs`). */
data class WeeklyCheckInLog(
    val id: String,
    val date: LocalDate,
    val phaseId: String?,
    val trendWeightKg: Double?,
    val estimatedTdeeKcal: Int?,
    val previousKcal: Int,
    val proposedKcal: Int,
    val appliedKcal: Int,
    val appliedProteinG: Int,
    val appliedCarbsG: Int,
    val appliedFatG: Int,
    val decision: CheckInDecision,
    val biofeedback: Biofeedback = Biofeedback(),
    val guardrails: List<GuardrailSnapshot> = emptyList(),
)
