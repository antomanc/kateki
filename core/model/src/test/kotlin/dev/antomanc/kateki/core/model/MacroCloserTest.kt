package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MacroCloserTest {
    private val targets = Targets(kcal = 2000, protein = 140, carbs = 200, fat = 70)

    /** A day with [kcalLeft] kcal and the given grams of each macro still open. */
    private fun day(
        kcalLeft: Int,
        protein: Int = 0,
        carbs: Int = 0,
        fat: Int = 0,
    ): DaySummary {
        val consumed =
            RoundedNutrients(
                kcal = targets.kcal - kcalLeft,
                protein = targets.protein - protein,
                carbs = targets.carbs - carbs,
                fat = targets.fat - fat,
            )
        return DaySummary(consumed, targets, kcalLeft)
    }

    private fun food(
        id: String,
        name: String,
        kcal: Double,
        protein: Double,
        carbs: Double,
        fat: Double,
        diet: DietClass = DietClass.PLANT,
        micros: Micronutrients = Micronutrients.UNKNOWN,
    ) = FoodCandidate(
        id = id,
        nameEn = name,
        nameIt = null,
        category = "Test",
        weightState = WeightState.AS_SERVED,
        per100g = Nutrients(kcal, protein, carbs, fat),
        yieldFactor = null,
        dietClass = diet,
        source = NutritionSource.CURATED,
        micronutrientsPer100g = micros,
    )

    private val tofuIron = Micronutrients(mapOf(Nutrient.IRON to 2.7, Nutrient.CALCIUM to 350.0))
    private val tofu = food("cur_tofu_plain", "Tofu, plain, firm", 144.0, 17.3, 2.8, 8.7, micros = tofuIron)
    private val smokedTofu = food("cur_tofu_smoked", "Tofu, smoked", 214.0, 21.4, 2.0, 13.0)
    private val silkenTofu = food("cur_tofu_silken", "Tofu, silken", 62.0, 6.9, 2.9, 2.7)
    private val seitan = food("cur_seitan", "Seitan, wheat protein", 141.0, 24.7, 5.0, 2.0)
    private val peaProtein = food("cur_pea_protein", "Pea protein powder", 370.0, 77.8, 3.0, 6.0)
    private val lentils = food("cur_lentils_cooked", "Lentils, boiled", 116.0, 9.0, 20.1, 0.4)
    private val peanutButter = food("cur_peanut_butter", "Peanut butter, smooth", 588.0, 22.0, 20.0, 50.0)
    private val oil = food("usda_olive_oil", "Oil, olive", 884.0, 0.0, 0.0, 100.0)
    private val chicken = food("usda_chicken", "Chicken breast, roasted", 165.0, 31.0, 0.0, 3.6, DietClass.OMNIVORE)
    private val greekYogurt = food("usda_greek", "Yogurt, Greek, nonfat", 61.0, 10.3, 3.6, 0.4, DietClass.VEGETARIAN)
    private val rice = food("usda_rice", "Rice, white, cooked", 130.0, 2.7, 28.2, 0.3)
    private val banana = food("usda_banana", "Banana", 89.0, 1.1, 22.8, 0.3)
    private val almonds = food("usda_almonds", "Almonds", 579.0, 21.2, 21.6, 49.9)
    private val avocado = food("usda_avocado", "Avocado", 160.0, 2.0, 8.5, 14.7)

    private val catalog =
        listOf(
            tofu,
            smokedTofu,
            silkenTofu,
            seitan,
            peaProtein,
            lentils,
            peanutButter,
            oil,
            chicken,
            greekYogurt,
            rice,
            banana,
            almonds,
            avocado,
        )

    private fun suggest(
        summary: DaySummary,
        focus: MacroFocus = MacroFocus.PROTEIN,
        diet: DietaryProfile = DietaryProfile.VEGAN,
        presets: List<Preset> = emptyList(),
        memories: List<FoodMemory> = emptyList(),
        foods: List<FoodCandidate> = catalog,
        diets: Map<String, DietClass> = knownDiets,
        limit: Int = MacroCloser.DEFAULT_LIMIT,
    ) = MacroCloser.suggest(summary, focus, diet, presets, memories, foods, diets, italian = false, limit = limit)

    /** What the nutrition core would say of the keys the user's own foods use here. */
    private val knownDiets =
        catalog.associate { it.id to it.dietClass } + mapOf("cur_tempeh" to DietClass.PLANT, "usda_tuna" to DietClass.PESCATARIAN)

    private fun grams(suggestion: CloserSuggestion) = (suggestion.portion as CloserPortion.Grams).grams

    @Test
    fun `a vegan with protein left and few kcal gets dense plant protein that fits`() {
        val summary = day(kcalLeft = 300, protein = 40)

        val result = suggest(summary)

        assertThat(result).isNotEmpty()
        assertThat(result.map { it.items.single().foodKey }).containsNoneOf("usda_chicken", "usda_greek", "usda_olive_oil")
        assertThat(
            result
                .first()
                .items
                .single()
                .foodKey,
        ).isAnyOf("cur_seitan", "cur_pea_protein")
        result.forEach { assertThat(it.totals.kcal).isAtMost(300) }
        assertThat(result.first().totals.protein).isAtLeast(20)
    }

    @Test
    fun `the user's usuals and foods rank above the database`() {
        val shake =
            Preset(
                id = 7,
                name = "Shake proteico",
                items =
                    listOf(
                        MealItem(
                            1,
                            "cur_pea_protein",
                            "Pea protein",
                            30.0,
                            peaProtein.per100g,
                            WeightState.AS_SERVED,
                            NutritionSource.CURATED,
                        ),
                    ),
            )
        val tempeh =
            FoodMemory(
                canonicalKey = "cur_tempeh",
                preferredName = "Tempeh",
                typicalGrams = 100.0,
                weightState = WeightState.AS_SERVED,
                foodDbId = "cur_tempeh",
                per100g = Nutrients(192.0, 20.3, 7.6, 10.8),
                correctionCount = 3,
                updatedMs = 0,
            )

        val result = suggest(day(kcalLeft = 600, protein = 50), presets = listOf(shake), memories = listOf(tempeh))

        assertThat(result.take(2).map { it.source::class }).containsExactly(
            CloserSource.PersonalPreset::class,
            CloserSource.PersonalFood::class,
        )
        assertThat(result[1].items.single().source).isEqualTo(NutritionSource.PRESET)
        // The usual already brings pea protein: the database's own row does not repeat it.
        assertThat(result.map { it.title }).doesNotContain("Pea protein powder")
    }

    @Test
    fun `the diet filters the catalog and the user's own foods strictly, unknown ones left out`() {
        val tuna =
            FoodMemory("usda_tuna", "Tuna", 80.0, WeightState.AS_SERVED, "usda_tuna", Nutrients(90.0, 19.0, 0.0, 0.9), 2, 0)
        val mystery =
            FoodMemory("ai_bar", "Protein bar", 60.0, WeightState.AS_SERVED, null, Nutrients(350.0, 30.0, 35.0, 9.0), 2, 0)
        val tunaBowl =
            Preset(
                id = 5,
                name = "Poke bowl",
                items =
                    listOf(
                        MealItem(1, "cur_lentils_cooked", "Lentils", 150.0, lentils.per100g, WeightState.COOKED, NutritionSource.CURATED),
                        MealItem(2, "usda_tuna", "Tuna", 80.0, tuna.per100g, WeightState.AS_SERVED, NutritionSource.CURATED),
                    ),
            )
        val vegetarian =
            suggest(
                day(kcalLeft = 800, protein = 60),
                diet = DietaryProfile.VEGETARIAN,
                presets = listOf(tunaBowl),
                memories = listOf(tuna, mystery),
                limit = 10,
            )

        assertThat(vegetarian.map { it.title }).contains("Yogurt, Greek, nonfat")
        assertThat(vegetarian.map { it.title }).containsNoneOf("Chicken breast, roasted", "Tuna", "Poke bowl", "Protein bar")

        val pescatarian =
            suggest(
                day(kcalLeft = 800, protein = 60),
                diet = DietaryProfile.PESCATARIAN,
                presets = listOf(tunaBowl),
                memories = listOf(tuna),
                limit = 10,
            )
        assertThat(pescatarian.map { it.title }).containsAtLeast("Tuna", "Poke bowl")

        val omnivore = suggest(day(kcalLeft = 800, protein = 60), diet = DietaryProfile.OMNIVORE, limit = 10)
        assertThat(omnivore.map { it.title }).contains("Chicken breast, roasted")
    }

    @Test
    fun `nothing is suggested once the kcal are spent or the macro is met`() {
        assertThat(suggest(day(kcalLeft = 40, protein = 30))).isEmpty()
        assertThat(suggest(day(kcalLeft = -120, protein = 30))).isEmpty()
        assertThat(suggest(day(kcalLeft = 400, protein = 0))).isEmpty()
    }

    @Test
    fun `carbs and fat focus pick foods dense in that macro, never pure fat`() {
        val carbs = suggest(day(kcalLeft = 400, carbs = 60), focus = MacroFocus.CARBS)
        assertThat(carbs.first().title).isAnyOf("Banana", "Rice, white, cooked")
        assertThat(carbs.map { it.title }).doesNotContain("Seitan, wheat protein")

        val fat = suggest(day(kcalLeft = 300, fat = 20), focus = MacroFocus.FAT)
        assertThat(fat.map { it.title }).containsAtLeast("Almonds", "Avocado")
        assertThat(fat.map { it.title }).doesNotContain("Oil, olive")
        fat.forEach { assertThat(it.totals.kcal).isAtMost(300) }
    }

    @Test
    fun `three kinds of tofu make one suggestion`() {
        val result = suggest(day(kcalLeft = 900, protein = 80), limit = 10)

        assertThat(result.count { it.title.startsWith("Tofu") }).isEqualTo(1)
    }

    @Test
    fun `portions are realistic, weighable and bounded`() {
        val result = suggest(day(kcalLeft = 1500, protein = 120), limit = 10)

        result.forEach { suggestion ->
            val g = grams(suggestion)
            assertThat(g).isAtLeast(20)
            if (g <= 50) assertThat(g % 5).isEqualTo(0) else assertThat(g % 10).isEqualTo(0)
        }
        // A dense powder stays a scoop, never a bowl.
        assertThat(grams(result.first { it.title == "Pea protein powder" })).isAtMost(40)
        assertThat(result.map { it.title }).doesNotContain("Peanut butter, smooth")
    }

    @Test
    fun `a portion closes the gap rather than overshooting it`() {
        val result = suggest(day(kcalLeft = 1000, protein = 10), foods = listOf(seitan))

        // 10 g of protein is about 40 g of seitan.
        assertThat(grams(result.single())).isEqualTo(40)
    }

    @Test
    fun `a usual that is not a real source of the macro is left out despite the boost`() {
        val bread = Nutrients(260.0, 9.0, 50.0, 3.0)
        val toast =
            Preset(
                id = 4,
                name = "Bread and jam",
                items = listOf(MealItem(1, "bread", "Bread", 80.0, bread, WeightState.AS_SERVED, NutritionSource.USDA)),
            )

        val result = suggest(day(kcalLeft = 600, protein = 40), presets = listOf(toast))

        assertThat(result.map { it.title }).doesNotContain("Bread and jam")
    }

    @Test
    fun `a usual too big for the kcal left is offered as half`() {
        val bowl =
            Preset(
                id = 3,
                name = "Lentil bowl",
                items =
                    listOf(
                        MealItem(1, "cur_lentils_cooked", "Lentils", 400.0, lentils.per100g, WeightState.COOKED, NutritionSource.CURATED),
                    ),
            )

        val result = suggest(day(kcalLeft = 300, protein = 30), presets = listOf(bowl), foods = emptyList())

        assertThat(result.single().portion).isEqualTo(CloserPortion.Serving(0.5))
        assertThat(
            result
                .single()
                .items
                .single()
                .grams,
        ).isEqualTo(200.0)
    }

    @Test
    fun `nutrients beyond the macros travel with the suggestion`() {
        val result = suggest(day(kcalLeft = 300, protein = 25), foods = listOf(tofu))

        val item = result.single().items.single()
        assertThat(item.micronutrientsPer100g).isEqualTo(tofuIron)
        assertThat(item.micronutrients[Nutrient.IRON]).isWithin(1e-9).of(2.7 * item.grams / 100)
    }

    @Test
    fun `the default focus is the macro furthest from its target, protein when close`() {
        assertThat(MacroCloser.defaultFocus(day(kcalLeft = 500, protein = 40, carbs = 20, fat = 5))).isEqualTo(MacroFocus.PROTEIN)
        assertThat(MacroCloser.defaultFocus(day(kcalLeft = 500, protein = 10, carbs = 120, fat = 5))).isEqualTo(MacroFocus.CARBS)
        assertThat(MacroCloser.defaultFocus(day(kcalLeft = 500, protein = 10, carbs = 20, fat = 50))).isEqualTo(MacroFocus.FAT)
        // 28 % of protein against 30 % of carbs: protein wins the near tie.
        assertThat(MacroCloser.defaultFocus(day(kcalLeft = 500, protein = 40, carbs = 60, fat = 0))).isEqualTo(MacroFocus.PROTEIN)
        // Protein met and 15 g of carbs open: the near tie never picks a macro with nothing left.
        assertThat(MacroCloser.defaultFocus(day(kcalLeft = 500, protein = 0, carbs = 15, fat = 0))).isEqualTo(MacroFocus.CARBS)
    }

    @Test
    fun `a half usual whose rounded grams pass the kcal left is left out`() {
        val spoon =
            Preset(
                id = 4,
                name = "Peanut butter spoon",
                items =
                    listOf(
                        MealItem(
                            1,
                            "cur_peanut_butter",
                            "Peanut butter",
                            21.0,
                            peanutButter.per100g,
                            WeightState.AS_SERVED,
                            NutritionSource.CURATED,
                        ),
                    ),
            )

        val result = suggest(day(kcalLeft = 62, fat = 20), focus = MacroFocus.FAT, presets = listOf(spoon), foods = emptyList())

        assertThat(result.flatMap { it.items }.sumOf { it.grams / 100 * it.per100g.kcal }).isAtMost(62.0)
    }

    @Test
    fun `the same day always gets the same list`() {
        val summary = day(kcalLeft = 500, protein = 45)

        assertThat(suggest(summary)).isEqualTo(suggest(summary))
    }
}
