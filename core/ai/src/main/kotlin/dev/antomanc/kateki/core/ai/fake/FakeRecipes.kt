package dev.antomanc.kateki.core.ai.fake

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.Clarification
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealItem

/** Canned plant-based meals the fake engine recognises, with the diet prior applied to ambiguous words. */
@Suppress("TooManyFunctions") // One builder per canned recipe keeps the catalog readable.
internal class FakeRecipes(
    private val language: Language,
    private val ids: IdSource,
) {
    private fun item(
        key: String,
        grams: Double,
    ) = FakeFoods.item(key, grams, ids, language)

    private fun text(
        it: String,
        en: String,
    ) = if (language == Language.IT) it else en

    private val DietPreferences.isVegan get() = profile == DietaryProfile.VEGAN

    private fun milk(diet: DietPreferences) = if (diet.isVegan) "soy_drink" else "cow_milk"

    private val recipes: List<Pair<Regex, (String, DietPreferences) -> MealEstimate>> =
        listOf(
            Regex("porridge|avena|\\boats?\\b") to { _, diet -> porridge(diet) },
            Regex("tofu") to { _, _ -> tofuWithZucchini() },
            Regex("riso|rice") to { _, _ -> riceBowl() },
            Regex("hummus") to { _, _ -> breadAndHummus() },
            Regex("yogurt") to { _, diet -> yogurt(diet) },
            Regex("pasta|pesto") to { _, diet -> pastaWithPesto(diet) },
            Regex("caff[eè]|coffee|macchiato|espresso") to { _, diet -> coffee(diet) },
            Regex("mela|apple") to { input, _ -> apple(input) },
        )

    fun match(
        text: String,
        diet: DietPreferences,
    ): MealEstimate? {
        val lower = text.lowercase()
        return recipes.firstOrNull { (pattern, _) -> pattern.containsMatchIn(lower) }?.second?.invoke(lower, diet)
    }

    fun fallback(text: String): MealEstimate {
        val title = text.trim().replaceFirstChar { it.uppercaseChar() }.take(MAX_TITLE)
        return MealEstimate(title = title, items = listOf(item("mixed", MIXED_GRAMS)))
    }

    fun porridge(diet: DietPreferences): MealEstimate {
        val oat = item("oat", 50.0)
        val berries = item("blueberries", 80.0)
        val drink = item(milk(diet), 250.0)
        val items = listOf(oat, drink, berries)
        val clarification =
            if (diet.isVegan) {
                Clarification(
                    question = text("Bevanda di soia o avena?", "Soy or oat drink?"),
                    options =
                        listOf(
                            ClarificationOption(text("Soia", "Soy"), isCurrent = true, items = items),
                            ClarificationOption(
                                text("Avena", "Oat"),
                                isCurrent = false,
                                items = listOf(oat, item("oat_drink", 250.0), berries),
                            ),
                        ),
                )
            } else {
                null
            }
        val title =
            if (diet.isVegan) {
                text("Porridge d'avena con bevanda vegetale e mirtilli", "Oat porridge with plant drink and blueberries")
            } else {
                text("Porridge d'avena con latte e mirtilli", "Oat porridge with milk and blueberries")
            }
        return MealEstimate(title, items, clarification, photo = PHOTO_PORRIDGE)
    }

    fun tofuWithZucchini(): MealEstimate {
        val tofu = item("tofu", 150.0)
        val zucchini = item("zucchini", 150.0)
        val oneSpoon = listOf(tofu, zucchini, item("olive_oil", 10.0))
        return MealEstimate(
            title = text("Tofu affumicato con zucchine", "Smoked tofu with zucchini"),
            items = oneSpoon,
            clarification =
                Clarification(
                    question = text("Con olio EVO?", "Olive oil?"),
                    options =
                        listOf(
                            ClarificationOption(text("Senza", "None"), isCurrent = false, items = listOf(tofu, zucchini)),
                            ClarificationOption(text("1 c.", "1 tbsp"), isCurrent = true, items = oneSpoon),
                            ClarificationOption(
                                text("2 c.", "2 tbsp"),
                                isCurrent = false,
                                items = listOf(tofu, zucchini, item("olive_oil", 20.0)),
                            ),
                        ),
                ),
        )
    }

    fun riceBowl() =
        MealEstimate(
            title = text("Riso con tofu e zucchine", "Rice with tofu and zucchini"),
            items = listOf(item("rice", 180.0), item("tofu", 100.0), item("zucchini", 120.0), item("olive_oil", 10.0)),
        )

    fun breadAndHummus() =
        MealEstimate(
            title = text("Pane e hummus", "Bread and hummus"),
            items = listOf(item("bread", 60.0), item("hummus", 60.0)),
        )

    fun yogurt(diet: DietPreferences) =
        if (diet.isVegan) {
            MealEstimate(text("Yogurt di soia stile greco", "Greek-style soy yogurt"), listOf(item("soy_greek", 170.0)))
        } else {
            MealEstimate(text("Yogurt greco", "Greek yogurt"), listOf(item("greek_yogurt", 170.0)))
        }

    fun pastaWithPesto(diet: DietPreferences) =
        MealEstimate(
            title =
                if (diet.isVegan) {
                    text(
                        "Pasta al pesto vegano",
                        "Pasta with vegan pesto",
                    )
                } else {
                    text("Pasta al pesto", "Pasta with pesto")
                },
            items = listOf(item("pasta", 195.0), item(if (diet.isVegan) "vegan_pesto" else "pesto", 10.0), item("olive_oil", 10.0)),
            photo = PHOTO_PESTO,
        )

    fun coffee(diet: DietPreferences) =
        MealEstimate(
            title =
                if (diet.isVegan) {
                    text(
                        "Caffè macchiato di soia",
                        "Espresso with soy drink",
                    )
                } else {
                    text("Caffè macchiato", "Espresso macchiato")
                },
            items = listOf(item("espresso", 30.0), item(milk(diet), 10.0)),
        )

    fun apple(input: String): MealEstimate {
        val withPeanutButter = Regex("burro|arachid|peanut").containsMatchIn(input)
        return if (withPeanutButter) {
            MealEstimate(
                text("Mela e burro d'arachidi", "Apple with peanut butter"),
                listOf(item("apple", 180.0), item("peanut_butter", 15.0)),
            )
        } else {
            MealEstimate(text("Mela", "Apple"), listOf(item("apple", 180.0)))
        }
    }

    /** Items for a keyword, without title or clarification: used when a correction adds food. */
    fun itemsFor(
        text: String,
        diet: DietPreferences,
    ): List<MealItem>? = match(text, diet)?.items

    companion object {
        const val PHOTO_PORRIDGE = "demo:porridge"
        const val PHOTO_PESTO = "demo:pesto"
        private const val MAX_TITLE = 60
        private const val MIXED_GRAMS = 300.0
    }
}
