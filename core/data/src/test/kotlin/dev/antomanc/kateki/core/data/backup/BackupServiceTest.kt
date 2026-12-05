package dev.antomanc.kateki.core.data.backup

import android.net.Uri
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.RoomDailyTargetRepository
import dev.antomanc.kateki.core.data.RoomDiaryRepository
import dev.antomanc.kateki.core.data.RoomFoodMemoryRepository
import dev.antomanc.kateki.core.data.RoomPresetRepository
import dev.antomanc.kateki.core.data.RoomWeightRepository
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalMode
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.TargetOrigin
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightGoal
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class BackupServiceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val database = KatekiDatabase.inMemory()
    private val diary = RoomDiaryRepository(database, clock)
    private val presets = RoomPresetRepository(database, clock)
    private val memory = RoomFoodMemoryRepository(database, clock)
    private val dailyTargets = RoomDailyTargetRepository(database)
    private val weights = RoomWeightRepository(database, clock)
    private val mine =
        UserSettings(
            theme = ThemePreference.SUMI,
            diet = DietPreferences(DietaryProfile.VEGAN, "soy drink"),
            targets = Targets(2100, 130, 240, 70),
            ai = AiConfig(AiProvider.ANTHROPIC, "claude-opus-5-5"),
            healthConnect = true,
            trainingTargets = TrainingTargets(enabled = true, training = Targets(2650, 145, 340, 72), trainingDays = setOf(2, 4, 6)),
            goal = WeightGoal(mode = GoalMode.CUT, weeklyRateKg = -0.5, proteinPerKg = 2.0),
        )
    private val settings = InMemorySettingsRepository(mine)

    @After
    fun close() = database.close()

    private fun service(photos: File) = BackupService(database, settings, photos, "1.0", clock)

    private val pasta = MealItem(7, "usda_1", "Pasta", 220.0, Nutrients(158.0, 5.8, 31.0, 0.9), WeightState.COOKED, NutritionSource.USDA)
    private val oil =
        MealItem(
            8,
            "crea_9",
            "Olio",
            10.0,
            Nutrients(899.0, 0.0, 0.0, 99.9),
            WeightState.AS_SERVED,
            NutritionSource.CREA,
            isAddedFat = true,
        )

    @Test
    fun `a backup restores meals, photos, usuals, portions and settings, but not the device's switches`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            val photo = File(photos, "a.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val uri = Uri.fromFile(photo).toString()
            diary.upsert(
                today,
                Meal(1, LocalTime.of(13, 10), "Pasta", listOf(pasta, oil), MealStatus.READY, uri, input = MealInput("pasta e olio", uri)),
            )
            diary.upsert(today, Meal(2, LocalTime.of(20, 0), "Zuppa", emptyList(), MealStatus.PENDING, input = MealInput("zuppa")))
            presets.add(Preset(3, "Colazione", listOf(pasta)))
            memory.recordPortion(pasta, 250.0)
            dailyTargets.set(today, mine.trainingTargets.training, TargetOrigin.MANUAL)
            weights.log(today, 74.6)
            val out = ByteArrayOutputStream()

            val exported = service(photos).export(out)

            assertThat(exported).isEqualTo(BackupSummary(meals = 2, presets = 1, photos = 1))
            val before = diary.meals(today).first()
            val learned = memory.top(5)
            // The backup goes to a fresh install: empty data, other settings, no photos.
            database.backup().clearMeals()
            database.backup().clearPresets()
            database.backup().clearMemories()
            database.backup().clearDailyTargets()
            database.backup().clearWeightLogs()
            photo.delete()
            settings.update { UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.OMNIVORE), Targets.DEFAULT) }

            val restored = service(photos).restore(ByteArrayInputStream(out.toByteArray()))

            assertThat(restored).isEqualTo(exported)
            val after = diary.meals(today).first()
            assertThat(after.first()).isEqualTo(before.first())
            assertThat(after.last().status).isEqualTo(MealStatus.ERROR)
            assertThat(File(photos, "a.webp").readBytes()).isEqualTo(byteArrayOf(1, 2, 3))
            assertThat(
                presets.presets
                    .first()
                    .single()
                    .items,
            ).containsExactly(pasta)
            assertThat(memory.top(5)).isEqualTo(learned)
            assertThat(dailyTargets.observe(today).first()).isEqualTo(mine.trainingTargets.training)
            assertThat(
                weights.weights
                    .first()
                    .single()
                    .weightKg,
            ).isWithin(1e-6).of(74.6)
            val now = settings.settings.first()
            assertThat(now.copy(healthConnect = true)).isEqualTo(mine)
            assertThat(now.healthConnect).isFalse()
        }

    @Test
    fun `a version 1 backup, from before targets by day and the weight log, still restores`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            diary.upsert(today, Meal(1, LocalTime.of(13, 10), "Pasta", listOf(pasta, oil), MealStatus.READY))
            val out = ByteArrayOutputStream()
            service(photos).export(out)
            val v1 = ByteArrayOutputStream()
            ZipOutputStream(v1).use { zip ->
                ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { source ->
                    generateSequence { source.nextEntry }.forEach { entry ->
                        zip.putNextEntry(ZipEntry(entry.name))
                        val bytes = source.readBytes()
                        if (entry.name ==
                            BackupService.ENTRY
                        ) {
                            zip.write(downgrade(bytes.decodeToString()).encodeToByteArray())
                        } else {
                            zip.write(bytes)
                        }
                    }
                }
            }
            database.backup().clearMeals()
            settings.update {
                UserSettings(
                    ThemePreference.WASHI,
                    DietPreferences(DietaryProfile.OMNIVORE),
                    Targets.DEFAULT,
                    healthWeight = true,
                )
            }

            service(photos).restore(ByteArrayInputStream(v1.toByteArray()))

            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items,
            ).containsExactly(pasta, oil)
            val now = settings.settings.first()
            assertThat(now.targets).isEqualTo(mine.targets)
            assertThat(now.goal).isEqualTo(WeightGoal())
            assertThat(now.trainingTargets).isEqualTo(TrainingTargets())
            assertThat(now.healthWeight).isTrue()
        }

    /** The JSON as version 1 wrote it: no goal, no training targets, no daily targets, no weights. */
    private fun downgrade(json: String): String {
        val root = Json.parseToJsonElement(json).jsonObject
        val settings = JsonObject(root.getValue("settings").jsonObject - setOf("goal", "trainingTargets"))
        val v1 = root - setOf("dailyTargets", "weightLogs") + mapOf("version" to JsonPrimitive(1), "settings" to settings)
        return JsonObject(v1).toString()
    }

    @Test
    fun `entries that climb out of the photo folder are ignored, and a foreign zip is refused`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            val out = ByteArrayOutputStream()
            service(photos).export(out)
            val tampered = ByteArrayOutputStream()
            ZipOutputStream(tampered).use { zip ->
                ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { source ->
                    generateSequence { source.nextEntry }.forEach { entry ->
                        zip.putNextEntry(ZipEntry(entry.name))
                        source.copyTo(zip)
                    }
                }
                zip.putNextEntry(ZipEntry("photos/../../evil.txt"))
                zip.write(byteArrayOf(9))
            }

            service(photos).restore(ByteArrayInputStream(tampered.toByteArray()))

            assertThat(File(photos.parentFile, "evil.txt").exists()).isFalse()
            val foreign = ByteArrayOutputStream().also { ZipOutputStream(it).use { zip -> zip.putNextEntry(ZipEntry("other.json")) } }
            val error = runCatching { service(photos).restore(ByteArrayInputStream(foreign.toByteArray())) }.exceptionOrNull()
            assertThat(error).isInstanceOf(InvalidBackupException::class.java)
        }
}
