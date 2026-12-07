package dev.antomanc.kateki.core.ai.fake

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrient.ALA
import dev.antomanc.kateki.core.model.Nutrient.CAFFEINE
import dev.antomanc.kateki.core.model.Nutrient.CALCIUM
import dev.antomanc.kateki.core.model.Nutrient.FIBER
import dev.antomanc.kateki.core.model.Nutrient.FOLATE
import dev.antomanc.kateki.core.model.Nutrient.IRON
import dev.antomanc.kateki.core.model.Nutrient.MAGNESIUM
import dev.antomanc.kateki.core.model.Nutrient.MANGANESE
import dev.antomanc.kateki.core.model.Nutrient.MONOUNSATURATED_FAT
import dev.antomanc.kateki.core.model.Nutrient.NIACIN
import dev.antomanc.kateki.core.model.Nutrient.POLYUNSATURATED_FAT
import dev.antomanc.kateki.core.model.Nutrient.POTASSIUM
import dev.antomanc.kateki.core.model.Nutrient.RIBOFLAVIN
import dev.antomanc.kateki.core.model.Nutrient.SATURATED_FAT
import dev.antomanc.kateki.core.model.Nutrient.SELENIUM
import dev.antomanc.kateki.core.model.Nutrient.SODIUM
import dev.antomanc.kateki.core.model.Nutrient.SUGARS
import dev.antomanc.kateki.core.model.Nutrient.THIAMIN
import dev.antomanc.kateki.core.model.Nutrient.VITAMIN_B12
import dev.antomanc.kateki.core.model.Nutrient.VITAMIN_C
import dev.antomanc.kateki.core.model.Nutrient.VITAMIN_E
import dev.antomanc.kateki.core.model.Nutrient.VITAMIN_K
import dev.antomanc.kateki.core.model.Nutrient.ZINC
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.NutritionSource.AI_ESTIMATE
import dev.antomanc.kateki.core.model.NutritionSource.CREA
import dev.antomanc.kateki.core.model.NutritionSource.USDA
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.WeightState.AS_SERVED
import dev.antomanc.kateki.core.model.WeightState.COOKED
import dev.antomanc.kateki.core.model.WeightState.RAW

/** A row of the mock food table: synthetic but realistic per-100 g values. */
data class FakeFood(
    val key: String,
    val nameIt: String,
    val nameEn: String,
    val per100g: Nutrients,
    val weightState: WeightState,
    val source: NutritionSource,
    val isAddedFat: Boolean = false,
    val micronutrientsPer100g: Micronutrients = Micronutrients.UNKNOWN,
)

/** Mock food table of the fake engine, plant-based first. The real engine (Milestone 2) grounds on `nutrition_core.db`. */
object FakeFoods {
    private fun food(
        key: String,
        it: String,
        en: String,
        kcal: Double,
        p: Double,
        c: Double,
        f: Double,
        state: WeightState,
        source: NutritionSource,
        addedFat: Boolean = false,
    ) = FakeFood(key, it, en, Nutrients(kcal, p, c, f), state, source, addedFat, Micronutrients(micros[key].orEmpty()))

    /** The grounded rows report nutrients, as the tables do; AI estimates know none. */
    private val micros: Map<String, Map<Nutrient, Double>> =
        mapOf(
            "oat" to
                mapOf(
                    FIBER to 10.1,
                    SUGARS to 1.0,
                    SATURATED_FAT to 1.2,
                    SODIUM to 6.0,
                    POTASSIUM to 362.0,
                    CALCIUM to 52.0,
                    IRON to 4.3,
                    MAGNESIUM to 138.0,
                    ZINC to 3.6,
                    THIAMIN to 0.46,
                    FOLATE to 32.0,
                    MANGANESE to 3.6,
                ),
            "blueberries" to mapOf(FIBER to 2.4, SUGARS to 10.0, SODIUM to 1.0, POTASSIUM to 77.0, VITAMIN_C to 9.7, VITAMIN_K to 19.3),
            "espresso" to mapOf(SODIUM to 14.0, POTASSIUM to 115.0, MAGNESIUM to 80.0, NIACIN to 5.2, CAFFEINE to 212.0),
            "pasta" to
                mapOf(
                    FIBER to 1.8,
                    SUGARS to 0.6,
                    SATURATED_FAT to 0.2,
                    SODIUM to 1.0,
                    POTASSIUM to 44.0,
                    CALCIUM to 7.0,
                    IRON to 0.5,
                    MAGNESIUM to 18.0,
                    ZINC to 0.5,
                    SELENIUM to 26.4,
                    THIAMIN to 0.02,
                    FOLATE to 7.0,
                ),
            "olive_oil" to
                mapOf(
                    SATURATED_FAT to 13.8,
                    MONOUNSATURATED_FAT to 73.0,
                    POLYUNSATURATED_FAT to 10.5,
                    ALA to 0.76,
                    SODIUM to 2.0,
                    VITAMIN_E to 14.4,
                    VITAMIN_K to 60.2,
                ),
            "apple" to mapOf(FIBER to 2.4, SUGARS to 10.4, SODIUM to 1.0, POTASSIUM to 107.0, VITAMIN_C to 4.6),
            "peanut_butter" to
                mapOf(
                    FIBER to 6.0,
                    SUGARS to 9.2,
                    SATURATED_FAT to 10.1,
                    SODIUM to 459.0,
                    POTASSIUM to 558.0,
                    MAGNESIUM to 168.0,
                    IRON to 1.7,
                    ZINC to 2.8,
                    NIACIN to 13.1,
                    VITAMIN_E to 9.1,
                    FOLATE to 87.0,
                ),
            "bread" to mapOf(FIBER to 6.0, SUGARS to 4.4, SATURATED_FAT to 0.3, SODIUM to 450.0, IRON to 2.4, MAGNESIUM to 76.0),
            "cow_milk" to
                mapOf(SUGARS to 5.0, SATURATED_FAT to 1.0, SODIUM to 44.0, CALCIUM to 120.0, RIBOFLAVIN to 0.18, VITAMIN_B12 to 0.5),
            "greek_yogurt" to mapOf(SUGARS to 3.6, SATURATED_FAT to 3.2, SODIUM to 35.0, CALCIUM to 110.0, VITAMIN_B12 to 0.75),
            "hummus" to mapOf(FIBER to 6.0, SODIUM to 379.0, IRON to 2.4, FOLATE to 83.0),
            "zucchini" to mapOf(FIBER to 1.0, SUGARS to 1.7, POTASSIUM to 264.0, VITAMIN_C to 12.9),
            "rice" to mapOf(FIBER to 0.4, SODIUM to 1.0, MAGNESIUM to 12.0, MANGANESE to 0.47),
        )

