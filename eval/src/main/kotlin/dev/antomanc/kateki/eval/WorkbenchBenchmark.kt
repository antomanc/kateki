package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.PresetShortcut
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.fitPortions
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.time.measureTime

/** Fixed, offline workloads. No real diary, secrets, HTTP calls or generated reference totals. */
object WorkbenchBenchmark {
    private const val CASES = 1000
    private const val WARM_UP = 5
    private const val P95 = 950
    private const val SEED = 1627
    private const val KJ = 4.184
    private val profiles =
        listOf(
            Nutrients(356.0, 7.5, 78.0, 0.9),
            Nutrients(135.0, 15.0, 3.0, 7.0),
            Nutrients(24.0, 2.0, 3.0, 0.4),
            Nutrients(900.0, 0.0, 0.0, 100.0),
        )

    @JvmStatic
    fun main(args: Array<String>) =
        runBlocking {
            repeat(WARM_UP) {
                portionFit(false)
                weighedEntries(false)
            }
            portionFit(true)
            weighedEntries(true)
            labelEnergy()
            ScaleReplay.report(outage = false)
            ScaleReplay.report(outage = true)
        }

    private fun food(i: Int, grams: Double) =
        MealItem(i.toLong(), "off_$i", "Food $i", grams, profiles[i], WeightState.AS_SERVED, NutritionSource.OFF)

    @Suppress("MagicNumber") // Independent, reachable synthetic targets across portion and lock patterns.
    private fun portionFit(report: Boolean) {
        val random = Random(SEED)
        var onTarget = 0
        var kcal = 0
        var macros = 0
        val times = LongArray(CASES)
        repeat(CASES) { run ->
            val starts = listOf(45..115, 80..200, 70..240, 5..20)
            val items = starts.mapIndexed { i, range -> PlannedIngredient(food(i, range.random(random).toDouble()), pinned = i == run % 5) }
            val base = MealPlanProposal("Recipe", items, "")
            val other =
                items.map {
                    if (it.pinned) it.item else it.item.copy(grams = (it.item.grams * random.nextDouble(0.6, 1.7)).roundToInt().toDouble())
                }
            val want = NutritionCalculator.mealTotals(other)
            val target = MealPlanNumbers(want.kcal, want.protein, want.carbs, want.fat)
            val out: MealPlanProposal
            times[run] = measureTime { out = base.fitPortions(target) ?: base }.inWholeNanoseconds
            check(out.items.filter { it.pinned } == items.filter { it.pinned })
            check(target.drift(out.totals) <= target.drift(base.totals))
            if (target.isMetBy(out.totals)) onTarget++
            val gap = out.totals - want
            kcal += abs(gap.kcal)
            macros += abs(gap.protein) + abs(gap.carbs) + abs(gap.fat)
        }
        if (report) {
            val losses = "kcalMAE=${kcal.toDouble() / CASES} macroMAE=${macros / (3.0 * CASES)} g"
            println("Fit n=$CASES in-tolerance=$onTarget $losses ${stats(times)}")
        }
    }

    private suspend fun weighedEntries(report: Boolean) {
        val personal =
            object : PersonalFoods {
                override suspend fun presets() = emptyList<Preset>()

                override suspend fun memories(limit: Int) = profiles.indices.map { FoodMemory.fromProduct(food(it, 100.0), 0L) }
            }
        val shortcut = PresetShortcut(personal, SequentialIds())
        var accepted = 0
        var gramsGap = 0.0
        var kcalGap = 0
        val times = LongArray(CASES)
        val random = Random(SEED)
        repeat(CASES) { run ->
            val grams = random.nextInt(1, 200) + 0.5
            val input = MealInput("$grams g Food 0 + Food 1 80 g")
            val result: MealEstimate?
            times[run] = measureTime { result = shortcut.match(input) }.inWholeNanoseconds
            result?.let { estimate ->
                accepted++
                val reference = listOf(food(0, grams), food(1, 80.0))
                check(estimate.items.map { it.foodKey } == reference.map { it.foodKey })
                gramsGap += reference.zip(estimate.items).sumOf { (a, b) -> abs(a.grams - b.grams) }
                kcalGap += abs(NutritionCalculator.mealTotals(reference).kcal - NutritionCalculator.mealTotals(estimate.items).kcal)
            }
        }
        if (report) {
            val errors = if (accepted == 0) "errors=n/a" else "totalGramError=$gramsGap totalKcalError=$kcalGap"
            println("Saved labels n=$CASES local=$accepted $errors ${stats(times)} (local check only)")
        }
    }

    private fun labelEnergy() {
        val expected = listOf(0.0, 10.0, 20.0, 30.0, 40.0)
        val errors =
            expected.map { fibre ->
                val kcal = 120.0 + 2.0 * fibre
                val label = Nutrients(kcal * KJ, 10.0, 20.0, 0.0)
                val micros = Micronutrients(mapOf(Nutrient.FIBER to fibre))
                val normalized = checkNotNull(AtwaterValidator.checked(label, NutritionSource.OFF, micros))
                abs(normalized.kcal - kcal)
            }
        println("kJ + fibre n=${expected.size} kcalMAE/100g=${errors.average()}")
    }

    private fun stats(times: LongArray): String {
        times.sort()
        return "p50=${times[CASES / 2 - 1]} ns p95=${times[P95 - 1]} ns"
    }
}
