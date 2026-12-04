package dev.antomanc.kateki.core.model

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
)
