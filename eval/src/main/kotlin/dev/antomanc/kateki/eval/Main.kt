package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.llm.LlmClients
import dev.antomanc.kateki.core.ai.llm.llmHttpClient
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.OpenFoodFacts
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

private const val USAGE_ERROR = 2

fun main(args: Array<String>) {
    if ("--help" in args) {
        println(EvalArgs.USAGE)
        return
    }
    val parsed =
        try {
            EvalArgs.parse(args)
        } catch (e: IllegalArgumentException) {
            fail("${e.message}\n\n${EvalArgs.USAGE}")
        }
    val files = parsed.goldens.map(::File)
    val absent = files.filterNot { it.isFile }
    if (absent.isNotEmpty()) {
        fail(
            "No golden set at ${absent.joinToString { it.path }}. Copy eval/golden_meals.example.json and fill it " +
                "with meals you weighed, or import a dataset with scripts/eval_import.py (see eval/README.md).",
        )
    }
    val meals =
        try {
            Golden.select(Golden.loadAll(files), parsed.split, parsed.sample, parsed.only)
        } catch (e: SerializationException) {
            fail("Not a valid golden set: ${e.message}")
        } catch (e: IllegalArgumentException) {
            fail("Not a valid golden set: ${e.message}")
        }
    if (meals.isEmpty()) fail("No meals to run")
    val missing = meals.mapNotNull { loaded -> loaded.meal.photo?.takeUnless { File(loaded.folder, it).isFile } }
    if (missing.isNotEmpty()) fail("Missing photos: ${missing.joinToString()}")
    val provider = parsed.config.provider
    val key = EvalArgs.apiKey(provider, System.getenv())
    if (provider.needsKey && key == null) {
        fail("No key for $provider: set ${EvalArgs.KATEKI_KEY} or ${EvalArgs.keyVariable(provider)}")
    }
    if (!File(parsed.database).isFile) fail("No nutrition database at ${parsed.database}")

    val report = runBlocking { evaluate(parsed, key, meals) }
    val out = File(parsed.out)
    out.parentFile?.mkdirs()
    out.writeText(ReportJson.encodeToString(EvalOutput.serializer(), report))
    println("\nReport: ${out.path}")
}

private suspend fun evaluate(
    args: EvalArgs,
    key: String?,
    meals: List<LoadedMeal>,
): EvalOutput {
    val http = llmHttpClient(OkHttp.create())
    val offHttp = OpenFoodFacts.httpClient(OkHttp.create(), userAgent = "Kateki-eval/1.0 (JVM)")
    val database = File(args.database).absolutePath
    return NutritionCore({ database }).use { foods ->
        val fast = LlmClients.createFast(args.config, key, http)
        val runner = EvalRunner(LlmClients.create(args.config, key, http), foods, OpenFoodFacts(offHttp), fast)
        val runs = if (args.repeat > 1) " × ${args.repeat} runs" else ""
        val count = "${meals.size} ${if (meals.size == 1) "meal" else "meals"}$runs"
        val models = args.config.model + (args.config.fastModel?.let { " + fast $it" } ?: "")
        println("${args.config.provider} $models · $count · ${args.split}\n")
        val gate = Semaphore(args.parallel)
        val cases =
            coroutineScope {
                meals
                    .flatMap { loaded -> List(args.repeat) { loaded } }
                    .map { loaded ->
                        async {
                            gate.withPermit {
                                runner.run(loaded.meal, loaded.folder).copy(set = loaded.set).also { println(line(it)) }
                            }
                        }
                    }.awaitAll()
            }
        http.close()
        offHttp.close()
        val overall = EvalMetrics.report(cases, args.prices, args.fastPrices)
        val profiles = EvalMetrics.byProfile(cases, args.prices, args.fastPrices)
        val sets = EvalMetrics.bySet(cases, args.prices, args.fastPrices)
        println()
        println(table(overall, if (sets.size > 1) sets else emptyMap(), profiles))
        EvalOutput(
            provider = args.config.provider.name,
            model = args.config.model,
            fastModel = args.config.fastModel,
            overall = overall,
            split = args.split.name,
            repeat = args.repeat,
            bySet = sets,
            byProfile = profiles,
            cases = cases.map(CaseOutput::of),
        )
    }
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(USAGE_ERROR)
}

