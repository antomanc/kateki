package dev.antomanc.kateki.core.data.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientIntake
import dev.antomanc.kateki.core.model.NutrientUnit
import dev.antomanc.kateki.core.model.NutritionCalculator
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/**
 * Meals as Health Connect nutrition records. The record id is the meal id, and the version is
 * the write time, so a newer write replaces the older record instead of adding one.
 */
class HealthConnectSink(
    private val client: () -> HealthConnectClient,
    private val clock: Clock,
) : NutritionSink {
    override suspend fun write(
        date: LocalDate,
        meal: Meal,
    ) {
        val zone = clock.zone
        val start = date.atTime(meal.time).atZone(zone)
        val end = start.plusMinutes(MEAL_MINUTES)
        val totals = NutritionCalculator.mealTotals(meal.items)
        val intake = NutrientIntake.of(meal.items)

        // A nutrient goes out only when most of the meal's energy reports it: readers take a
        // record's values as the whole meal, and a sum over a third of it would read as low.
        fun mass(nutrient: Nutrient): Mass? {
            val amount = intake[nutrient]?.takeIf { intake.coverage(nutrient) >= NutrientIntake.MIN_COVERAGE } ?: return null
            return when (nutrient.unit) {
                NutrientUnit.G -> Mass.grams(amount)
                NutrientUnit.MG -> Mass.milligrams(amount)
                NutrientUnit.UG -> Mass.micrograms(amount)
            }
        }
        val record =
            NutritionRecord(
                startTime = start.toInstant(),
                startZoneOffset = start.offset,
                endTime = end.toInstant(),
                endZoneOffset = end.offset,
                name = meal.title,
                mealType = mealType(meal.time),
                energy = Energy.kilocalories(totals.kcal.toDouble()),
                protein = Mass.grams(totals.protein.toDouble()),
                totalCarbohydrate = Mass.grams(totals.carbs.toDouble()),
                totalFat = Mass.grams(totals.fat.toDouble()),
                dietaryFiber = mass(Nutrient.FIBER),
                sugar = mass(Nutrient.SUGARS),
                saturatedFat = mass(Nutrient.SATURATED_FAT),
                monounsaturatedFat = mass(Nutrient.MONOUNSATURATED_FAT),
                polyunsaturatedFat = mass(Nutrient.POLYUNSATURATED_FAT),
                cholesterol = mass(Nutrient.CHOLESTEROL),
                sodium = mass(Nutrient.SODIUM),
                potassium = mass(Nutrient.POTASSIUM),
                calcium = mass(Nutrient.CALCIUM),
                iron = mass(Nutrient.IRON),
                magnesium = mass(Nutrient.MAGNESIUM),
                phosphorus = mass(Nutrient.PHOSPHORUS),
                zinc = mass(Nutrient.ZINC),
                copper = mass(Nutrient.COPPER),
                manganese = mass(Nutrient.MANGANESE),
                selenium = mass(Nutrient.SELENIUM),
                vitaminA = mass(Nutrient.VITAMIN_A),
                vitaminC = mass(Nutrient.VITAMIN_C),
                vitaminD = mass(Nutrient.VITAMIN_D),
                vitaminE = mass(Nutrient.VITAMIN_E),
                vitaminK = mass(Nutrient.VITAMIN_K),
                thiamin = mass(Nutrient.THIAMIN),
                riboflavin = mass(Nutrient.RIBOFLAVIN),
                niacin = mass(Nutrient.NIACIN),
                pantothenicAcid = mass(Nutrient.PANTOTHENIC_ACID),
                vitaminB6 = mass(Nutrient.VITAMIN_B6),
                folate = mass(Nutrient.FOLATE),
                vitaminB12 = mass(Nutrient.VITAMIN_B12),
                caffeine = mass(Nutrient.CAFFEINE),
                metadata = Metadata.manualEntry(clientRecordId = recordId(meal.id), clientRecordVersion = clock.millis()),
            )
        guarded { client().insertRecords(listOf(record)) }
    }

    override suspend fun delete(mealId: Long) {
        guarded { client().deleteRecords(NutritionRecord::class, emptyList(), listOf(recordId(mealId))) }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: SecurityException) {
            throw SinkRevokedException(e)
        }
    }

    private fun recordId(mealId: Long) = "meal-$mealId"

    /** By the clock, as people log: breakfast until 10:30, lunch 11:30–15:00, dinner 18:30–22:30. */
    private fun mealType(time: LocalTime): Int =
        when {
            time >= DAY_START && time < BREAKFAST_END -> MealType.MEAL_TYPE_BREAKFAST
            time >= LUNCH_START && time < LUNCH_END -> MealType.MEAL_TYPE_LUNCH
            time >= DINNER_START && time < DINNER_END -> MealType.MEAL_TYPE_DINNER
            else -> MealType.MEAL_TYPE_SNACK
        }

    companion object {
        private const val MEAL_MINUTES = 15L
        private val DAY_START = LocalTime.parse("05:00")
        private val BREAKFAST_END = LocalTime.parse("10:30")
        private val LUNCH_START = LocalTime.parse("11:30")
        private val LUNCH_END = LocalTime.parse("15:00")
        private val DINNER_START = LocalTime.parse("18:30")
        private val DINNER_END = LocalTime.parse("22:30")

        /** Writing nutrition records; meals are never read back. */
        val PERMISSIONS: Set<String> = setOf(HealthPermission.getWritePermission(NutritionRecord::class))
    }
}