    val all: Map<String, FakeFood> =
        listOf(
            food("oat", "Fiocchi d'avena", "Rolled oats", 372.0, 13.0, 60.0, 7.0, RAW, CREA),
            food("soy_drink", "Bevanda di soia senza zuccheri", "Unsweetened soy drink", 33.0, 3.0, 0.2, 1.6, AS_SERVED, AI_ESTIMATE),
            food("oat_drink", "Bevanda d'avena", "Oat drink", 46.0, 1.0, 6.6, 1.5, AS_SERVED, AI_ESTIMATE),
            food("cow_milk", "Latte parzialmente scremato", "Semi-skimmed milk", 46.0, 3.5, 5.0, 1.6, AS_SERVED, CREA),
            food("blueberries", "Mirtilli", "Blueberries", 57.0, 0.7, 14.5, 0.3, RAW, USDA),
            food("espresso", "Caffè espresso", "Espresso", 9.0, 0.1, 0.8, 0.2, AS_SERVED, CREA),
            food("pasta", "Pasta di semola", "Durum wheat pasta", 158.0, 5.8, 30.9, 0.93, COOKED, USDA),
            food("vegan_pesto", "Pesto vegano", "Vegan pesto", 460.0, 4.5, 6.0, 46.0, AS_SERVED, AI_ESTIMATE, addedFat = true),
            food("pesto", "Pesto alla genovese", "Pesto genovese", 520.0, 5.0, 6.0, 53.0, AS_SERVED, AI_ESTIMATE, addedFat = true),
            food("olive_oil", "Olio EVO", "Extra virgin olive oil", 899.0, 0.0, 0.0, 99.9, AS_SERVED, CREA, addedFat = true),
            food("apple", "Mela con buccia", "Apple, with skin", 53.0, 0.3, 13.8, 0.2, RAW, CREA),
            food("peanut_butter", "Burro d'arachidi", "Peanut butter", 588.0, 25.0, 20.0, 50.0, AS_SERVED, USDA),
            food("soy_greek", "Yogurt di soia stile greco", "Greek-style soy yogurt", 77.0, 6.3, 3.6, 3.9, AS_SERVED, AI_ESTIMATE),
            food("greek_yogurt", "Yogurt greco", "Greek yogurt", 97.0, 9.0, 3.9, 5.0, AS_SERVED, USDA),
            food("bread", "Pane integrale", "Wholemeal bread", 224.0, 7.5, 41.0, 1.3, AS_SERVED, CREA),
            food("hummus", "Hummus di ceci", "Chickpea hummus", 166.0, 7.9, 14.3, 9.6, AS_SERVED, USDA),
            food("tofu", "Tofu affumicato", "Smoked tofu", 160.0, 16.0, 2.0, 10.0, AS_SERVED, AI_ESTIMATE),
            food("zucchini", "Zucchine grigliate", "Grilled zucchini", 22.0, 1.3, 2.4, 0.4, COOKED, CREA),
            food("rice", "Riso basmati", "Basmati rice", 121.0, 3.5, 25.2, 0.4, COOKED, USDA),
            food("mixed", "Piatto misto", "Mixed plate", 150.0, 7.0, 16.0, 6.0, AS_SERVED, AI_ESTIMATE),
        ).associateBy { it.key }

    fun item(
        key: String,
        grams: Double,
        ids: IdSource,
        language: Language,
    ): MealItem {
        val food = all.getValue(key)
        return MealItem(
            id = ids.next(),
            foodKey = key,
            name = if (language == Language.IT) food.nameIt else food.nameEn,
            grams = grams,
            per100g = food.per100g,
            weightState = food.weightState,
            source = food.source,
            isAddedFat = food.isAddedFat,
            micronutrientsPer100g = food.micronutrientsPer100g,
        )
    }
}
