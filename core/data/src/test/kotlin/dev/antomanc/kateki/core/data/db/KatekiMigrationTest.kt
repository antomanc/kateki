package dev.antomanc.kateki.core.data.db

import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.health.HealthRecordKind
import dev.antomanc.kateki.core.data.health.RoomPendingHealthChanges
import dev.antomanc.kateki.core.data.plan.LegacyTargets
import dev.antomanc.kateki.core.data.plan.RoomPlanRepository
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class KatekiMigrationTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val monday = LocalDate.of(2026, 11, 30)

    /** A database exactly as schema [version] created it; [seed] adds rows. */
    private fun createAt(
        file: File,
        version: Int,
        seed: (SQLiteConnection) -> Unit,
    ) {
        val schema =
            Json
                .parseToJsonElement(File(SCHEMAS, "$version.json").readText())
                .jsonObject
                .getValue("database")
                .jsonObject
        BundledSQLiteDriver().open(file.path).use { connection ->
            schema.getValue("entities").jsonArray.forEach { entity ->
                val table =
                    entity.jsonObject
                        .getValue("tableName")
                        .jsonPrimitive.content
                connection.execSQL(
                    entity.jsonObject
                        .getValue("createSql")
                        .jsonPrimitive.content
                        .replace("\${TABLE_NAME}", table),
                )
                entity.jsonObject["indices"]?.jsonArray?.forEach { index ->
                    connection.execSQL(
                        index.jsonObject
                            .getValue("createSql")
                            .jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table),
                    )
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { connection.execSQL(it.jsonPrimitive.content) }
            connection.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '${schema.getValue(
                    "identityHash",
                ).jsonPrimitive.content}')",
            )
            seed(connection)
            connection.execSQL("PRAGMA user_version = $version")
        }
    }

    private fun open(
        file: File,
        legacy: LegacyTargets = LegacyTargets(Targets.DEFAULT, false, Targets.DEFAULT, emptySet()),
    ): KatekiDatabase =
        Room
            .databaseBuilder<KatekiDatabase>(RuntimeEnvironment.getApplication(), file.path)
            .addMigrations(
                KatekiDatabase.MIGRATION_1_2,
                KatekiDatabase.migration2To3 {
                    legacy
                },
                KatekiDatabase.MIGRATION_3_4,
                KatekiDatabase.MIGRATION_4_5,
                KatekiDatabase.MIGRATION_5_6,
                KatekiDatabase.MIGRATION_6_7,
                KatekiDatabase.MIGRATION_7_8,
                KatekiDatabase.MIGRATION_8_9,
            ).setDriver(BundledSQLiteDriver())
            .build()

    @Test
    fun `version 3 turns the old targets into the first budget and old overrides into day picks`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            createAt(file, version = 2) { connection ->
                connection.execSQL("INSERT INTO daily_targets VALUES ('$monday', 2600, 150, 320, 75, 'MANUAL')")
                connection.execSQL("INSERT INTO daily_targets VALUES ('${monday.plusDays(1)}', 2100, 140, 250, 70, 'MANUAL')")
            }
            val legacy =
                LegacyTargets(
                    rest = Targets(2100, 140, 250, 70),
                    trainingEnabled = true,
                    training = Targets(2600, 150, 320, 75),
                    trainingDays = setOf(1, 3, 5),
                )

            val database = open(file, legacy)
            try {
                val plan = RoomPlanRepository(database)
                val budget = plan.budgets.first().single()
                assertThat(budget).isEqualTo(legacy.budget())
                assertThat(budget.training.days).containsExactly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
                assertThat(plan.dayKinds(monday, monday.plusDays(6)).first())
                    .containsExactly(monday, DayKind.TRAINING, monday.plusDays(1), DayKind.REST)
            } finally {
                database.close()
            }
        }

    @Test
    fun `version 4 leaves old items for the backfill and moves cached fibre into the nutrients`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            createAt(file, version = 3) { connection ->
                connection.execSQL("INSERT INTO meals VALUES (1, 0, '$monday', 'Pasta', NULL, NULL, 'READY', NULL, NULL, 0)")
                connection.execSQL(
                    "INSERT INTO meal_items VALUES (2, 1, 0, 'Pasta', 'usda_1', 80.0, 'RAW', 371.0, 13.0, 75.0, 1.5, 0, 'USDA')",
                )
                connection.execSQL(
                    "INSERT INTO off_cache VALUES " +
                        "('80177173', 'Nutella', NULL, 'Packaged', 539, 6.3, 57.5, 30.9, 3.4, 15, 'VEGETARIAN', 7)",
                )
                connection.execSQL(
                    "INSERT INTO off_cache VALUES ('1', 'Water', NULL, 'Packaged', 0, 0, 0, 0, NULL, NULL, 'PLANT', 7)",
                )
            }

            val database = open(file)
            try {
                val item =
                    database
                        .backup()
                        .meals()
                        .single()
                        .items
                        .single()
                assertThat(item.nutrientsPer100gJson).isNull()
                assertThat(item.kcalPer100g).isEqualTo(371.0)
                assertThat(database.offCache().find("80177173")!!.nutrientsPer100gJson).isEqualTo("""{"fiber":3.4}""")
                assertThat(database.offCache().find("1")!!.nutrientsPer100gJson).isEqualTo("{}")
            } finally {
                database.close()
            }
        }

    @Test
    fun `version 5 adds the Health Connect changes to retry, starting empty`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            createAt(file, version = 4) { connection ->
                connection.execSQL("INSERT INTO meals VALUES (1, 0, '$monday', 'Pasta', NULL, NULL, 'READY', NULL, NULL, 0)")
            }

            val database = open(file)
            try {
                val pending = RoomPendingHealthChanges(database)
                assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
                pending.add(HealthRecordKind.MEAL, "1")
                pending.add(HealthRecordKind.MEAL, "1")
                pending.add(HealthRecordKind.WEIGHT, "$monday")
                assertThat(pending.keys(HealthRecordKind.MEAL)).containsExactly("1")
                pending.clear(HealthRecordKind.MEAL)
                assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
                assertThat(pending.keys(HealthRecordKind.WEIGHT)).containsExactly("$monday")
                assertThat(
                    database
                        .backup()
                        .meals()
                        .single()
                        .meal.title,
                ).isEqualTo("Pasta")
            } finally {
                database.close()
            }
        }

    /** One row in each version 5 table but the barcode cache. */
    private fun seedVersion5(connection: SQLiteConnection) {
        connection.execSQL("INSERT INTO meals VALUES (1, 0, '$monday', 'Pasta', NULL, NULL, 'READY', NULL, NULL, 0)")
        connection.execSQL(
            "INSERT INTO meal_items VALUES " +
                "(2, 1, 0, 'Pasta', 'usda_1', 80.0, 'RAW', 371.0, 13.0, 75.0, 1.5, 0, 'USDA', '{\"fiber\":3.2}')",
        )
        connection.execSQL("INSERT INTO plan_budgets VALUES ('2000-01-01', 2100, 140, 250, 70, 1, '1,3,5', 15, 'MANUAL')")
        connection.execSQL("INSERT INTO day_kinds VALUES ('$monday', 'REST')")
        connection.execSQL("INSERT INTO weight_logs VALUES ('$monday', 74.6, 1000)")
        connection.execSQL("INSERT INTO health_pending VALUES ('WEIGHT', '$monday')")
    }

    private val cut =
        Phase(
            id = "cut",
            kind = PhaseKind.CUT,
            strategy = PhaseStrategy.INVERSE_CUT,
            startDate = monday,
            startWeightKg = 74.6,
            startRatePct = 0.9,
            endRatePct = 0.35,
            dietBreaks = listOf(DietBreak(monday.plusWeeks(8), plannedDays = 14, preBreakKcal = 1900)),
        )

    private val log =
        WeeklyCheckInLog(
            id = "w1",
            date = monday.plusWeeks(1),
            phaseId = "cut",
            trendWeightKg = 74.0,
            estimatedTdeeKcal = 2450,
            previousKcal = 1900,
            proposedKcal = 1850,
            appliedKcal = 1850,
            appliedProteinG = 150,
            appliedCarbsG = 170,
            appliedFatG = 60,
            decision = CheckInDecision.APPLIED,
        )

    @Test
    fun `version 6 keeps everything from version 5 and adds empty phases and check-ins that work`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            createAt(file, version = 5, ::seedVersion5)

            val database = open(file)
            try {
                val item =
                    database
                        .backup()
                        .meals()
                        .single()
                        .items
                        .single()
                assertThat(item.nutrientsPer100gJson).isEqualTo("""{"fiber":3.2}""")
                val plan = RoomPlanRepository(database)
                assertThat(
                    plan.budgets
                        .first()
                        .single()
                        .average,
                ).isEqualTo(Targets(2100, 140, 250, 70))
                assertThat(plan.dayKinds(monday, monday).first()).containsExactly(monday, DayKind.REST)
                assertThat(
                    database
                        .backup()
                        .weightLogs()
                        .single()
                        .weightKg,
                ).isEqualTo(74.6)
                assertThat(RoomPendingHealthChanges(database).keys(HealthRecordKind.WEIGHT)).containsExactly("$monday")
                assertThat(plan.observeAllPhases().first()).isEmpty()
                assertThat(plan.observeActivePhase().first()).isNull()
                assertThat(plan.observeCheckInLogs().first()).isEmpty()

                plan.startPhase(cut, initialBudget = PlanBudget(monday, Targets(1900, 150, 180, 60), origin = BudgetOrigin.PHASE_START))
                plan.recordCheckIn(log)

                assertThat(plan.observeActivePhase().first()).isEqualTo(cut)
                assertThat(plan.observeCheckInLogs().first()).containsExactly(log)
                assertThat(plan.budgets.first()).hasSize(2)
            } finally {
                database.close()
            }
        }

    @Test
    fun `version 7 keeps existing meals as standalone and stores group_id`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            createAt(file, version = 6) { connection ->
                connection.execSQL("INSERT INTO meals VALUES (1, 0, '$monday', 'Pasta', NULL, NULL, 'READY', NULL, NULL, 0)")
            }

            val database = open(file)
            try {
                val existing =
                    database
                        .backup()
                        .meals()
                        .single()
                        .meal
                assertThat(existing.groupId).isNull()

                database.meals().upsertMeal(existing.copy(id = 2, title = "Pane", groupId = "g1"))
                val saved =
                    database
                        .backup()
                        .meals()
                        .first { it.meal.id == 2L }
                        .meal
                assertThat(saved.groupId).isEqualTo("g1")
            } finally {
                database.close()
            }
        }

    @Test
    fun `version 8 drops legacy learned portions and keeps scanned products`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            createAt(file, version = 7) { connection ->
                val oilJson = """{"kcal":884,"protein":0,"carbs":0,"fat":100}"""
                val soyJson = """{"kcal":33,"protein":3.3,"carbs":0.6,"fat":1.8}"""
                connection.execSQL(
                    "INSERT INTO user_food_memory VALUES " +
                        "(1, 'usda_171413', 'Olio EVO', 0.0, 'AS_SERVED', 'usda_171413', '$oilJson', 3, 10)",
                )
                connection.execSQL(
                    "INSERT INTO user_food_memory VALUES " +
                        "(2, 'off_8001234567890', 'Bevanda di soia', 200.0, 'AS_SERVED', 'off_8001234567890', '$soyJson', 0, 20)",
                )
            }

            val database = open(file)
            try {
                val kept = database.backup().memories()
                assertThat(kept.map { it.canonicalKey }).containsExactly("off_8001234567890")
            } finally {
                database.close()
            }
        }

    @Test
    fun `version 9 adds sync_receipts table while preserving existing data`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            createAt(file, version = 8) { connection ->
                connection.execSQL("INSERT INTO meals VALUES (1, 0, '$monday', 'Oats', NULL, NULL, 'READY', NULL, NULL, 0, NULL)")
            }

            val database = open(file)
            try {
                assertThat(database.backup().meals().map { it.meal.title }).containsExactly("Oats")
                database.syncReceipts().upsert(
                    SyncReceiptEntity(
                        commandId = "cmd-1",
                        status = "APPLIED",
                        resolvedMealId = "1",
                        message = null,
                        processedAt = "2026-12-15T12:00:00Z",
                        uploaded = false,
                    ),
                )
                assertThat(database.syncReceipts().pendingUpload().map { it.commandId }).containsExactly("cmd-1")
            } finally {
                database.close()
            }
        }

    private companion object {
        val SCHEMAS = File("schemas/dev.antomanc.kateki.core.data.db.KatekiDatabase")
    }
}
