package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MealPlannerTest {
    private val targets = Targets(kcal = 2000, protein = 120, carbs = 230, fat = 65)

    private fun summary(consumed: RoundedNutrients) =
        DaySummary(consumed = consumed, targets = targets, remainingKcal = targets.kcal - consumed.kcal)

    private fun item(
        id: Long,
        grams: Double,
        per100g: Nutrients,
    ) = MealItem(id, "food$id", "Food $id", grams, per100g, WeightState.AS_SERVED, NutritionSource.USDA)

    @Test
    fun `fitting portions preserves locks and verified values while closing the exact calorie gap`() {
        val fixed = PlannedIngredient(item(1, 50.0, Nutrients(200.0, 20.0, 30.0, 0.0)), true)
        val free = PlannedIngredient(item(2, 100.0, Nutrients(200.0, 20.0, 30.0, 0.0)))
        val plan = MealPlanProposal("Lunch", listOf(fixed, free), "100 g")
        val fit = checkNotNull(plan.fitPortions(MealPlanNumbers(kcal = 400)))
        assertThat(fit.items).containsExactly(fixed, free.copy(item = free.item.copy(grams = 150.0))).inOrder()
        assertThat(fit.totals.kcal).isEqualTo(400)
        assertThat(fit.note).isEmpty()
        assertThat(plan.fitPortions(MealPlanNumbers.NONE)).isNull()
        assertThat(plan.fitPortions(MealPlanNumbers(kcal = 300))).isNull()
        assertThat(plan.copy(items = listOf(fixed)).fitPortions(MealPlanNumbers(kcal = 400))).isNull()
    }

    @Test
    fun `a macro target can be fitted without calories and extreme requests stay bounded`() {
        val plan = MealPlanProposal("Test", listOf(PlannedIngredient(item(1, 100.0, Nutrients(100.0, 20.0, 5.0, 0.0)))), "")
        assertThat(plan.fitPortions(MealPlanNumbers(protein = 30))?.totals?.protein).isEqualTo(30)
        assertThat(plan.fitPortions(MealPlanNumbers(kcal = 99999))?.totals?.kcal).isEqualTo(200)
        assertThat(plan.fitPortions(MealPlanNumbers(kcal = 1))?.totals?.kcal).isEqualTo(50)
    }

    @Test
    fun `the remaining day becomes the target once it fits in one meal`() {
        // 900 of 2000 kcal left is exactly 45 %: close the day.
        assertThat(MealPlanTarget.defaultFor(summary(RoundedNutrients(1100, 70, 120, 40)))).isEqualTo(MealPlanTarget.RemainingToday)
        assertThat(MealPlanTarget.defaultFor(summary(RoundedNutrients(1500, 90, 170, 50)))).isEqualTo(MealPlanTarget.RemainingToday)
    }

    @Test
    fun `a day with more than one meal left, nothing left, or no plan plans freely`() {
        assertThat(MealPlanTarget.defaultFor(summary(RoundedNutrients(1099, 70, 120, 40)))).isEqualTo(MealPlanTarget.Free)
        assertThat(MealPlanTarget.defaultFor(summary(RoundedNutrients.ZERO))).isEqualTo(MealPlanTarget.Free)
        assertThat(MealPlanTarget.defaultFor(summary(RoundedNutrients(2000, 120, 230, 65)))).isEqualTo(MealPlanTarget.Free)
        assertThat(MealPlanTarget.defaultFor(summary(RoundedNutrients(2300, 120, 230, 65)))).isEqualTo(MealPlanTarget.Free)
        val noPlan = DaySummary(RoundedNutrients.ZERO, Targets(0, 0, 0, 0), remainingKcal = 0)
        assertThat(MealPlanTarget.defaultFor(noPlan)).isEqualTo(MealPlanTarget.Free)
    }

    @Test
    fun `the remaining day aims at what is left, leaving out macros already over`() {
        val aim = MealPlanTarget.RemainingToday.aim(summary(RoundedNutrients(1400, 85, 240, 40)))

        assertThat(aim.required).isEqualTo(MealPlanNumbers(kcal = 600, protein = 35, carbs = null, fat = 25))
        assertThat(aim.guide).isEqualTo(aim.required)
    }

    @Test
    fun `an exhausted day has nothing left to aim at`() {
        assertThat(MealPlanTarget.RemainingToday.aim(summary(RoundedNutrients(2100, 120, 230, 65)))).isEqualTo(MealPlanAim.FREE)
        assertThat(MealPlanTarget.Free.aim(summary(RoundedNutrients.ZERO))).isEqualTo(MealPlanAim.FREE)
    }

    @Test
    fun `custom macros left out follow what is left of the day for the chosen kcal`() {
        // 1000 kcal left with 60 P, 100 C, 30 F: a 500 kcal meal gets half of each it was not given.
        val aim = MealPlanTarget.Custom(kcal = 500, protein = 40).aim(summary(RoundedNutrients(1000, 60, 130, 35)))

        assertThat(aim.required).isEqualTo(MealPlanNumbers(kcal = 500, protein = 40))
        assertThat(aim.guide).isEqualTo(MealPlanNumbers(kcal = 500, protein = 40, carbs = 50, fat = 15))
    }

    @Test
    fun `custom macros follow the plan when the day has no proportions left`() {
        // Protein already met: the plan's 2000 kcal split scales to 400 kcal.
        val aim = MealPlanTarget.Custom(kcal = 400).aim(summary(RoundedNutrients(1200, 130, 100, 30)))

        assertThat(aim.guide).isEqualTo(MealPlanNumbers(kcal = 400, protein = 24, carbs = 46, fat = 13))
        assertThat(aim.required).isEqualTo(MealPlanNumbers(kcal = 400))
    }

    @Test
    fun `custom macros without kcal stay as given`() {
        val aim = MealPlanTarget.Custom(protein = 45).aim(summary(RoundedNutrients.ZERO))

        assertThat(aim.required).isEqualTo(MealPlanNumbers(protein = 45))
        assertThat(aim.guide).isEqualTo(MealPlanNumbers(protein = 45))
    }

    @Test
    fun `drift counts tolerances on the numbers asked for only`() {
        val numbers = MealPlanNumbers(kcal = 600, protein = 40)

        assertThat(numbers.isMetBy(RoundedNutrients(640, 35, 999, 999))).isTrue()
        assertThat(numbers.isMetBy(RoundedNutrients(650, 40, 0, 0))).isFalse()
        assertThat(numbers.isMetBy(RoundedNutrients(600, 47, 0, 0))).isFalse()
        assertThat(numbers.drift(RoundedNutrients(600, 52, 0, 0))).isWithin(1e-9).of(2.0)
        assertThat(MealPlanNumbers.NONE.isMetBy(RoundedNutrients(5000, 0, 0, 0))).isTrue()
        assertThat(MealPlanNumbers.NONE.isEmpty).isTrue()
    }

    @Test
    fun `the preview after logging adds the plan's rounded totals, as the hero will`() {
        val day = summary(RoundedNutrients(1200, 70, 150, 40))
        // Each item rounds down alone (0.4 + 0.4 kcal); the meal rounds its exact sum once.
        val items = listOf(item(1, 100.0, Nutrients(300.4, 20.4, 30.4, 10.4)), item(2, 100.0, Nutrients(300.4, 20.4, 30.4, 10.4)))
        val proposal = MealPlanProposal("Cena", items.map { PlannedIngredient(it) }, note = "")

        val after = day.after(proposal.asMealItems())

        assertThat(proposal.totals).isEqualTo(RoundedNutrients(601, 41, 61, 21))
        assertThat(after.consumed).isEqualTo(RoundedNutrients(1801, 111, 211, 61))
        assertThat(after.remainingKcal).isEqualTo(199)
        assertThat(after.remaining).isEqualTo(RoundedNutrients(199, 9, 19, 4))
        // Logged as a meal, the same items give the same day.
        val logged = Meal(1, java.time.LocalTime.NOON, "Cena", MealState.Ready(items))
        assertThat(logged.totals).isEqualTo(proposal.totals)
    }

    @Test
    fun `a proposal lists its items in order`() {
        val first = item(1, 80.0, Nutrients(350.0, 12.0, 70.0, 2.0))
        val second = item(2, 10.0, Nutrients(884.0, 0.0, 0.0, 100.0))
        val proposal = MealPlanProposal("Pasta", listOf(PlannedIngredient(first, pinned = true), PlannedIngredient(second)), "")

        assertThat(proposal.asMealItems()).containsExactly(first, second).inOrder()
    }

    @Test
    fun `the planner hears the active phase, a diet break over the cut`() {
        val start = java.time.LocalDate.of(2026, 1, 5)
        val cut = PhaseSetup(PhaseStrategy.LINEAR_CUT, 80.0).toPhase("c", start)

        assertThat(cut.plannerContext(start)).isEqualTo(PhaseContext.CUT)
        val onBreak = cut.copy(dietBreaks = listOf(DietBreak(start.plusDays(7), 7, preBreakKcal = 1900)))
        assertThat(onBreak.plannerContext(start.plusDays(8))).isEqualTo(PhaseContext.DIET_BREAK)
        assertThat(PhaseSetup(PhaseStrategy.DYNAMIC_MAINTENANCE, 80.0).toPhase("m", start).plannerContext(start))
            .isEqualTo(PhaseContext.DYNAMIC_MAINTENANCE)
        assertThat(PhaseSetup(PhaseStrategy.LEAN_BULK, 80.0).toPhase("l", start).plannerContext(start)).isEqualTo(PhaseContext.LEAN_BULK)
        assertThat(PhaseSetup(PhaseStrategy.MODERATE_BULK, 80.0).toPhase("b", start).plannerContext(start)).isEqualTo(PhaseContext.BULK)
    }
}
