package dev.antomanc.kateki.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.MealPlanTurn
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class MealPlanDraftRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val yogurt =
        MealItem(
            id = 7,
            foodKey = "off:8001234567890",
            name = "Yogurt di soia",
            grams = 125.0,
            per100g = Nutrients(52.0, 4.1, 2.3, 2.6),
            weightState = WeightState.AS_SERVED,
            source = NutritionSource.OFF,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.CALCIUM to 120.0, Nutrient.VITAMIN_B12 to 0.38)),
        )
    private val rice =
        MealItem(
            id = 8,
            foodKey = "usda_rice",
            name = "Riso",
            grams = 80.0,
            per100g = Nutrients(360.0, 7.0, 79.0, 0.6),
            weightState = WeightState.RAW,
            source = NutritionSource.USDA,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.FIBER to 1.3)),
        )
    private val oil =
        MealItem(
            9,
            "ai:olio",
            "Olio EVO",
            10.0,
            Nutrients(884.0, 0.0, 0.0, 100.0),
            WeightState.AS_SERVED,
            NutritionSource.AI_ESTIMATE,
            true,
        )

    private val draft =
        MealPlanDraft(
            dateKey = "2026-12-09",
            target = MealPlanTarget.Custom(kcal = 650, protein = 40),
            scannedProducts = listOf(PlannedBarcodeProduct("8001234567890", yogurt, pinned = true)),
            excludedNames = listOf("Tofu"),
            history = listOf(MealPlanTurn("riso e yogurt", hadPhoto = true, assistantNote = "Ho dosato il riso.")),
            proposal =
                MealPlanProposal(
                    title = "Riso e yogurt",
                    items =
                        listOf(
                            PlannedIngredient(rice, pinned = true),
                            PlannedIngredient(oil),
                            PlannedIngredient(yogurt, pinned = true),
                        ),
                    note = "Ho dosato il riso.",
                ),
            plannedTarget = MealPlanTarget.RemainingToday,
        )

    private val today = Instant.parse("2026-12-09T12:00:00Z")

    private fun repository(
        name: String = "draft.preferences_pb",
        clock: Clock = Clock.fixed(today, ZoneOffset.UTC),
    ) = DataStoreMealPlanDraftRepository.create(folder.root.resolve(name), clock)

    @Test
    fun `a draft is saved and read back whole, nutrients and barcodes included`() =
        runTest {
            val repo = repository()
            assertThat(repo.observe("2026-12-09").first()).isNull()

            repo.save(draft)

            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)
        }

    @Test
    fun `every target survives the trip`() =
        runTest {
            val repo = repository()
            for (target in listOf(MealPlanTarget.Free, MealPlanTarget.RemainingToday, MealPlanTarget.Custom(fat = 20))) {
                repo.save(MealPlanDraft("2026-12-09", target))
                assertThat(repo.observe("2026-12-09").first()).isEqualTo(MealPlanDraft("2026-12-09", target))
            }
        }

    @Test
    fun `a draft from another day is not today's`() =
        runTest {
            val repo = repository()
            repo.save(draft)

            assertThat(repo.observe("2026-12-10").first()).isNull()
        }

    @Test
    fun `clearing drops the draft for everyone watching`() =
        runTest {
            val repo = repository()
            repo.save(draft)

            repo.observe("2026-12-09").test {
                assertThat(awaitItem()).isEqualTo(draft)
                repo.clear("2026-12-09")
                assertThat(awaitItem()).isNull()
            }
        }

    @Test
    fun `drafts for today and future days live side by side and past drafts are pruned`() =
        runTest {
            val repo = repository()
            val tomorrow = MealPlanDraft("2026-12-10", MealPlanTarget.Free)
            val yesterday = MealPlanDraft("2026-12-08", MealPlanTarget.Free)

            repo.save(yesterday)
            assertThat(repo.observe("2026-12-08").first()).isNull()

            repo.save(draft)
            repo.save(tomorrow)
            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)
            assertThat(repo.observe("2026-12-10").first()).isEqualTo(tomorrow)

            repo.clear("2026-12-10")
            assertThat(repo.observe("2026-12-10").first()).isNull()
            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)
        }

    @Test
    fun `a legacy single-key draft is still read and migrated on save`() =
        runTest {
            val file = folder.root.resolve("legacy.preferences_pb")
            val store = PreferenceDataStoreFactory.create(produceFile = { file })
            store.edit { it[stringPreferencesKey("draft")] = encodeDraft(draft) }
            val repo = DataStoreMealPlanDraftRepository(store, Clock.fixed(today, ZoneOffset.UTC))

            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)

            val tomorrow = MealPlanDraft("2026-12-10", MealPlanTarget.Free)
            repo.save(tomorrow)
            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)
            assertThat(repo.observe("2026-12-10").first()).isEqualTo(tomorrow)
        }

    @Test
    fun `a stored draft that cannot be read is no draft`() =
        runTest {
            val file = folder.root.resolve("broken.preferences_pb")
            val store = PreferenceDataStoreFactory.create(produceFile = { file })
            val repo = DataStoreMealPlanDraftRepository(store, Clock.fixed(today, ZoneOffset.UTC))
            val key = stringPreferencesKey("draft")

            for (broken in listOf("{not json", """{"dateKey":"2026-12-09","target":{"mode":"SOMEDAY"}}""", "[]")) {
                store.edit { it[key] = broken }
                assertThat(repo.observe("2026-12-09").first()).isNull()
            }
            // A new draft replaces it.
            repo.save(draft)
            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)
        }

    @Test
    fun `a file that is not a preferences file starts over empty`() =
        runTest {
            val file = folder.root.resolve("garbage.preferences_pb")
            file.writeBytes(byteArrayOf(0x7f, 0x13, 0x00, 0x42, 0x10))
            val repo = DataStoreMealPlanDraftRepository.create(file, Clock.fixed(today, ZoneOffset.UTC))

            assertThat(repo.observe("2026-12-09").first()).isNull()
            repo.save(draft)
            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)
        }

    @Test
    fun `the in-memory repository behaves the same`() =
        runTest {
            val repo = InMemoryMealPlanDraftRepository()
            val tomorrow = MealPlanDraft("2026-12-10", MealPlanTarget.Free)
            repo.save(draft)
            repo.save(tomorrow)

            assertThat(repo.observe("2026-12-09").first()).isEqualTo(draft)
            assertThat(repo.observe("2026-12-10").first()).isEqualTo(tomorrow)
            repo.clear("2026-12-09")
            assertThat(repo.observe("2026-12-09").first()).isNull()
            assertThat(repo.observe("2026-12-10").first()).isEqualTo(tomorrow)
        }
}
