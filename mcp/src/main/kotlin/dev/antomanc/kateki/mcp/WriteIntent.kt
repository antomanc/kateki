package dev.antomanc.kateki.mcp

import androidx.sqlite.SQLiteConnection
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncOverlayState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

internal class WriteConflict(val code: String, message: String) : IllegalStateException(message)

internal fun conflict(): Nothing = throw WriteConflict("CONFLICT", "Refresh get_day and check the current meal before retrying.")

private fun canonical(value: JsonElement): JsonElement =
    when (value) {
        is JsonObject -> JsonObject(value.toSortedMap().mapValues { canonical(it.value) })
        is JsonArray -> JsonArray(value.map(::canonical))
        is JsonPrimitive -> value
    }

internal fun intent(tool: String, args: JsonObject): String {
    val normalized = canonical(JsonObject(args - "preview" - "idempotency_key"))
    return MessageDigest.getInstance("SHA-256").digest("$tool:$normalized".toByteArray()).toHexString()
}

internal fun SQLiteConnection.remember(command: SyncCommand, digest: String) {
    if (command.idempotencyKey.isNullOrBlank()) return
    prepare("INSERT INTO write_intents(command_id,digest) VALUES (?,?)").use {
        it.bindAll(command.commandId, digest)
        it.step()
    }
}

internal fun SQLiteConnection.retry(key: String?, digest: String, epoch: String): SyncCommand? {
    if (key.isNullOrBlank()) return null
    val previous = InboxQueries.findByIdempotencyKey(this, key) ?: return null
    prepare("SELECT digest FROM write_intents WHERE command_id = ?").use {
        it.bindAll(previous.commandId)
        if (previous.syncEpoch != epoch || !it.step() || it.getText(0) != digest) {
            throw WriteConflict("IDEMPOTENCY_CONFLICT", "Key already used. Check get_sync_status before choosing a new key.")
        }
    }
    return previous
}

internal fun SyncOverlayState.checkTarget(command: SyncCommand) {
    if (command is SyncCommand.Memory) {
        if (dev.antomanc.kateki.core.sync.AGENT_MEMORY !in
            snapshot.capabilities
        ) {
            throw WriteConflict("UNSUPPORTED", "Update and sync the phone.")
        }
        if (snapshot.agentMemory[command.key] != command.expected) conflict()
        return
    }
    if (command is SyncCommand.MealBatch) {
        if (dev.antomanc.kateki.core.sync.MEAL_BATCH !in snapshot.capabilities) {
            throw WriteConflict("UNSUPPORTED", "Update and sync the Android app to enable atomic meal batches.")
        }
        command.changes.forEach { checkTarget(it) }
        return
    }
    val target = command.targetOrNull() ?: return
    checkMealTarget(target)
}

private fun SyncOverlayState.checkMealTarget(target: SyncMealTarget) {
    val entry =
        meals.singleOrNull {
            when (target) {
                is SyncMealTarget.SyncedMeal -> it.mealId == target.mealId && it.date.toString() == target.expectedDate
                is SyncMealTarget.PendingCommand -> it.commandId == target.commandId
            }
        }
    if (entry == null || entry.meal.status != MealStatus.READY ||
        entry.fingerprint !=
        when (target) {
            is SyncMealTarget.PendingCommand -> target.expectedFingerprint
            is SyncMealTarget.SyncedMeal -> target.expectedFingerprint
        }
    ) {
        conflict()
    }
}

internal suspend fun StateStore.replay(tool: String, args: JsonObject): ToolCallResult? {
    val key = (args["idempotency_key"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    val previous =
        withDb { db ->
            val epoch = SnapshotQueries.currentMeta(db)?.syncEpoch ?: return@withDb null
            db.retry(key, intent(tool, args), epoch)
        } ?: return null
    return ToolCallResult(
        kotlinx.serialization.json.buildJsonObject {
            put("commandId", JsonPrimitive(previous.commandId))
            put("deduplicated", JsonPrimitive(true))
            put("simulationMode", JsonPrimitive(simulationMode))
            previous.newDraft()?.let {
                put(
                    "fingerprint",
                    JsonPrimitive(
                        dev.antomanc.kateki.core.sync.SyncFingerprint
                            .of(it),
                    ),
                )
            }
        },
    )
}
