package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Synthetic recipes with feasible targets. This measures target fitting independently of estimation accuracy. */
class PortionFitTest {
    private val random = Random(42)
    private val profiles =
        listOf(
            Nutrients(356.0, 7.5, 78.0, 0.9),
            Nutrients(135.0, 15.0, 3.0, 7.0),
            Nutrients(24.0, 2.0, 3.0, 0.4),
            Nutrients(900.0, 0.0, 0.0, 100.0),
        )

    private fun recipe(index: Int): MealPlanProposal {
        val grams = listOf(random.nextInt(45, 115), random.nextInt(80, 201), random.nextInt(70, 241), random.nextInt(5, 21))
        val ingredients =
            profiles.mapIndexed { i, values ->
                val item = MealItem(i.toLong(), "f$i", "Food $i", grams[i].toDouble(), values, WeightState.RAW, NutritionSource.CURATED)
                PlannedIngredient(item, pinned = i == index % 5)
            }
        return MealPlanProposal("Recipe", ingredients, "")
    }

    private fun reachable(plan: MealPlanProposal): MealPlanNumbers {
        val portions =
            plan.items.map { part ->
                if (part.pinned) return@map part.item
                val grams = (part.item.grams * random.nextDouble(0.6, 1.7)).roundToInt()
                part.item.copy(grams = grams.toDouble())
            }
        val totals = NutritionCalculator.mealTotals(portions)
        return MealPlanNumbers(totals.kcal, totals.protein, totals.carbs, totals.fat)
    }

    @Test
    fun neverMakesTheWorstMissLargerOrMovesALock() {
        var before = 0
        var after = 0
        var beforeError = 0
        var afterError = 0
        val count = 500
        repeat(count) { index ->
            val initial = recipe(index)
            val target = reachable(initial)
            val result = initial.fitPortions(target) ?: initial
            val kcal = checkNotNull(target.kcal)
            beforeError += abs(initial.totals.kcal - kcal)
            afterError += abs(result.totals.kcal - kcal)
            if (target.isMetBy(initial.totals)) before++
            if (target.isMetBy(result.totals)) after++
            assertThat(target.drift(result.totals)).isAtMost(target.drift(initial.totals))
            assertThat(result.items.filter { it.pinned }).isEqualTo(initial.items.filter { it.pinned })
        }
        assertThat(after).isGreaterThan(before)
        val gap = "${beforeError.toDouble() / count} -> ${afterError.toDouble() / count}"
        println("Synthetic fit n=$count in tolerance $before -> $after, mean kcal gap $gap")
    }

    @Test
    fun simultaneousMacroTargetsWithFractionalPortionsAndIdenticalRowsStayBounded() {
        val initial = recipe(4)
        val protein = initial.items[1].item
        val duplicated = initial.copy(items = initial.items + PlannedIngredient(protein.copy(id = 10, grams = 46.5)))
        val request = MealPlanNumbers(protein = 49, fat = 12)
        val result = checkNotNull(duplicated.fitPortions(request))
        assertThat(request.drift(result.totals)).isLessThan(request.drift(duplicated.totals))
        result.items.zip(duplicated.items).forEach { (after, before) ->
            assertThat(after.item.grams in before.item.grams * 0.5..before.item.grams * 2.0).isTrue()
            assertThat(after.item.copy(grams = before.item.grams)).isEqualTo(before.item)
        }
    }

    @Test
    fun seededReachableJointTargetsPreserveEveryLockAndHitAtLeastNinetyNinePercent() {
        val hits =
            (0 until 500).count { index ->
                val base = recipe(index)
                val target = reachable(base)
                val fit = base.fitPortions(target) ?: base
                assertThat(fit.items.filter { it.pinned }).isEqualTo(base.items.filter { it.pinned })
                target.isMetBy(fit.totals)
            }
        assertThat(hits).isAtLeast(495)
    }
}
