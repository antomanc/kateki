package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class ExpenditureFilterTest {
    private val today = LocalDate.of(2026, 12, 17)
    private val dates = (28L downTo 1L).map { today.minusDays(it) }
    private val weights = (dates + today).map { WeightEntry(it, 80.0) }
    private val meals = dates.associateWith { RoundedNutrients.ZERO.copy(kcal = 2400) }

    private fun estimate(
        signals: MetabolicSignals = MetabolicSignals(),
        logs: Map<LocalDate, RoundedNutrients> = meals,
        reviews: Map<String, IntakeReview> = emptyMap(),
    ) = MetabolicEngine.analyze(today, weights, logs, { 2400 }, 2400, reviews = reviews, signals = signals).expenditureState!!

    @Test
    fun `body composition changes energy density with directional fallback`() {
        assertThat(estimate(MetabolicSignals(20.0)).densityKcalPerKg).isWithin(1.0).of(6406.0)
        assertThat(TissueEnergy.density(80.0, 10.0, -100.0)).isLessThan(TissueEnergy.density(80.0, 25.0, -100.0))
        assertThat(TissueEnergy.density(80.0, null, 100.0)).isEqualTo(5500.0)
        assertThat(TissueEnergy.density(80.0, Double.NaN, -100.0)).isEqualTo(7700.0)
    }

    @Test
    fun `estimated and missing days propagate progressively more uncertainty`() {
        val missing = dates.filterIndexed { i, _ -> i % 5 == 0 }
        val estimated = estimate(reviews = missing.associate { it.toString() to IntakeReview.ESTIMATED })
        val incomplete = estimate(logs = meals - missing.toSet())
        assertThat(estimated.modelSdKcal).isGreaterThan(estimate().modelSdKcal)
        assertThat(incomplete.modelSdKcal).isGreaterThan(estimated.modelSdKcal)
    }

    @Test
    fun `activity is relative bounded and absent when sparse`() {
        val steady = dates.associateWith { 5000L }
        val higher = steady + dates.takeLast(7).associateWith { 10000L }
        assertThat(estimate(MetabolicSignals(steps = steady))).isEqualTo(estimate())
        assertThat(estimate(MetabolicSignals(steps = higher)).stepAdjustmentKcal).isEqualTo(160)
        assertThat(estimate(MetabolicSignals(steps = higher.filterKeys { it < today.minusDays(6) }))).isEqualTo(estimate())
        val extreme = steady + dates.takeLast(7).associateWith { 100000L }
        assertThat(estimate(MetabolicSignals(steps = extreme)).stepAdjustmentKcal).isEqualTo(300)
    }
}
