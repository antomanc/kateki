package dev.antomanc.kateki.mcp

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import dev.antomanc.kateki.core.sync.BackupV7Importer
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncInboxResponse
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncOverlay
import dev.antomanc.kateki.core.sync.SyncOverlayState
import dev.antomanc.kateki.core.sync.SyncReceipt
import dev.antomanc.kateki.core.sync.SyncReceiptStatus
import dev.antomanc.kateki.core.sync.SyncSnapshotAckResponse
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.Instant

/** Outcome of accepting a `PUT /sync/snapshot` upload from the Android device. */
sealed interface SnapshotUploadOutcome {
    data class Accepted(
        val response: SyncSnapshotAckResponse,
    ) : SnapshotUploadOutcome

    data class StaleRevision(
        val currentRevision: Long,
        val providedRevision: Long,
    ) : SnapshotUploadOutcome

    data class SimulationBlocked(
        val message: String,
    ) : SnapshotUploadOutcome
}

/** Stored lifecycle state of an inbox command. */
data class StoredCommandStatus(
    val commandId: String,
    val syncEpoch: String,
    val status: String,
    val resolvedMealId: String?,
    val message: String?,
    val createdAt: String,
    val processedAt: String?,
)

/** Outcome of queueing an inbox command. */
data class EnqueueOutcome(
    val command: SyncCommand,
    val deduplicated: Boolean,
    val cancelledPendingCommandId: String? = null,
)

/**
 * Durable SQLite state store for the MCP server (bundled SQLite). Persists the latest phone
 * [SyncSnapshotV1], pending inbox [SyncCommand]s (with idempotency-key deduplication), and
 * terminal [SyncReceipt]s in atomic transactions.
 */
