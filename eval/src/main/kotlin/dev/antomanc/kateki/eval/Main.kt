package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.llm.LlmClients
import dev.antomanc.kateki.core.ai.llm.llmHttpClient
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.OpenFoodFacts
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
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
    val golden = File(parsed.golden)
    if (!golden.isFile) {
        fail(
            "No golden set at ${golden.path}. Copy eval/golden_meals.example.json there, replace its meals " +
                "with ones you weighed, and run again.",
        )
    }
    val meals =
        try {
            Golden.load(golden).meals.filter { parsed.only.isEmpty() || it.id in parsed.only }
        } catch (e: SerializationException) {
            fail("${golden.path} is not a valid golden set: ${e.message}")
        } catch (e: IllegalArgumentException) {
            fail("${golden.path} is not a valid golden set: ${e.message}")
        }
    if (meals.isEmpty()) fail("No meals to run")
    val folder = golden.absoluteFile.parentFile
    val missing = meals.mapNotNull { meal -> meal.photo?.takeUnless { File(folder, it).isFile } }
    if (missing.isNotEmpty()) fail("Missing photos next to ${golden.path}: ${missing.joinToString()}")
    val provider = parsed.config.provider
    val key = EvalArgs.apiKey(provider, System.getenv())
    if (provider.needsKey && key == null) {
        fail("No key for $provider: set ${EvalArgs.KATEKI_KEY} or ${EvalArgs.keyVariable(provider)}")
    }
    if (!File(parsed.database).isFile) fail("No nutrition database at ${parsed.database}")

    val report = runBlocking { evaluate(parsed, key, meals, folder) }
    val out = File(parsed.out)
    out.parentFile?.mkdirs()
    out.writeText(ReportJson.encodeToString(EvalOutput.serializer(), report))
    println("\nReport: ${out.path}")
}

private suspend fun evaluate(
    args: EvalArgs,
    key: String?,
    meals: List<GoldenMeal>,
    folder: File,
): EvalOutput {
    val http = llmHttpClient(OkHttp.create())
    val offHttp = OpenFoodFacts.httpClient(OkHttp.create(), userAgent = "Kateki-eval/1.0 (JVM)")
    val database = File(args.database).absolutePath
    return NutritionCore({ database }).use { foods ->
        val runner = EvalRunner(LlmClients.create(args.config, key, http), foods, OpenFoodFacts(offHttp))
        println("${args.config.provider} ${args.config.model} · ${meals.size} ${if (meals.size == 1) "meal" else "meals"}\n")
        val cases =
            meals.map { meal ->
                runner.run(meal, folder).also { println(line(it)) }
            }
        http.close()
        offHttp.close()
        val overall = EvalMetrics.report(cases, args.prices)
        val profiles = EvalMetrics.byProfile(cases, args.prices)
        println()
        println(table(overall, profiles))
        EvalOutput(
            provider = args.config.provider.name,
            model = args.config.model,
            overall = overall,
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
    profiles: Map<DietaryProfile, EvalReport>,
): String {
    val columns = listOf("ALL" to overall) + profiles.map { (profile, report) -> profile.name to report }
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
            "Latency_p50_ms" to { it.latencyP50Ms?.toString() ?: "–" },
            "Latency_p95_ms" to { it.latencyP95Ms?.toString() ?: "–" },
            "Tokens_in/out" to { "${it.inputTokensPerMeal.f0()}/${it.outputTokensPerMeal.f0()}" },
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
    val overall: EvalReport,
    val byProfile: Map<DietaryProfile, EvalReport>,
    val cases: List<CaseOutput>,
)

@Serializable
private data class CaseOutput(
    val id: String,
    val profile: DietaryProfile,
    val truthKcal: Double,
    val estimatedKcal: Double?,
    val latencyMs: Long,
    val inputTokens: Long?,
    val outputTokens: Long?,
    val error: String?,
    val items: List<ItemOutput>,
) {
    companion object {
        fun of(case: EvalCase) =
            CaseOutput(
                id = case.meal.id,
                profile = case.meal.profile,
                truthKcal = case.meal.truth.kcal,
                estimatedKcal = case.items?.let { NutritionCalculator.exactTotals(it).kcal },
                latencyMs = case.latencyMs,
                inputTokens = case.usage?.let { it.input + it.cachedInput },
                outputTokens = case.usage?.output,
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
