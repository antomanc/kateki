package dev.antomanc.kateki.core.data.db

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.google.common.truth.Truth.assertThat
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

    /** A database exactly as schema 2 created it, with two per-day overrides. */
    private fun versionTwo(file: File) {
        val schema =
            Json
                .parseToJsonElement(File(SCHEMAS, "2.json").readText())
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
            connection.execSQL("INSERT INTO daily_targets VALUES ('$monday', 2600, 150, 320, 75, 'MANUAL')")
            connection.execSQL("INSERT INTO daily_targets VALUES ('${monday.plusDays(1)}', 2100, 140, 250, 70, 'MANUAL')")
            connection.execSQL("PRAGMA user_version = 2")
        }
    }

    @Test
    fun `version 3 turns the old targets into the first budget and old overrides into day picks`() =
        runTest {
            val file = temp.newFile("kateki.db").apply { delete() }
            versionTwo(file)
            val legacy =
                LegacyTargets(
                    rest = Targets(2100, 140, 250, 70),
                    trainingEnabled = true,
                    training = Targets(2600, 150, 320, 75),
                    trainingDays = setOf(1, 3, 5),
                )

            val database =
                Room
                    .databaseBuilder<KatekiDatabase>(RuntimeEnvironment.getApplication(), file.path)
                    .addMigrations(KatekiDatabase.MIGRATION_1_2, KatekiDatabase.migration2To3 { legacy })
                    .setDriver(BundledSQLiteDriver())
                    .build()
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

    private companion object {
        val SCHEMAS = File("schemas/dev.antomanc.kateki.core.data.db.KatekiDatabase")
    }
}