class StateStore(
    private val dbPath: String,
    val simulationMode: Boolean = false,
    internal val clock: Clock = Clock.systemUTC(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AutoCloseable {
    private val mutex = Mutex()
    internal val wakeup = MutableStateFlow(0L)

    internal suspend fun awaitPending(): Boolean {
        val version = wakeup.value
        if (pendingCommands().isNotEmpty()) return true
        return withTimeoutOrNull(SIGNAL_WAIT_MS) { wakeup.first { it != version } } != null
    }

    private var connection: SQLiteConnection? = null

    // Accessed under mutex. Discard both caches on snapshot replacement.
    private var cachedSnapshot: SyncSnapshotV1? = null
        set(value) {
            field = value
            cachedOverlay = null
        }
    internal var cachedOverlay: Pair<List<SyncCommand>, SyncOverlayState>? = null

    internal fun snapshot(db: SQLiteConnection): SyncSnapshotV1? =
        cachedSnapshot ?: SnapshotQueries.loadSnapshot(db)?.also { cachedSnapshot = it }

    suspend fun seedSimulation(snapshot: SyncSnapshotV1) {
        require(simulationMode) { "seedSimulation can only run in simulation mode." }
        withDb { db ->
            inTransaction(db) {
                val existingDevice = SnapshotQueries.currentDeviceId(db)
                require(existingDevice == null || existingDevice == BackupV7Importer.SIMULATION_DEVICE_ID) {
                    "Refusing to overwrite live state DB (deviceId=$existingDevice) in simulation mode."
                }
                db.execSQL("DELETE FROM snapshot_state")
                db.execSQL("DELETE FROM undo_items")
                db.execSQL("DELETE FROM write_intents")
                db.execSQL("DELETE FROM inbox_commands")
                db.execSQL("DELETE FROM custom_foods")
                cachedSnapshot = null
                SnapshotQueries.writeSnapshotRow(db, snapshot)
            }
        }
    }

    suspend fun currentSnapshot(): SyncSnapshotV1? = withDb(::snapshot)

    suspend fun pendingCommands(): List<SyncCommand> = withDb { db -> InboxQueries.pendingCommands(db) }

    /** Atomically reads pending inbox commands for the active epoch and marks them delivered in one transaction. */
    suspend fun deliverPendingInbox(): SyncInboxResponse? =
        withDb { db ->
            inTransaction(db) {
                val meta = SnapshotQueries.currentMeta(db) ?: return@inTransaction null
                val pending = InboxQueries.pendingCommands(db)
                val now = Instant.now(clock).toString()
                for (cmd in pending) {
                    db.prepare("UPDATE inbox_commands SET delivered_at = COALESCE(delivered_at, ?) WHERE command_id = ?").use { st ->
                        st.bindAll(now, cmd.commandId)
                        st.step()
                    }
                }
                SyncInboxResponse(syncEpoch = meta.syncEpoch, commands = pending)
            }
        }

    suspend fun applySnapshotUpload(upload: SyncSnapshotUpload): SnapshotUploadOutcome {
        if (simulationMode) {
            return SnapshotUploadOutcome.SimulationBlocked("Server is running in isolated simulation mode.")
        }
        return withDb { db ->
            inTransaction(db) {
                val existing = SnapshotQueries.currentMeta(db)
                val incoming = upload.snapshot
                val sameEpoch = existing != null && existing.syncEpoch == incoming.syncEpoch
                if (sameEpoch && incoming.snapshotRevision < existing.snapshotRevision) {
                    return@inTransaction SnapshotUploadOutcome.StaleRevision(existing.snapshotRevision, incoming.snapshotRevision)
                }
                if (existing != null && existing.syncEpoch != incoming.syncEpoch) {
                    db.execSQL("DELETE FROM undo_items")
                    db.execSQL("UPDATE inbox_commands SET idempotency_key=NULL")
                    InboxQueries.rejectEpochCommands(db, existing.syncEpoch, incoming.syncEpoch, Instant.now(clock).toString())
                }
                cachedSnapshot = null
                SnapshotQueries.writeSnapshotRow(db, incoming)
                if (!sameEpoch) db.restoreProducts(incoming)
                upload.receipts.forEach { InboxQueries.applyReceipt(db, it) }
                upload.receipts.forEach { if (it.status == SyncReceiptStatus.APPLIED) db.resolveUndo(it.commandId, it.resolvedMealId) }
                SnapshotUploadOutcome.Accepted(
                    SyncSnapshotAckResponse(
                        acceptedRevision = incoming.snapshotRevision,
                        syncEpoch = incoming.syncEpoch,
                        pendingCommands = InboxQueries.countPending(db, incoming.syncEpoch),
                        activity = db.activity(clock.instant(), incoming.meals.associateBy { it.id }),
                        savedProducts = db.savedProducts(incoming.syncEpoch),
                    ),
                )
            }
        }
    }

    internal suspend fun enqueue(
        command: SyncCommand,
        digest: String,
        preview: Boolean,
        foods: List<CustomFood> = emptyList(),
    ): EnqueueOutcome =
        withDb { db ->
            inTransaction(db) {
                val current = overlay(db) ?: conflict()
                if (current.snapshot.syncEpoch != command.syncEpoch) conflict()
                if (!preview) {
                    db.retry(command.idempotencyKey, digest, command.syncEpoch)?.let {
                        return@inTransaction EnqueueOutcome(it, deduplicated = true)
                    }
                }
                current.checkTarget(command)
                if (preview) return@inTransaction EnqueueOutcome(command, false)
                db.remember(command, digest)
                foods.forEach { it.insert(db, command.syncEpoch) }
                enqueueNew(db, command)
            }
        }

    suspend fun commandStatus(commandId: String): StoredCommandStatus? =
        withDb { db -> InboxQueries.commandStatus(db, commandId) }

    suspend fun recentStatuses(limit: Int = DEFAULT_RECENT_LIMIT): List<StoredCommandStatus> =
        withDb { db -> InboxQueries.recentStatuses(db, limit) }

    override fun close() {
        connection?.close()
        connection = null
        cachedSnapshot = null
    }

    internal suspend fun <T> withDb(block: (SQLiteConnection) -> T): T =
        withContext(dispatcher) {
            mutex.withLock {
                val db = connection ?: SnapshotQueries.openAndMigrate(dbPath).also { connection = it }
                block(db)
            }
        }

    companion object {
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_CANCELLED = "CANCELLED"
        private const val SIGNAL_WAIT_MS = 15000L
        private const val DEFAULT_RECENT_LIMIT = 20
    }
}

internal data class SnapshotMeta(
    val syncEpoch: String,
    val snapshotRevision: Long,
)

internal object SnapshotQueries {
    fun openAndMigrate(dbPath: String): SQLiteConnection {
        val db = BundledSQLiteDriver().open(dbPath)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS undo_items(parent TEXT,id TEXT PRIMARY KEY,created_ms INTEGER," +
                "payload TEXT,meal_id TEXT,undone_by TEXT)",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS write_intents(command_id TEXT PRIMARY KEY, digest TEXT NOT NULL)")
        db.execSQL("PRAGMA journal_mode = WAL")
        db.execSQL("PRAGMA busy_timeout = 5000")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS snapshot_state (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                device_id TEXT NOT NULL,
                sync_epoch TEXT NOT NULL,
                snapshot_revision INTEGER NOT NULL,
                captured_at TEXT NOT NULL,
                zone_id TEXT NOT NULL,
                snapshot_json TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS inbox_commands (
                seq INTEGER PRIMARY KEY AUTOINCREMENT,
                command_id TEXT NOT NULL UNIQUE,
                idempotency_key TEXT UNIQUE,
                sync_epoch TEXT NOT NULL,
                status TEXT NOT NULL,
                command_json TEXT NOT NULL,
                resolved_meal_id TEXT,
                message TEXT,
                created_at TEXT NOT NULL,
                processed_at TEXT,
                delivered_at TEXT
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS custom_foods (" +
                "ref TEXT PRIMARY KEY, epoch TEXT NOT NULL, saved INTEGER NOT NULL, food_json TEXT NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS batch_children (" +
                "child_id TEXT PRIMARY KEY, parent_id TEXT NOT NULL, sync_epoch TEXT NOT NULL, " +
                "status TEXT NOT NULL, resolved_meal_id TEXT, message TEXT, created_at TEXT NOT NULL, processed_at TEXT)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS saved_foods ON custom_foods(epoch, saved)")
        db.execSQL("CREATE INDEX IF NOT EXISTS inbox_pending ON inbox_commands(sync_epoch, status, seq)")
        db.execSQL("CREATE INDEX IF NOT EXISTS batch_children_parent ON batch_children(parent_id)")
        return db
    }

    fun loadSnapshot(db: SQLiteConnection): SyncSnapshotV1? =
        db.prepare("SELECT snapshot_json FROM snapshot_state WHERE id = 1").use { st ->
            if (st.step()) SyncJson.decodeFromString(SyncSnapshotV1.serializer(), st.getText(0)) else null
        }

    fun currentMeta(db: SQLiteConnection): SnapshotMeta? =
        db.prepare("SELECT sync_epoch, snapshot_revision FROM snapshot_state WHERE id = 1").use { st ->
            if (st.step()) SnapshotMeta(st.getText(0), st.getLong(1)) else null
        }

    fun currentDeviceId(db: SQLiteConnection): String? =
        db.prepare("SELECT device_id FROM snapshot_state WHERE id = 1").use { st ->
            if (st.step()) st.getText(0) else null
        }

    fun writeSnapshotRow(
        db: SQLiteConnection,
        snapshot: SyncSnapshotV1,
    ) {
        val json = SyncJson.encodeToString(SyncSnapshotV1.serializer(), snapshot)
        db
            .prepare(
                "INSERT OR REPLACE INTO snapshot_state " +
                    "(id, device_id, sync_epoch, snapshot_revision, captured_at, zone_id, snapshot_json) " +
                    "VALUES (1, ?, ?, ?, ?, ?, ?)",
            ).use { st ->
                st.bindAll(
                    snapshot.deviceId,
                    snapshot.syncEpoch,
                    snapshot.snapshotRevision,
                    snapshot.capturedAt,
                    snapshot.zoneId,
                    json,
                )
                st.step()
            }
    }
}

internal object InboxQueries {
    private const val COL_COMMAND_ID = 0
    private const val COL_SYNC_EPOCH = 1
    private const val COL_STATUS = 2
    private const val COL_RESOLVED_MEAL_ID = 3
    private const val COL_MESSAGE = 4
    private const val COL_CREATED_AT = 5
    private const val COL_PROCESSED_AT = 6

    fun pendingCommands(db: SQLiteConnection): List<SyncCommand> {
        val epoch = SnapshotQueries.currentMeta(db)?.syncEpoch ?: return emptyList()
        return db
            .prepare("SELECT command_json FROM inbox_commands WHERE status = ? AND sync_epoch = ? ORDER BY seq ASC")
            .use { st ->
                st.bindAll(StateStore.STATUS_QUEUED, epoch)
                buildList { while (st.step()) add(SyncJson.decodeFromString(SyncCommand.serializer(), st.getText(0))) }
            }
    }

    fun countPending(
        db: SQLiteConnection,
        epoch: String,
    ): Int =
        db.prepare("SELECT COUNT(*) FROM inbox_commands WHERE status = ? AND sync_epoch = ?").use { st ->
            st.bindAll(StateStore.STATUS_QUEUED, epoch)
            if (st.step()) st.getInt(0) else 0
        }

    fun insertCommand(
        db: SQLiteConnection,
        command: SyncCommand,
        status: String,
        message: String?,
        processedAt: String?,
    ) {
        db
            .prepare(
                "INSERT INTO inbox_commands (command_id, idempotency_key, sync_epoch, status, command_json, " +
                    "resolved_meal_id, message, created_at, processed_at, delivered_at) VALUES (?, ?, ?, ?, ?, NULL, ?, ?, ?, NULL)",
            ).use { st ->
                st.bindAll(
                    command.commandId,
                    command.idempotencyKey?.takeIf { it.isNotBlank() },
                    command.syncEpoch,
                    status,
                    SyncJson.encodeToString(SyncCommand.serializer(), command),
                    message,
                    command.createdAt,
                    processedAt,
                )
                st.step()
            }
    }

    fun findByIdempotencyKey(
        db: SQLiteConnection,
        key: String,
    ): SyncCommand? =
        db.prepare("SELECT command_json FROM inbox_commands WHERE idempotency_key = ?").use { st ->
            st.bindAll(key)
            if (st.step()) SyncJson.decodeFromString(SyncCommand.serializer(), st.getText(0)) else null
        }

    fun applyReceipt(
        db: SQLiteConnection,
        receipt: SyncReceipt,
    ) {
        db
            .prepare(
                "UPDATE inbox_commands SET status = ?, resolved_meal_id = ?, message = ?, processed_at = ? " +
                    "WHERE command_id = ? AND status = ?",
            ).use { st ->
                st.bindAll(
                    receipt.status.name,
                    receipt.resolvedMealId,
                    receipt.message,
                    receipt.processedAt,
                    receipt.commandId,
                    StateStore.STATUS_QUEUED,
                )
                st.step()
            }
        db
            .prepare(
                "UPDATE batch_children SET status = ?, resolved_meal_id = ?, message = ?, processed_at = ? " +
                    "WHERE child_id = ? AND status = ?",
            ).use { st ->
                st.bindAll(
                    receipt.status.name,
                    receipt.resolvedMealId,
                    receipt.message,
                    receipt.processedAt,
                    receipt.commandId,
                    StateStore.STATUS_QUEUED,
                )
                st.step()
            }
        if (receipt.status == SyncReceiptStatus.REJECTED || receipt.status == SyncReceiptStatus.CONFLICT) {
            db
                .prepare(
                    "UPDATE batch_children SET status = ?, message = ?, processed_at = ? " +
                        "WHERE parent_id = ? AND status = ?",
                ).use { st ->
                    st.bindAll(
                        receipt.status.name,
                        receipt.message,
                        receipt.processedAt,
                        receipt.commandId,
                        StateStore.STATUS_QUEUED,
                    )
                    st.step()
                }
        }
    }

    fun rejectEpochCommands(
        db: SQLiteConnection,
        oldEpoch: String,
        newEpoch: String,
        nowIso: String,
    ) {
        db
            .prepare("UPDATE inbox_commands SET status = ?, message = ?, processed_at = ? WHERE sync_epoch = ? AND status = ?")
            .use { st ->
                st.bindAll(
                    SyncReceiptStatus.REJECTED.name,
                    "Superseded by new syncEpoch $newEpoch",
                    nowIso,
                    oldEpoch,
                    StateStore.STATUS_QUEUED,
                )
                st.step()
            }
        db
            .prepare("UPDATE batch_children SET status = ?, message = ?, processed_at = ? WHERE sync_epoch = ? AND status = ?")
            .use { st ->
                st.bindAll(
                    SyncReceiptStatus.REJECTED.name,
                    "Superseded by new syncEpoch $newEpoch",
                    nowIso,
                    oldEpoch,
                    StateStore.STATUS_QUEUED,
                )
                st.step()
            }
    }

    fun cancelUndelivered(
        db: SQLiteConnection,
        targetId: String,
        expectedFingerprint: String,
        reason: String,
        nowIso: String,
    ): Boolean {
        val existingJson =
            db.prepare("SELECT command_json FROM inbox_commands WHERE command_id = ? AND status = ? AND delivered_at IS NULL").use { st ->
                st.bindAll(targetId, StateStore.STATUS_QUEUED)
                if (st.step()) st.getText(0) else null
            } ?: return false
        val parsed = SyncJson.decodeFromString(SyncCommand.serializer(), existingJson) as? SyncCommand.QueueMeal ?: return false
        if (expectedFingerprint.isNotEmpty() && SyncFingerprint.of(parsed.meal) != expectedFingerprint) return false
        db.prepare("UPDATE inbox_commands SET status = ?, message = ?, processed_at = ? WHERE command_id = ?").use { st ->
            st.bindAll(StateStore.STATUS_CANCELLED, reason, nowIso, targetId)
            st.step()
        }
        return true
    }

    fun updateUndeliveredQueueMeal(
        db: SQLiteConnection,
        targetId: String,
        expectedFingerprint: String,
        replacement: SyncMealDraft,
    ): Boolean {
        val existingJson =
            db.prepare("SELECT command_json FROM inbox_commands WHERE command_id = ? AND status = ? AND delivered_at IS NULL").use { st ->
                st.bindAll(targetId, StateStore.STATUS_QUEUED)
                if (st.step()) st.getText(0) else null
            } ?: return false
        val parsed = SyncJson.decodeFromString(SyncCommand.serializer(), existingJson) as? SyncCommand.QueueMeal ?: return false
        if (expectedFingerprint.isNotEmpty() && SyncFingerprint.of(parsed.meal) != expectedFingerprint) return false
        val updated = parsed.copy(meal = replacement)
        db.prepare("UPDATE inbox_commands SET command_json = ? WHERE command_id = ?").use { st ->
            st.bindAll(SyncJson.encodeToString(SyncCommand.serializer(), updated), targetId)
            st.step()
        }
        return true
    }

    fun commandStatus(
        db: SQLiteConnection,
        commandId: String,
    ): StoredCommandStatus? {
        db
            .prepare(
                "SELECT command_id, sync_epoch, CASE WHEN status='QUEUED' AND delivered_at IS NOT NULL THEN 'DELIVERED' " +
                    "ELSE status END, resolved_meal_id, message, created_at, processed_at " +
                    "FROM inbox_commands WHERE command_id = ?",
            ).use { st ->
                st.bindAll(commandId)
                if (st.step()) return readStatus(st)
            }
        return db
            .prepare(
                "SELECT c.child_id, c.sync_epoch, " +
                    "CASE WHEN c.status='QUEUED' AND p.delivered_at IS NOT NULL THEN 'DELIVERED' ELSE c.status END, " +
                    "c.resolved_meal_id, c.message, c.created_at, c.processed_at " +
                    "FROM batch_children c LEFT JOIN inbox_commands p ON p.command_id = c.parent_id " +
                    "WHERE c.child_id = ?",
            ).use { st ->
                st.bindAll(commandId)
                if (st.step()) readStatus(st) else null
            }
    }

    fun recentStatuses(
        db: SQLiteConnection,
        limit: Int,
    ): List<StoredCommandStatus> =
        db
            .prepare(
                "SELECT command_id, sync_epoch, CASE WHEN status='QUEUED' AND delivered_at IS NOT NULL THEN 'DELIVERED' " +
                    "ELSE status END, resolved_meal_id, message, created_at, processed_at " +
                    "FROM inbox_commands WHERE sync_epoch=(SELECT sync_epoch FROM snapshot_state) ORDER BY seq DESC LIMIT ?",
            ).use { st ->
                st.bindAll(limit.toLong())
                buildList { while (st.step()) add(readStatus(st)) }
            }

    private fun readStatus(st: SQLiteStatement) =
        StoredCommandStatus(
            commandId = st.getText(COL_COMMAND_ID),
            syncEpoch = st.getText(COL_SYNC_EPOCH),
            status = st.getText(COL_STATUS),
            resolvedMealId = if (st.isNull(COL_RESOLVED_MEAL_ID)) null else st.getText(COL_RESOLVED_MEAL_ID),
            message = if (st.isNull(COL_MESSAGE)) null else st.getText(COL_MESSAGE),
            createdAt = st.getText(COL_CREATED_AT),
            processedAt = if (st.isNull(COL_PROCESSED_AT)) null else st.getText(COL_PROCESSED_AT),
        )
}

internal fun SQLiteStatement.bindAll(vararg values: Any?) {
    values.forEachIndexed { index, value ->
        val slot = index + 1
        when (value) {
            null -> bindNull(slot)
            is String -> bindText(slot, value)
            is Long -> bindLong(slot, value)
            is Int -> bindLong(slot, value.toLong())
            is Double -> bindDouble(slot, value)
            is Boolean -> bindBoolean(slot, value)
            else -> bindText(slot, value.toString())
        }
    }
}

internal fun StateStore.enqueueNew(db: SQLiteConnection, command: SyncCommand): EnqueueOutcome {
    db.recordUndo(command, overlay(db) ?: conflict(), clock.instant())
    wakeup.value++
    tryMutateUndeliveredPending(db, command)?.let { return it }
    InboxQueries.insertCommand(db, command, status = StateStore.STATUS_QUEUED, message = null, processedAt = null)
    if (command is SyncCommand.MealBatch) {
        db.insertBatchChildren(command)
    }
    return EnqueueOutcome(command, deduplicated = false)
}

private fun SQLiteConnection.insertBatchChildren(batch: SyncCommand.MealBatch) {
    batch.changes.forEach { child ->
        prepare(
            "INSERT OR REPLACE INTO batch_children " +
                "(child_id, parent_id, sync_epoch, status, resolved_meal_id, message, created_at, processed_at) " +
                "VALUES (?, ?, ?, ?, NULL, NULL, ?, NULL)",
        ).use { st ->
            st.bindAll(child.commandId, batch.commandId, batch.syncEpoch, StateStore.STATUS_QUEUED, batch.createdAt)
            st.step()
        }
    }
}

/** Fit against exactly the same inbox and snapshot that receive the replacement. No network under lock. */
internal suspend fun StateStore.adjust(
    key: String?,
    digest: String,
    build: (SyncOverlayState, (SyncCommand.ReplaceMeal) -> EnqueueOutcome) -> ToolCallResult,
): ToolCallResult =
    withDb { db ->
        inTransaction(db) {
            val current = overlay(db) ?: return@inTransaction McpToolExecutor.noSnapshotError()
            val previous = db.retry(key, digest, current.snapshot.syncEpoch)
            if (previous != null) {
                return@inTransaction adjustmentRetry(previous, current.snapshot.syncEpoch)
            }
            build(current) {
                db.remember(it, digest)
                enqueueNew(db, it)
            }
        }
    }

private fun StateStore.tryMutateUndeliveredPending(
    db: SQLiteConnection,
    command: SyncCommand,
): EnqueueOutcome? {
    val now = Instant.now(clock).toString()
    if (command is SyncCommand.DeleteMeal && command.target is SyncMealTarget.PendingCommand) {
        val target = command.target as SyncMealTarget.PendingCommand
        val reason = "Cancelled before phone sync by ${command.commandId}"
        if (InboxQueries.cancelUndelivered(db, target.commandId, target.expectedFingerprint, reason, now)) {
            val msg = "Cancelled pending command ${target.commandId}"
            InboxQueries.insertCommand(db, command, SyncReceiptStatus.APPLIED.name, msg, now)
            return EnqueueOutcome(command, deduplicated = false, cancelledPendingCommandId = target.commandId)
        }
    }
    if (command is SyncCommand.ReplaceMeal && command.target is SyncMealTarget.PendingCommand) {
        val target = command.target as SyncMealTarget.PendingCommand
        if (InboxQueries.updateUndeliveredQueueMeal(db, target.commandId, target.expectedFingerprint, command.replacement)) {
            val msg = "Updated pending command ${target.commandId}"
            InboxQueries.insertCommand(db, command, SyncReceiptStatus.APPLIED.name, msg, now)
            return EnqueueOutcome(command, deduplicated = false, cancelledPendingCommandId = target.commandId)
        }
    }
    return null
}

internal fun <T> inTransaction(
    db: SQLiteConnection,
    block: () -> T,
): T {
    db.execSQL("BEGIN IMMEDIATE")
    var committed = false
    return try {
        val result = block()
        db.execSQL("COMMIT")
        committed = true
        result
    } finally {
        if (!committed) {
            @Suppress("TooGenericExceptionCaught")
            try {
                db.execSQL("ROLLBACK")
            } catch (_: Exception) {
                // Preserve the original transaction failure.
            }
        }
    }
}

internal fun StateStore.overlay(db: SQLiteConnection): SyncOverlayState? {
    val current = snapshot(db) ?: return null
    val pending = InboxQueries.pendingCommands(db)
    cachedOverlay?.let { (commands, state) -> if (commands == pending) return state }
    val state =
        SyncOverlay.apply(current, pending) { id ->
            InboxQueries
                .commandStatus(db, id)
                ?.takeIf { it.syncEpoch == current.syncEpoch && it.status == SyncReceiptStatus.APPLIED.name }
                ?.resolvedMealId
        }
    cachedOverlay = pending to state
    return state
}

internal suspend fun StateStore.currentOverlay(): SyncOverlayState? = withDb(::overlay)
