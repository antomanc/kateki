package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.llm.TokenUsage
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/** What one golden meal produced: the estimated items, or the reason there were none. */
data class EvalCase(
    val meal: GoldenMeal,
    val items: List<MealItem>?,
    val latencyMs: Long,
    val usage: TokenUsage? = null,
    val error: String? = null,
    val set: String = "",
    /** The fast model's tokens, zero without one; null when one of its turns came back without a count. */
    val fastUsage: TokenUsage? = TokenUsage(0, 0),
)

/** USD per million tokens. Cached input is billed at [cachedInput], [input] when not given. */
data class Prices(
    val input: Double,
    val output: Double,
    val cachedInput: Double = input,
) {
    fun usd(usage: TokenUsage): Double = (usage.input * input + usage.cachedInput * cachedInput + usage.output * output) / PER_MILLION

    private companion object {
        const val PER_MILLION = 1_000_000.0
    }
}

/**
 * The SPEC §6 metrics over a set of cases. Error metrics only count the meals that were
 * estimated. With repeated runs every run is a case, and [kcalSpreadPercent] is how much the
 * same meal's kcal moves between runs (mean coefficient of variation): a change smaller than
 * that is noise.
 */
@Serializable
data class EvalReport(
    val cases: Int,
    val failed: Int,
    val maeKcal: Double?,
    val mapePercent: Double?,
    val maeProteinGrams: Double?,
    val maeCarbsGrams: Double?,
    val maeFatGrams: Double?,
    val groundingRatePercent: Double?,
    val rawCookedAccuracyPercent: Double?,
    val gramsMapePercent: Double?,
    val atwaterViolations: Int,
    val kcalSpreadPercent: Double?,
    val latencyP50Ms: Long?,
    val latencyP95Ms: Long?,
    val inputTokensPerMeal: Double?,
    val outputTokensPerMeal: Double?,
    val usdPerMeal: Double?,
    /** Of the tokens above, what the fast model used; null without one. */
    val fastInputTokensPerMeal: Double? = null,
    val fastOutputTokensPerMeal: Double? = null,
)

object EvalMetrics {
    private const val PERCENT = 100.0
    private const val P50 = 0.50
    private const val P95 = 0.95

