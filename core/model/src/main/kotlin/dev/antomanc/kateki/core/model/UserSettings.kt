package dev.antomanc.kateki.core.model

/** Light (Washi), dark (Sumi), or follow the system. */
enum class ThemePreference { SYSTEM, WASHI, SUMI }

data class UserSettings(
    val theme: ThemePreference,
    val diet: DietPreferences,
    val targets: Targets,
)
