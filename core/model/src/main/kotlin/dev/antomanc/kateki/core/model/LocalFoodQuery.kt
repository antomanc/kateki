package dev.antomanc.kateki.core.model

private const val MIN_QUERY = 2
private const val DEFAULT_PORTION_GRAMS = 100.0
private const val MAX_GRAMS = 3_000.0
private const val GRAMS_PER_KG = 1_000.0
private const val MAX_QUERY_WORDS = 5

private val compoundSeparators = Regex("[+;\\n]")
private val leadingWeight =
    Regex(
        """^(\d{1,4}(?:[.,]\d{1,2})?)\s*(g|gr\.?|grammi?|grams?|oz|lbs?)\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )
private val trailingWeight =
    Regex(
        """^(.+?)\s+(\d{1,4}(?:[.,]\d{1,2})?)\s*(g|gr\.?|grammi?|grams?|oz|lbs?)$""",
        RegexOption.IGNORE_CASE,
    )
private val leadingPreposition = Regex("""^(?:(?:di|of|de)\s+|d['’]\s*)""", RegexOption.IGNORE_CASE)
private val cookedHints =
    setOf(
        "cotto",
        "cotta",
        "cotti",
        "cotte",
        "lessato",
        "lessati",
        "bollito",
        "bolliti",
        "cooked",
        "boiled",
        "roasted",
        "grilled",
        "baked",
        "steamed",
    )
private val rawHints =
    setOf(
        "crudo",
        "cruda",
        "crudi",
        "crude",
        "secco",
        "secca",
        "secchi",
        "secche",
        "raw",
        "dry",
        "dried",
        "uncooked",
    )

/** Parsed local-database lookup: supports both "150 grammi di legumi" / "125g tofu" and plain "legumi". */
data class LocalFoodQuery(
    val name: String,
    val grams: Double,
    val explicitGrams: Boolean,
    val stateHint: WeightState?,
    val measure: String? = null,
) {
    /** A number in a product name is not a portion. Piece weights apply only to their reference food. */
    fun doseFor(foodKey: String): Double? =
        if (explicitGrams) grams else CountedFood.portion(name)?.takeIf { it.first == foodKey }?.second

    companion object {
        fun parse(text: String): LocalFoodQuery? {
            val trimmed = text.trim().replace('\u00a0', ' ').replace('\u202f', ' ')
            if (trimmed.isEmpty() || compoundSeparators.containsMatchIn(trimmed)) return null
            return parseWeighed(trimmed) ?: HouseholdPortion.parse(trimmed)
                ?: parsePlain(trimmed).takeUnless { HouseholdPortion.description(trimmed) }
        }

        private fun parseWeighed(trimmed: String): LocalFoodQuery? =
            WeighedFood.parse(trimmed)?.singleOrNull()?.let { portion ->
                buildQuery(portion.name, portion.grams, explicitGrams = true)
            } ?: leadingWeight.matchEntire(trimmed)?.let { match ->
                val (rawValue, rawUnit, rawName) = match.destructured
                parseWeightGrams(rawValue, rawUnit)?.let { grams -> buildQuery(rawName, grams, explicitGrams = true) }
            } ?: trailingWeight.matchEntire(trimmed)?.let { match ->
                val (rawName, rawValue, rawUnit) = match.destructured
                parseWeightGrams(rawValue, rawUnit)?.let { grams -> buildQuery(rawName, grams, explicitGrams = true) }
            }

        private fun parsePlain(trimmed: String): LocalFoodQuery? {
            val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.size > MAX_QUERY_WORDS) return null
            return buildQuery(trimmed, DEFAULT_PORTION_GRAMS, explicitGrams = false)
        }

        private fun buildQuery(
            rawName: String,
            grams: Double,
            explicitGrams: Boolean,
        ): LocalFoodQuery? {
            val cleaned = if (explicitGrams) leadingPreposition.replace(rawName.trim(), "") else rawName.trim()
            val name = cleaned.trim()
            if (name.length < MIN_QUERY || !name.any(Char::isLetter)) return null
            return LocalFoodQuery(
                name = name,
                grams = grams,
                explicitGrams = explicitGrams,
                stateHint = detectStateHint(name),
            )
        }

        private fun parseWeightGrams(
            rawValue: String,
            rawUnit: String,
        ): Double? {
            val value = rawValue.replace(',', '.').toDoubleOrNull() ?: return null
            val grams =
                when (rawUnit.lowercase().trimEnd('.')) {
                    "oz" -> value * FoodMass.OZ.grams
                    "lb", "lbs" -> value * BodyMass.LB.kilograms * GRAMS_PER_KG
                    else -> value
                }
            return grams.takeIf { it > 0.0 && it <= MAX_GRAMS }
        }

        private fun detectStateHint(name: String): WeightState? {
            val tokens = name.lowercase().split(Regex("""[^\p{L}]+""")).filter { it.isNotEmpty() }
            return when {
                tokens.any { it in cookedHints } -> WeightState.COOKED
                tokens.any { it in rawHints } -> WeightState.RAW
                else -> null
            }
        }
    }
}
