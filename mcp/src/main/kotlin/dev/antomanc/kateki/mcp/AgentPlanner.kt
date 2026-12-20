package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PortionGoal
import dev.antomanc.kateki.core.model.PortionRange
import dev.antomanc.kateki.core.model.optimize
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.dbl
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.int
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.macroJson
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.parseMealItemInput
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate

private const val OPTIONS = 3
private const val MAX_CHOICES = 12
private const val MAX_INGREDIENTS = 16
private const val HORIZON = 28L
private const val MAX_PORTION = 3000.0

private data class Choice(val raw: List<JsonObject>, val portions: List<PortionRange>)

internal class AgentPlanner(private val store: StateStore, private val resolver: FoodResolver) {
    suspend fun plan(args: JsonObject): ToolCallResult {
        val state = store.currentOverlay() ?: return McpToolExecutor.noSnapshotError()
        val today = LocalDate.now(store.clock.withZone(state.zoneId))
        val date = args.str("date")?.let(::parseDay) ?: today
        val days = args.int("days") ?: 1
        if (days !in 1..HORIZON.toInt() || date < today ||
            date.plusDays(days - 1L) >= today.plusDays(HORIZON)
        ) {
            invalid("Stay within the next 28 days.")
        }
        val choices = choices(args, state.snapshot)
        val reserve = args.int("reserve_kcal") ?: 0
        if (reserve < 0) invalid("reserve_kcal cannot be negative.")
        return ToolCallResult(
            buildJsonObject {
                put("preview", true)
                putJsonArray("days") {
                    repeat(days) { index ->
                        val day = state.dayView(date.plusDays(index.toLong()), today)
                        val available = day.summary.remaining
                        val target =
                            MealPlanNumbers(
                                args.int("target_kcal") ?: (available.kcal - reserve).coerceAtLeast(1),
                                args.int("target_protein"),
                                args.int("target_carbs"),
                                args.int("target_fat"),
                            )
                        val goal = args.goal(target, available.kcal - reserve)
                        add(
                            buildJsonObject {
                                put("date", day.date.toString())
                                put("available", macroJson(available))
                                put("choices", rank(choices, goal, args))
                            },
                        )
                    }
                }
            },
        )
    }

    suspend fun substitute(args: JsonObject): ToolCallResult {
        val snapshot = store.currentOverlay()?.snapshot ?: return McpToolExecutor.noSnapshotError()
        val source = resolve(args["original"] as? JsonObject ?: invalid("Provide original food."), snapshot)
        val amounts = NutritionCalculator.mealTotals(listOf(source))
        val target = MealPlanNumbers(amounts.kcal, amounts.protein, amounts.carbs, amounts.fat)
        val choices = choices(args, snapshot).filter { choice -> choice.portions.none { it.food.foodKey == source.foodKey } }
        return ToolCallResult(
            buildJsonObject {
                put("original", macroJson(amounts))
                put("choices", rank(choices, args.goal(target, null), args))
            },
        )
    }

    private suspend fun choices(args: JsonObject, snapshot: SyncSnapshotV1): List<Choice> {
        if ("alternatives" !in args) {
            return resolver.recentChoices(snapshot, "original" in args).ifEmpty { invalid("Supply grounded alternatives.") }
        }
        val raw = args["alternatives"] as? JsonArray ?: invalid("Provide grounded alternatives from search_foods.")
        if (raw.size !in 1..MAX_CHOICES) invalid("Provide 1 to 12 alternative ingredient lists.")
        return raw.map { entry ->
            val list = entry as? JsonArray ?: invalid("Each alternative is an array.")
            if (list.size !in 1..MAX_INGREDIENTS) invalid("Choose 1 to 16 foods per alternative.")
            val objects = list.map { it as? JsonObject ?: invalid("Invalid ingredient.") }
            Choice(objects, objects.map { bounds(it, resolve(it, snapshot)) })
        }
    }

    private suspend fun resolve(obj: JsonObject, snapshot: SyncSnapshotV1): MealItem {
        val input = parseMealItemInput(obj) ?: invalid("Provide ref and grams.")
        val ref = input.ref ?: invalid("Provide a grounded ref.")
        if (ref == "ai") invalid("Use grounded references.")
        if (ref.startsWith("db:") && resolver.byId(ref.removePrefix("db:"), snapshot.settings.dietProfile)?.dietConflict == true) {
            invalid("Food conflicts with active dietary profile.")
        }
        return when (val result = store.resolve(resolver, input, snapshot)) {
            is SyncValidationResult.Invalid -> invalid(result.reason)
            is SyncValidationResult.Valid -> result.value.toDomain()
        }
    }
}

