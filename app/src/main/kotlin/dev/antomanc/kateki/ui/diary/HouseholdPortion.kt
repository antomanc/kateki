package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.MealItem
import kotlin.math.round

private const val ENERGY_BUCKET = 10.0

/** Only convert units for known food families. Unknown densities stay in the original description. */
internal object HouseholdPortion {
    private const val MAX_TEXT = 1024
    private const val MAX_PARTS = 16
    private const val MAX_GRAMS = 3000
    private val counts =
        mapOf(
            1.0 to "un una uno a an one uma um eine ein einen une",
            2.0 to "due two dos zwei deux dois duas",
            3.0 to "tre three tres trois drei três",
            0.5 to "mezzo mezza half medio media demi meia meio",
        ).flatMap { (count, words) -> words.split(" ").map { it to count } }.toMap()
    private val units =
        mapOf(
            200 to "bicchiere bicchieri glass glasses verre verres vaso vasos glas gläser copo copos",
            240 to "tazza tazze cup cups tasse tasses tassen taza tazas xícara xícaras",
            15 to "cucchiaio cucchiai tablespoon tablespoons tbsp cucharada cucharadas esslöffel colher colheres cuillère cuillères",
            5 to "cucchiaino cucchiaini teaspoon teaspoons tsp cucharadita cucharaditas teelöffel",
            1 to "ml",
            10 to "cl",
            1000 to "l",
            0 to "fetta fette slice slices rebanada rebanadas tranche tranches scheibe scheiben fatia fatias",
        ).flatMap { (size, words) -> words.split(" ").map { it to size } }.toMap()
    private val leading = Regex("""^(\d+(?:[.,]\d+)?|\p{L}+)\s*(\p{L}+)(?:\s+|$)(.*)$""")
    private val trailing = Regex("""^(.+?)\s+(\d+(?:[.,]\d+)?)\s*(ml|cl|l)$""")
    private val connector = Regex("""^(?:(?:di|de|du|of|à soupe de|de sopa de)\s+|d['’])""")
    private val bread = Regex("""^(pane|bread|pan|pain|brot|pão)\b""")
    private val milk = Regex("""^(latte|milk|leche|lait|milch|leite)\b""")
    private val oil = Regex("""^(olio|oil|olive oil|aceite|huile|öl|olivenöl|azeite|óleo)\b""")
    private val water = Regex("""^(acqua|water|agua|eau|wasser|água)\b""")
    private val compound = Regex("""\s+(?:e|con|and|with|y|et|und|com|avec|mit)\s+|[,;+]\s*(?=\D|\d+\s)""")
    private val split = Regex("""\s*(?:[+;\n]|,\s+|\s+(?:e|and|y|et|und)\s+)\s*""")

    fun parts(text: String): List<String>? = text.takeIf { it.length <= MAX_TEXT }?.split(split)?.takeIf { it.size in 2..MAX_PARTS }

    fun description(text: String): Boolean = compound.containsMatchIn(text.lowercase()) || measure(text) != null

    private fun measure(text: String): Triple<Double, Int, String>? {
        val raw = text.lowercase().trim()
        val reordered = trailing.matchEntire(raw)?.groupValues?.let { "${it[2]} ${it[3]} ${it[1]}" } ?: raw
        val (amount, unit, food) = leading.matchEntire(reordered)?.destructured ?: return null
        val count = counts[amount] ?: amount.replace(',', '.').toDoubleOrNull() ?: return null
        return Triple(count, units[unit] ?: return null, food.replaceFirst(connector, ""))
    }

    fun parse(text: String): LocalFoodQuery? {
        val (count, size, name) = measure(text) ?: return null
        if (compound.containsMatchIn(name)) return null
        val volume = count * size
        val grams =
            when {
                size == 0 && bread.containsMatchIn(name) -> count * 35
                size == 0 -> return null
                oil.containsMatchIn(name) -> volume * 0.92
                milk.matches(name) -> volume * 1.03
                milk.containsMatchIn(name) || water.containsMatchIn(name) -> volume
                else -> return null
            }
        if (grams <= 0 || grams > MAX_GRAMS) return null
        val label = if (size == 0) "${number(grams)} g" else "${number(volume)} ml"
        return LocalFoodQuery(name, grams, true, null, "≈ $label")
    }

    private fun number(value: Double) = value.toString().removeSuffix(".0")
}

/** Keep the highest ranked representative first. All other variants remain available. */
internal fun List<MealItem>.representatives(): List<MealItem> =
    distinctBy {
        val n = it.per100g
        val family =
            it.name
                .lowercase()
                .substringBefore(',')
                .trim()
        listOf(family, it.weightState, round(n.protein), round(n.carbs), round(n.fat), round(n.kcal / ENERGY_BUCKET))
    }
