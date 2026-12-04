package dev.antomanc.kateki.core.ai.fake

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealItem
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
    ) = FakeFood(key, it, en, Nutrients(kcal, p, c, f), state, source, addedFat)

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
        )
    }
}
