package dev.antomanc.kateki.core.nutrition.off

import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientUnit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * The [Nutrient]s an Open Food Facts label reports. OFF normalises every `<name>_100g` value to
 * grams (energy aside), so each one is converted to the nutrient's own unit; what the label
 * leaves out stays unknown.
 */
internal object OffNutrients {
    private val KEYS =
        mapOf(
            Nutrient.FIBER to "fiber",
            Nutrient.SUGARS to "sugars",
            Nutrient.SATURATED_FAT to "saturated-fat",
            Nutrient.MONOUNSATURATED_FAT to "monounsaturated-fat",
            Nutrient.POLYUNSATURATED_FAT to "polyunsaturated-fat",
            Nutrient.ALA to "alpha-linolenic-acid",
            Nutrient.EPA to "eicosapentaenoic-acid",
            Nutrient.DHA to "docosahexaenoic-acid",
            Nutrient.CHOLESTEROL to "cholesterol",
            Nutrient.SODIUM to "sodium",
            Nutrient.POTASSIUM to "potassium",
            Nutrient.CALCIUM to "calcium",
            Nutrient.IRON to "iron",
            Nutrient.MAGNESIUM to "magnesium",
            Nutrient.PHOSPHORUS to "phosphorus",
            Nutrient.ZINC to "zinc",
            Nutrient.COPPER to "copper",
            Nutrient.MANGANESE to "manganese",
            Nutrient.SELENIUM to "selenium",
            Nutrient.VITAMIN_A to "vitamin-a",
            Nutrient.VITAMIN_C to "vitamin-c",
            Nutrient.VITAMIN_D to "vitamin-d",
            Nutrient.VITAMIN_E to "vitamin-e",
            Nutrient.VITAMIN_K to "vitamin-k",
            Nutrient.THIAMIN to "vitamin-b1",
            Nutrient.RIBOFLAVIN to "vitamin-b2",
            Nutrient.NIACIN to "vitamin-pp",
            Nutrient.PANTOTHENIC_ACID to "pantothenic-acid",
            Nutrient.VITAMIN_B6 to "vitamin-b6",
            Nutrient.FOLATE to "vitamin-b9",
            Nutrient.VITAMIN_B12 to "vitamin-b12",
            Nutrient.CHOLINE to "choline",
            Nutrient.CAFFEINE to "caffeine",
        )

    /** OFF stores alcohol as % vol; ethanol weighs 0.789 g per ml. */
    private const val ETHANOL_G_PER_ML = 0.789
    private const val MG_PER_G = 1_000.0
    private const val UG_PER_G = 1_000_000.0

    fun of(nutriments: JsonObject): Micronutrients {
        val amounts = mutableMapOf<Nutrient, Double>()
        for ((nutrient, key) in KEYS) {
            val grams = nutriments.number("${key}_100g") ?: continue
            amounts[nutrient] = grams * perGram(nutrient.unit)
        }
        if (Nutrient.SODIUM !in amounts) {
            nutriments.number("salt_100g")?.let { amounts[Nutrient.SODIUM] = it / Nutrient.SALT_PER_SODIUM * perGram(NutrientUnit.MG) }
        }
        nutriments.number("alcohol_100g")?.let { amounts[Nutrient.ALCOHOL] = it * ETHANOL_G_PER_ML }
        return Micronutrients(amounts)
    }

    private fun perGram(unit: NutrientUnit): Double =
        when (unit) {
            NutrientUnit.G -> 1.0
            NutrientUnit.MG -> MG_PER_G
            NutrientUnit.UG -> UG_PER_G
        }

    private fun JsonObject.number(key: String): Double? =
        (this[key] as? JsonPrimitive)
            ?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
            ?.takeIf { it >= 0.0 && it.isFinite() }
}
