package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs

class MetabolicEngineTest {
    private val today = LocalDate.of(2026, 12, 28)

    private fun analyze(
        weights: List<WeightEntry>,
        intakes: Map<LocalDate, RoundedNutrients>,
        kcal: Int,
    ) = MetabolicEngine.analyze(today, weights, intakes, { kcal }, kcal)

    @Test
    fun `steady 500 kcal deficit converges estimated TDEE within 30 kcal of true 2500`() {
        // True TDEE = 2500 kcal, intake = 2000 kcal -> loses 500/7700 kg/day (~0.064935 kg/day).
        val start = today.minusDays(27)
        val dailyLoss = 500.0 / 7700.0
        val weights =
            (0..27).map { day ->
                WeightEntry(start.plusDays(day.toLong()), weightKg = 80.0 - dailyLoss * day)
            }
        val intakes =
            (0..27).associate { day ->
                start.plusDays(day.toLong()) to RoundedNutrients(kcal = 2000, protein = 150, carbs = 200, fat = 67)
            }

        val snapshot = analyze(weights, intakes, 2000)

        assertThat(snapshot.confidence).isEqualTo(TdeeConfidence.CONFIDENT)
        assertThat(snapshot.estimatedTdee).isNotNull()
        assertThat(abs(snapshot.estimatedTdee!! - 2500)).isAtMost(30)
    }

    @Test
    fun `glycogen water spike on final day is dampened by EWMA without breaking TDEE`() {
        val start = today.minusDays(20)
        val weights =
            (0..20).map { day ->
                val spike = if (day == 20) 1.5 else 0.0
                WeightEntry(start.plusDays(day.toLong()), weightKg = 75.0 + spike)
            }
        val intakes =
            (0..20).associate { day ->
                start.plusDays(day.toLong()) to RoundedNutrients(kcal = 2400, protein = 140, carbs = 280, fat = 80)
            }

        val snapshot = analyze(weights, intakes, 2400)

        assertThat(snapshot.latestRawKg).isWithin(1e-6).of(76.5)
        // 6-day half-life EWMA moves by only ~0.16 kg on a 1-day +1.5 kg spike.
        assertThat(snapshot.latestEwmaKg!! - 75.0).isLessThan(0.25)
        assertThat(snapshot.estimatedTdee).isIn(2300..2450)
    }

    @Test
    fun `missing weigh-ins and incomplete logged days are handled cleanly`() {
        val start = today.minusDays(21)
        // Weigh-ins only every 3 days, constant weight 70.0 kg.
        val weights =
            (0..21 step 3).map { day ->
                WeightEntry(start.plusDays(day.toLong()), weightKg = 70.0)
            }
        // Two days have incomplete logs (300 kcal < 40% of 2200) and should be excluded, and so is today (day 21).
        val intakes =
            (0..21).associate { day ->
                val kcal = if (day == 5 || day == 12) 300 else 2200
                start.plusDays(day.toLong()) to RoundedNutrients(kcal = kcal, protein = 130, carbs = 240, fat = 75)
            }

        val snapshot = analyze(weights, intakes, 2200)

        assertThat(snapshot.validIntakeDays).isEqualTo(19)
        assertThat(snapshot.confidence).isEqualTo(TdeeConfidence.CONFIDENT)
        assertThat(snapshot.estimatedTdee).isEqualTo(2200)
    }

    @Test
    fun `a flat weight at steady intake reads expenditure as that intake`() {
        val start = today.minusDays(20)
        val weights = (0..20).map { WeightEntry(start.plusDays(it.toLong()), weightKg = 78.0) }
        val intakes =
            (0..20).associate {
                start.plusDays(it.toLong()) to RoundedNutrients(kcal = 2100, protein = 145, carbs = 220, fat = 70)
            }

        val snapshot = analyze(weights, intakes, 2100)

        assertThat(snapshot.estimatedTdee).isEqualTo(2100)
        assertThat(snapshot.checkInInputs()).isEqualTo(CheckInInputs(2100, 78.0, 0, 0))
    }

    @Test
    fun `with too little data the check-in inputs say what is missing`() {
        val weights = listOf(WeightEntry(today.minusDays(2), 72.0), WeightEntry(today, 72.0))
        val intakes =
            (1..2).associate { today.minusDays(it.toLong()) to RoundedNutrients(kcal = 2000, protein = 130, carbs = 210, fat = 70) }

        val inputs = analyze(weights, intakes, 2000).checkInInputs()

        assertThat(inputs.estimatedTdee).isNull()
        assertThat(inputs.weighInsNeeded).isEqualTo(1)
        assertThat(inputs.daysNeeded).isEqualTo(5)
    }

    @Test
    fun `adherence compares each day with its own target`() {
        val days = (1..7).map { today.minusDays(it.toLong()) }
        val intakes = days.associateWith { RoundedNutrients(kcal = 2000, protein = 130, carbs = 210, fat = 70) }
        val training = days.take(2).toSet()

        val snapshot = MetabolicEngine.analyze(today, emptyList(), intakes, { if (it in training) 2500 else 2000 }, 2000)

        // Targets average (2 × 2500 + 5 × 2000) / 7 ≈ 2143; intake 2000 is 93 % of it.
        assertThat(snapshot.weeklySummary.adherencePct).isEqualTo(93)
        assertThat(snapshot.weeklySummary.dailyBars.map { it.targetKcal }).containsAtLeast(2500, 2000)
    }

    @Test
    fun `today's unfinished intake counts in neither the TDEE nor the weekly average`() {
        val start = today.minusDays(14)
        val weights = (0..14).map { WeightEntry(start.plusDays(it.toLong()), weightKg = 72.0) }
        val finished =
            (0..13).associate {
                start.plusDays(it.toLong()) to RoundedNutrients(kcal = 2000, protein = 130, carbs = 210, fat = 70)
            }
        val halfDay = RoundedNutrients(kcal = 1100, protein = 60, carbs = 120, fat = 40)

        val snapshot = analyze(weights, finished + (today to halfDay), 2300)

        assertThat(snapshot.estimatedTdee).isEqualTo(2000)
        assertThat(snapshot.weeklySummary.avgKcal).isEqualTo(2000)
        assertThat(snapshot.weeklySummary.dailyBars.map { it.date }).doesNotContain(today)
    }
}
