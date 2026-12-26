package dev.antomanc.kateki.core.data.sync

import androidx.room3.deferredTransaction
import androidx.room3.immediateTransaction
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.db.DayKindEntity
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.SyncReceiptEntity
import dev.antomanc.kateki.core.data.db.WeightLogEntity
import dev.antomanc.kateki.core.data.db.toEntity
import dev.antomanc.kateki.core.data.db.toKey
import dev.antomanc.kateki.core.data.db.toModel
import dev.antomanc.kateki.core.data.health.HealthRecordKind
import dev.antomanc.kateki.core.data.plan.toModel
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.sync.AGENT_MEMORY
import dev.antomanc.kateki.core.sync.AgentRecord
import dev.antomanc.kateki.core.sync.MAX_BATCH_CHANGES
import dev.antomanc.kateki.core.sync.MEAL_BATCH
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncDayKind
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncReceipt
import dev.antomanc.kateki.core.sync.SyncReceiptStatus
import dev.antomanc.kateki.core.sync.SyncSettings
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.applyRecord
import dev.antomanc.kateki.core.sync.asDraft
import dev.antomanc.kateki.core.sync.mergeIndependent
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.core.sync.toSyncBudget
import dev.antomanc.kateki.core.sync.toSyncCheckIn
import dev.antomanc.kateki.core.sync.toSyncMeal
import dev.antomanc.kateki.core.sync.toSyncMemory
import dev.antomanc.kateki.core.sync.toSyncPhase
import dev.antomanc.kateki.core.sync.toSyncPlanSettings
import dev.antomanc.kateki.core.sync.toSyncPreset
import dev.antomanc.kateki.core.sync.toSyncSupplement
import dev.antomanc.kateki.core.sync.toSyncWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

private const val RECONNECT_MS = 30000L
private const val SELF_WRITE_GRACE_MS = 1_500L
private val SYNCED_TABLES =
    arrayOf(
        "meals",
        "meal_items",
        "food_presets",
        "user_food_memory",
        "weight_logs",
        "plan_budgets",
        "day_kinds",
        "phases",
        "check_in_logs",
    )

/** Outcome of one [RemoteSyncEngine.syncNow] run. */
sealed interface RemoteSyncResult {
    data object Skipped : RemoteSyncResult

    data class Synced(
        val appliedCommands: Int,
        val snapshotRevision: Long,
    ) : RemoteSyncResult

    data class Failed(
        val message: String,
    ) : RemoteSyncResult
}

/**
 * Coordinates the Android side of Kateki's Snapshot + Inbox sync protocol.
 *
 * Guarantees:
 * - Only one sync runs at a time ([mutex]).
 * - Each inbox command is applied atomically with its [SyncReceiptEntity] and any deferred
 *   `health_pending` marker inside a single Room write transaction.
 * - `ReplaceMeal` / `DeleteMeal` verify `status == READY`, `expectedDate`, and canonical
 *   [SyncFingerprint] inside the transaction, returning `CONFLICT` without mutating on mismatch.
 * - Snapshots are captured in one consistent Room read transaction and uploaded together with
 *   all un-uploaded receipts via `PUT /sync/snapshot`.
 */
