package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.int
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.time.Clock
import java.time.LocalDateTime

private const val DEFAULT_COACH_DAYS = 7
private const val MAX_COACH_DAYS = 28

internal suspend fun StateStore.context(args: JsonObject, clock: Clock, readOnly: Boolean): ToolCallResult {
    val overlay = currentOverlay() ?: return McpToolExecutor.noSnapshotError()
    val now = LocalDateTime.now(clock.withZone(overlay.zoneId))
    val today = now.toLocalDate()
    val snapshot = overlay.snapshot
    val day =
        McpJsonFormatters.dayView(
            overlay.dayView(today, today),
            snapshot,
            simulationMode,
            now,
            true,
            emptyMap(),
            args.nutrientSelection(),
        )
    val recent = recentStatuses()
    val pending = pendingCommands().size
    val includeCoach = args.bool("include_coach") == true
    return ToolCallResult(
        buildJsonObject {
            day.forEach { (key, value) -> if (key !in setOf("meals", "hours")) put(key, value) }
            put("readOnly", readOnly)
            put("dietProfile", snapshot.settings.dietProfile.name)
            put("dietNotes", snapshot.settings.dietNotes)
            put("preferences", SyncJson.encodeToJsonElement(snapshot.records().filter { it.section == "preference" }))
            put("pendingCommands", pending)
            put("recentConflicts", SyncJson.encodeToJsonElement(recent.filter { it.status == "CONFLICT" }.map { it.commandId }))
            put("tools", SyncJson.encodeToJsonElement(McpToolSchemas.allTools(readOnly).map { (it as JsonObject)["name"] }))
            put("snapshotSchema", snapshot.schemaVersion)
            put("phoneCapabilities", SyncJson.encodeToJsonElement(snapshot.capabilities))
            if (args.bool("nutrient_catalog") == true) put("nutrientCatalog", nutrientCatalog())
            snapshot.phases.firstOrNull { it.endDate == null }?.let { put("activePhase", SyncJson.encodeToJsonElement(it)) }
            if (includeCoach) {
                val days = (args.int("coach_days") ?: DEFAULT_COACH_DAYS).coerceIn(1, MAX_COACH_DAYS)
                val includeMarkdown = args.bool("include_markdown") == true
                val coachInput = overlay.coachInput(today = today, daysWindow = days, throughTime = now.toLocalTime())
                put(
                    "coach",
                    McpJsonFormatters.coachContext(
                        input = coachInput,
                        today = today,
                        capturedAt = snapshot.capturedAt,
                        simulationMode = simulationMode,
                        includeMarkdown = includeMarkdown,
                    ),
                )
            }
        },
    )
}
