package dev.antomanc.kateki.core.model

import java.time.LocalDate

/** Light (Washi), dark (Sumi), or follow the system. */
enum class ThemePreference { SYSTEM, WASHI, SUMI }

data class UserSettings(
    val theme: ThemePreference,
    val diet: DietPreferences,
    val targets: Targets,
    /** Null until the user picks a provider: estimation needs one (and usually a key). */
    val ai: AiConfig? = null,
    /** The user has adjusted or removed an ingredient once, so the sheet stops explaining how. */
    val knowsItemGestures: Boolean = false,
    /** Logged meals are written to Health Connect as nutrition records (write-only). */
    val healthConnect: Boolean = false,
    /** First-launch setup sheet has been completed or skipped. */
    val onboardingDone: Boolean = true,
    /** Resolve explicit-gram inputs locally (0 tokens, offline) before calling the AI provider. */
    val localFastPath: Boolean = true,
    /** Opt-in Training vs Rest day target cycling (Issue #7). */
    val trainingTargets: TrainingTargets = TrainingTargets(),
    /** Opt-in Adaptive TDEE and weight-trend preferences (Issue #1). */
    val adaptive: AdaptiveSettings = AdaptiveSettings(),
) {
    /**
     * Resolves the effective daily [Targets] and optional [DayKind] badge for [date].
     * When Training/Rest cycling is off, returns `(override ?: targets) to null`.
     */
    fun resolveDayTargets(
        date: LocalDate,
        override: Targets? = null,
    ): Pair<Targets, DayKind?> {
        if (!trainingTargets.enabled) return (override ?: targets) to null
        if (override != null) {
            val kind =
                when {
                    override == trainingTargets.training -> DayKind.TRAINING
                    override == targets -> DayKind.REST
                    override.kcal >= trainingTargets.training.kcal -> DayKind.TRAINING
                    else -> DayKind.REST
                }
            return override to kind
        }
        val isTraining = date.dayOfWeek.value in trainingTargets.trainingDays
        return if (isTraining) trainingTargets.training to DayKind.TRAINING else targets to DayKind.REST
    }
}
