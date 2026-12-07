package dev.antomanc.kateki.core.data.nutrition

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.RoomDiaryRepository
import dev.antomanc.kateki.core.data.RoomFoodMemoryRepository
import dev.antomanc.kateki.core.data.RoomPresetRepository
import dev.antomanc.kateki.core.data.db.FoodMemoryEntity
import dev.antomanc.kateki.core.data.db.FoodPresetEntity
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.MealEntity
import dev.antomanc.kateki.core.data.db.MealItemEntity
import dev.antomanc.kateki.core.data.db.OffCacheEntity
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class NutrientBackfillTest {
    private val database = KatekiDatabase.inMemory()
    private val clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC)
    private val day = LocalDate.of(2026, 12, 6)

    /** Dry pasta in the core: cooking multiplies its weight by 2.5. */
    private val dryPasta =
        FoodCandidate(
            id = "usda_1",
            nameEn = "Pasta, dry",
            nameIt = "Pasta secca",
            category = "Cereal Grains and Pasta",
            weightState = WeightState.RAW,
            per100g = Nutrients(371.0, 13.0, 75.0, 1.5),
            yieldFactor = 2.5,
            dietClass = DietClass.PLANT,
            source = NutritionSource.USDA,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.FIBER to 3.0, Nutrient.IRON to 1.0)),
        )
    private val foods =
        object : FoodSearch {
            var finds = 0

            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ) = emptyMap<String, List<FoodCandidate>>()

            override suspend fun find(id: String): FoodCandidate? {
                finds++
                return dryPasta.takeIf { it.id == id }
            }
        }
    private val backfill = NutrientBackfill(database, foods)

    @After
    fun close() = database.close()

    private fun item(
        id: Long,
        mealId: Long,
        key: String?,
        state: WeightState,
        source: NutritionSource,
    ) = MealItemEntity(id, mealId, id.toInt(), "item $id", key, 100.0, state, 100.0, 4.0, 20.0, 1.0, false, source, null)

    private fun meal(
        id: Long,
        status: MealStatus = MealStatus.READY,
        clarification: String? = null,
    ) = MealEntity(id, id, day.toString(), "meal $id", null, null, status, null, clarification, false)

    @Test
    fun `old items take their food's nutrients in their own weight state, estimates know none`() =
        runTest {
            database.offCache().upsert(
                OffCacheEntity("800", "Yogurt", null, "Packaged", 50.0, 4.0, 2.0, 2.0, """{"calcium":120.0}""", 125.0, DietClass.PLANT, 0),
            )
            database.backup().insertMeals(listOf(meal(1), meal(2), meal(3, MealStatus.ERROR)))
            database.backup().insertItems(
                listOf(
                    item(10, 1, "usda_1", WeightState.COOKED, NutritionSource.USDA),
                    item(11, 1, "ai:salad", WeightState.AS_SERVED, NutritionSource.AI_ESTIMATE),
                    item(12, 2, "off_800", WeightState.AS_SERVED, NutritionSource.OFF),
                    item(13, 3, "usda_1", WeightState.RAW, NutritionSource.USDA),
                ),
            )

            val gained = backfill.run()

            // Ready meals that gained something go back to Health Connect; the failed one does not.
            assertThat(gained).containsExactly(MealRef(day, 1), MealRef(day, 2))
            val items =
                RoomDiaryRepository(database, clock)
                    .meals(day)
                    .first()
                    .flatMap { it.items }
                    .associateBy { it.id }
            // 100 g cooked come from 40 g dry.
            assertThat(items.getValue(10).micronutrientsPer100g[Nutrient.FIBER]!!).isWithin(1e-9).of(1.2)
            assertThat(items.getValue(10).micronutrientsPer100g[Nutrient.IRON]!!).isWithin(1e-9).of(0.4)
            assertThat(items.getValue(11).micronutrientsPer100g).isEqualTo(Micronutrients.UNKNOWN)
            assertThat(items.getValue(12).micronutrientsPer100g).isEqualTo(Micronutrients(mapOf(Nutrient.CALCIUM to 120.0)))
            assertThat(database.nutrientBackfill().itemsWithoutNutrients()).isEmpty()
            // One lookup per food, and nothing left for the next start.
            assertThat(foods.finds).isEqualTo(1)
            assertThat(backfill.run()).isEmpty()
        }

    @Test
    fun `usuals, learned portions and open questions are filled too`() =
        runTest {
            // An item as version 3 stored it: no nutrients field.
            val oldItem =
                """{"id":5,"key":"usda_1","name":"Pasta","grams":80.0,""" +
                    """"per100g":{"kcal":371.0,"p":13.0,"c":75.0,"f":1.5},"state":"RAW","source":"USDA"}"""
            database.backup().insertPresets(listOf(FoodPresetEntity(1, "Pasta", "[$oldItem]", 0, 0, null)))
            database.backup().insertMemories(
                listOf(
                    FoodMemoryEntity(
                        canonicalKey = "usda_1",
                        preferredName = "Pasta",
                        typicalGrams = 90.0,
                        weightState = WeightState.RAW,
                        foodDbId = "usda_1",
                        macrosPer100gJson = """{"kcal":371.0,"p":13.0,"c":75.0,"f":1.5}""",
                        correctionCount = 2,
                        updatedMs = 0,
                    ),
                ),
            )
            val question = """{"question":"Quanta?","options":[{"label":"80 g","current":true,"items":[$oldItem]}]}"""
            database.backup().insertMeals(listOf(meal(1, clarification = question)))

            backfill.run()

            val expected = Micronutrients(mapOf(Nutrient.FIBER to 3.0, Nutrient.IRON to 1.0))
            val preset = RoomPresetRepository(database, clock).presets.first().single()
            assertThat(preset.items.single().micronutrientsPer100g).isEqualTo(expected)
            assertThat(RoomFoodMemoryRepository(database, clock).top(1).single().micronutrientsPer100g).isEqualTo(expected)
            val option =
                RoomDiaryRepository(database, clock)
                    .meals(day)
                    .first()
                    .single()
                    .clarification!!
                    .options
                    .single()
            assertThat(option.items.single().micronutrientsPer100g).isEqualTo(expected)
        }
}
