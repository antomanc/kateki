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
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.Targets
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

    private companion object {
        val SCHEMAS = File("schemas/dev.antomanc.kateki.core.data.db.KatekiDatabase")
    }
}
