package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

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

    @Test
    fun `a steady surplus is costed at 5500 kcal per kg gained`() {
        // True TDEE 2500, intake 2800: gains 300 / 5500 kg a day.
        val start = today.minusDays(27)
        val dailyGain = 300.0 / 5500.0
        val weights = (0..27).map { WeightEntry(start.plusDays(it.toLong()), weightKg = 70.0 + dailyGain * it) }
        val intakes =
            (0..27).associate { start.plusDays(it.toLong()) to RoundedNutrients(kcal = 2800, protein = 140, carbs = 360, fat = 80) }

        val snapshot = analyze(weights, intakes, 2800)

        assertThat(abs(snapshot.estimatedTdee!! - 2500)).isAtMost(30)
    }

    @Test
    fun `the grace window anchors expenditure to before the transition and relaxes over ten days`() {
        assertThat(MetabolicEngine.graceShare(0)).isEqualTo(0.0)
        assertThat(MetabolicEngine.graceShare(3)).isWithin(1e-9).of(0.105)
        assertThat(MetabolicEngine.graceShare(9)).isWithin(1e-9).of(0.315)
        assertThat(MetabolicEngine.graceShare(10)).isNull()
        assertThat(MetabolicEngine.graceShare(-1)).isNull()
    }

    @Test
    fun `a diet break's glycogen jump does not blow up expenditure during the grace window`() {
        // Three weeks flat at 2100 kcal, then a break at 2700: the scale jumps 1.2 kg of water.
        val start = today.minusDays(24)
        val breakStart = today.minusDays(3)
        val weights =
            (0..24).map { day ->
                val date = start.plusDays(day.toLong())
                WeightEntry(date, weightKg = if (date.isBefore(breakStart)) 78.0 else 79.2)
            }
        val intakes =
            (0..24).associate { day ->
                val date = start.plusDays(day.toLong())
                date to RoundedNutrients(kcal = if (date.isBefore(breakStart)) 2100 else 2700, protein = 150, carbs = 250, fat = 70)
            }

        val raw = analyze(weights, intakes, 2100)
        val graced = MetabolicEngine.analyze(today, weights, intakes, { 2100 }, 2100, breakStart, preTransitionTdee = 2100)
        val later = MetabolicEngine.analyze(today, weights, intakes, { 2100 }, 2100, today.minusDays(10), preTransitionTdee = 2100)

        assertThat(raw.inTransitionGraceWindow).isFalse()
        assertThat(graced.inTransitionGraceWindow).isTrue()
        assertThat(graced.estimatedTdee).isEqualTo((2100 * (1 - 0.105) + raw.estimatedTdee!! * 0.105).roundToInt())
        assertThat(abs(graced.estimatedTdee!! - 2100)).isLessThan(abs(raw.estimatedTdee - 2100))
        assertThat(abs(graced.estimatedTdee - 2100)).isAtMost(60)
        assertThat(later.inTransitionGraceWindow).isFalse()
        assertThat(later.estimatedTdee).isEqualTo(raw.estimatedTdee)
    }

    @Test
    fun `blank partial fast and confirmed low intake have distinct meanings`() {
        val low = today.minusDays(1)
        val partial = today.minusDays(2)
        val fast = today.minusDays(3)
        val meals = mapOf(low to RoundedNutrients.ZERO.copy(kcal = 300), partial to RoundedNutrients.ZERO.copy(kcal = 1800))
        val reviews =
            mapOf(
                low.toString() to IntakeReview.COMPLETE,
                partial.toString() to IntakeReview.INCOMPLETE,
                fast.toString() to IntakeReview.FAST,
            )
        val result = MetabolicEngine.analyze(today, emptyList(), meals, { 2000 }, 2000, reviews = reviews)
        assertThat(result.weeklySummary.completeDays).containsExactly(low, fast)
        assertThat(result.weeklySummary.avgKcal).isEqualTo(150)
        assertThat(
            result.diaryWindow
                .single { it.date == partial }
                .nutrients.kcal,
        ).isEqualTo(1800)
        assertThat(analyze(emptyList(), meals, 2000).weeklySummary.completeDays).containsExactly(partial)
    }

    @Test
    fun `a holiday freezes the last estimate until fresh paired observations arrive`() {
        val dates = (10L..35L).map { today.minusDays(it) }
        val meals = dates.associateWith { RoundedNutrients.ZERO.copy(kcal = 2400) }
        val weights = dates.map { WeightEntry(it, 80.0) } + WeightEntry(today, 82.0)
        val result = analyze(weights, meals, 2100)
        assertThat(result.heldTdee).isEqualTo(2400)
        assertThat(result.checkInInputs().estimatedTdee).isNull()
    }

    @Test
    fun `intakes after last morning weight cannot change the fitted balance`() {
        val dates = (1L..21L).map { today.minusDays(it) }
        val meals = dates.associateWith { RoundedNutrients.ZERO.copy(kcal = 2400) }
        val weights = dates.map { WeightEntry(it, 80.0) }
        val feast = meals + (dates.first() to RoundedNutrients.ZERO.copy(kcal = 6000))
        assertThat(analyze(weights, feast, 2100).estimatedTdee).isEqualTo(2400)
        val estimated = dates.associate { it.toString() to IntakeReview.ESTIMATED }
        val result = MetabolicEngine.analyze(today, weights, meals, { 2100 }, 2100, reviews = estimated)
        assertThat(result.confidence).isEqualTo(TdeeConfidence.PRELIMINARY)
        assertThat(result.estimatedTdee).isIn(2101..2399)
    }

    @Test
    fun `isolated missing days retain the signal of a sustained deficit despite a low prior`() {
        val dates = (28L downTo 0L).map { today.minusDays(it) }
        val weights = dates.mapIndexed { index, date -> WeightEntry(date, 80.0 - index * 500.0 / 7700.0) }
        val meals =
            dates
                .filterIndexed { index, _ -> index % 5 != 1 }
                .associateWith { RoundedNutrients.ZERO.copy(kcal = 2000) }
        val result = analyze(weights, meals, 2000)
        assertThat(result.estimatedTdee).isIn(2450..2500)
    }
}
