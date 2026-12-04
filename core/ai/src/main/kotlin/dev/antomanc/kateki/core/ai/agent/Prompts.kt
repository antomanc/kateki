package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.DietPreferences
import kotlinx.serialization.json.JsonObject

/**
 * The prompts of SPEC §5.1 and §5.3. Their text lives in `resources/prompts/` as plain markdown
 * with `{{placeholders}}`; stable instructions come first and the person's data last, so the
 * prefix caches across meals.
 */
internal object Prompts {
    fun system(
        diet: DietPreferences,
        language: Language,
        personalFoods: List<JsonObject>,
        hasBrandedSearch: Boolean,
    ): String {
        val dietText =
            buildString {
                append(load("diet_${diet.profile.name.lowercase()}"))
                if (diet.notes.isNotBlank()) append("\nWhat they usually use: ").append(diet.notes.trim())
            }
        val personal =
            if (personalFoods.isEmpty()) "" else load("personal") + personalFoods.joinToString("\n")
        return fill(
            load("system"),
            "brands" to if (hasBrandedSearch) load("brands") else "",
            "fallback_language" to if (language == Language.IT) "Italian" else "English",
            "diet" to dietText,
            "personal" to personal,
        )
    }

    fun refine(
        itemsJson: String,
        instruction: String,
    ): String = fill(load("refine"), "items" to itemsJson, "instruction" to instruction)

    private fun fill(
        template: String,
        vararg values: Pair<String, String>,
    ): String = values.fold(template) { text, (key, value) -> text.replace("{{$key}}", value) }.trimEnd()

    private fun load(name: String): String =
        checkNotNull(Prompts::class.java.getResource("/prompts/$name.md")) { "Missing prompt $name" }.readText()
}