private fun bounds(obj: JsonObject, item: MealItem): PortionRange {
    if (obj.bool("pinned") == true) return PortionRange(item, item.grams, item.grams, 1.0)
    val min = obj.dbl("min_grams") ?: item.grams / 2
    val max = obj.dbl("max_grams") ?: minOf(MAX_PORTION, item.grams * 2)
    return try {
        PortionRange(item, min, max, obj.dbl("step_grams") ?: 1.0)
    } catch (_: IllegalArgumentException) {
        invalid("No permitted portion between the supplied bounds.")
    }
}

private fun JsonObject.goal(target: MealPlanNumbers, ceiling: Int?) =
    PortionGoal(
        target,
        dbl("min_fiber"),
        listOfNotNull(ceiling, int("max_kcal")).minOrNull(),
        int("min_protein"),
        int("max_carbs"),
        int("max_fat"),
    )

private fun rank(choices: List<Choice>, goal: PortionGoal, args: JsonObject): JsonArray {
    val ranked =
        choices
            .map { it to goal.optimize(it.portions) }
            .distinctBy { pair -> pair.second.foods.map { it.foodKey } }
            .sortedWith(compareBy({ it.second.unmet.size }, { it.second.drift }))
    val selected = args.nutrientSelection()
    return JsonArray(
        ranked.take(OPTIONS).map { (choice, option) ->
            buildJsonObject {
                put("meetsConstraints", option.unmet.isEmpty())
                put("unmet", SyncJson.encodeToJsonElement(option.unmet))
                put("withinTolerance", option.drift <= 1.0)
                put("totals", macroJson(NutritionCalculator.mealTotals(option.foods)))
                put("nutrients", nutrientDetails(option.foods, selected))
                putJsonArray("items") {
                    option.foods.forEachIndexed { index, item ->
                        add(
                            buildJsonObject {
                                put("ref", choice.raw[index].str("ref"))
                                put("name", item.name)
                                put("grams", item.grams)
                                put("weight_state", item.weightState.name)
                            },
                        )
                    }
                }
            }
        },
    )
}

internal fun plannerSchema(substitute: Boolean): JsonObject {
    val description =
        if (substitute) {
            "Compare substitutions to original energy and macros."
        } else {
            "Fit a proposed addition per day against remaining kcal after plans and reserve. Up to 28 days, no writes."
        }
    return McpToolSchemas.tool(
        if (substitute) "find_substitutions" else "plan_days",
        description + " Omit alternatives for recent catalog foods or supply 1–12 ingredient arrays.",
        buildJsonObject {
            if (substitute) putJsonObject("original") { put("type", "object") } else putJsonObject("date") { put("type", "string") }
            putJsonObject("alternatives") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        put("description", "Food ref, grams and optional pinned, min_grams, max_grams, step_grams.")
                    }
                }
            }
            listOf(
                "days",
                "reserve_kcal",
                "target_kcal",
                "target_protein",
                "target_carbs",
                "target_fat",
                "max_kcal",
                "min_protein",
                "max_carbs",
                "max_fat",
            ).forEach { putJsonObject(it) { put("type", "integer") } }
            putJsonObject("min_fiber") { put("type", "number") }
        },
        if (substitute) listOf("original") else emptyList(),
    )
}

/** Recent catalog meals are suggestions only. Never reuse an earlier AI estimate as a verified food. */
private suspend fun FoodResolver.recentChoices(snapshot: SyncSnapshotV1, singles: Boolean): List<Choice> {
    val profile = snapshot.settings.dietProfile
    val records = snapshot.records()
    val today = snapshot.capturedAt.substringBefore("T")
    val stocked = records.filter { it.section == "pantry" && (it.expires ?: "9999-12-31") >= today }.map { it.value }.toSet()
    val favorites = records.filter { it.section == "preference" }.map { it.value.lowercase() }.toSet()
    val meals = snapshot.meals.sortedByDescending { it.date + it.time }.map { it.items }
    val candidates = if (singles) meals.flatten().map { listOf(it) } else meals
    val recent =
        candidates
            .filter { it.size in 1..MAX_INGREDIENTS }
            .distinctBy { rows -> rows.map { it.foodKey } }
            .sortedByDescending { rows -> rows.count { it.foodKey in stocked || it.name.lowercase() in favorites } }
            .take(MAX_CHOICES)
    val result = mutableListOf<Choice>()
    for (rows in recent) {
        val hits =
            rows.mapNotNull { item ->
                if (item.source == NutritionSource.AI_ESTIMATE) return@mapNotNull null
                val hit = byId(item.foodKey, profile)?.takeUnless { it.dietConflict } ?: return@mapNotNull null
                val obj =
                    buildJsonObject {
                        put("ref", hit.ref)
                        put("grams", item.grams)
                        put("weight_state", item.weightState.name)
                    }
                val input = parseMealItemInput(obj) ?: return@mapNotNull null
                val food = (resolveItem(input, snapshot) as? SyncValidationResult.Valid)?.value?.toDomain() ?: return@mapNotNull null
                obj to bounds(obj, food)
            }
        if (hits.size == rows.size) result += Choice(hits.map { it.first }, hits.map { it.second })
    }
    return result
}
