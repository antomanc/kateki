package dev.antomanc.kateki.ui.diary

private const val ORANGE_GRAMS = 131.0
private const val BANANA_GRAMS = 118.0
private const val EGG_GRAMS = 50.0
private const val MAX_MASS = 3000

// Edible mass for USDA reference portions, never applied to juice, packaged foods or other hits.
// USDA ERS AER-772, appendix table 3, and FoodData Central SR Legacy (one large egg).
internal enum class CountedFood(val key: String, val grams: Double, vararg val names: String) {
    ORANGE("usda_169097", ORANGE_GRAMS, "arancia", "arance", "orange", "oranges", "naranja", "naranjas", "orangen", "laranja", "laranjas"),
    BANANA("usda_173944", BANANA_GRAMS, "banana", "banane", "bananas", "bananes", "bananen", "plátano", "plátanos"),
    EGG("usda_171287", EGG_GRAMS, "uovo", "uova", "egg", "eggs", "ei", "eier", "œuf", "œufs", "huevo", "huevos", "ovo", "ovos"),
    ;

    companion object {
        private val count = Regex("""(\d{1,2}(?:[.,]\d{1,2})?)\s*(?:[x×]\s*)?([\p{L}]+)""")

        fun portion(text: String): Pair<String, Double>? {
            val (quantity, food) = count.matchEntire(text.trim().lowercase())?.destructured ?: return null
            val unit = entries.firstOrNull { food in it.names } ?: return null
            val mass = quantity.replace(',', '.').toDouble() * unit.grams
            return if (mass > 0 && mass <= MAX_MASS) unit.key to mass else null
        }

        fun gramsFor(key: String) = entries.firstOrNull { it.key == key }?.grams
    }
}
