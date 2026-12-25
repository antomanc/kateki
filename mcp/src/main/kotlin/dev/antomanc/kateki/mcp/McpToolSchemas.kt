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
            "undo",
            "manage_memory",
            "edit_meal",
            "optimize_day",
            "queue_meal",
            "add_meal_items",
            "adjust_meal",
            "delete_or_replace_meal",
            "set_day_kind",
            "queue_weight",
        )

    fun allTools(readOnly: Boolean): JsonArray =
        buildJsonArray {
            add(
                tool(
                    "get_context",
                    "[READ] Start here for local time, targets, planned and eaten intake, preferences, sync and available tools. " +
                        "Pass include_coach=true for adaptive TDEE, weight trend, guardrails, watch nutrients and recent daily logs.",
                    buildJsonObject {
                        putJsonObject("nutrient_catalog") { put("type", "boolean") }
                        putJsonObject("include_coach") {
                            put("type", "boolean")
                            put(
                                "description",
                                "Include adaptive metabolic/coaching context (TDEE, EWMA weight, guardrails, watch nutrients, daily logs).",
                            )
                        }
                        putJsonObject("coach_days") {
                            put("type", "integer")
                            put("description", "Daily log window when include_coach=true (default 7, range 1..28).")
                        }
                        putJsonObject("include_markdown") {
                            put("type", "boolean")
                            put("description", "Include compact CoachSummary Markdown inside coach when include_coach=true.")
                        }
                    },
                ),
            )
            add(getDayTool())
            add(reportSchema())
            add(solveAlternativesSchema())
            add(
                tool(
                    "get_shopping_list",
                    "[READ] Upcoming meals from date (default today) for days (default 1), minus unexpired stock.",
                    buildJsonObject {
                        putJsonObject("date") { put("type", "string") }
                        putJsonObject("days") { put("type", "integer") }
                    },
                ),
            )
            add(getPantryAndPresetsTool())
            add(searchFoodsTool())
            add(lookupOffTool())
            add(fitPortionsTool())
            add(getSyncStatusTool())
            if (!readOnly) {
                McpWriteToolSchemas.all().forEach(::add)
            }
        }

    private val DESTRUCTIVE_TOOL_NAMES: Set<String> =
        setOf("delete_or_replace_meal", "edit_meal", "undo", "manage_memory")

    private val IDEMPOTENT_WRITE_TOOL_NAMES: Set<String> =
        setOf("set_day_kind")

    private val OPEN_WORLD_TOOL_NAMES: Set<String> =
        setOf("lookup_off", "search_foods")

    private val SEARCH_NUTRIENT_TOOL_NAMES: Set<String> =
        setOf("search_foods", "lookup_off", "get_pantry_and_presets")

    internal fun tool(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String> = emptyList(),
    ): JsonObject =
        buildJsonObject {
            put("name", name)
            put("description", description)
            putJsonObject("annotations") {
                val isWrite = name in WRITE_TOOL_NAMES
                put("readOnlyHint", !isWrite)
                put("destructiveHint", name in DESTRUCTIVE_TOOL_NAMES)
                put("idempotentHint", !isWrite || name in IDEMPOTENT_WRITE_TOOL_NAMES)
                put("openWorldHint", name in OPEN_WORLD_TOOL_NAMES)
            }
            putJsonObject("inputSchema") {
                put("type", "object")
                putJsonObject("properties") {
                    properties.forEach { (key, value) -> put(key, value) }
                    if (name in
                        setOf(
                            "get_context",
                            "get_day",
                            "queue_meal",
                            "fit_portions",
                            "adjust_meal",
                            "optimize_day",
                            "add_meal_items",
                            "delete_or_replace_meal",
                            "edit_meal",
                            "get_report",
                            "solve_alternatives",
                            "plan_days",
                            "find_substitutions",
                        )
                    ) {
                        putJsonObject("nutrients") {
                            put("type", "array")
                            putJsonObject("items") { put("type", "string") }
                            put("description", "Stable nutrient IDs. Defaults to fiber. Use [all] for full detail or [] to omit.")
                        }
                    } else if (name in SEARCH_NUTRIENT_TOOL_NAMES) {
                        putJsonObject("nutrients") {
                            put("type", "array")
                            putJsonObject("items") { put("type", "string") }
                            put("description", "Optional nutrient IDs to include per 100 g (default [] omitted; use [all] for full panel).")
                        }
                    }
                    if (name in WRITE_TOOL_NAMES) putJsonObject("preview") { put("type", "boolean") }
                }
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
                        put("description", "Ref from search (db:, mem:, preset:, off:, custom:) or ai with per-100g macros.")
                    }
                    if (!includePinned) {
                        putJsonObject("source") {
                            put("type", "object")
                            put("description", "Attribution for ai macros. type='label' records USER_LABEL (deduplicated by barcode/name).")
                            putJsonObject("properties") {
                                putJsonObject("type") {
                                    put("type", "string")
                                    putJsonArray("enum") { listOf("label", "web", "off", "estimate").forEach { add(JsonPrimitive(it)) } }
                                }
                                putJsonObject("barcode") { put("type", "string") }
                                putJsonObject("url") { put("type", "string") }
                                putJsonObject("note") { put("type", "string") }
                            }
                            putJsonArray("required") { add(JsonPrimitive("type")) }
                        }
                        put("label_nutrients_per_100g", labelNutrientsSchema())
                        putJsonObject("save_to_pantry") {
                            put("type", "boolean")
                            put("description", "Save custom food for reuse by barcode/name (reuses existing ref if already saved).")
                        }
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
                "[READ] Read day totals and meals (eaten/remaining so far, planned/remainingAfterPlanned for later). " +
                    "Use summary_only=true (and include_meals=false for totals-only) on quick checks; omit for fingerprints/items.",
            properties =
                buildJsonObject {
                    putJsonObject("summary_only") { put("type", "boolean") }
                    putJsonObject("include_meals") {
                        put("type", "boolean")
                        put("description", "Default true. Set false with summary_only=true for a minimal budget-only response.")
                    }
                    putJsonObject("date") {
                        put("type", "string")
                        put("description", "ISO date YYYY-MM-DD. Defaults to today in the phone's timezone.")
                    }
                },
        )

    private fun getPantryAndPresetsTool() =
        tool(
            name = "get_pantry_and_presets",
            description = "[READ] Usual foods, presets, scanned products and saved custom foods. Does not indicate stock.",
            properties = buildJsonObject {},
        )

    private fun searchFoodsTool() =
        tool(
            name = "search_foods",
            description =
                "[READ] Use for whole foods, staples, presets and saved custom foods (diet-aware FTS5). " +
                    "For packaged/branded products prefer lookup_off with barcode. Pass query or up to 12 queries.",
            properties =
                buildJsonObject {
                    putJsonObject("queries") {
                        put("type", "array")
                        put("maxItems", FoodQueries.MAX_BATCH)
                        putJsonObject("items") { put("type", "string") }
                    }
                    putJsonObject("off_fallback") {
                        put("type", "boolean")
                        put("description", "Send weak searches to Open Food Facts (opt-in, up to three distinct queries).")
                    }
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
                        put("description", "Max hits per query (default 8 single, 3 batch, max 20).")
                    }
                },
        )

    private fun lookupOffTool() =
        tool(
            name = "lookup_off",
            description =
                "[READ] Use first for packaged/branded products: checks saved custom labels and pantry by barcode, " +
                    "then Open Food Facts. Returns found=false and suggestedAction when missing.",
            properties =
                buildJsonObject {
                    putJsonObject("barcode") {
                        put("type", "string")
                        put("description", "EAN/UPC barcode digits (preferred).")
                    }
                    putJsonObject("query") {
                        put("type", "string")
                        put("description", "Short brand or product name when barcode is unknown.")
                    }
                },
        )

    private fun fitPortionsTool() =
        tool(
            name = "fit_portions",
            description =
                "[PREVIEW — no writes] Use when dosing a new/hypothetical ingredient list to hit target kcal/macros " +
                    "before queue_meal. To adjust an existing meal use adjust_meal; to compare options use solve_alternatives.",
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
                "[READ] Check snapshot freshness, pending inbox count, and command receipts. " +
                    "Pass command_id for one command or recent_limit (default 5, 0..20) for compact status checks.",
            properties =
                buildJsonObject {
                    putJsonObject("diagnostics") { put("type", "boolean") }
                    putJsonObject("command_id") {
                        put("type", "string")
                        put("description", "Optional specific command_id to inspect.")
                    }
                    putJsonObject("recent_limit") {
                        put("type", "integer")
                        put("description", "Recent commands to include when command_id is omitted (default 5, 0..20).")
                    }
                },
        )
}