private fun line(case: EvalCase): String {
    val items = case.items ?: return "✗ ${case.meal.id}: ${case.error}"
    val kcal = NutritionCalculator.exactTotals(items).kcal
    return "· ${case.meal.id}: ${kcal.f0()} kcal (truth ${case.meal.truth.kcal.f0()}) in ${case.latencyMs} ms"
}

private fun table(
    overall: EvalReport,
    sets: Map<String, EvalReport>,
    profiles: Map<DietaryProfile, EvalReport>,
): String {
    val columns = listOf("ALL" to overall) + sets.toList() + profiles.map { (profile, report) -> profile.name to report }
    val rows =
        listOf<Pair<String, (EvalReport) -> String>>(
            "Meals" to { "${it.cases - it.failed}/${it.cases}" },
            "MAE_kcal" to { it.maeKcal.f1() },
            "MAPE_%" to { it.mapePercent.f1() },
            "MAE_P/C/F_g" to { "${it.maeProteinGrams.f1()}/${it.maeCarbsGrams.f1()}/${it.maeFatGrams.f1()}" },
            "Grounding_Rate_%" to { it.groundingRatePercent.f1() },
            "RawCooked_Accuracy_%" to { it.rawCookedAccuracyPercent.f1() },
            "Grams_MAPE_%" to { it.gramsMapePercent.f1() },
            "Atwater_Violations" to { it.atwaterViolations.toString() },
            "Kcal_Spread_%" to { it.kcalSpreadPercent.f1() },
            "Latency_p50_ms" to { it.latencyP50Ms?.toString() ?: "–" },
            "Latency_p95_ms" to { it.latencyP95Ms?.toString() ?: "–" },
            "Tokens_in/out" to { "${it.inputTokensPerMeal.f0()}/${it.outputTokensPerMeal.f0()}" },
            "Fast_tokens_in/out" to { "${it.fastInputTokensPerMeal.f0()}/${it.fastOutputTokensPerMeal.f0()}" },
            "USD/meal" to { it.usdPerMeal?.let { usd -> String.format(Locale.ROOT, "%.4f", usd) } ?: "–" },
        )
    val label = rows.maxOf { it.first.length } + 2
    val width = columns.maxOf { (name, report) -> maxOf(name.length, rows.maxOf { it.second(report).length }) } + 2
    return buildString {
        append("".padEnd(label))
        columns.forEach { append(it.first.padStart(width)) }
        rows.forEach { (name, value) ->
            append('\n').append(name.padEnd(label))
            columns.forEach { append(value(it.second).padStart(width)) }
        }
    }
}

private fun Double?.f1(): String = this?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "–"

private fun Double?.f0(): String = this?.let { String.format(Locale.ROOT, "%.0f", it) } ?: "–"

private val ReportJson = Json { prettyPrint = true }

@Serializable
private data class EvalOutput(
    val provider: String,
    val model: String,
    val fastModel: String?,
    val split: String,
    val repeat: Int,
    val overall: EvalReport,
    val bySet: Map<String, EvalReport>,
    val byProfile: Map<DietaryProfile, EvalReport>,
    val cases: List<CaseOutput>,
)

@Serializable
private data class CaseOutput(
    val id: String,
    val set: String,
    val profile: DietaryProfile,
    val truthKcal: Double,
    val estimatedKcal: Double?,
    val latencyMs: Long,
    val inputTokens: Long?,
    val outputTokens: Long?,
    val fastInputTokens: Long?,
    val fastOutputTokens: Long?,
    val error: String?,
    val items: List<ItemOutput>,
) {
    companion object {
        fun of(case: EvalCase) =
            CaseOutput(
                id = case.meal.id,
                set = case.set,
                profile = case.meal.profile,
                truthKcal = case.meal.truth.kcal,
                estimatedKcal = case.items?.let { NutritionCalculator.exactTotals(it).kcal },
                latencyMs = case.latencyMs,
                inputTokens = case.usage?.let { it.input + it.cachedInput },
                outputTokens = case.usage?.output,
                fastInputTokens = case.fastUsage?.let { it.input + it.cachedInput },
                fastOutputTokens = case.fastUsage?.output,
                error = case.error,
                items =
                    case.items.orEmpty().map {
                        ItemOutput(it.name, it.grams, it.weightState.name, it.source.name, it.nutrients.kcal)
                    },
            )
    }
}

@Serializable
private data class ItemOutput(
    val name: String,
    val grams: Double,
    val state: String,
    val source: String,
    val kcal: Double,
)
