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
    /** The first call: reading the meal into items. */
    fun read(
        diet: DietPreferences,
        language: Language,
        personalFoods: List<JsonObject>,
    ): String {
        val dietText =
            buildString {
                append(load("diet_${diet.profile.name.lowercase()}"))
                if (diet.notes.isNotBlank()) append("\nWhat they usually use: ").append(diet.notes.trim())
            }
        val personal =
            if (personalFoods.isEmpty()) "" else load("personal") + personalFoods.joinToString("\n")
        return fill(
            load("read"),
            "fallback_language" to language.promptName,
            "diet" to dietText,
            "personal" to personal,
        )
    }

    /** The second call: choosing each item's database row. */
    fun match(): String = load("match").trimEnd()

    /** The one call of a label scan; [nutrients] lists the keys and units it may report. */
    fun label(
        language: Language,
        nutrients: String,
    ): String = fill(load("label"), "language" to language.promptName, "nutrients" to nutrients)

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