internal object McpWriteToolSchemas {
    fun all(): List<JsonObject> =
        listOf(
            optimizeDaySchema(),
            queueMealTool(),
            editSchema(),
            memorySchema(),
            undoSchema(),
            McpToolSchemas.tool(
                name = "add_meal_items",
                description =
                    "[WRITE — supports preview=true] Use ONLY to append grounded items to an existing READY meal without " +
                        "changing title/time/order. To also rename, remove, or reorder use edit_meal.",
                properties =
                    buildJsonObject {
                        putJsonObject("meal_id") { put("type", "string") }
                        putJsonObject("command_id") { put("type", "string") }
                        putJsonObject("expected_fingerprint") { put("type", "string") }
                        putJsonObject("preview") { put("type", "boolean") }
                        putJsonObject("idempotency_key") { put("type", "string") }
                        put("items", McpToolSchemas.mealItemsArraySchema())
                    },
                required = listOf("expected_fingerprint", "items"),
            ),
            adjustMealTool(),
            deleteOrReplaceMealTool(),
            setDayKindTool(),
            queueWeightTool(),
        )

    private fun adjustMealTool() =
        McpToolSchemas.tool(
            name = "adjust_meal",
            description =
                "[WRITE — supports preview=true] Use when changing grams (set_grams) or fitting a SINGLE existing READY meal " +
                    "to meal/day kcal, protein, macro or fiber targets/bounds with optional pinned_indices. " +
                    "For multiple meals at once use optimize_day; to rename/remove/reorder use edit_meal.",
            properties =
                buildJsonObject {
                    putJsonObject("meal_id") { put("type", "string") }
                    putJsonObject("command_id") { put("type", "string") }
                    putJsonObject("expected_fingerprint") { put("type", "string") }
                    putJsonObject("target_kcal") { put("type", "integer") }
                    putJsonObject("target_day_kcal") { put("type", "integer") }
                    putJsonObject("target_protein") { put("type", "integer") }
                    putJsonObject("target_day_protein") { put("type", "integer") }
                    putJsonObject("target_carbs") { put("type", "integer") }
                    putJsonObject("target_fat") { put("type", "integer") }
                    putJsonObject("min_kcal") { put("type", "integer") }
                    putJsonObject("max_kcal") { put("type", "integer") }
                    putJsonObject("min_protein") { put("type", "integer") }
                    putJsonObject("max_carbs") { put("type", "integer") }
                    putJsonObject("max_fat") { put("type", "integer") }
                    putJsonObject("min_fiber") { put("type", "number") }
                    putJsonObject("max_fiber") { put("type", "number") }
                    putJsonObject("pinned_indices") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "integer") }
                    }
                    putJsonObject("set_grams") {
                        put("type", "object")
                        putJsonObject("additionalProperties") { put("type", "number") }
                    }
                    putJsonObject("preview") { put("type", "boolean") }
                    putJsonObject("idempotency_key") { put("type", "string") }
                },
            required = listOf("expected_fingerprint"),
        )

    private fun queueMealTool() =
        McpToolSchemas.tool(
            name = "queue_meal",
            description =
                "[WRITE — supports preview=true] Use when logging a NEW READY meal (today or up to +7 days). " +
                    "Pass grounded refs (db:, mem:, preset:, off:, custom:) or ref='ai' with source.type='label'/'estimate'.",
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
                "[WRITE — supports preview=true] Use to delete a READY meal or replace its entire item list at once. " +
                    "For incremental edits (rename, remove, reorder, batch) prefer edit_meal.",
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
            description =
                "[WRITE — supports preview=true] Set a calendar date (up to today + 7) " +
                    "to TRAINING or REST for the active training split.",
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
            description =
                "[WRITE — supports preview=true] Queue a body-weight weigh-in (kg) for today or a past date " +
                    "with an explicit measured_at timestamp.",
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

private fun labelNutrientsSchema() =
    buildJsonObject {
        put("type", "object")
        put("description", "Only explicit user-transcribed label values, with source.type=label. Never estimate.")
        putJsonObject("additionalProperties") {
            put("type", "number")
            put("minimum", 0)
        }
    }