    /**
     * [prices] bill the primary model's tokens and [fastPrices] the fast model's; when the fast
     * model used tokens and has no prices, the cost is unknown.
     */
    fun report(
        cases: List<EvalCase>,
        prices: Prices? = null,
        fastPrices: Prices? = null,
    ): EvalReport {
        require(cases.isNotEmpty()) { "The golden set is empty" }
        val estimated = cases.filter { it.items != null }
        val totals = estimated.map { it to NutritionCalculator.exactTotals(it.items.orEmpty()) }
        val items = estimated.flatMap { it.items.orEmpty() }
        val checks = estimated.flatMap { checks(it) }
        val stateChecks = checks.filter { it.expected.state != null }
        val gramChecks = checks.filter { it.expected.grams != null && it.expected.grams > 0 && it.found != null }
        val latencies = estimated.map { it.latencyMs }.sorted()
        val pairs = estimated.map { it.usage to it.fastUsage }
        val metered =
            pairs
                .takeIf { all -> all.isNotEmpty() && all.all { (main, fast) -> main != null && fast != null } }
                ?.map { (main, fast) -> main!! to fast!! }
        val fastUsed = metered?.any { (_, fast) -> fast != TokenUsage(0, 0) } == true
        return EvalReport(
            cases = cases.size,
            failed = cases.size - estimated.size,
            maeKcal = totals.meanOrNull { (case, total) -> abs(total.kcal - case.meal.truth.kcal) },
            mapePercent =
                totals
                    .filter { (case, _) -> case.meal.truth.kcal > 0 }
                    .meanOrNull { (case, total) -> abs(total.kcal - case.meal.truth.kcal) / case.meal.truth.kcal * PERCENT },
            maeProteinGrams = totals.meanOrNull { (case, total) -> abs(total.protein - case.meal.truth.protein) },
            maeCarbsGrams = totals.meanOrNull { (case, total) -> abs(total.carbs - case.meal.truth.carbs) },
            maeFatGrams = totals.meanOrNull { (case, total) -> abs(total.fat - case.meal.truth.fat) },
            groundingRatePercent = items.takeIf { it.isNotEmpty() }?.let { all -> all.count { it.isGrounded } * PERCENT / all.size },
            rawCookedAccuracyPercent =
                stateChecks.takeIf { it.isNotEmpty() }?.let { all ->
                    all.count { it.found?.weightState == it.expected.state } * PERCENT / all.size
                },
            gramsMapePercent =
                gramChecks.meanOrNull { check ->
                    val truth = check.expected.grams ?: 0.0
                    abs(check.found!!.grams - truth) / truth * PERCENT
                },
            atwaterViolations = items.count { item -> AtwaterValidator.validate(listOf(item)).items != listOf(item) },
            kcalSpreadPercent = spread(totals.map { (case, total) -> case.meal.id to total.kcal }),
            latencyP50Ms = latencies.percentile(P50),
            latencyP95Ms = latencies.percentile(P95),
            inputTokensPerMeal = metered?.meanOrNull { (main, fast) -> (main + fast).let { it.input + it.cachedInput }.toDouble() },
            outputTokensPerMeal = metered?.meanOrNull { (main, fast) -> (main.output + fast.output).toDouble() },
            usdPerMeal =
                if (prices == null || (fastUsed && fastPrices == null)) {
                    null
                } else {
                    metered?.meanOrNull { (main, fast) -> prices.usd(main) + (fastPrices?.usd(fast) ?: 0.0) }
                },
            fastInputTokensPerMeal = metered?.takeIf { fastUsed }?.meanOrNull { (_, fast) -> (fast.input + fast.cachedInput).toDouble() },
            fastOutputTokensPerMeal = metered?.takeIf { fastUsed }?.meanOrNull { (_, fast) -> fast.output.toDouble() },
        )
    }

    /** One report per dietary profile present in [cases]. */
    fun byProfile(
        cases: List<EvalCase>,
        prices: Prices? = null,
        fastPrices: Prices? = null,
    ): Map<DietaryProfile, EvalReport> =
        cases
            .groupBy { it.meal.profile }
            .toSortedMap()
            .mapValues { (_, group) -> report(group, prices, fastPrices) }

    /** One report per golden set (file) present in [cases]. */
    fun bySet(
        cases: List<EvalCase>,
        prices: Prices? = null,
        fastPrices: Prices? = null,
    ): Map<String, EvalReport> =
        cases
            .groupBy { it.set }
            .toSortedMap()
            .mapValues { (_, group) -> report(group, prices, fastPrices) }

    private fun spread(kcalById: List<Pair<String, Double>>): Double? =
        kcalById
            .groupBy({ it.first }, { it.second })
            .values
            .filter { it.size > 1 && it.average() > 0 }
            .meanOrNull { runs ->
                val mean = runs.average()
                sqrt(runs.sumOf { (it - mean) * (it - mean) } / (runs.size - 1)) / mean * PERCENT
            }

    /** Pairs each expected item with the first unused estimated item whose name contains its keyword. */
    fun checks(case: EvalCase): List<ItemCheck> {
        val remaining = case.items.orEmpty().toMutableList()
        return case.meal.truth.items.map { expected ->
            val found = remaining.firstOrNull { it.name.contains(expected.keyword.trim(), ignoreCase = true) }
            found?.let(remaining::remove)
            ItemCheck(expected, found)
        }
    }

    private val MealItem.isGrounded: Boolean get() = source != NutritionSource.AI_ESTIMATE

    private fun <T> List<T>.meanOrNull(value: (T) -> Double): Double? = if (isEmpty()) null else sumOf(value) / size

    /** Nearest-rank percentile of an ascending list. */
    private fun List<Long>.percentile(
        fraction: Double,
    ): Long? = if (isEmpty()) null else this[(ceil(fraction * size).toInt() - 1).coerceIn(indices)]
}

data class ItemCheck(
    val expected: TruthItem,
    val found: MealItem?,
)
