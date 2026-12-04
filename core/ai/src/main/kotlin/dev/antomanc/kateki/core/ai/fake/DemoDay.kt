package dev.antomanc.kateki.core.ai.fake

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Preset
import java.time.LocalTime

/**
 * Synthetic, plant-based demo day for Milestone 0: 948 kcal eaten of 2.300, 1.352 left.
 * Not real user data.
 */
object DemoDay {
    private val vegan = DietPreferences(DietaryProfile.VEGAN)

    fun meals(
        language: Language,
        ids: IdSource,
    ): List<Meal> {
        val recipes = FakeRecipes(language, ids)
        return listOf(
            meal(ids, LocalTime.of(7, 45), recipes.porridge(vegan)),
            meal(ids, LocalTime.of(10, 30), recipes.coffee(vegan)),
            meal(ids, LocalTime.of(13, 20), recipes.pastaWithPesto(vegan)),
            meal(ids, LocalTime.of(16, 40), recipes.apple("mela e burro d'arachidi")),
        )
    }

    fun presets(
        language: Language,
        ids: IdSource,
    ): List<Preset> {
        fun item(
            key: String,
            grams: Double,
        ) = FakeFoods.item(key, grams, ids, language)
        val it = language == Language.IT
        return listOf(
            Preset(
                ids.next(),
                if (it) "Colazione solita" else "Usual breakfast",
                listOf(item("soy_greek", 170.0), item("oat", 40.0), item("blueberries", 80.0)),
                FakeRecipes.PHOTO_PORRIDGE,
            ),
            Preset(
                ids.next(),
                if (it) "Caffè macchiato di soia" else "Espresso with soy drink",
                listOf(item("espresso", 30.0), item("soy_drink", 10.0)),
            ),
            Preset(ids.next(), if (it) "Pane e hummus" else "Bread and hummus", listOf(item("bread", 60.0), item("hummus", 60.0))),
        )
    }

    private fun meal(
        ids: IdSource,
        time: LocalTime,
        estimate: MealEstimate,
    ) = Meal(
        id = ids.next(),
        time = time,
        title = estimate.title,
        items = estimate.items,
        status = MealStatus.READY,
        photo = estimate.photo,
        clarification = estimate.clarification,
    )
}
