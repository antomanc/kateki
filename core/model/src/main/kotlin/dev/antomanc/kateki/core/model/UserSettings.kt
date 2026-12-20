package dev.antomanc.kateki.core.model

/** Light (Washi), dark (Sumi), or follow the system. */
enum class ThemePreference { SYSTEM, WASHI, SUMI }

/** How empty hours appear on the diary timeline. */
enum class TimelineHoursMode {
    /** Consecutive empty hours fold into an expandable range while keeping the current hour exposed. */
    COLLAPSE_EMPTY,

    /** Show every hour from 06:00 to 23:00 as a thin slot with a direct `+` trigger. */
    ALL_HOURS,
}

/** How much detail each food shows directly on the diary timeline. */
enum class TimelineDensity {
    /** Ingredients visible inline with per-ingredient P·C·F macros and 1-tap gram chips. */
    WITH_MACROS,

    /** Ingredients visible inline with name, 1-tap gram chip, and kcal only. */
    COMPACT,

    /** Multi-ingredient meals fold to one line and expand inline on tap. */
    FOLDED,
}

/** What the live visual progress strip in Quick-Add emphasises. */
enum class QuickAddTelemetryMode {
    /** Show both remaining-after-meal figures and the meal's own addition on dual-layer bars. */
    BOTH,

    /** Show only what remains in the day after logging the plate. */
    REMAINING,

    /** Show only the plate/meal totals against the daily targets. */
    MEAL_ONLY,
}

/** Visual style for food icons across the diary, Quick-Add, and editor. */
enum class FoodIconStyle {
    /** Vibrant Fluent Emoji Flat illustrations. */
    COLOR,

    /** Monochrome Fluent Emoji High Contrast tinted in theme ink. */
    INK,

    /** Text-only rows with no food icons. */
    NONE,
}

/** Local display choices for the diary timeline and Quick-Add workspace. */
data class DiaryDisplayPreferences(
    val hoursMode: TimelineHoursMode = TimelineHoursMode.COLLAPSE_EMPTY,
    val density: TimelineDensity = TimelineDensity.COMPACT,
    val quickAddTelemetry: QuickAddTelemetryMode = QuickAddTelemetryMode.BOTH,
    val iconStyle: FoodIconStyle = FoodIconStyle.COLOR,
    val showRowMacros: Boolean = true,
    val showRowQuantity: Boolean = true,
    val iconOverrides: Map<String, String> = emptyMap(),
)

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
    val diaryDisplay: DiaryDisplayPreferences = DiaryDisplayPreferences(),
    /** Local, explicitly selected defaults by lookup term. */
    val preferredFoods: Map<String, String> = emptyMap(),
    val agentMemory: Map<String, String> = emptyMap(),
    val healthSteps: Boolean = false,
)
