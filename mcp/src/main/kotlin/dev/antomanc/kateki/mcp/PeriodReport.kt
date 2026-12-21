package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientPanel
import dev.antomanc.kateki.core.sync.OverlayDayView
import dev.antomanc.kateki.core.sync.SyncOverlayState
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.int
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sqrt

private const val MAX_DAYS = 366
private const val DEFAULT_DAYS = 7
private const val SOURCES = 5
private const val MIN_PAIRS = 7

internal suspend fun StateStore.report(args: JsonObject): ToolCallResult {
    val state = currentOverlay() ?: return McpToolExecutor.noSnapshotError()
    val today = LocalDate.now(clock.withZone(state.zoneId))
    val end = args.str("through")?.let { parseDay(it) } ?: today.minusDays(1)
    val days = args.int("days") ?: DEFAULT_DAYS
    if (days !in 1..MAX_DAYS || end >= today) invalid("Choose 1–366 finished days.")
    val selected = args.nutrientSelection()
    return ToolCallResult(
        buildJsonObject {
            put("period", state.period(end, days, today, selected))
            if (args.bool("compare") == true) put("previous", state.period(end.minusDays(days.toLong()), days, today, selected))
        },
    )
}

private fun SyncOverlayState.period(end: LocalDate, days: Int, today: LocalDate, selected: List<Nutrient>): JsonObject {
    val start = end.minusDays(days - 1L)
    val dates = (0 until days).map { dayView(start.plusDays(it.toLong()), today) }
    val complete =
        dates.filter {
            val decision = snapshot.settings.plan.intakeReviews[it.date.toString()]
            MetabolicEngine.completeDay(it.summary.consumed.kcal, it.targets.targets.kcal, decision)
        }
    val items = complete.flatMap { it.meals }.filter { it.meal.status == MealStatus.READY }.flatMap { it.meal.items }
    return buildJsonObject {
        put("from", start.toString())
        put("through", end.toString())
        put("completeDays", complete.size)
        put("excludedDays", days - complete.size)
        put("pendingMeals", dates.sumOf { day -> day.meals.count { it.pendingSync } })
        if (complete.size < NutrientPanel.MIN_DAYS) {
            put("status", "insufficient_data")
        } else {
            put("dailyAverage", averages(complete))
            putJsonObject("byDayKind") {
                complete.groupBy { it.targets.kind?.name ?: "UNSPECIFIED" }.forEach { (kind, rows) -> put(kind, averages(rows)) }
            }
            put("foodNutrientTotals", nutrientDetails(items, selected))
            putJsonObject("sources") {
                for (nutrient in selected) {
                    val ranked =
                        items
                            .filter { it.micronutrients[nutrient] != null }
                            .groupBy { it.name }
                            .mapValues { (_, foods) -> foods.sumOf { requireNotNull(it.micronutrients[nutrient]) } }
                            .entries
                            .sortedByDescending { it.value }
                            .take(SOURCES)
                    putJsonArray(nutrient.key) {
                        ranked.forEach { (name, amount) ->
                            add(
                                buildJsonObject {
                                    put("name", name)
                                    put("amount", amount)
                                },
                            )
                        }
                    }
                }
            }
            val weightsByDate = weights.associateBy { it.date }
            val pairs =
                complete.mapNotNull { day ->
                    weightsByDate[day.date]?.let {
                        day.summary.consumed.kcal
                            .toDouble() to it.weightKg
                    }
                }
            correlation(pairs)?.let {
                put("sameDayKcalWeightPearsonR", it)
                put("pairedDays", pairs.size)
            }
        }
    }
}

private fun averages(days: List<OverlayDayView>) =
    buildJsonObject {
        val consumed = days.map { it.summary.consumed }
        put("days", days.size)
        put("kcal", consumed.map { it.kcal }.average())
        put("protein", consumed.map { it.protein }.average())
        put("carbs", consumed.map { it.carbs }.average())
        put("fat", consumed.map { it.fat }.average())
        put("absoluteKcalDeviation", days.map { abs(it.summary.remainingKcal) }.average())
        put("meals", days.map { day -> day.meals.count { it.meal.status == MealStatus.READY } }.average())
    }

private fun correlation(pairs: List<Pair<Double, Double>>): Double? {
    if (pairs.size < MIN_PAIRS) return null
    val x = pairs.map { it.first }.average()
    val y = pairs.map { it.second }.average()
    val scale = sqrt(pairs.sumOf { (it.first - x) * (it.first - x) } * pairs.sumOf { (it.second - y) * (it.second - y) })
    return if (scale > 0) pairs.sumOf { (it.first - x) * (it.second - y) } / scale else null
}

internal fun reportSchema() =
    McpToolSchemas.tool(
        "get_report",
        "[READ] Finished days only. Compare against previous period, check coverage and food sources. Correlations are descriptive only.",
        buildJsonObject {
            putJsonObject("days") {
                put("type", "integer")
                put("minimum", 1)
                put("maximum", MAX_DAYS)
            }
            putJsonObject("through") {
                put("type", "string")
                put("format", "date")
            }
            putJsonObject("compare") { put("type", "boolean") }
        },
    )

internal fun parseDay(raw: String): LocalDate = runCatching { LocalDate.parse(raw) }.getOrNull() ?: invalid("Invalid date.")
