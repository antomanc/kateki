package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt

/** Repeatable paired runs against the prior solver. Run with --info to print kcal/day MAE. */
class ExpenditureMonteCarloTest {
    private enum class Scenario { CUT, BULK, MAINTENANCE, PLATEAU, TRANSITION, VACATION, PARTIAL, WALKING }

    private val today = LocalDate.of(2026, 12, 17)
    private val start = today.minusDays(56)

    @Test
    fun comparePairedWindows() {
        for (scenario in Scenario.entries) {
            val random = Random(72841)
            val errors = List(200) { simulate(random, scenario) }.filterNotNull()
            if (scenario == Scenario.VACATION) {
                assertThat(errors).isEmpty()
            } else {
                assertThat(errors.size).isAtLeast(175)
                val old = errors.map { it.first }.average()
                val current = errors.map { it.second }.average()
                println("$scenario n=${errors.size} Huber=$old EKF=$current")
                assertThat(current).isLessThan(250.0)
            }
        }
    }

    private fun simulate(random: Random, scenario: Scenario): Pair<Int, Int>? {
        val weights = mutableListOf<WeightEntry>()
        val meals = mutableMapOf<LocalDate, RoundedNutrients>()
        val steps = mutableMapOf<LocalDate, Long>()
        val prior = 2500 + (random.nextGaussian() * 300).roundToInt()
        var mass = 75.0
        var water = 0.0
        for (i in 0..56) {
            val date = start.plusDays(i.toLong())
            water = 0.65 * water + random.nextGaussian() * 0.32
            val shift = if (scenario == Scenario.TRANSITION && i >= 51) 1.2 else 0.0
            weights.add(WeightEntry(date, mass + water + shift))
            if (date == today) break
            val intake = (intake(scenario, i) + random.nextGaussian() * 200).roundToInt()
            val delta = intake - expenditure(scenario, i)
            mass += delta / density(scenario)
            if (scenario != Scenario.VACATION || i < 46) {
                val partial = scenario == Scenario.PARTIAL && random.nextDouble() < 0.18
                meals[date] = RoundedNutrients.ZERO.copy(kcal = if (partial) 900 else intake)
            }
            if (scenario == Scenario.WALKING) steps[date] = if (i >= 49) 11000L else 5000L
        }
        return compare(scenario, weights, meals, steps, prior)
    }

    private fun density(scenario: Scenario): Double =
        when (scenario) {
            Scenario.BULK -> 5500.0
            Scenario.CUT -> 6600.0
            else -> 7700.0
        }

    private fun compare(
        scenario: Scenario,
        weights: List<WeightEntry>,
        meals: Map<LocalDate, RoundedNutrients>,
        steps: Map<LocalDate, Long>,
        prior: Int,
    ): Pair<Int, Int>? {
        val transition = scenario == Scenario.TRANSITION
        val signals = MetabolicSignals(if (scenario == Scenario.CUT) 22.0 else null, steps)
        val snapshot =
            MetabolicEngine.analyze(
                today,
                weights,
                meals,
                { 2100 },
                prior,
                if (transition) today.minusDays(5) else null,
                2500,
                signals = signals,
            )
        if (scenario == Scenario.VACATION) assertThat(snapshot.heldTdee).isNotNull()
        val actual = snapshot.estimatedTdee ?: return null
        val days = snapshot.diaryWindow
        val baseline = HuberBaseline.solve(snapshot.trendPoints, days, days.filter { it.complete }, prior).first
        val share = if (transition) MetabolicEngine.graceShare(5)!! else 1.0
        val old = (2500 * (1.0 - share) + baseline * share).roundToInt()
        val truth = expenditure(scenario, 55)
        return abs(old - truth) to abs(actual - truth)
    }

    private fun intake(scenario: Scenario, i: Int): Int =
        when (scenario) {
            Scenario.BULK -> 2800
            Scenario.MAINTENANCE, Scenario.WALKING -> 2500
            Scenario.PLATEAU -> 2250
            Scenario.TRANSITION -> if (i >= 51) 2700 else 2100
            else -> 2100
        }

    private fun expenditure(scenario: Scenario, i: Int): Int =
        when {
            scenario == Scenario.PLATEAU && i >= 35 -> 2250
            scenario == Scenario.WALKING && i >= 49 -> 2680
            else -> 2500
        }
}
