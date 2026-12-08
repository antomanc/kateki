package dev.antomanc.kateki.eval

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.llm.TokenUsage
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import org.junit.Test

class EvalMetricsTest {
    private fun item(
        name: String,
        grams: Double,
        kcalPer100: Double,
        state: WeightState = WeightState.AS_SERVED,
        source: NutritionSource = NutritionSource.CREA,
        per100g: Nutrients = Nutrients(kcalPer100, 0.0, kcalPer100 / 4, 0.0),
    ) = MealItem(0, name, name, grams, per100g, state, source)

    private fun meal(
        id: String,
        kcal: Double,
        profile: DietaryProfile = DietaryProfile.OMNIVORE,
        items: List<TruthItem> = emptyList(),
    ) = GoldenMeal(id, text = id, profile = profile, truth = Truth(kcal, 0.0, kcal / 4, 0.0, items))

    @Test
    fun `kcal errors, grounding, latency and cost`() {
        val cases =
            listOf(
                EvalCase(meal("a", 500.0), listOf(item("pasta", 100.0, 450.0)), latencyMs = 100, usage = TokenUsage(1000, 200, 3000)),
                EvalCase(
                    meal("b", 200.0),
                    listOf(item("x", 50.0, 200.0, source = NutritionSource.AI_ESTIMATE), item("y", 50.0, 300.0)),
                    latencyMs = 300,
                    usage = TokenUsage(2000, 400),
                ),
                EvalCase(meal("c", 300.0), items = null, latencyMs = 50, error = "AUTH"),
            )

        val report = EvalMetrics.report(cases, Prices(input = 5.0, output = 25.0, cachedInput = 0.5))

        assertThat(report.cases).isEqualTo(3)
        assertThat(report.failed).isEqualTo(1)
        assertThat(report.maeKcal).isWithin(1e-9).of(50.0)
        assertThat(report.mapePercent).isWithin(1e-9).of(17.5)
        assertThat(report.groundingRatePercent).isWithin(1e-9).of(200.0 / 3)
        assertThat(report.latencyP50Ms).isEqualTo(100)
        assertThat(report.latencyP95Ms).isEqualTo(300)
        assertThat(report.inputTokensPerMeal).isWithin(1e-9).of(3000.0)
        // (1000·5 + 3000·0.5 + 200·25) / 1e6 and (2000·5 + 400·25) / 1e6
        assertThat(report.usdPerMeal).isWithin(1e-12).of((0.0115 + 0.02) / 2)
    }

    @Test
    fun `the fast model's tokens add up with the primary's, billed at its own prices`() {
        val pasta = listOf(item("pasta", 100.0, 450.0))
        val cases =
            listOf(
                EvalCase(meal("a", 450.0), pasta, latencyMs = 100, usage = TokenUsage(1000, 200), fastUsage = TokenUsage(500, 100)),
                EvalCase(meal("b", 450.0), pasta, latencyMs = 100, usage = TokenUsage(1000, 200), fastUsage = TokenUsage(0, 0)),
            )

        val report = EvalMetrics.report(cases, Prices(5.0, 25.0), Prices(1.0, 5.0))

        assertThat(report.inputTokensPerMeal).isWithin(1e-9).of(1250.0)
        assertThat(report.fastInputTokensPerMeal).isWithin(1e-9).of(250.0)
        assertThat(report.fastOutputTokensPerMeal).isWithin(1e-9).of(50.0)
        // (1000·5 + 200·25 + 500·1 + 100·5) / 1e6 and (1000·5 + 200·25) / 1e6
        assertThat(report.usdPerMeal).isWithin(1e-12).of((0.011 + 0.01) / 2)
        // The fast model used tokens and has no prices: the cost is unknown, not understated.
        assertThat(EvalMetrics.report(cases, Prices(5.0, 25.0)).usdPerMeal).isNull()
    }

    @Test
    fun `without a fast model its columns stay empty`() {
        val report = EvalMetrics.report(listOf(EvalCase(meal("a", 450.0), listOf(item("pasta", 100.0, 450.0)), 100, TokenUsage(1000, 200))))

        assertThat(report.fastInputTokensPerMeal).isNull()
        assertThat(report.inputTokensPerMeal).isWithin(1e-9).of(1000.0)
    }

    @Test
    fun `raw and cooked states and grams are checked per expected item`() {
        val truth =
            listOf(
                TruthItem("pasta", grams = 200.0, state = WeightState.COOKED),
                TruthItem("olio", grams = 10.0, state = WeightState.AS_SERVED),
                TruthItem("parmigiano", state = WeightState.AS_SERVED),
            )
        val case =
            EvalCase(
                meal("a", 500.0, items = truth),
                listOf(item("Pasta cotta", 250.0, 150.0, WeightState.COOKED), item("Olio d'oliva", 10.0, 900.0, WeightState.RAW)),
                latencyMs = 1,
            )

        val report = EvalMetrics.report(listOf(case))

        // pasta right, oil wrong, cheese missing
        assertThat(report.rawCookedAccuracyPercent).isWithin(1e-9).of(100.0 / 3)
        // pasta 25 % off, oil exact; the missing cheese has no grams to compare
        assertThat(report.gramsMapePercent).isWithin(1e-9).of(12.5)
    }

    @Test
    fun `items that slipped past the Atwater check are counted`() {
        val corrupt = item("x", 10.0, 100.0, per100g = Nutrients(100.0, 60.0, 60.0, 0.0))
        val drifted = item("y", 10.0, 100.0, source = NutritionSource.AI_ESTIMATE, per100g = Nutrients(100.0, 0.0, 50.0, 0.0))
        val case = EvalCase(meal("a", 100.0), listOf(corrupt, drifted, item("z", 10.0, 100.0)), latencyMs = 1)

        assertThat(EvalMetrics.report(listOf(case)).atwaterViolations).isEqualTo(2)
    }

    @Test
    fun `repeated runs of a meal report their spread`() {
        val a = meal("a", 100.0)
        val cases = listOf(90.0, 110.0).map { kcal -> EvalCase(a, listOf(item("x", 100.0, kcal)), 1) }

        // stdev 14.14 over mean 100
        assertThat(EvalMetrics.report(cases).kcalSpreadPercent).isWithin(1e-2).of(14.14)
        assertThat(EvalMetrics.report(cases.take(1)).kcalSpreadPercent).isNull()
    }

    @Test
    fun `a missing token count leaves cost unknown, and profiles are reported apart`() {
        val cases =
            listOf(
                EvalCase(meal("a", 100.0, DietaryProfile.VEGAN), listOf(item("x", 100.0, 100.0)), 1, usage = TokenUsage(10, 10)),
                EvalCase(meal("b", 100.0, DietaryProfile.OMNIVORE), listOf(item("x", 100.0, 100.0)), 1, usage = null),
            )

        assertThat(EvalMetrics.report(cases, Prices(1.0, 1.0)).usdPerMeal).isNull()
        val profiles = EvalMetrics.byProfile(cases, Prices(1.0, 1.0))
        assertThat(profiles.keys).containsExactly(DietaryProfile.OMNIVORE, DietaryProfile.VEGAN).inOrder()
        assertThat(profiles.getValue(DietaryProfile.VEGAN).usdPerMeal).isWithin(1e-12).of(2e-5)
    }
}
