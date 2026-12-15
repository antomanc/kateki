package dev.antomanc.kateki.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** JSON Schema definitions for Kateki's MCP tool surface (`tools/list`). */
object McpToolSchemas {
    val WRITE_TOOL_NAMES: Set<String> =
        setOf(
            "queue_meal",
            "delete_or_replace_meal",
            "set_day_kind",
            "queue_weight",
        )

    fun allTools(readOnly: Boolean): JsonArray =
        buildJsonArray {
            add(getDayTool())
            add(getCoachContextTool())
            add(getPantryAndPresetsTool())
            add(searchFoodsTool())
            add(lookupOffTool())
            add(fitPortionsTool())
            add(getSyncStatusTool())
            if (!readOnly) {
                McpWriteToolSchemas.all().forEach(::add)
            }
        }

    internal fun tool(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String> = emptyList(),
    ): JsonObject =
        buildJsonObject {
            put("name", name)
            put("description", description)
            putJsonObject("inputSchema") {
                put("type", "object")
                put("properties", properties)
                if (required.isNotEmpty()) {
                    putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
                }
            }
        }

    internal fun mealItemsArraySchema(includePinned: Boolean = false): JsonObject =
        buildJsonObject {
            put("type", "array")
            putJsonObject("items") {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("ref") {
                        put("type", "string")
                        put("description", "Grounded ref (`db:<id>`, `mem:<key>`, `preset:<id>`, `off:<barcode>`) or `ai`.")
                    }
                    putJsonObject("name") { put("type", "string") }
                    putJsonObject("grams") { put("type", "number") }
                    if (includePinned) {
                        putJsonObject("pinned") {
                            put("type", "boolean")
                            put("description", "True to keep this item's grams fixed during fitting.")
                        }
                    }
                    putJsonObject("weight_state") {
                        put("type", "string")
                        putJsonArray("enum") {
                            add(JsonPrimitive("RAW"))
                            add(JsonPrimitive("COOKED"))
                            add(JsonPrimitive("AS_SERVED"))
                        }
                    }
                    putJsonObject("is_added_fat") { put("type", "boolean") }
                    putJsonObject("kcal_per_100g") { put("type", "number") }
                    putJsonObject("protein_per_100g") { put("type", "number") }
                    putJsonObject("carbs_per_100g") { put("type", "number") }
                    putJsonObject("fat_per_100g") { put("type", "number") }
                }
                putJsonArray("required") { add(JsonPrimitive("grams")) }
            }
        }

    private fun getDayTool() =
        tool(
            name = "get_day",
            description =
                "Read targets (including training/rest split), logged and pending-sync meals (with mealId and fingerprint), " +
                    "and remaining kcal/macros for a calendar date (YYYY-MM-DD, up to today + 7).",
            properties =
                buildJsonObject {
                    putJsonObject("date") {
                        put("type", "string")
                        put("description", "ISO date YYYY-MM-DD. Defaults to today in the phone's timezone.")
                    }
                },
        )

    private fun getCoachContextTool() =
        tool(
            name = "get_coach_context",
            description =
                "Read Kateki's structured coaching context: active phase, 28-day metabolic EWMA & adaptive TDEE, " +
                    "weekly adherence, biofeedback, guardrails, micronutrients, supplements, diet profile/notes, " +
                    "and recent daily logs (plus optional Markdown summary).",
            properties =
                buildJsonObject {
                    putJsonObject("days") {
                        put("type", "integer")
                        put("description", "Daily log window ending today (default 14, range 1..28).")
                    }
                    putJsonObject("include_markdown") {
                        put("type", "boolean")
                        put("description", "Include Kateki's compact CoachSummary Markdown alongside structured JSON.")
                    }
                },
        )

    private fun getPantryAndPresetsTool() =
        tool(
            name = "get_pantry_and_presets",
            description = "List the user's saved usual meals (presets) and scanned/labeled packaged products (personal food memory).",
            properties = buildJsonObject {},
        )

    private fun searchFoodsTool() =
        tool(
            name = "search_foods",
            description =
                "Diet-aware FTS5 search over Kateki's verified nutrition_core.db (USDA/CREA/curated staples), " +
                    "plus personal pantry and single-item presets. Returns refs (`db:`, `mem:`, `preset:`) for grounded logging.",
            properties =
                buildJsonObject {
                    putJsonObject("query") {
                        put("type", "string")
                        put("description", "Food query (English or Italian).")
                    }
                    putJsonObject("weight_state") {
                        put("type", "string")
                        putJsonArray("enum") {
                            add(JsonPrimitive("RAW"))
                            add(JsonPrimitive("COOKED"))
                            add(JsonPrimitive("AS_SERVED"))
                        }
                    }
                    putJsonObject("limit") {
                        put("type", "integer")
                        put("description", "Max DB candidates (default 8, max 20).")
                    }
                },
            required = listOf("query"),
        )

    private fun lookupOffTool() =
        tool(
            name = "lookup_off",
            description = "Look up packaged products in Open Food Facts by barcode or search query (checks personal pantry first).",
            properties =
                buildJsonObject {
                    putJsonObject("barcode") {
                        put("type", "string")
                        put("description", "EAN/UPC barcode digits.")
                    }
                    putJsonObject("query") {
                        put("type", "string")
                        put("description", "Brand or product name query when barcode is unknown.")
                    }
                },
        )

    private fun fitPortionsTool() =
        tool(
            name = "fit_portions",
            description =
                "Deterministic portion solver (Kateki PortionFit): adjusts unpinned ingredient grams to hit target " +
                    "kcal and/or macros without LLM arithmetic. Returns original vs fitted grams and tolerance hit status.",
            properties =
                buildJsonObject {
                    put("items", mealItemsArraySchema(includePinned = true))
                    putJsonObject("target_kcal") { put("type", "integer") }
                    putJsonObject("target_protein") { put("type", "integer") }
                    putJsonObject("target_carbs") { put("type", "integer") }
                    putJsonObject("target_fat") { put("type", "integer") }
                },
            required = listOf("items"),
        )

    private fun getSyncStatusTool() =
        tool(
            name = "get_sync_status",
            description =
                "Check snapshot freshness, simulation mode flag, pending inbox count, and command receipts " +
                    "(QUEUED, APPLIED, REJECTED, CONFLICT, CANCELLED).",
            properties =
                buildJsonObject {
                    putJsonObject("command_id") {
                        put("type", "string")
                        put("description", "Optional specific command_id to inspect.")
                    }
                },
        )
}

