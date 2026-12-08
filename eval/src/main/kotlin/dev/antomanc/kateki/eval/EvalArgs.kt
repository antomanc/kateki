package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider

/** The CLI flags. Keys never come from flags: they would end up in shell history. */
data class EvalArgs(
    val config: AiConfig,
    val goldens: List<String> = listOf(DEFAULT_GOLDEN),
    val database: String = DEFAULT_DATABASE,
    val out: String = DEFAULT_OUT,
    val prices: Prices? = null,
    /** Bills the fast model ([AiConfig.fastModel]); without it a run that used one has no cost. */
    val fastPrices: Prices? = null,
    val only: Set<String> = emptySet(),
    val split: Split = Split.ALL,
    val sample: Int? = null,
    val repeat: Int = 1,
    val parallel: Int = 1,
) {
    companion object {
        private const val MAX_REPEAT = 10
        private const val MAX_PARALLEL = 8

        const val DEFAULT_GOLDEN = "eval/golden_meals.json"
        const val DEFAULT_DATABASE = "core/data/src/main/assets/nutrition_core.db"
        const val DEFAULT_OUT = "eval/build/eval-report.json"

        val USAGE =
            """
            Usage: ./gradlew :eval:run --args="--provider=<p> --model=<id> [options]"
              --provider=   anthropic | gemini | openai | openrouter | custom
              --model=      model id (default: the provider's suggested one, if any)
              --fast-model= a second model for the text-only calls, as the app's fast model (default none)
              --base-url=   endpoint (default: the provider's; required for custom)
              --golden=     comma-separated golden sets (default $DEFAULT_GOLDEN)
              --split=      dev | holdout | all (default all): holdout is a fixed 30 % of each set
              --sample=     run only this many meals, the same ones every time
              --repeat=     runs per meal, 1-$MAX_REPEAT (default 1), to see run-to-run noise
              --parallel=   meals in flight, 1-$MAX_PARALLEL (default 1); mind the provider's rate limits
              --db=         nutrition database (default $DEFAULT_DATABASE)
              --out=        JSON report (default $DEFAULT_OUT)
              --only=       comma-separated meal ids
              --price-in= --price-out= [--price-cached=]   USD per million tokens
              --fast-price-in= --fast-price-out= [--fast-price-cached=]   the same for --fast-model
            The key is read from KATEKI_API_KEY, or ${AiProvider.entries.mapNotNull { keyVariable(it) }.joinToString(" / ")}.
            """.trimIndent()

        fun parse(args: Array<String>): EvalArgs {
            val flags =
                args.associate { arg ->
                    require(arg.startsWith("--") && '=' in arg) { "Unrecognized argument: $arg" }
                    arg.removePrefix("--").substringBefore('=') to arg.substringAfter('=')
                }
            val unknown = flags.keys - KNOWN
            require(unknown.isEmpty()) { "Unknown flags: ${unknown.joinToString()}" }
            val provider =
                flags["provider"]?.let { name -> AiProvider.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                    ?: throw IllegalArgumentException("--provider is missing or unknown")
            val model = flags["model"] ?: provider.suggestedModel ?: throw IllegalArgumentException("--model is required for $provider")
            val fastModel = flags["fast-model"]?.trim()?.takeIf { it.isNotEmpty() }
            require(fastModel != model) { "--fast-model is the same as --model" }
            val config = AiConfig(provider, model, flags["base-url"] ?: provider.defaultBaseUrl.orEmpty(), fastModel = fastModel)
            require(config.isComplete) { "--base-url is required for $provider" }
            return EvalArgs(
                config = config,
                goldens = flags["golden"]?.let(::list) ?: listOf(DEFAULT_GOLDEN),
                database = flags["db"] ?: DEFAULT_DATABASE,
                out = flags["out"] ?: DEFAULT_OUT,
                prices = prices(flags, ""),
                fastPrices = prices(flags, "fast-")?.also { require(fastModel != null) { "--fast-price-* needs --fast-model" } },
                only = flags["only"]?.let(::list)?.toSet().orEmpty(),
                split = flags["split"]?.let(::split) ?: Split.ALL,
                sample = flags["sample"]?.toCount("sample", Int.MAX_VALUE),
                repeat = flags["repeat"]?.toCount("repeat", MAX_REPEAT) ?: 1,
                parallel = flags["parallel"]?.toCount("parallel", MAX_PARALLEL) ?: 1,
            )
        }

        /** The provider's conventional variable; [KATEKI_KEY] wins over it. */
        fun keyVariable(provider: AiProvider): String? =
            when (provider) {
                AiProvider.ANTHROPIC -> "ANTHROPIC_API_KEY"
                AiProvider.GEMINI -> "GEMINI_API_KEY"
                AiProvider.OPENAI -> "OPENAI_API_KEY"
                AiProvider.OPENROUTER -> "OPENROUTER_API_KEY"
                AiProvider.CUSTOM -> null
            }

        fun apiKey(
            provider: AiProvider,
            env: Map<String, String>,
        ): String? = (env[KATEKI_KEY] ?: keyVariable(provider)?.let(env::get))?.takeIf { it.isNotBlank() }

        const val KATEKI_KEY = "KATEKI_API_KEY"

        private val KNOWN =
            setOf(
                "provider",
                "model",
                "base-url",
                "golden",
                "db",
                "out",
                "only",
                "split",
                "sample",
                "repeat",
                "parallel",
                "price-in",
                "price-out",
                "price-cached",
                "fast-model",
                "fast-price-in",
                "fast-price-out",
                "fast-price-cached",
            )

        private fun list(value: String): List<String> = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

        private fun split(value: String): Split =
            Split.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
                ?: throw IllegalArgumentException("--split is dev, holdout or all")

        private fun String.toCount(
            flag: String,
            max: Int,
        ): Int = toIntOrNull()?.takeIf { it in 1..max } ?: throw IllegalArgumentException("--$flag must be 1-$max: $this")

        /** The `--<prefix>price-*` flags, or null when none is given. */
        private fun prices(
            flags: Map<String, String>,
            prefix: String,
        ): Prices? {
            val input = flags["${prefix}price-in"]?.toPrice("${prefix}price-in")
            val output = flags["${prefix}price-out"]?.toPrice("${prefix}price-out")
            if (input == null && output == null) return null
            requireNotNull(input) { "--${prefix}price-out needs --${prefix}price-in" }
            requireNotNull(output) { "--${prefix}price-in needs --${prefix}price-out" }
            return Prices(input, output, flags["${prefix}price-cached"]?.toPrice("${prefix}price-cached") ?: input)
        }

        private fun String.toPrice(flag: String): Double =
            toDoubleOrNull()?.takeIf { it >= 0 } ?: throw IllegalArgumentException("--$flag is not a price: $this")
    }
}
