package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.NutritionCore
import kotlinx.coroutines.runBlocking
import java.util.Locale
import kotlin.time.measureTime

private const val WARMUP = 20
private const val RUNS = 100
private const val POOL = 30
private const val P95 = 95

private val foods =
    listOf(
        listOf("pasta spaghetti cooked", "pasta di semola") to WeightState.COOKED,
        listOf("tomatoes raw", "pomodori") to WeightState.RAW,
        listOf("olive oil", "olio di oliva") to WeightState.AS_SERVED,
        listOf("chickpeas cooked", "ceci lessati") to WeightState.COOKED,
        listOf("bread whole wheat", "pane integrale") to WeightState.AS_SERVED,
        listOf("apple raw", "mela") to WeightState.RAW,
    )

/** A fixed six-food lookup as sent by FoodLookup. Includes dispatcher, ranking and micronutrients. */
private suspend fun NutritionCore.lookup() =
    foods.map { (queries, state) ->
        search(queries, DietaryProfile.VEGAN, state, POOL)
    }

fun main() =
    runBlocking {
        fun database() = NutritionCore({ EvalArgs.DEFAULT_DATABASE })
        database().use { shared ->
            val reference = shared.lookup()
            check(reference.all { batch -> batch.values.any { it.isNotEmpty() } })
            repeat(WARMUP) {
                database().use { check(it.lookup() == reference) }
                check(shared.lookup() == reference)
            }
            println("Ordered result hash: " + reference.flatMap { it.values.flatten() }.map { it.toString() }.hashCode())
            for (fresh in listOf(true, false)) {
                val times =
                    List(RUNS) {
                        val core = if (fresh) database() else shared
                        try {
                            val result: List<Map<String, List<FoodCandidate>>>
                            val elapsed = measureTime { result = core.lookup() }
                            check(result == reference)
                            elapsed.inWholeNanoseconds / 1e6
                        } finally {
                            if (fresh) core.close()
                        }
                    }.sorted()
                val mode = if (fresh) "new connection" else "repeat"
                println(String.format(Locale.ROOT, "%s n=%d p50=%.3f ms p95=%.3f ms", mode, RUNS, times[RUNS / 2 - 1], times[P95 - 1]))
            }
        }
    }