internal object McpWriteToolSchemas {
    fun all(): List<JsonObject> =
        listOf(
            queueMealTool(),
            deleteOrReplaceMealTool(),
            setDayKindTool(),
            queueWeightTool(),
        )

    private fun queueMealTool() =
        McpToolSchemas.tool(
            name = "queue_meal",
            description =
                "Validate and queue a READY meal on today or a future pre-log day (up to today + 7). " +
                    "Pass grounded refs (`db:`, `mem:`, `preset:`, `off:`) so the server resolves exact values, " +
                    "micronutrients, and yield conversions; use `ref: 'ai'` only for ungrounded estimates (checked via Atwater).",
            properties =
                buildJsonObject {
                    putJsonObject("date") { put("type", "string") }
                    putJsonObject("time") {
                        put("type", "string")
                        put("description", "HH:mm in 24-hour format.")
                    }
                    putJsonObject("title") { put("type", "string") }
                    putJsonObject("group_id") {
                        put("type", "string")
                        put("description", "Optional opaque sitting id to group peer entries consumed together.")
                    }
                    put("items", McpToolSchemas.mealItemsArraySchema())
                    putJsonObject("idempotency_key") {
                        put("type", "string")
                        put("description", "Optional caller-supplied key to safely deduplicate retries.")
                    }
                },
            required = listOf("date", "time", "title", "items"),
        )

    private fun deleteOrReplaceMealTool() =
        McpToolSchemas.tool(
            name = "delete_or_replace_meal",
            description =
                "Delete or atomically replace either a pending inbox meal (`command_id`) or a synced READY meal " +
                    "(`meal_id` + `expected_date` + `expected_fingerprint`). Returns CONFLICT if the phone modified it.",
            properties =
                buildJsonObject {
                    putJsonObject("operation") {
                        put("type", "string")
                        putJsonArray("enum") {
                            add(JsonPrimitive("delete"))
                            add(JsonPrimitive("replace"))
                        }
                    }
                    putJsonObject("command_id") {
                        put("type", "string")
                        put("description", "Target an un-synced meal still pending in the inbox.")
                    }
                    putJsonObject("meal_id") {
                        put("type", "string")
                        put("description", "Target a synced READY meal from get_day.")
                    }
                    putJsonObject("expected_date") {
                        put("type", "string")
                        put("description", "Required with meal_id: expected YYYY-MM-DD date.")
                    }
                    putJsonObject("expected_fingerprint") {
                        put("type", "string")
                        put("description", "Required with meal_id: exact sha256 fingerprint from get_day.")
                    }
                    putJsonObject("replacement") {
                        put("type", "object")
                        put("description", "Required when operation = 'replace': {date, time, title, group_id?, items[]}.")
                        putJsonObject("properties") {
                            putJsonObject("date") { put("type", "string") }
                            putJsonObject("time") { put("type", "string") }
                            putJsonObject("title") { put("type", "string") }
                            putJsonObject("group_id") { put("type", "string") }
                            put("items", McpToolSchemas.mealItemsArraySchema())
                        }
                        putJsonArray("required") {
                            add(JsonPrimitive("date"))
                            add(JsonPrimitive("time"))
                            add(JsonPrimitive("title"))
                            add(JsonPrimitive("items"))
                        }
                    }
                    putJsonObject("idempotency_key") { put("type", "string") }
                },
            required = listOf("operation"),
        )

    private fun setDayKindTool() =
        McpToolSchemas.tool(
            name = "set_day_kind",
            description = "Set a calendar date (up to today + 7) to TRAINING or REST for the active training split.",
            properties =
                buildJsonObject {
                    putJsonObject("date") { put("type", "string") }
                    putJsonObject("kind") {
                        put("type", "string")
                        putJsonArray("enum") {
                            add(JsonPrimitive("TRAINING"))
                            add(JsonPrimitive("REST"))
                        }
                    }
                    putJsonObject("idempotency_key") { put("type", "string") }
                },
            required = listOf("date", "kind"),
        )

    private fun queueWeightTool() =
        McpToolSchemas.tool(
            name = "queue_weight",
            description = "Queue a body-weight weigh-in (kg) for today or a past date with an explicit measured_at timestamp.",
            properties =
                buildJsonObject {
                    putJsonObject("date") { put("type", "string") }
                    putJsonObject("weight_kg") { put("type", "number") }
                    putJsonObject("measured_at_ms") {
                        put("type", "integer")
                        put("description", "Epoch milliseconds when measured (defaults to server now).")
                    }
                    putJsonObject("idempotency_key") { put("type", "string") }
                },
            required = listOf("date", "weight_kg"),
        )
}
