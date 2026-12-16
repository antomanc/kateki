package dev.antomanc.kateki.core.model

// Labels have no USDA category. Require a fat-rich profile for unnamed cooking fats so
// a product such as peanut butter or tuna in olive oil keeps its normal portion controls.
private const val COOKING_FAT_MIN = 70.0
private const val OTHER_MACROS_MAX = 10.0
private val dressing =
    Regex(
        """^(?:salad dressing|dressing|vinaigrette|maionese|mayonnaise|mayonesa|vinagreta|vinagrete)\b""",
        RegexOption.IGNORE_CASE,
    )

fun Nutrients.isLocalAddedFat(name: String): Boolean =
    (fat >= COOKING_FAT_MIN && protein + carbs <= OTHER_MACROS_MAX) || dressing.containsMatchIn(name.trim())

/**
 * A strict scale entry, not a natural-language parser. Match an entire line or nothing:
 * "125 g Tofu + Avena 42,5g". Only explicit masses; never infer density, brand or preparation.
 */
data class WeighedFood(val name: String, val grams: Double) {
    companion object {
        private const val GRAMS_PER_KG = 1000.0
        private const val MAX_GRAMS = 3_000.0
        private const val MAX_TEXT = 1_024
        private const val MAX_ENTRIES = 16
        private val separators = Regex("[+;\\n]")
        private val quantity = Regex("""(?:^|\s)(\d{1,4}(?:[.,]\d{1,2})?)\s*(g|oz|lbs?)(?=\s|$)""", RegexOption.IGNORE_CASE)

        fun parse(text: String): List<WeighedFood>? {
            if (text.length > MAX_TEXT) return null
            val parts = text.split(separators)
            if (parts.size > MAX_ENTRIES) return null
            return parts.map { parsePart(it) ?: return null }
        }

        private fun parsePart(part: String): WeighedFood? {
            val trimmed = part.trim().replace('\u00a0', ' ').replace('\u202f', ' ')
            val match = quantity.findAll(trimmed).singleOrNull() ?: return null
            val quantity = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            val grams =
                when (match.groupValues[2].lowercase()) {
                    "oz" -> quantity * FoodMass.OZ.grams
                    "lb", "lbs" -> quantity * BodyMass.LB.kilograms * GRAMS_PER_KG
                    else -> quantity
                }
            val name = trimmed.removeRange(match.range).trim()
            val validPosition = match.range.first == 0 || match.range.last == trimmed.lastIndex
            val validWeight = grams > 0.0 && grams <= MAX_GRAMS
            return if (validPosition && validWeight && name.any(Char::isLetter)) WeighedFood(name, grams) else null
        }
    }
}

/**
 * Immutable, reused while typing. A collision, a multi-ingredient recipe or an unverified estimate
 * disables that shortcut rather than silently picking a row.
 */
class WeighedFoods(
    presets: List<Preset>,
    products: List<FoodMemory>,
) {
    private val labels = mutableMapOf<String, String>()
    private val byName =
        buildMap<String, MealItem?> {
            fun index(name: String, item: MealItem?) {
                val key = name.trim().lowercase()
                labels[key] = name.trim()
                val old = get(key)
                val same =
                    old != null && item != null && old.foodKey == item.foodKey && old.weightState == item.weightState &&
                        old.per100g == item.per100g && old.micronutrientsPer100g == item.micronutrientsPer100g
                if (!same) put(key, if (containsKey(key)) null else item)
            }
            for (product in products) {
                if (!FoodMemory.isScannedKey(product.canonicalKey)) continue
                val item =
                    MealItem(
                        id = 0L,
                        foodKey = product.canonicalKey,
                        name = product.preferredName,
                        grams = 0.0,
                        per100g = product.per100g,
                        weightState = product.weightState,
                        source = NutritionSource.OFF,
                        isAddedFat = product.per100g.isLocalAddedFat(product.preferredName),
                        micronutrientsPer100g = product.micronutrientsPer100g,
                    )
                index(item.name, item)
            }
            for (preset in presets) {
                val single = preset.items.singleOrNull()?.takeUnless { it.source == NutritionSource.AI_ESTIMATE }
                index(preset.name, single)
            }
        }

    /** Only fill the last name, and only on an explicit tap. A partial list never previews a false total. */
    fun completions(text: String, portions: List<WeighedFood>): List<Completion> {
        val last = portions.lastOrNull() ?: return emptyList()
        if (last.name.length < 2 || resolve(portions.dropLast(1)) == null) return emptyList()
        val at = text.lastIndexOf(last.name)
        if (at < 0) return emptyList()
        val prefix = last.name.lowercase()
        return byName
            .asSequence()
            .filter { (key, item) -> item != null && key.startsWith(prefix) }
            .mapNotNull { (key, _) ->
                val label = labels.getValue(key)
                val filled = text.replaceRange(at, at + last.name.length, label)
                val parsed = WeighedFood.parse(filled) ?: return@mapNotNull null
                if (parsed.size != portions.size || resolve(parsed) == null) return@mapNotNull null
                Completion(label, filled)
            }.take(MAX_CHOICES)
            .toList()
    }

    private companion object {
        const val MAX_CHOICES = 3
    }

    data class Completion(val label: String, val text: String)

    fun resolve(portions: List<WeighedFood>): List<MealItem>? =
        portions.map { portion ->
            val item = byName[portion.name.lowercase()] ?: return null
            item.copy(grams = portion.grams)
        }
}

/** Changing only the grams of uniquely named existing ingredients keeps every id and table row. */
fun Meal.reweigh(text: String): List<MealItem>? {
    val portions = WeighedFood.parse(text) ?: return null
    val changes = mutableMapOf<Long, Double>()
    for (portion in portions) {
        val existing = items.singleOrNull { it.name.trim().equals(portion.name, ignoreCase = true) } ?: return null
        if (changes.put(existing.id, portion.grams) != null) return null
    }
    return items.map { item -> changes[item.id]?.let { item.copy(grams = it) } ?: item }
}
