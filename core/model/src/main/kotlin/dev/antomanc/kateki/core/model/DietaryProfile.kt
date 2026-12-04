package dev.antomanc.kateki.core.model

/** Shapes how ambiguous foods resolve and which clarifications are worth asking (SPEC §5.3). */
enum class DietaryProfile { OMNIVORE, VEGETARIAN, VEGAN, PESCATARIAN }

/** The profile plus one optional line of free text, e.g. "unsweetened soy drink, olive oil". */
data class DietPreferences(
    val profile: DietaryProfile,
    val notes: String = "",
) {
    init {
        require('\n' !in notes) { "Diet notes are a single line" }
    }
}