class RemoteSyncEngine(
    private val database: KatekiDatabase,
    private val settings: SettingsRepository,
    private val syncConfig: RemoteSyncConfigRepository,
    private val tokenStore: SyncTokenStore,
    private val transport: RemoteSyncTransport,
    private val ids: IdSource,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val onHealthChanged: suspend () -> Unit = {},
) {
    internal val notices = kotlinx.coroutines.flow.MutableSharedFlow<AgentNotice>(extraBufferCapacity = 1)
    val changes: kotlinx.coroutines.flow.SharedFlow<AgentNotice> = notices
    private val mutableActivity = kotlinx.coroutines.flow.MutableStateFlow<List<dev.antomanc.kateki.core.sync.AgentActivity>>(emptyList())
    val activity: kotlinx.coroutines.flow.StateFlow<List<dev.antomanc.kateki.core.sync.AgentActivity>> = mutableActivity

    suspend fun undo(id: String) {
        val config = syncConfig.current()
        val token = tokenStore.read() ?: return
        if (!config.isReady || mutableActivity.value.none { it.id == id && it.canUndo }) return
        val accepted =
            try {
                transport.undo(config.serverUrl, token, id)
            } catch (_: SyncTransportException) {
                false
            }
        if (accepted) syncNow() else syncConfig.update { it.copy(lastError = "Undo unavailable") }
    }

    private val mutex = Mutex()
    private val applier = InboxCommandApplier(database, ids, clock, settings)
    private val suppressAutoSyncUntilMs = AtomicLong(0L)

    /**
     * Emits whenever any synced Room table or synced settings slice changes locally, ignoring
     * writes performed by [executeSync] itself so applying an inbox command never triggers a
     * redundant follow-up upload.
     */
    fun observeLocalMutations(): Flow<Unit> {
        val roomChanges =
            database.invalidationTracker
                .createFlow(*SYNCED_TABLES, emitInitialState = false)
                .map { }
        val settingsChanges =
            settings.settings
                .map { Triple(it.diet, it.plan, it.supplements) to it.agentMemory }
                .distinctUntilChanged()
                .drop(1)
                .map { }
        return merge(roomChanges, settingsChanges)
            .filter { !mutex.isLocked && clock.millis() >= suppressAutoSyncUntilMs.get() }
    }

    suspend fun whileResumed() {
        syncConfig.config.map { it.serverUrl.takeIf { _ -> it.isReady } }.distinctUntilChanged().collectLatest { url ->
            if (url != null) {
                syncNow()
                watch(url)
            }
        }
    }

    private suspend fun watch(url: String) {
        while (true) {
            val token = tokenStore.read()?.takeIf { it.isNotBlank() } ?: return
            try {
                when (transport.awaitChanges(url, token)) {
                    null -> return
                    true -> if (syncNow() is RemoteSyncResult.Failed) delay(RECONNECT_MS)
                    false -> Unit
                }
            } catch (_: SyncTransportException) {
                delay(RECONNECT_MS)
            }
        }
    }

    suspend fun syncNow(): RemoteSyncResult =
        mutex.withLock {
            val config = syncConfig.ensureIdentity()
            if (!config.isReady) return@withLock RemoteSyncResult.Skipped
            val token = tokenStore.read()?.takeIf { it.isNotBlank() } ?: return@withLock RemoteSyncResult.Skipped
            try {
                executeSync(config, token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncTransportException) {
                val msg = e.message ?: "Sync failed"
                syncConfig.update { it.copy(lastError = msg) }
                RemoteSyncResult.Failed(msg)
            }
        }

    /**
     * Serializes a full notebook restore against sync. Rotates `syncEpoch` before the restore
     * begins so even a partial failure after the Room transaction cannot replay old-epoch commands.
     */
    suspend fun <T> runExclusiveRestore(block: suspend () -> T): T =
        mutex.withLock {
            mutableActivity.value = emptyList()
            syncConfig.rotateEpoch()
            try {
                block()
            } finally {
                database.syncReceipts().clearAll()
            }
        }

    /** Called after a full backup restore: rotates `syncEpoch` and clears old local receipts. */
    suspend fun onNotebookRestored() {
        mutex.withLock {
            database.syncReceipts().clearAll()
            syncConfig.rotateEpoch()
        }
    }

    /**
     * Explicitly binds a new server URL. Changing the destination clears the stored sync token,
     * wipes local command receipts, and rotates `syncEpoch` so credentials or old commands never
     * cross servers.
     */
    suspend fun rebindServerUrl(newUrl: String) {
        val normalized = newUrl.trim().trimEnd('/')
        mutex.withLock {
            mutableActivity.value = emptyList()
            val current = syncConfig.ensureIdentity()
            if (current.serverUrl != normalized) {
                tokenStore.write(null)
                database.syncReceipts().clearAll()
                syncConfig.rotateEpoch()
                syncConfig.update { it.copy(serverUrl = normalized, lastSuccessMs = null, lastError = null) }
            }
        }
    }

    private suspend fun executeSync(
        config: RemoteSyncConfig,
        token: String,
    ): RemoteSyncResult.Synced {
        val inbox = transport.fetchInbox(config.serverUrl, token)
        val userSettings = settings.settings.first()
        var appliedCount = 0
        var healthTouched = false
        if (inbox != null && inbox.syncEpoch == config.syncEpoch) {
            for (command in inbox.commands) {
                if (command.syncEpoch != config.syncEpoch) continue
                val result = applier.applyIfNew(command, userSettings)
                if (result.applied) appliedCount++
                if (result.touchedHealth) healthTouched = true
            }
            if (appliedCount > 0) {
                suppressAutoSyncUntilMs.set(clock.millis() + SELF_WRITE_GRACE_MS)
            }
        }
        if (healthTouched) onHealthChanged()
        val nextRevision = config.snapshotRevision + 1L
        val (snapshot, pendingReceipts) = captureSnapshotAndReceipts(config, nextRevision, settings.settings.first())
        val upload = SyncSnapshotUpload(snapshot = snapshot, receipts = pendingReceipts.map { it.toProtocol() })
        val ack = transport.uploadSnapshot(config.serverUrl, token, upload)
        mutableActivity.value = ack.activity
        notifyDiary(ack.activity, upload.receipts)
        val products = ack.savedProducts.filterKeys { it.startsWith("custom:") }
        if (products.any { (key, value) -> snapshot.agentMemory[key] != value }) {
            suppressAutoSyncUntilMs.set(clock.millis() + SELF_WRITE_GRACE_MS)
            settings.update { it.copy(agentMemory = it.agentMemory + products) }
        }
        if (pendingReceipts.isNotEmpty()) {
            database.syncReceipts().markUploaded(pendingReceipts.map { it.commandId })
        }
        syncConfig.update {
            it.copy(
                snapshotRevision = ack.acceptedRevision,
                lastSuccessMs = clock.millis(),
                lastError = null,
            )
        }
        return RemoteSyncResult.Synced(appliedCount, ack.acceptedRevision)
    }

    private suspend fun captureSnapshotAndReceipts(
        config: RemoteSyncConfig,
        revision: Long,
        userSettings: UserSettings,
    ): Pair<SyncSnapshotV1, List<SyncReceiptEntity>> {
        val zone = clock.zone
        val dao = database.backup()
        val receiptsDao = database.syncReceipts()
        return database.useReaderConnection { connection ->
            connection.deferredTransaction {
                val meals = dao.meals().map { it.toModel(zone).toSyncMeal(LocalDate.parse(it.meal.dateKey)) }
                val presets = dao.presets().map { it.toModel().toSyncPreset() }
                val memories = dao.memories().map { it.toModel().toSyncMemory() }
                val weights =
                    dao.weightLogs().map {
                        dev.antomanc.kateki.core.model
                            .WeightEntry(LocalDate.parse(it.dateKey), it.weightKg, it.timestampMs)
                            .toSyncWeight()
                    }
                val budgets = dao.planBudgets().map { it.toModel().toSyncBudget() }
                val dayKinds = dao.dayKinds().map { SyncDayKind(it.dateKey, it.kind) }
                val phases = dao.phases().map { it.toModel().toSyncPhase() }
                val checkIns = dao.checkInLogs().map { it.toModel().toSyncCheckIn() }
                val receipts = receiptsDao.pendingUpload()
                val snapshot =
                    SyncSnapshotV1(
                        deviceId = config.deviceId,
                        syncEpoch = config.syncEpoch,
                        snapshotRevision = revision,
                        capturedAt = Instant.now(clock).toString(),
                        zoneId = zone.id,
                        settings =
                            SyncSettings(
                                dietProfile = userSettings.diet.profile,
                                dietNotes = userSettings.diet.notes,
                                plan = userSettings.plan.toSyncPlanSettings(),
                                supplements = userSettings.supplements.map { it.toSyncSupplement() },
                            ),
                        meals = meals,
                        presets = presets,
                        foodMemory = memories,
                        weightLogs = weights,
                        planBudgets = budgets,
                        dayKinds = dayKinds,
                        phases = phases,
                        checkInLogs = checkIns,
                        agentMemory = userSettings.agentMemory,
                        capabilities = setOf(MEAL_BATCH, AGENT_MEMORY, dev.antomanc.kateki.core.sync.LABEL_NUTRIENTS),
                    )
                snapshot to receipts
            }
        }
    }
}

internal data class ApplyOutcome(
    val applied: Boolean,
    val touchedHealth: Boolean,
)

internal class InboxCommandApplier(
    private val database: KatekiDatabase,
    private val ids: IdSource,
    private val clock: Clock,
    private val settings: SettingsRepository,
) {
    suspend fun applyIfNew(
        command: SyncCommand,
        userSettings: UserSettings,
    ): ApplyOutcome =
        database.useWriterConnection { connection ->
            connection.immediateTransaction {
                if (database.syncReceipts().find(command.commandId) != null) {
                    return@immediateTransaction ApplyOutcome(applied = false, touchedHealth = false)
                }
                when (command) {
                    is SyncCommand.Memory -> {
                        val status = settings.applyMemory(command)
                        recordReceipt(command.commandId, status)
                        ApplyOutcome(status == SyncReceiptStatus.APPLIED, false)
                    }

                    is SyncCommand.MealBatch -> {
                        applyBatch(command, userSettings.healthConnect)
                    }

                    is SyncCommand.QueueMeal -> {
                        applyQueueMeal(command, userSettings.healthConnect)
                    }

                    is SyncCommand.ReplaceMeal -> {
                        applyReplaceMeal(command, userSettings.healthConnect)
                    }

                    is SyncCommand.DeleteMeal -> {
                        applyDeleteMeal(command, userSettings.healthConnect)
                    }

                    is SyncCommand.SetDayKind -> {
                        applySetDayKind(command)
                    }

                    is SyncCommand.QueueWeight -> {
                        applyQueueWeight(command, userSettings.healthWeight)
                    }
                }
            }
        }

    private suspend fun applyBatch(batch: SyncCommand.MealBatch, health: Boolean): ApplyOutcome {
        val valid = validBatch(batch, LocalDate.now(clock)) { resolveTargetMeal(it)?.meal?.id }
        if (!valid) {
            recordReceipt(batch.commandId, SyncReceiptStatus.CONFLICT, message = "Batch rejected. Refresh all targets.")
            return ApplyOutcome(false, false)
        }
        for (change in batch.changes) {
            val result =
                when (change) {
                    is SyncCommand.QueueMeal -> applyQueueMeal(change, health)
                    is SyncCommand.ReplaceMeal -> applyReplaceMeal(change, health)
                    is SyncCommand.DeleteMeal -> applyDeleteMeal(change, health)
                    else -> error("Invalid batch")
                }
            check(result.applied)
        }
        recordReceipt(batch.commandId, SyncReceiptStatus.APPLIED)
        return ApplyOutcome(true, health)
    }

    private suspend fun applyQueueMeal(
        command: SyncCommand.QueueMeal,
        healthMeals: Boolean,
    ): ApplyOutcome {
        val today = LocalDate.now(clock)
        val draft =
            when (val res = SyncValidation.validateDraft(command.meal, today)) {
                is SyncValidationResult.Invalid -> {
                    recordReceipt(command.commandId, SyncReceiptStatus.REJECTED, message = res.reason)
                    return ApplyOutcome(applied = false, touchedHealth = false)
                }

                is SyncValidationResult.Valid -> {
                    res.value
                }
            }
        val mealId = ids.next()
        insertMealDraft(mealId, draft, existingPhoto = null)
        recordReceipt(command.commandId, SyncReceiptStatus.APPLIED, resolvedMealId = mealId.toString())
        if (healthMeals) database.healthPending().insert(HealthRecordKind.MEAL, mealId.toString())
        return ApplyOutcome(applied = true, touchedHealth = healthMeals)
    }

    private suspend fun applyReplaceMeal(
        command: SyncCommand.ReplaceMeal,
        healthMeals: Boolean,
    ): ApplyOutcome {
        val today = LocalDate.now(clock)
        val draft =
            when (val res = SyncValidation.validateDraft(command.replacement, today)) {
                is SyncValidationResult.Invalid -> {
                    recordReceipt(command.commandId, SyncReceiptStatus.REJECTED, message = res.reason)
                    return ApplyOutcome(applied = false, touchedHealth = false)
                }

                is SyncValidationResult.Valid -> {
                    res.value
                }
            }
        val existing = resolveTargetMeal(command.target)
        if (existing == null && command.original != null) {
            mergeReplacement(command, draft)?.let { return applyReplaceMeal(it, healthMeals) }
        }
        if (existing == null) {
            recordReceipt(command.commandId, SyncReceiptStatus.CONFLICT, message = "Target meal changed or was deleted on phone.")
            return ApplyOutcome(applied = false, touchedHealth = false)
        }
        val mealId = existing.meal.id
        insertMealDraft(mealId, draft, existingPhoto = existing.meal.photoUri)
        recordReceipt(command.commandId, SyncReceiptStatus.APPLIED, resolvedMealId = mealId.toString())
        if (healthMeals) database.healthPending().insert(HealthRecordKind.MEAL, mealId.toString())
        return ApplyOutcome(applied = true, touchedHealth = healthMeals)
    }

    private suspend fun mergeReplacement(command: SyncCommand.ReplaceMeal, draft: SyncMealDraft): SyncCommand.ReplaceMeal? {
        val original = command.original ?: return null
        val target = command.target as? SyncMealTarget.SyncedMeal ?: return null
        if (SyncFingerprint.of(original) != target.expectedFingerprint) return null
        val row =
            target.mealId
                .toLongOrNull()
                ?.let {
                    database.meals().find(
                        it,
                    )
                }?.takeIf { it.meal.status == MealStatus.READY } ?: return null
        val current = row.toModel(clock.zone).asDraft(LocalDate.parse(row.meal.dateKey))
        val merged = current.mergeIndependent(original, draft) ?: return null
        return command.copy(
            target = target.copy(expectedDate = current.date, expectedFingerprint = SyncFingerprint.of(current)),
            replacement = merged,
            original = null,
        )
    }

    private suspend fun applyDeleteMeal(
        command: SyncCommand.DeleteMeal,
        healthMeals: Boolean,
    ): ApplyOutcome {
        val existing = resolveTargetMeal(command.target)
        if (existing == null) {
            recordReceipt(command.commandId, SyncReceiptStatus.CONFLICT, message = "Target meal changed or was deleted on phone.")
            return ApplyOutcome(applied = false, touchedHealth = false)
        }
        val mealId = existing.meal.id
        database.meals().delete(mealId)
        recordReceipt(command.commandId, SyncReceiptStatus.APPLIED, resolvedMealId = mealId.toString())
        if (healthMeals) database.healthPending().insert(HealthRecordKind.MEAL, mealId.toString())
        return ApplyOutcome(applied = true, touchedHealth = healthMeals)
    }

    private suspend fun applySetDayKind(command: SyncCommand.SetDayKind): ApplyOutcome {
        val date =
            when (val res = SyncValidation.validateDayKindDate(command.date, LocalDate.now(clock))) {
                is SyncValidationResult.Invalid -> {
                    recordReceipt(command.commandId, SyncReceiptStatus.REJECTED, message = res.reason)
                    return ApplyOutcome(applied = false, touchedHealth = false)
                }

                is SyncValidationResult.Valid -> {
                    res.value
                }
            }
        database.plan().upsertDayKind(DayKindEntity(date.toKey(), command.kind))
        recordReceipt(command.commandId, SyncReceiptStatus.APPLIED)
        return ApplyOutcome(applied = true, touchedHealth = false)
    }

    private suspend fun applyQueueWeight(
        command: SyncCommand.QueueWeight,
        healthWeight: Boolean,
    ): ApplyOutcome {
        val validation =
            SyncValidation.validateWeight(
                command.date,
                command.weightKg,
                command.measuredAtMs,
                LocalDate.now(clock),
                clock.zone,
                clock.millis(),
            )
        val date =
            when (validation) {
                is SyncValidationResult.Invalid -> {
                    recordReceipt(command.commandId, SyncReceiptStatus.REJECTED, message = validation.reason)
                    return ApplyOutcome(applied = false, touchedHealth = false)
                }

                is SyncValidationResult.Valid -> {
                    validation.value
                }
            }
        val key = date.toKey()
        val existing = database.backup().weightLogs().firstOrNull { it.dateKey == key }
        if (existing != null && existing.timestampMs > command.measuredAtMs) {
            recordReceipt(command.commandId, SyncReceiptStatus.CONFLICT, message = "Newer weigh-in already exists on phone for $key.")
            return ApplyOutcome(applied = false, touchedHealth = false)
        }
        database.weightLogs().upsert(WeightLogEntity(key, command.weightKg, command.measuredAtMs))
        recordReceipt(command.commandId, SyncReceiptStatus.APPLIED)
        if (healthWeight) database.healthPending().insert(HealthRecordKind.WEIGHT, key)
        return ApplyOutcome(applied = true, touchedHealth = healthWeight)
    }

    private suspend fun insertMealDraft(
        mealId: Long,
        draft: SyncMealDraft,
        existingPhoto: String?,
    ) {
        val date = LocalDate.parse(draft.date)
        val domainItems = draft.items.map { it.toDomain(id = ids.next()) }
        val meal = draft.toDomain(id = mealId).copy(photo = existingPhoto).withItems(domainItems)
        database.meals().upsertMeal(meal.toEntity(date, clock.zone, clarificationResolved = true))
        database.meals().deleteItems(mealId)
        database.meals().insertItems(domainItems.mapIndexed { idx, item -> item.toEntity(mealId, idx) })
    }

    private suspend fun resolveTargetMeal(target: SyncMealTarget) =
        when (target) {
            is SyncMealTarget.PendingCommand -> {
                val resolvedId =
                    database
                        .syncReceipts()
                        .find(target.commandId)
                        ?.resolvedMealId
                        ?.toLongOrNull()
                val found = resolvedId?.let { database.meals().find(it) }
                if (found != null && found.meal.status == MealStatus.READY && target.expectedFingerprint.isNotEmpty()) {
                    val actualFp = SyncFingerprint.of(LocalDate.parse(found.meal.dateKey), found.toModel(clock.zone))
                    found.takeIf { actualFp == target.expectedFingerprint }
                } else {
                    null
                }
            }

            is SyncMealTarget.SyncedMeal -> {
                val mealId = target.mealId.toLongOrNull()
                val found = mealId?.let { database.meals().find(it) }
                if (found != null && found.meal.status == MealStatus.READY && found.meal.dateKey == target.expectedDate) {
                    val actualFp = SyncFingerprint.of(LocalDate.parse(found.meal.dateKey), found.toModel(clock.zone))
                    found.takeIf { actualFp == target.expectedFingerprint }
                } else {
                    null
                }
            }
        }

    private suspend fun recordReceipt(
        commandId: String,
        status: SyncReceiptStatus,
        resolvedMealId: String? = null,
        message: String? = null,
    ) {
        database.syncReceipts().upsert(
            SyncReceiptEntity(
                commandId = commandId,
                status = status.name,
                resolvedMealId = resolvedMealId,
                message = message,
                processedAt = Instant.now(clock).toString(),
                uploaded = false,
            ),
        )
    }
}

private fun SyncReceiptEntity.toProtocol() =
    SyncReceipt(
        commandId = commandId,
        status = runCatching { SyncReceiptStatus.valueOf(status) }.getOrDefault(SyncReceiptStatus.REJECTED),
        resolvedMealId = resolvedMealId,
        message = message,
        processedAt = processedAt,
    )

private suspend fun validBatch(batch: SyncCommand.MealBatch, today: LocalDate, resolveId: suspend (SyncMealTarget) -> Long?): Boolean {
    val unique = mutableSetOf<Long>()
    return batch.changes.size in 1..MAX_BATCH_CHANGES &&
        batch.changes.all { change ->
            change.syncEpoch == batch.syncEpoch &&
                when (change) {
                    is SyncCommand.QueueMeal -> {
                        SyncValidation.validateDraft(change.meal, today) is SyncValidationResult.Valid
                    }

                    is SyncCommand.ReplaceMeal -> {
                        SyncValidation.validateDraft(change.replacement, today) is SyncValidationResult.Valid &&
                            resolveId(change.target)?.let { unique.add(it) } == true
                    }

                    is SyncCommand.DeleteMeal -> {
                        resolveId(change.target)?.let { unique.add(it) } == true
                    }

                    else -> {
                        false
                    }
                }
        }
}

private suspend fun SettingsRepository.applyMemory(command: SyncCommand.Memory): SyncReceiptStatus {
    val value = command.value
    if (value != null && AgentRecord.decode(value)?.key != command.key) return SyncReceiptStatus.REJECTED
    var status = SyncReceiptStatus.CONFLICT
    update { current ->
        val found = current.agentMemory[command.key]
        if (found == command.expected || found == value) {
            status = SyncReceiptStatus.APPLIED
            current.copy(agentMemory = current.agentMemory.applyRecord(command.key, value))
        } else {
            current
        }
    }
    return status
}

data class AgentNotice(val changed: Set<Long>, val undoId: String?, val conflict: Boolean)

private fun RemoteSyncEngine.notifyDiary(activity: List<dev.antomanc.kateki.core.sync.AgentActivity>, receipts: List<SyncReceipt>) {
    if (receipts.isEmpty()) return
    val current = activity.filter { event -> receipts.any { it.commandId == event.id } }
    val ids = receipts.mapNotNull { it.resolvedMealId?.toLongOrNull() }.toSet()
    val conflict = receipts.any { it.status == SyncReceiptStatus.CONFLICT || it.status == SyncReceiptStatus.REJECTED }
    val undoId = current.singleOrNull { it.canUndo }?.id
    if (ids.isNotEmpty() || conflict) notices.tryEmit(AgentNotice(ids, undoId, conflict))
}
