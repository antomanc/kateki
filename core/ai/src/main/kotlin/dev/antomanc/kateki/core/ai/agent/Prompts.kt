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
        return fill(
            load("read"),
            "fallback_language" to language.promptName,
            "diet" to dietText(diet),
            "personal" to section("personal", personalFoods),
        )
    }

    /**
     * The planner's first call: everything that holds across a session (instructions, diet, this
     * person's foods and saved meals), so refinements reuse the cached prefix.
     */
    fun plan(
        diet: DietPreferences,
        language: Language,
        personalFoods: List<JsonObject>,
        savedMeals: List<JsonObject>,
    ): String =
        fill(
            load("plan"),
            "fallback_language" to language.promptName,
            "diet" to dietText(diet),
            "personal" to section("personal", personalFoods),
            "saved_meals" to section("saved_meals", savedMeals),
        )

    /** The planner's request: the day, the target and the session, each as JSON, then the person's words. */
    fun planRequest(request: PlanRequestText): String =
        fill(
            load("plan_request"),
            "day" to request.day,
            "phase" to request.phase,
            "target" to request.target,
            "scanned" to request.scanned,
            "current" to request.current,
            "excluded" to request.excluded,
            "history" to request.history,
            "instruction" to request.instruction,
        )

    /** The planner's third call: grams moved onto the target, values fixed. */
    fun recalibrate(): String = load("plan_recalibrate").trimEnd()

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

    private fun dietText(diet: DietPreferences): String =
        buildString {
            append(load("diet_${diet.profile.name.lowercase()}"))
            if (diet.notes.isNotBlank()) append("\nWhat they usually use: ").append(diet.notes.trim())
        }

    /** A heading from [name] and one JSON line per entry; nothing when there are none. */
    private fun section(
        name: String,
        entries: List<JsonObject>,
    ): String = if (entries.isEmpty()) "" else load(name) + entries.joinToString("\n")

    private val placeholder = Regex("""\{\{(\w+)\}\}""")

    private fun fill(
        template: String,
        vararg values: Pair<String, String>,
    ): String {
        val lookup = values.toMap()
        return placeholder.replace(template) { match -> lookup[match.groupValues[1]] ?: match.value }.trimEnd()
    }

    private val promptCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun load(name: String): String =
        promptCache.computeIfAbsent(name) { key ->
            checkNotNull(Prompts::class.java.getResource("/prompts/$key.md")) { "Missing prompt $key" }.readText()
        }
}

/** The planner request's sections, already written: JSON for data, "None." for an empty section. */
internal data class PlanRequestText(
    val day: String,
    val target: String,
    val scanned: String,
    val current: String,
    val excluded: String,
    val history: String,
    val instruction: String,
    /** The active phase's line, starting with a newline, or empty without one. */
    val phase: String = "",
)
