package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.sync.AgentRecord
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.dbl
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.int
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.math.ceil

private const val MAX_SHOP_DAYS = 28
private const val MIN_OBSERVATIONS = 3
private const val MIN_SHARE = 0.7

internal fun SyncSnapshotV1.records() = agentMemory.values.mapNotNull(AgentRecord::decode)

internal fun SyncSnapshotV1.habits() =
    meals
        .asSequence()
        .filter { it.status == MealStatus.READY }
        .flatMap { it.items }
        .groupBy { it.foodKey }
        .mapNotNull { (key, items) ->
            val common = items.groupingBy { it.grams }.eachCount().maxBy { it.value }
            val share = common.value.toDouble() / items.size
            if (common.value >= MIN_OBSERVATIONS && share >= MIN_SHARE) {
                buildJsonObject {
                    put("foodKey", key)
                    put("name", items.last().name)
                    put("grams", common.key)
                    put("observations", items.size)
                    put("share", share)
                }
            } else {
                null
            }
        }

internal suspend fun StateStore.manageMemory(args: JsonObject): ToolCallResult {
    val snapshot = currentOverlay()?.snapshot ?: return McpToolExecutor.noSnapshotError()
    val section = args.str("section") ?: invalid("Choose alias, preference or pantry.")
    val name = args.str("name")?.trim() ?: invalid("Provide a name.")
    val remove = args.bool("forget") == true
    val record =
        AgentRecord(
            section,
            name,
            if (remove) "remove" else args.str("value") ?: invalid("Provide a value."),
            args.dbl("grams"),
            args.str("expires"),
            args.dbl("package_grams"),
            args.str("category"),
        )
    if (!record.valid()) invalid("Invalid memory fields or quantity.")
    val command =
        SyncCommand.Memory(
            UUID.randomUUID().toString(),
            snapshot.syncEpoch,
            clock.instant().toString(),
            args.str("idempotency_key"),
            record.key,
            snapshot.agentMemory[record.key],
            record.encode().takeUnless { remove },
        )
    val outcome = enqueue(command, intent("manage_memory", args), args.bool("preview") == true)
    return ToolCallResult(
        buildJsonObject {
            put("commandId", outcome.command.commandId)
            put("key", record.key)
            put("forgotten", remove)
            put("deduplicated", outcome.deduplicated)
        },
    )
}

private fun JsonObject.shoppingWindow(today: LocalDate): Pair<LocalDate, Int> {
    val days = int("days") ?: 1
    if (days !in 1..MAX_SHOP_DAYS) invalid("Choose 1 to 28 days.")
    val start = str("date")?.let(::parseDay) ?: today
    if (start < today || start > today.plusDays(MAX_SHOP_DAYS - days.toLong())) invalid("Stay within the next 28 days.")
    return start to days
}

internal suspend fun StateStore.shopping(args: JsonObject): ToolCallResult {
    val state = currentOverlay() ?: return McpToolExecutor.noSnapshotError()
    val now = LocalDateTime.now(clock.withZone(state.zoneId))
    val (start, days) = args.shoppingWindow(now.toLocalDate())
    val end = start.plusDays(days.toLong())
    val stock =
        state.snapshot
            .records()
            .filter { it.section == "pantry" }
            .associateBy { it.value }
    val planned =
        state.meals.filter {
            it.date >= start && it.date < end && it.date.atTime(it.meal.time) > now && it.meal.status == MealStatus.READY
        }
    val groups = planned.flatMap { meal -> meal.meal.items.map { meal.date to it } }.groupBy { it.second.foodKey to it.second.weightState }
    return ToolCallResult(
        buildJsonObject {
            put("date", start.toString())
            put("days", days)
            put("mealCount", planned.size)
            putJsonArray("items") {
                groups.forEach { (key, rows) ->
                    val available = stock[key.first]?.takeIf { groups.keys.count { k -> k.first == key.first } == 1 }
                    val needed = rows.sumOf { it.second.grams }
                    val usable = rows.filter { it.first.toString() <= (available?.expires ?: "9999-12-31") }.sumOf { it.second.grams }
                    val missing = needed - minOf(usable, available?.grams ?: 0.0)
                    if (missing > 0) {
                        add(
                            buildJsonObject {
                                put("name", rows.first().second.name)
                                put("foodKey", key.first)
                                put("weightState", key.second.name)
                                put("requiredGrams", needed)
                                put("stockKnown", available?.grams != null)
                                put("buyGrams", missing)
                                available?.category?.let { put("category", it) }
                                available?.packageGrams?.let { put("packages", ceil(missing / it).toInt()) }
                            },
                        )
                    }
                }
            }
        },
    )
}

internal fun memorySchema() =
    McpToolSchemas.tool(
        "manage_memory",
        "[WRITE — supports preview=true] Save alias (search term), preference (text) " +
            "or pantry (diary foodKey). Forget by section and name.",
        buildJsonObject {
            listOf(
                "section",
                "name",
                "value",
                "expires",
                "category",
                "idempotency_key",
            ).forEach { putJsonObject(it) { put("type", "string") } }
            listOf("grams", "package_grams").forEach { putJsonObject(it) { put("type", "number") } }
            putJsonObject("forget") { put("type", "boolean") }
        },
        listOf("section", "name"),
    )
