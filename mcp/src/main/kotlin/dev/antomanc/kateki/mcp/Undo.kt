package dev.antomanc.kateki.mcp

import androidx.sqlite.SQLiteConnection
import dev.antomanc.kateki.core.sync.MAX_BATCH_CHANGES
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncMeal
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncOverlayState
import dev.antomanc.kateki.core.sync.asDraft
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

private const val ACTIVITY_LIMIT = 20
private const val RETENTION_DAYS = 30L
private const val RECENT_MINUTES = 10L

@Serializable
internal data class UndoItem(
    val id: String,
    val before: SyncMealDraft?,
    val after: SyncMealDraft?,
    val mealId: String? = null,
)

internal fun SQLiteConnection.recordUndo(command: SyncCommand, state: SyncOverlayState, now: Instant) {
    prepare("DELETE FROM undo_items WHERE created_ms < ?").use {
        it.bindAll(now.minus(RETENTION_DAYS, ChronoUnit.DAYS).toEpochMilli())
        it.step()
    }
    val changes = (command as? SyncCommand.MealBatch)?.changes ?: listOf(command)
    for (change in changes) {
        val target = change.targetOrNull()
        val entry = state.meals.singleOrNull { it.isTarget(target) }
        val item = UndoItem(change.commandId, entry?.meal?.asDraft(entry.date), change.newDraft(), entry?.mealId)
        if (item.before == null && item.after == null) continue
        prepare("INSERT INTO undo_items(parent,id,created_ms,payload) VALUES(?,?,?,?)").use {
            it.bindAll(command.commandId, item.id, now.toEpochMilli(), SyncJson.encodeToString(UndoItem.serializer(), item))
            it.step()
        }
    }
}

internal fun SQLiteConnection.resolveUndo(id: String, mealId: String?) {
    prepare("UPDATE undo_items SET meal_id=? WHERE id=? AND meal_id IS NULL").use {
        it.bindAll(mealId, id)
        it.step()
    }
}

internal suspend fun StateStore.undo(args: JsonObject): ToolCallResult =
    withDb { db ->
        inTransaction(db) {
            val state = overlay(db) ?: conflict()
            val epoch = state.snapshot.syncEpoch
            val now = clock.instant()
            val preview = args.bool("preview") == true
            val key = args.str("idempotency_key")
            val digest = intent("undo", args)
            if (!preview) db.retry(key, digest, epoch)?.let { return@inTransaction undoResult(it.commandId, true) }
            val ids = undoIds(db, args, now)
            val inverse = ids.flatMap { db.inverse(it, epoch, now) }
            if (inverse.size !in 1..MAX_BATCH_CHANGES) invalid("Choose a smaller group of confirmed meal operations.")
            val targets = inverse.mapNotNull { it.targetOrNull() }
            if (targets.distinct().size != targets.size) conflict()
            val command =
                when (val only = inverse.singleOrNull()) {
                    is SyncCommand.QueueMeal -> only.copy(idempotencyKey = key)
                    is SyncCommand.DeleteMeal -> only.copy(idempotencyKey = key)
                    is SyncCommand.ReplaceMeal -> only.copy(idempotencyKey = key)
                    else -> SyncCommand.MealBatch(UUID.randomUUID().toString(), epoch, now.toString(), key, inverse)
                }
            state.checkTarget(command)
            if (preview) return@inTransaction state.previewUndo(inverse)
            db.remember(command, digest)
            enqueueNew(db, command)
            ids.forEach { id ->
                db.prepare("UPDATE undo_items SET undone_by=? WHERE parent=?").use {
                    it.bindAll(command.commandId, id)
                    it.step()
                }
            }
            undoResult(command.commandId, false)
        }
    }

private fun undoResult(id: String, retry: Boolean) =
    ToolCallResult(
        buildJsonObject {
            put("commandId", id)
            put("deduplicated", retry)
        },
    )

