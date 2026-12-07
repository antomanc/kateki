package dev.antomanc.kateki.core.model

/** The unit a nutrient is stored and shown in. */
enum class NutrientUnit { G, MG, UG }

/** How the nutrient list groups its rows. */
enum class NutrientGroup { CARBS, FATS, MINERALS, VITAMINS, OTHER }

/**
 * The nutrients Kateki tracks beyond energy and macros, each in one fixed unit. [key] is the
 * stable name on disk (Room JSON, backups, `nutrition_core.db`): never rename one.
 */
enum class Nutrient(
    val key: String,
    val unit: NutrientUnit,
    val group: NutrientGroup,
) {
    FIBER("fiber", NutrientUnit.G, NutrientGroup.CARBS),
    SUGARS("sugars", NutrientUnit.G, NutrientGroup.CARBS),
    SATURATED_FAT("saturated_fat", NutrientUnit.G, NutrientGroup.FATS),
    MONOUNSATURATED_FAT("monounsaturated_fat", NutrientUnit.G, NutrientGroup.FATS),
    POLYUNSATURATED_FAT("polyunsaturated_fat", NutrientUnit.G, NutrientGroup.FATS),
    ALA("ala", NutrientUnit.G, NutrientGroup.FATS),
    EPA("epa", NutrientUnit.G, NutrientGroup.FATS),
    DHA("dha", NutrientUnit.G, NutrientGroup.FATS),
    CHOLESTEROL("cholesterol", NutrientUnit.MG, NutrientGroup.FATS),
    SODIUM("sodium", NutrientUnit.MG, NutrientGroup.MINERALS),
    POTASSIUM("potassium", NutrientUnit.MG, NutrientGroup.MINERALS),
    CALCIUM("calcium", NutrientUnit.MG, NutrientGroup.MINERALS),
    IRON("iron", NutrientUnit.MG, NutrientGroup.MINERALS),
    MAGNESIUM("magnesium", NutrientUnit.MG, NutrientGroup.MINERALS),
    PHOSPHORUS("phosphorus", NutrientUnit.MG, NutrientGroup.MINERALS),
    ZINC("zinc", NutrientUnit.MG, NutrientGroup.MINERALS),
    COPPER("copper", NutrientUnit.MG, NutrientGroup.MINERALS),
    MANGANESE("manganese", NutrientUnit.MG, NutrientGroup.MINERALS),
    SELENIUM("selenium", NutrientUnit.UG, NutrientGroup.MINERALS),

    /** Retinol activity equivalents. */
    VITAMIN_A("vitamin_a", NutrientUnit.UG, NutrientGroup.VITAMINS),
    VITAMIN_C("vitamin_c", NutrientUnit.MG, NutrientGroup.VITAMINS),
    VITAMIN_D("vitamin_d", NutrientUnit.UG, NutrientGroup.VITAMINS),

    /** Alpha-tocopherol. */
    VITAMIN_E("vitamin_e", NutrientUnit.MG, NutrientGroup.VITAMINS),
    VITAMIN_K("vitamin_k", NutrientUnit.UG, NutrientGroup.VITAMINS),
    THIAMIN("thiamin", NutrientUnit.MG, NutrientGroup.VITAMINS),
    RIBOFLAVIN("riboflavin", NutrientUnit.MG, NutrientGroup.VITAMINS),
    NIACIN("niacin", NutrientUnit.MG, NutrientGroup.VITAMINS),
    PANTOTHENIC_ACID("pantothenic_acid", NutrientUnit.MG, NutrientGroup.VITAMINS),
    VITAMIN_B6("vitamin_b6", NutrientUnit.MG, NutrientGroup.VITAMINS),

    /** Dietary folate equivalents. */
    FOLATE("folate", NutrientUnit.UG, NutrientGroup.VITAMINS),
    VITAMIN_B12("vitamin_b12", NutrientUnit.UG, NutrientGroup.VITAMINS),
    CHOLINE("choline", NutrientUnit.MG, NutrientGroup.VITAMINS),
    CAFFEINE("caffeine", NutrientUnit.MG, NutrientGroup.OTHER),
    ALCOHOL("alcohol", NutrientUnit.G, NutrientGroup.OTHER),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        /** The nutrient stored under [key], or null for a key this version does not know. */
        fun fromKey(key: String): Nutrient? = byKey[key]

        /** Salt on a label is sodium × 2.5 (EU Regulation 1169/2011, Annex I). */
        const val SALT_PER_SODIUM = 2.5
    }
}

/**
 * Amounts of [Nutrient]s, per 100 g or for a portion. A nutrient missing from [amounts] is
 * unknown, never zero: AI estimates know none, and the tables do not measure every food.
 */
data class Micronutrients(
    val amounts: Map<Nutrient, Double> = emptyMap(),
) {
    operator fun get(nutrient: Nutrient): Double? = amounts[nutrient]

    operator fun times(factor: Double) = Micronutrients(amounts.mapValues { it.value * factor })

    fun isEmpty(): Boolean = amounts.isEmpty()

    companion object {
        val UNKNOWN = Micronutrients()
    }
}

/**
 * The nutrients of a meal, a day or a week. Each nutrient sums only the items that know it,
 * and [coverage] says how much of the energy those items carry, so 4 g of fibre over 30 % of
 * the kcal never reads like a complete day.
 */
data class NutrientIntake(
    val amounts: Map<Nutrient, Double>,
    val coveredKcal: Map<Nutrient, Double>,
    val kcal: Double,
) {
    operator fun get(nutrient: Nutrient): Double? = amounts[nutrient]

    /** The share of [kcal] whose items report [nutrient], from 0 to 1. */
    fun coverage(nutrient: Nutrient): Double =
        when {
            nutrient !in amounts -> 0.0
            kcal <= 0.0 -> 1.0
            else -> ((coveredKcal[nutrient] ?: 0.0) / kcal).coerceAtMost(1.0)
        }

    operator fun plus(other: NutrientIntake) =
        NutrientIntake(
            amounts = merge(amounts, other.amounts),
            coveredKcal = merge(coveredKcal, other.coveredKcal),
            kcal = kcal + other.kcal,
        )

    companion object {
        val NONE = NutrientIntake(emptyMap(), emptyMap(), 0.0)

        /** Below this share of the energy a total says too little to show or share. */
        const val MIN_COVERAGE = 0.7

        /** The share of the items' energy that comes from items reporting any nutrient, from 0 to 1. */
        fun knownShare(items: List<MealItem>): Double {
            val known = items.filterNot { it.micronutrientsPer100g.isEmpty() }
            if (known.isEmpty()) return 0.0
            val total = items.sumOf { it.nutrients.kcal }
            return if (total <= 0.0) 1.0 else known.sumOf { it.nutrients.kcal } / total
        }

        fun of(items: List<MealItem>): NutrientIntake =
            items.fold(NONE) { acc, item ->
                val kcal = item.nutrients.kcal
                val micros = item.micronutrients.amounts
                acc + NutrientIntake(micros, micros.mapValues { kcal }, kcal)
            }

        private fun merge(
            a: Map<Nutrient, Double>,
            b: Map<Nutrient, Double>,
        ): Map<Nutrient, Double> = (a.keys + b.keys).associateWith { (a[it] ?: 0.0) + (b[it] ?: 0.0) }
    }
}
