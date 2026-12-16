package dev.antomanc.kateki.core.model

/** Light (Washi), dark (Sumi), or follow the system. */
enum class ThemePreference { SYSTEM, WASHI, SUMI }

data class UserSettings(
    val theme: ThemePreference,
    val diet: DietPreferences,
    /** Null until the user picks a provider: estimation needs one (and usually a key). */
    val ai: AiConfig? = null,
    /** The user has adjusted or removed an ingredient once, so the sheet stops explaining how. */
    val knowsItemGestures: Boolean = false,
    /** The user has opened the macro closer or dismissed its tip, so the hero stops pointing at it. */
    val knowsMacroCloser: Boolean = false,
    /** Logged meals are written to Health Connect as nutrition records (write-only). */
    val healthConnect: Boolean = false,
    /** Weight is read from Health Connect, and weigh-ins logged in Kateki are written there. */
    val healthWeight: Boolean = false,
    /** Exposes local Android AppFunctions so on-device assistants can read today and log meals. */
    val appFunctions: Boolean = false,
    /** First-launch setup has been completed or skipped. */
    val onboardingDone: Boolean = true,
    /** The choices behind the calorie plan; its numbers are the dated [PlanBudget]s. */
    val plan: PlanSettings = PlanSettings(),
    /** Taken on a schedule and counted in the nutrient panel; never in a meal or in Health Connect. */
    val supplements: List<Supplement> = emptyList(),
    val units: MeasurementUnits = MeasurementUnits(),
)
