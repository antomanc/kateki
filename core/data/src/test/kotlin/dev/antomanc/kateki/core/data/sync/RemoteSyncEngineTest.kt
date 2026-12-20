package dev.antomanc.kateki.core.data.sync

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.DataStoreSettingsRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.health.HealthRecordKind
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncInboxResponse
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncReceiptStatus
import dev.antomanc.kateki.core.sync.SyncSnapshotAckResponse
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class RemoteSyncEngineTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)
    private val today = LocalDate.of(2026, 12, 15)

    private class FakeIds : IdSource {
        private var current = 100L

        override fun next(): Long = ++current
    }

    private class InMemorySyncConfigRepo(
        initial: RemoteSyncConfig,
    ) : RemoteSyncConfigRepository {
        private val state = MutableStateFlow(initial)
        override val config: Flow<RemoteSyncConfig> = state

        override suspend fun current(): RemoteSyncConfig = state.value

        override suspend fun update(transform: (RemoteSyncConfig) -> RemoteSyncConfig) {
            state.value = transform(state.value)
        }

        override suspend fun ensureIdentity(): RemoteSyncConfig = state.value

        override suspend fun rotateEpoch() {
            state.value = state.value.copy(syncEpoch = "epoch-rotated", snapshotRevision = 0L)
        }
    }

    private class FakeTransport : RemoteSyncTransport {
        var nextInbox: SyncInboxResponse? = null
        val uploads = mutableListOf<SyncSnapshotUpload>()

        override suspend fun fetchInbox(
            baseUrl: String,
            token: String,
        ): SyncInboxResponse? = nextInbox

        override suspend fun uploadSnapshot(
            baseUrl: String,
            token: String,
            upload: SyncSnapshotUpload,
        ): SyncSnapshotAckResponse {
            uploads += upload
            return SyncSnapshotAckResponse(upload.snapshot.snapshotRevision, upload.snapshot.syncEpoch, pendingCommands = 0)
        }
    }

    private data class Harness(
        val db: KatekiDatabase,
        val configRepo: InMemorySyncConfigRepo,
        val tokenStore: InMemorySyncTokenStore,
        val transport: FakeTransport,
        val engine: RemoteSyncEngine,
        val healthTriggers: () -> Int,
    )

    private fun harness(
        userSettings: UserSettings = DataStoreSettingsRepository.DEFAULTS.copy(healthConnect = true, healthWeight = true),
    ): Harness {
        val db = KatekiDatabase.inMemory()
        val configRepo =
            InMemorySyncConfigRepo(
                RemoteSyncConfig(
                    enabled = true,
                    serverUrl = "https://kateki.example.ts.net",
                    deviceId = "dev-1",
                    syncEpoch = "epoch-1",
                ),
            )
        val tokenStore = InMemorySyncTokenStore("sync-secret")
        val transport = FakeTransport()
        var triggers = 0
        val engine =
            RemoteSyncEngine(
                database = db,
                settings = InMemorySettingsRepository(userSettings),
                syncConfig = configRepo,
                tokenStore = tokenStore,
                transport = transport,
                ids = FakeIds(),
                clock = clock,
                onHealthChanged = { triggers++ },
            )
        return Harness(db, configRepo, tokenStore, transport, engine) { triggers }
    }

    private fun tofuItem(grams: Double = 150.0) =
        SyncMealItem(
            foodKey = "curated_tofu",
            name = "Tofu",
            grams = grams,
            weightState = WeightState.AS_SERVED,
            kcalPer100g = 144.0,
            proteinPer100g = 15.8,
            carbsPer100g = 1.9,
            fatPer100g = 8.7,
            source = NutritionSource.CURATED,
            nutrientsPer100g = mapOf("calcium" to 350.0),
        )

    @Test
    fun `explicit agent memory is captured in the same round and stale changes conflict`() =
        runTest {
            val h = harness()
            try {
                val record =
                    dev.antomanc.kateki.core.sync
                        .AgentRecord("alias", "Breakfast", "Oats", 80.0)
                val write =
                    SyncCommand.Memory(
                        "alias",
                        "epoch-1",
                        clock.instant().toString(),
                        key = record.key,
                        expected = null,
                        value = record.encode(),
                    )
                h.transport.nextInbox = SyncInboxResponse("epoch-1", listOf(write))
                h.engine.syncNow()
                assertThat(
                    h.transport.uploads
                        .last()
                        .snapshot.agentMemory[record.key],
                ).isEqualTo(record.encode())
                h.transport.nextInbox =
                    SyncInboxResponse(
                        "epoch-1",
                        listOf(write.copy(commandId = "other", value = record.copy(grams = 40.0).encode())),
                    )
                h.engine.syncNow()
                assertThat(
                    h.transport.uploads
                        .last()
                        .receipts
                        .single()
                        .status,
                ).isEqualTo(SyncReceiptStatus.CONFLICT)
                assertThat(
                    h.transport.uploads
                        .last()
                        .snapshot.agentMemory[record.key],
                ).isEqualTo(record.encode())
            } finally {
                h.db.close()
            }
        }

    @Test
    fun `independent phone portions survive a simultaneous agent append`() =
        runTest {
            val h = harness()
            try {
                val meal = seedSyncedMeal(h)
                val original = SyncMealDraft(meal.date, meal.time, meal.title, meal.groupId, meal.items)
                val target = SyncMealTarget.SyncedMeal(meal.id, meal.date, meal.fingerprint)
                val portion =
                    SyncCommand.ReplaceMeal(
                        "first",
                        "epoch-1",
                        clock.instant().toString(),
                        target = target,
                        replacement = original.copy(items = listOf(tofuItem(125.0))),
                    )
                val append =
                    portion.copy(
                        commandId = "second",
                        replacement = original.copy(items = meal.items + tofuItem(50.0)),
                        original = original,
                    )
                h.transport.nextInbox = SyncInboxResponse("epoch-1", listOf(portion, append))
                h.engine.syncNow()
                assertThat(
                    h.transport.uploads
                        .last()
                        .snapshot.meals
                        .single()
                        .items
                        .map { it.grams },
                ).containsExactly(125.0, 50.0).inOrder()
            } finally {
                h.db.close()
            }
        }

    @Test
    fun `atomic batch with stale second target leaves no partial meals receipts or health records`() =
        runTest {
            val h = harness()
            try {
                val draft = SyncMealDraft(today.toString(), "14:00", "Lunch", items = listOf(tofuItem()))
                val add = SyncCommand.QueueMeal("add", "epoch-1", clock.instant().toString(), meal = draft)
                val delete =
                    SyncCommand.DeleteMeal(
                        "delete",
                        "epoch-1",
                        clock.instant().toString(),
                        target = SyncMealTarget.SyncedMeal("1", today.toString(), "stale"),
                    )
                val batch = SyncCommand.MealBatch("batch", "epoch-1", clock.instant().toString(), changes = listOf(add, delete))
                h.transport.nextInbox = SyncInboxResponse("epoch-1", listOf(batch))
                h.engine.syncNow()
                assertThat(h.db.backup().meals()).isEmpty()
                assertThat(h.db.healthPending().keys(HealthRecordKind.MEAL)).isEmpty()
                assertThat(
                    h.transport.uploads
                        .last()
                        .receipts
                        .single()
                        .status,
                ).isEqualTo(SyncReceiptStatus.CONFLICT)
                val valid = batch.copy(commandId = "valid", changes = listOf(add, add.copy(commandId = "second")))
                h.transport.nextInbox = SyncInboxResponse("epoch-1", listOf(valid))
                h.engine.syncNow()
                h.engine.syncNow()
                assertThat(h.db.backup().meals()).hasSize(2)
                assertThat(h.healthTriggers()).isEqualTo(1)
            } finally {
                h.db.close()
            }
        }

    @Test
    fun `queues meal idempotently and marks health_pending`() =
        runTest {
            val h = harness()
            try {
                val queueCmd =
                    SyncCommand.QueueMeal(
                        commandId = "cmd-q1",
                        syncEpoch = "epoch-1",
                        createdAt = "2026-12-15T11:00:00Z",
                        meal = SyncMealDraft(today.plusDays(1).toString(), "13:00", "Tofu Bowl", items = listOf(tofuItem())),
                    )
                val kindCmd =
                    SyncCommand.SetDayKind(
                        "cmd-k1",
                        "epoch-1",
                        "2026-12-15T11:01:00Z",
                        date = today.plusDays(1).toString(),
                        kind = DayKind.TRAINING,
                    )
                h.transport.nextInbox = SyncInboxResponse("epoch-1", listOf(queueCmd, kindCmd))

                val r1 = h.engine.syncNow()
                assertThat(r1).isEqualTo(RemoteSyncResult.Synced(appliedCommands = 2, snapshotRevision = 1L))
                assertThat(h.healthTriggers()).isEqualTo(1)
                assertThat(h.db.healthPending().keys(HealthRecordKind.MEAL)).hasSize(1)
                assertThat(
                    h.transport.uploads
                        .last()
                        .receipts
                        .map { it.commandId },
                ).containsExactly("cmd-q1", "cmd-k1")

                val r2 = h.engine.syncNow()
                assertThat(r2).isEqualTo(RemoteSyncResult.Synced(appliedCommands = 0, snapshotRevision = 2L))
                assertThat(h.db.backup().meals()).hasSize(1)
            } finally {
                h.db.close()
            }
        }

    private suspend fun seedSyncedMeal(h: Harness) =
        run {
            val draft = SyncMealDraft(today.plusDays(1).toString(), "13:00", "Tofu Bowl", items = listOf(tofuItem()))
            h.transport.nextInbox =
                SyncInboxResponse("epoch-1", listOf(SyncCommand.QueueMeal("cmd-q1", "epoch-1", "2026-12-15T11:00:00Z", meal = draft)))
            h.engine.syncNow()
            h.transport.uploads
                .last()
                .snapshot.meals
                .single()
        }

    @Test
    fun `conflicts on stale fingerprint delete without mutating diary`() =
        runTest {
            val h = harness()
            try {
                val synced = seedSyncedMeal(h)
                val staleTarget = SyncMealTarget.SyncedMeal(synced.id, synced.date, "sha256:stale")
                h.transport.nextInbox =
                    SyncInboxResponse(
                        "epoch-1",
                        listOf(SyncCommand.DeleteMeal("cmd-del-bad", "epoch-1", "2026-12-15T11:05:00Z", target = staleTarget)),
                    )
                h.engine.syncNow()
                assertThat(h.db.backup().meals()).hasSize(1)
                assertThat(
                    h.transport.uploads
                        .last()
                        .receipts
                        .single()
                        .status,
                ).isEqualTo(SyncReceiptStatus.CONFLICT)
            } finally {
                h.db.close()
            }
        }

    @Test
    fun `replaces meal on matching fingerprint preserving mealId`() =
        runTest {
            val h = harness()
            try {
                val synced = seedSyncedMeal(h)
                val goodTarget = SyncMealTarget.SyncedMeal(synced.id, synced.date, synced.fingerprint)
                val repDraft = SyncMealDraft(synced.date, "13:30", "Bigger Tofu Bowl", items = listOf(tofuItem(220.0)))
                h.transport.nextInbox =
                    SyncInboxResponse(
                        "epoch-1",
                        listOf(
                            SyncCommand.ReplaceMeal(
                                "cmd-rep-ok",
                                "epoch-1",
                                "2026-12-15T11:10:00Z",
                                target = goodTarget,
                                replacement = repDraft,
                            ),
                        ),
                    )
                h.engine.syncNow()
                val replaced =
                    h.db
                        .backup()
                        .meals()
                        .single()
                assertThat(replaced.meal.id.toString()).isEqualTo(synced.id)
                assertThat(replaced.meal.title).isEqualTo("Bigger Tofu Bowl")
                assertThat(
                    h.transport.uploads
                        .last()
                        .receipts
                        .single()
                        .status,
                ).isEqualTo(SyncReceiptStatus.APPLIED)
            } finally {
                h.db.close()
            }
        }

    @Test
    fun `queueWeight keeps newer timestamp and restore rotates epoch`() =
        runTest {
            val h = harness(DataStoreSettingsRepository.DEFAULTS)
            try {
                val tNew = Instant.parse("2026-12-15T10:00:00Z").toEpochMilli()
                val tOld = Instant.parse("2026-12-15T08:00:00Z").toEpochMilli()
                val newer =
                    SyncCommand.QueueWeight(
                        "w-new",
                        "epoch-1",
                        "2026-12-15T10:00:00Z",
                        date = today.toString(),
                        weightKg = 74.2,
                        measuredAtMs = tNew,
                    )
                val older =
                    SyncCommand.QueueWeight(
                        "w-old",
                        "epoch-1",
                        "2026-12-15T10:01:00Z",
                        date = today.toString(),
                        weightKg = 75.0,
                        measuredAtMs = tOld,
                    )
                h.transport.nextInbox = SyncInboxResponse("epoch-1", listOf(newer, older))
                h.engine.syncNow()

                assertThat(
                    h.db
                        .backup()
                        .weightLogs()
                        .single()
                        .weightKg,
                ).isEqualTo(74.2)
                val receipts =
                    h.transport.uploads
                        .last()
                        .receipts
                        .associateBy { it.commandId }
                assertThat(receipts["w-new"]?.status).isEqualTo(SyncReceiptStatus.APPLIED)
                assertThat(receipts["w-old"]?.status).isEqualTo(SyncReceiptStatus.CONFLICT)

                h.engine.onNotebookRestored()
                assertThat(h.configRepo.current().syncEpoch).isEqualTo("epoch-rotated")
                assertThat(h.db.syncReceipts().pendingUpload()).isEmpty()
            } finally {
                h.db.close()
            }
        }

    @Test
    fun `pending command delete conflicts after local phone edit and rebind clears token`() =
        runTest {
            val h = harness(DataStoreSettingsRepository.DEFAULTS)
            try {
                val synced = seedSyncedMeal(h)
                val original =
                    h.db
                        .backup()
                        .meals()
                        .single()
                        .meal
                h.db.meals().upsertMeal(original.copy(title = "Edited On Phone"))

                val target = SyncMealTarget.PendingCommand("cmd-q1", expectedFingerprint = synced.fingerprint)
                val deleteByOldCmd = SyncCommand.DeleteMeal("cmd-del-old", "epoch-1", "2026-12-15T11:30:00Z", target = target)
                h.transport.nextInbox = SyncInboxResponse("epoch-1", listOf(deleteByOldCmd))
                h.engine.syncNow()
                assertThat(h.db.backup().meals()).hasSize(1)
                assertThat(
                    h.transport.uploads
                        .last()
                        .receipts
                        .single()
                        .status,
                ).isEqualTo(SyncReceiptStatus.CONFLICT)

                h.engine.rebindServerUrl("https://other-server.ts.net")
                assertThat(h.configRepo.current().serverUrl).isEqualTo("https://other-server.ts.net")
                assertThat(h.configRepo.current().syncEpoch).isEqualTo("epoch-rotated")
                assertThat(h.tokenStore.read()).isNull()
                assertThat(h.db.syncReceipts().pendingUpload()).isEmpty()
            } finally {
                h.db.close()
            }
        }

    @Test
    fun `runExclusiveRestore rotates epoch even when restore fails mid-way`() =
        runTest {
            val h = harness(DataStoreSettingsRepository.DEFAULTS)
            try {
                val failure = runCatching { h.engine.runExclusiveRestore { error("photo copy failed") } }
                assertThat(failure.isFailure).isTrue()
                assertThat(h.configRepo.current().syncEpoch).isEqualTo("epoch-rotated")
            } finally {
                h.db.close()
            }
        }
}