private fun SQLiteConnection.inverse(id: String, epoch: String, now: Instant): List<SyncCommand> {
    val status = InboxQueries.commandStatus(this, id)
    if (status?.syncEpoch != epoch || status.status != "APPLIED") invalid("Wait for a confirmed operation in the current pairing.")
    val result = mutableListOf<SyncCommand>()
    prepare("SELECT payload,meal_id FROM undo_items WHERE parent=? AND created_ms>=? AND undone_by IS NULL").use { st ->
        st.bindAll(id, now.minus(RETENTION_DAYS, ChronoUnit.DAYS).toEpochMilli())
        while (st.step()) {
            val item = SyncJson.decodeFromString(UndoItem.serializer(), st.getText(0))
            if (st.isNull(1)) invalid("No confirmed phone meal for this operation.")
            val mealId = st.getText(1)
            val cid = UUID.randomUUID().toString()
            val after = item.after
            result +=
                if (after == null) {
                    SyncCommand.QueueMeal(cid, epoch, now.toString(), meal = requireNotNull(item.before))
                } else {
                    val target = SyncMealTarget.SyncedMeal(mealId, after.date, SyncFingerprint.of(after))
                    if (item.before == null) {
                        SyncCommand.DeleteMeal(cid, epoch, now.toString(), target = target)
                    } else {
                        SyncCommand.ReplaceMeal(cid, epoch, now.toString(), target = target, replacement = item.before)
                    }
                }
        }
    }
    if (result.isEmpty()) invalid("No reversible meal changes within 30 days.")
    return result
}

internal fun undoSchema() =
    McpToolSchemas.tool(
        "undo",
        "[WRITE — supports preview=true] Reverse confirmed meal operations within 30 days. " +
            "Use command_id or last_ten_minutes. Deleted rows get new IDs without photos.",
        buildJsonObject {
            putJsonObject("command_id") { put("type", "string") }
            putJsonObject("last_ten_minutes") { put("type", "boolean") }
            putJsonObject("idempotency_key") { put("type", "string") }
        },
    )

private fun undoIds(db: SQLiteConnection, args: JsonObject, now: Instant): List<String> {
    if (args.bool("last_ten_minutes") != true) return listOf(args.str("command_id") ?: invalid("Choose command_id or last_ten_minutes."))
    if ("command_id" in args) invalid("Choose only one undo mode.")
    val cutoff = now.minus(RECENT_MINUTES, ChronoUnit.MINUTES)
    val recent = InboxQueries.recentStatuses(db, MAX_BATCH_CHANGES + 1).filter { !Instant.parse(it.createdAt).isBefore(cutoff) }
    if (recent.size > MAX_BATCH_CHANGES) invalid("Select individual operations.")
    return recent.filter { it.status == "APPLIED" }.map { it.commandId }
}

internal fun SQLiteConnection.activity(now: Instant, meals: Map<String, SyncMeal>): List<dev.antomanc.kateki.core.sync.AgentActivity> =
    InboxQueries.recentStatuses(this, ACTIVITY_LIMIT).map { status ->
        val titles = mutableListOf<String>()
        val current = mutableListOf<String>()
        val proposed = mutableListOf<String>()
        var reversible = true
        prepare("SELECT payload,meal_id,undone_by FROM undo_items WHERE parent=? AND created_ms>=?").use { st ->
            st.bindAll(status.commandId, now.minus(RETENTION_DAYS, ChronoUnit.DAYS).toEpochMilli())
            while (st.step()) {
                val item = SyncJson.decodeFromString(UndoItem.serializer(), st.getText(0))
                titles += listOfNotNull(item.before?.title, item.after?.title).distinct().joinToString(" → ")
                val confirmed = if (st.isNull(1)) null else st.getText(1)
                val unchanged = item.after == null || meals[confirmed]?.fingerprint == SyncFingerprint.of(item.after)
                reversible = reversible && confirmed != null && st.isNull(2) && unchanged
                if (status.status == "CONFLICT") {
                    current += meals[item.mealId]?.summary() ?: "—"
                    proposed += item.after?.summary() ?: "—"
                }
            }
        }
        dev.antomanc.kateki.core.sync
            .AgentActivity(
                status.commandId,
                status.createdAt,
                status.status,
                titles.joinToString(", "),
                status.status == "APPLIED" && titles.isNotEmpty() && reversible,
                current.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                proposed.takeIf { it.isNotEmpty() }?.joinToString("\n"),
            )
    }

private fun SyncMealDraft.summary(): String =
    "$date · $time · $title\n" + items.joinToString(" · ") { "${it.name} ${it.grams} g" }

private fun SyncMeal.summary() = SyncMealDraft(date, time, title, groupId, items).summary()

private fun SyncOverlayState.previewUndo(changes: List<SyncCommand>) =
    ToolCallResult(
        buildJsonObject {
            putJsonArray("changes") {
                changes.forEach { change ->
                    val entry = meals.singleOrNull { it.isTarget(change.targetOrNull()) }
                    add(
                        buildJsonObject {
                            entry?.let { put("before", it.meal.asDraft(it.date).summary()) }
                            change.newDraft()?.let { put("after", it.summary()) }
                        },
                    )
                }
            }
        },
    )
