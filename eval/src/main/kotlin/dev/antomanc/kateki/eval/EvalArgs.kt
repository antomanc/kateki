package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider

/** The CLI flags. Keys never come from flags: they would end up in shell history. */
data class EvalArgs(
    val config: AiConfig,
    val golden: String = DEFAULT_GOLDEN,
    val database: String = DEFAULT_DATABASE,
    val out: String = DEFAULT_OUT,
    val prices: Prices? = null,
    val only: Set<String> = emptySet(),
) {
    companion object {
        const val DEFAULT_GOLDEN = "eval/golden_meals.json"
        const val DEFAULT_DATABASE = "core/data/src/main/assets/nutrition_core.db"
        const val DEFAULT_OUT = "eval/build/eval-report.json"

        val USAGE =
            """
            Usage: ./gradlew :eval:run --args="--provider=<p> --model=<id> [options]"
              --provider=   anthropic | gemini | openai | openrouter | custom
              --model=      model id (default: the provider's suggested one, if any)
              --base-url=   endpoint (default: the provider's; required for custom)
              --golden=     golden set (default $DEFAULT_GOLDEN)
              --db=         nutrition database (default $DEFAULT_DATABASE)
              --out=        JSON report (default $DEFAULT_OUT)
              --only=       comma-separated meal ids
              --price-in= --price-out= [--price-cached=]   USD per million tokens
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
            val config = AiConfig(provider, model, flags["base-url"] ?: provider.defaultBaseUrl.orEmpty())
            require(config.isComplete) { "--base-url is required for $provider" }
            return EvalArgs(
                config = config,
                golden = flags["golden"] ?: DEFAULT_GOLDEN,
                database = flags["db"] ?: DEFAULT_DATABASE,
                out = flags["out"] ?: DEFAULT_OUT,
                prices = prices(flags),
                only =
                    flags["only"]
                        ?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?.toSet()
                        .orEmpty(),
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

        private val KNOWN = setOf("provider", "model", "base-url", "golden", "db", "out", "only", "price-in", "price-out", "price-cached")

        private fun prices(flags: Map<String, String>): Prices? {
            val input = flags["price-in"]?.toPrice("price-in")
            val output = flags["price-out"]?.toPrice("price-out")
            if (input == null && output == null) return null
            requireNotNull(input) { "--price-out needs --price-in" }
            requireNotNull(output) { "--price-in needs --price-out" }
            return Prices(input, output, flags["price-cached"]?.toPrice("price-cached") ?: input)
        }

        private fun String.toPrice(flag: String): Double =
            toDoubleOrNull()?.takeIf { it >= 0 } ?: throw IllegalArgumentException("--$flag is not a price: $this")
    }
}
