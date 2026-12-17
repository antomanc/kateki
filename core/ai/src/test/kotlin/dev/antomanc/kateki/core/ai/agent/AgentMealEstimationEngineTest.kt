package dev.antomanc.kateki.core.ai.agent

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.llm.Effort
import dev.antomanc.kateki.core.ai.llm.ImageInput
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalTime

class AgentMealEstimationEngineTest {
    private val pastaRaw =
        FoodCandidate(
            id = "usda_169736",
            nameEn = "Pasta, dry",
            nameIt = "Pasta di semola, cruda",
            category = "Grains",
            weightState = WeightState.RAW,
            per100g = Nutrients(371.0, 13.0, 75.0, 1.5),
            yieldFactor = 2.5,
            dietClass = DietClass.PLANT,
            source = NutritionSource.USDA,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.FIBER to 3.0)),
        )
    private val oil =
        pastaRaw.copy(
            id = "usda_171413",
            nameEn = "Olive oil",
            nameIt = "Olio EVO",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(884.0, 0.0, 0.0, 100.0),
            yieldFactor = null,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.VITAMIN_E to 14.4)),
        )
    private val parmesan =
        pastaRaw.copy(
            id = "usda_170848",
            nameEn = "Parmesan",
            nameIt = "Parmigiano",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(392.0, 36.0, 3.0, 26.0),
            yieldFactor = null,
            dietClass = DietClass.VEGETARIAN,
        )

    private val foods =
        object : FoodSearch {
            val all = listOf(pastaRaw, oil, parmesan)

            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ) = queries.associateWith { q ->
                all.filter { q.lowercase() in it.nameEn.lowercase() || q.lowercase() in it.nameIt!!.lowercase() }
            }

            override suspend fun find(id: String) = all.firstOrNull { it.id == id }
        }

    private val bread = MealItem(1, "bread", "Pane", 60.0, Nutrients(250.0, 9.0, 48.0, 2.0), WeightState.AS_SERVED, NutritionSource.CURATED)
    private val personal =
        object : PersonalFoods {
            override suspend fun memories(limit: Int) =
                listOf(FoodMemory("soy_drink", "Bevanda di soia", 220.0, WeightState.AS_SERVED, null, Nutrients(33.0, 3.3, 0.6, 1.8), 3, 0))

            override suspend fun presets() = listOf(Preset(9, "Pane e hummus", listOf(bread)))
        }

    private class ScriptedLlm(
        vararg turns: LlmTurn,
    ) : LlmClient {
        private val queue = ArrayDeque(turns.toList())
        val requests = mutableListOf<LlmRequest>()

        override suspend fun complete(request: LlmRequest): LlmTurn {
            requests += request
            return queue.removeFirst()
        }

        override suspend fun models() = emptyList<String>()
    }

    private fun answer(json: String) = LlmTurn(json, emptyList(), StopReason.DONE, JsonArray(emptyList()))

    private fun engine(llm: LlmClient) = AgentMealEstimationEngine(llm, foods, personal, SequentialIds(100), Language.IT, photos = { null })

    private val vegan = DietPreferences(DietaryProfile.VEGAN)

    private val pastaPlan =
        """
        {"meal_title":"Pasta all'olio","items":[
          {"name":"Pasta di semola","search":"pasta","brand":"","ref":"","weight_state":"COOKED","portion_reasoning":"one plate","grams":200,
           "per_100g":{"kcal":999,"protein":0,"carbs":0,"fat":0},"is_added_fat":false},
          {"name":"Olio EVO","search":"olive oil","brand":"","ref":"","weight_state":"AS_SERVED","portion_reasoning":"glossy","grams":10,
           "per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0},"is_added_fat":true}
        ],"clarification":{"question":"","options":[]}}
        """.trimIndent()

    private val oneItem =
        """{"meal_title":"Vino","items":[{"name":"Vino rosso","search":"wine red table","brand":"","ref":"",
        "weight_state":"AS_SERVED","portion_reasoning":"","grams":160,"per_100g":{"kcal":85,"protein":0.1,"carbs":2.6,"fat":0},
        "is_added_fat":false}],"clarification":{"question":"","options":[]}}"""

    private fun matches(vararg choices: Int) =
        answer(choices.mapIndexed { index, choice -> """{"index":$index,"choice":$choice}""" }.joinToString(",", """{"matches":[""", "]}"))

    @Test
    fun `the same food from different brands keeps both labels and distinct match choices`() =
        runTest {
            fun yogurt(brand: String) =
                """{"name":"Yogurt","search":"yogurt","brand":"$brand","weight_state":"AS_SERVED","grams":100}"""
            val plan = """{"items":[${yogurt("Alfa")},${yogurt("Beta")},${yogurt("Alfa")}]}"""
            val llm = ScriptedLlm(answer(plan), matches(0, 0))
            val estimator =
                AgentMealEstimationEngine(
                    llm,
                    foods,
                    personal,
                    SequentialIds(),
                    Language.IT,
                    photos = { null },
                    branded = { query ->
                        val carbs = if (query.startsWith("Alfa")) 5.0 else 15.0
                        listOf(oil.copy(id = query, source = NutritionSource.OFF, per100g = Nutrients(4 * carbs, 0.0, carbs, 0.0)))
                    },
                )
            val items = estimator.estimate(MealInput("yogurt Alfa e Beta"), vegan).items
            assertThat(items.map { it.per100g.kcal }).containsExactly(20.0, 60.0, 20.0).inOrder()
            val prompt =
                (
                    llm.requests
                        .last()
                        .conversation
                        .single() as LlmMessage.User
                ).text
            assertThat(prompt).contains(""""brand":"Beta"""")
        }

    @Test
    fun `a guessed ref still uses the match after a lookup registers it`() =
        runTest {
            val guessed = pastaPlan.replaceFirst(""""ref":""""", """"ref":"db:usda_169736"""")
            val llm = ScriptedLlm(answer(guessed), matches(0, -1))
            val estimate = engine(llm).estimate(MealInput("pasta"), vegan)
            assertThat(estimate.items.first().source).isEqualTo(NutritionSource.USDA)
        }

    @Test
    fun `missing nutrition without a verified row is not a zero calorie meal`() {
        val plan = """{"items":[{"name":"Budino","grams":150,"per_100g":{"kcal":130}}]}"""
        val llm = ScriptedLlm(answer(plan))
        assertThrows(EstimationException::class.java) {
            runBlocking { engine(llm).estimate(MealInput("budino"), vegan) }
        }
    }

    @Test
    fun `a partial answer cannot silently drop a food or log a missing weight as zero`() {
        for (invalid in listOf("null", """{"name":"Pane"}""", """{"name":"Pane","grams":-2}""")) {
            val plan = """{"items":[{"name":"Pasta","grams":100},$invalid]}"""
            val llm = ScriptedLlm(answer(plan), matches(0))
            assertThrows(EstimationException::class.java) {
                runBlocking { engine(llm).estimate(MealInput("pasta e pane"), vegan) }
            }
        }
    }

    @Test
    fun `the meal is read, every item is looked up, and the second call picks database rows`() =
        runTest {
            val llm = ScriptedLlm(answer(pastaPlan), matches(0, 0))

            val estimate = engine(llm).estimate(MealInput("pasta all'olio"), vegan)

            val (pasta, oilItem) = estimate.items
            // 100 g cooked come from 40 g raw: 371 * 0.4 = 148.4 kcal, whatever the model wrote.
            assertThat(pasta.per100g.kcal).isWithin(0.01).of(148.4)
            assertThat(pasta.weightState).isEqualTo(WeightState.COOKED)
            assertThat(pasta.source).isEqualTo(NutritionSource.USDA)
            assertThat(pasta.foodKey).isEqualTo("usda_169736")
            assertThat(oilItem.per100g).isEqualTo(oil.per100g)
            // Nutrients follow the row and its state like the macros: 3 g fibre dry, 1.2 g cooked.
            assertThat(pasta.micronutrientsPer100g[Nutrient.FIBER]!!).isWithin(1e-9).of(1.2)
            assertThat(oilItem.micronutrientsPer100g).isEqualTo(oil.micronutrientsPer100g)
            assertThat(oilItem.isAddedFat).isTrue()
            assertThat(estimate.title).isEqualTo("Pasta all'olio")

            val (read, match) = llm.requests
            assertThat(read.tools).isEmpty()
            assertThat(read.outputSchema).isEqualTo(PlanSchema.schema)
            assertThat(read.system).contains("mem:soy_drink")
            assertThat(read.system).doesNotContain("usual_grams")
            assertThat(match.tools).isEmpty()
            assertThat(match.outputSchema).isEqualTo(MatchSchema.schema)
            assertThat(match.effort).isEqualTo(Effort.LOW)
            assertThat(read.effort).isEqualTo(Effort.LOW)
            val candidates = (match.conversation.single() as LlmMessage.User)
            assertThat(candidates.image).isNull()
            assertThat(candidates.text).contains(""""choice":0""")
            assertThat(candidates.text).doesNotContain(""""ref":""")
            // The model picks rows by name and macros; nutrients never enter a prompt.
            assertThat(candidates.text).doesNotContain("fiber")
        }

    @Test
    fun `rows close to the model's energy estimate join the best text matches`() =
        runTest {
            val drinks =
                (1..8).map { n ->
                    oil.copy(
                        id = "usda_drink$n",
                        nameEn = "Milk, chocolate, drink $n",
                        nameIt = null,
                        per100g = Nutrients(60.0 + n, 3.0, 10.0, 1.0),
                    )
                }
            val candy =
                oil.copy(
                    id = "usda_candy",
                    nameEn = "Candies, milk chocolate",
                    nameIt = null,
                    per100g = Nutrients(535.0, 7.6, 59.0, 29.7),
                )
            val cooked = candy.copy(id = "usda_cooked", weightState = WeightState.COOKED)
            val pool = drinks + cooked + candy
            val chocolate =
                object : FoodSearch {
                    override suspend fun search(
                        queries: List<String>,
                        diet: DietaryProfile,
                        weightStateHint: WeightState?,
                        limit: Int,
                    ) = queries.associateWith { pool.take(limit) }

                    override suspend fun find(id: String) = pool.firstOrNull { it.id == id }
                }
            val json =
                """{"meal_title":"Cioccolato","items":[{"name":"Milk chocolate","search":"chocolate milk","brand":"","ref":"",
                "weight_state":"AS_SERVED","portion_reasoning":"","grams":10,"per_100g":{"kcal":535,"protein":7.6,"carbs":59,"fat":29.7},
                "is_added_fat":false}],"clarification":{"question":"","options":[]}}"""
            val llm = ScriptedLlm(answer(json), matches(6))
            val engine = AgentMealEstimationEngine(llm, chocolate, personal, SequentialIds(100), Language.IT, photos = { null })

            val item = engine.estimate(MealInput("cioccolato al latte"), vegan).items.single()

            val candidates = (llm.requests[1].conversation.single() as LlmMessage.User).text
            assertThat(candidates).contains("drink 6")
            assertThat(candidates).doesNotContain("drink 7")
            // The cooked twin is as close in energy, but not in the item's state.
            assertThat(candidates.split("Candies, milk chocolate")).hasSize(2)
            assertThat(item.foodKey).isEqualTo("usda_candy")
            assertThat(item.per100g).isEqualTo(candy.per100g)
        }

    @Test
    fun `a choice that is out of bounds or negative is dropped`() =
        runTest {
            val llm = ScriptedLlm(answer(pastaPlan), matches(-1, 99))

            val (pasta, oilItem) = engine(llm).estimate(MealInput("pasta all'olio"), vegan).items

            assertThat(pasta.source).isEqualTo(NutritionSource.AI_ESTIMATE)
            assertThat(oilItem.source).isEqualTo(NutritionSource.AI_ESTIMATE)
        }

    @Test
    fun `items tied to a personal food skip the lookup, and nothing to match skips the second call`() =
        runTest {
            val plan =
                """{"meal_title":"Latte","items":[{"name":"Bevanda di soia","search":"soy drink","brand":"","ref":"mem:soy_drink",
                "weight_state":"AS_SERVED","portion_reasoning":"usual","grams":220,"per_100g":{"kcal":1,"protein":1,"carbs":1,"fat":1},
                "is_added_fat":false}],"clarification":{"question":"","options":[]}}"""
            val llm = ScriptedLlm(answer(plan))

            val item = engine(llm).estimate(MealInput("il mio latte"), vegan).items.single()

            assertThat(llm.requests).hasSize(1)
            assertThat(item.source).isEqualTo(NutritionSource.PRESET)
            assertThat(item.per100g.kcal).isEqualTo(33.0)
        }

    @Test
    fun `an item no row matches is an AI estimate with Atwater-checked kcal`() =
        runTest {
            val json =
                """{"meal_title":"Torta","items":[{"name":"Torta della nonna","search":"custard tart","brand":"","ref":"",
                "weight_state":"AS_SERVED","portion_reasoning":"slice","grams":120,"per_100g":{"kcal":900,"protein":5,"carbs":50,"fat":15},
                "is_added_fat":false}],"clarification":{"question":"","options":[]}}"""
            val llm = ScriptedLlm(answer(json))
            val item = engine(llm).estimate(MealInput("torta"), vegan).items.single()

            assertThat(llm.requests).hasSize(1)
            assertThat(item.source).isEqualTo(NutritionSource.AI_ESTIMATE)
            assertThat(item.per100g.kcal).isEqualTo(4 * 5.0 + 4 * 50.0 + 9 * 15.0)
            assertThat(item.foodKey).isEqualTo("ai:torta_della_nonna")
        }

    @Test
    fun `values written for the whole portion are scaled back to 100 g`() =
        runTest {
            val json =
                """{"meal_title":"Pasta","items":[{"name":"Pasta al pomodoro","search":"grandma special dish","brand":"","ref":"",
                "weight_state":"COOKED","portion_reasoning":"","grams":300,"per_100g":{"kcal":480,"protein":15,"carbs":90,"fat":6},
                "is_added_fat":false}],"clarification":{"question":"","options":[]}}"""
            val item = engine(ScriptedLlm(answer(json), matches(-1))).estimate(MealInput("pasta"), vegan).items.single()

            assertThat(item.grams).isEqualTo(300.0)
            assertThat(item.per100g.protein).isWithin(1e-9).of(5.0)
            assertThat(item.per100g.carbs).isWithin(1e-9).of(30.0)
            assertThat(item.per100g.fat).isWithin(1e-9).of(2.0)
            assertThat(item.per100g.kcal).isWithin(1e-9).of(160.0)
        }

    @Test
    fun `an item with impossible values fails the meal instead of vanishing from it`() =
        runTest {
            val json =
                """{"meal_title":"Pane","items":[{"name":"Pane","search":"grandma special loaf","brand":"","ref":"",
                "weight_state":"AS_SERVED","portion_reasoning":"","grams":80,"per_100g":{"kcal":1200,"protein":40,"carbs":90,"fat":10},
                "is_added_fat":false}],"clarification":{"question":"","options":[]}}"""

            assertThrows(EstimationException::class.java) {
                runBlocking { engine(ScriptedLlm(answer(json), matches(-1))).estimate(MealInput("pane"), vegan) }
            }
        }

    @Test
    fun `a clarification whose current option has impossible values is dropped`() =
        runTest {
            fun item(
                name: String,
                values: String,
            ) = """"name":"$name","search":"grandma special $name","brand":"","ref":"","weight_state":"AS_SERVED",
                "portion_reasoning":"","grams":50,"per_100g":$values,"is_added_fat":false"""
            val good = """{"kcal":300,"protein":10,"carbs":40,"fat":10}"""
            val broken = """{"kcal":300,"protein":60,"carbs":60,"fat":10}"""
            val json =
                """{"meal_title":"Torta","items":[{${item("torta", good)}}],"clarification":{"question":"Quale torta?","options":[
                {"label":"Torta","is_current":true,"item_index":0,${item("torta", broken)}},
                {"label":"Crostata","is_current":false,"item_index":0,${item("crostata", good)}},
                {"label":"Sacher","is_current":false,"item_index":0,${item("sacher", """{"kcal":450,"protein":6,"carbs":50,"fat":25}""")}}
                ]}}"""

            val estimate = engine(ScriptedLlm(answer(json))).estimate(MealInput("torta"), vegan)

            assertThat(estimate.items).hasSize(1)
            assertThat(estimate.clarification).isNull()
        }

    @Test
    fun `an optional spoon can be added or removed without a zero gram row`() =
        runTest {
            for (included in listOf(false, true)) {
                val main = pastaPlan.substringBefore("],\"clarification")
                val items = if (included) main else main.substringBefore("""{"name":"Olio""").trimEnd().removeSuffix(",")

                fun option(grams: Int) = """{"label":"$grams g","is_current":${included == (grams > 0)},"item_index":1,
                "name":"Olio EVO","search":"olive oil","ref":"","weight_state":"AS_SERVED","grams":$grams,"is_added_fat":true,
                "per_100g":{"kcal":884,"protein":0,"carbs":0,"fat":100}}"""
                val plan = """$items],"clarification":{"question":"Olio?","options":[${option(0)},${option(10)}]}}"""
                val llm = ScriptedLlm(answer(plan), matches(0, 0))
                val estimate = engine(llm).estimate(MealInput("pasta"), vegan)
                val options = checkNotNull(estimate.clarification).options
                assertThat(estimate.items).hasSize(if (included) 2 else 1)
                assertThat(options.first().items).containsExactly(estimate.items.first())
                assertThat(
                    options
                        .last()
                        .items
                        .last()
                        .isAddedFat,
                ).isTrue()
                assertThat(
                    options
                        .last()
                        .items
                        .last()
                        .grams,
                ).isEqualTo(10.0)
            }
        }

    @Test
    fun `a saved meal typed by name costs no call`() =
        runTest {
            val llm = ScriptedLlm()
            val estimate = engine(llm).estimate(MealInput("pane e HUMMUS "), vegan)

            assertThat(llm.requests).isEmpty()
            assertThat(estimate.items.single().copy(id = bread.id)).isEqualTo(bread)
        }

    @Test
    fun `clarification options are matched with the items and the diet drops what it rules out`() =
        runTest {
            val json =
                """{"meal_title":"Pasta","items":[{"name":"Olio EVO","search":"olive oil","brand":"","ref":"","weight_state":"AS_SERVED",
                "portion_reasoning":"","grams":10,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0},"is_added_fat":true}],
                "clarification":{"question":"Quanto olio?","options":[
                  {"label":"Poco","is_current":true,"item_index":0,"name":"Olio EVO","search":"olive oil","ref":"","weight_state":"AS_SERVED","grams":10,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0}},
                  {"label":"Tanto","is_current":false,"item_index":0,"name":"Olio EVO","search":"olive oil","ref":"","weight_state":"AS_SERVED","grams":30,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0}},
                  {"label":"Parmigiano","is_current":false,"item_index":0,"name":"Parmigiano","search":"parmesan","ref":"","weight_state":"AS_SERVED","grams":40,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0}}
                ]}}"""
            val llm = ScriptedLlm(answer(json), matches(0, 0))

            val clarification = engine(llm).estimate(MealInput("pasta"), vegan).clarification!!

            // The oil options ask for the same food as the item: one match serves all three.
            assertThat((llm.requests[1].conversation.single() as LlmMessage.User).text).contains(""""index":1""")
            assertThat((llm.requests[1].conversation.single() as LlmMessage.User).text).doesNotContain(""""index":2""")
            assertThat(clarification.options.map { it.label }).containsExactly("Poco", "Tanto").inOrder()
            val tanto = clarification.options[1].items.single()
            assertThat(tanto.grams).isEqualTo(30.0)
            assertThat(tanto.source).isEqualTo(NutritionSource.USDA)
            assertThat(clarification.options[0].isCurrent).isTrue()
        }

    @Test
    fun `a refinement keeps untouched items by ref without a second call`() =
        runTest {
            val meal = Meal(1, LocalTime.NOON, "Pane", MealState.Ready(listOf(bread)))
            val json =
                """{"meal_title":"Pane","items":[{"name":"Pane","search":"bread","brand":"","ref":"item:0","weight_state":"AS_SERVED",
                "portion_reasoning":"","grams":90,"per_100g":{"kcal":1,"protein":1,"carbs":1,"fat":1},"is_added_fat":false}],
                "clarification":{"question":"","options":[]}}"""
            val llm = ScriptedLlm(answer(json))

            val item = engine(llm).refine(meal, "90 g di pane", vegan).items.single()

            assertThat(llm.requests).hasSize(1)
            assertThat(item.per100g).isEqualTo(bread.per100g)
            assertThat(item.source).isEqualTo(NutritionSource.CURATED)
            assertThat(item.grams).isEqualTo(90.0)
        }

    @Test
    fun `an unconvertible raw row with very different kcal is not applied to cooked grams`() =
        runTest {
            val dryRice =
                pastaRaw.copy(
                    id = "usda_dry_rice",
                    nameEn = "Yellow rice dry mix",
                    nameIt = null,
                    weightState = WeightState.RAW,
                    per100g = Nutrients(343.0, 7.0, 74.7, 1.8),
                    yieldFactor = null,
                )
            val riceSearch =
                object : FoodSearch {
                    override suspend fun search(
                        queries: List<String>,
                        diet: DietaryProfile,
                        weightStateHint: WeightState?,
                        limit: Int,
                    ) = queries.associateWith { listOf(dryRice) }

                    override suspend fun find(id: String) = dryRice.takeIf { it.id == id }
                }
            val plan =
                """{"meal_title":"Riso","items":[{"name":"Yellow rice","search":"rice yellow cooked","brand":"","ref":"",
                "weight_state":"COOKED","portion_reasoning":"","grams":120,
                "per_100g":{"kcal":140,"protein":3,"carbs":30,"fat":0.5},"is_added_fat":false}],
                "clarification":{"question":"","options":[]}}"""
            val llm = ScriptedLlm(answer(plan), matches(0))
            val est =
                AgentMealEstimationEngine(llm, riceSearch, personal, SequentialIds(1), Language.EN, photos = { null })
                    .estimate(MealInput("120g cooked yellow rice"), vegan)

            val item = est.items.single()
            assertThat(item.source).isEqualTo(NutritionSource.AI_ESTIMATE)
            assertThat(item.weightState).isEqualTo(WeightState.COOKED)
            assertThat(item.foodKey).isEqualTo("ai:yellow_rice")
            assertThat(item.per100g.kcal).isWithin(5.0).of(136.5)
        }

    @Test
    fun `two weighed foods cannot silently become one and the scale beats a guess in a different order`() =
        runTest {
            val llm = ScriptedLlm(answer(oneItem), answer(pastaPlan), matches(0, 0))
            val input = MealInput("6,5 g Olio EVO + Pasta di semola 175 g")
            val estimate = engine(llm).estimate(input, vegan)
            assertThat(llm.requests).hasSize(3)
            assertThat(estimate.items.map { it.grams }).containsExactly(175.0, 6.5).inOrder()
        }

    @Test
    fun `two weighed foods that twice lose one fail instead of logging a partial meal`() =
        runTest {
            val llm = ScriptedLlm(answer(oneItem), answer(oneItem))
            assertThrows(EstimationException::class.java) {
                runBlocking { engine(llm).estimate(MealInput("Vino rosso 100g + Pane 50g"), vegan) }
            }
            assertThat(llm.requests).hasSize(2)
        }

    @Test
    fun `a text answer completely unrelated to a long input is retried once`() =
        runTest {
            val hallucinated =
                """{"meal_title":"Salmon bowl","items":[{"name":"Salmon","search":"salmon","brand":"","ref":"",
                "weight_state":"COOKED","portion_reasoning":"","grams":200,
                "per_100g":{"kcal":200,"protein":20,"carbs":0,"fat":13},"is_added_fat":false}],
                "clarification":{"question":"","options":[]}}"""
            val llm = ScriptedLlm(answer(hallucinated), answer(pastaPlan), matches(0, 0))
            val est =
                engine(llm).estimate(
                    MealInput("100g pasta di semola, 10g olio extravergine, basilico, pomodori"),
                    vegan,
                )

            assertThat(llm.requests).hasSize(3)
            assertThat(est.items.map { it.name }).containsExactly("Pasta di semola", "Olio EVO")
        }

    @Test
    fun `a read that returns far fewer items than the weights the text states is retried once`() =
        runTest {
            val llm = ScriptedLlm(answer(oneItem), answer(pastaPlan), matches(0, 0))
            val text = "160g di vino rosso, 200 g di pasta, 10g di olio"

            val estimate = engine(llm).estimate(MealInput(text), vegan)

            assertThat(llm.requests).hasSize(3)
            assertThat(estimate.items.map { it.name }).containsExactly("Pasta di semola", "Olio EVO")
        }

    @Test
    fun `a meal still missing foods after the re-read fails instead of being saved short`() =
        runTest {
            // Weights as people write them: decimal commas, kg, "gr", a narrow no-break space.
            val text = "160g di vino rosso, 1,5 kg di anguria, 200gr di tofu, 30\u202Fg di pane, 160 ml di acqua"
            for (second in listOf(answer(oneItem), answer(pastaPlan))) {
                val llm = ScriptedLlm(answer(oneItem), second)

                assertThrows(EstimationException::class.java) {
                    runBlocking { engine(llm).estimate(MealInput(text), vegan) }
                }
                assertThat(llm.requests).hasSize(2)
            }
        }

    @Test
    fun `a photo is read by the main model and matched by the fast one`() =
        runTest {
            val llm = ScriptedLlm(answer(pastaPlan))
            val fast = ScriptedLlm(matches(0, 0))
            val engine =
                AgentMealEstimationEngine(
                    llm,
                    foods,
                    personal,
                    SequentialIds(100),
                    Language.IT,
                    photos = { ImageInput("image/webp", "AAAA") },
                    fastLlm = fast,
                )

            val estimate = engine.estimate(MealInput("", photoUri = "content://meal.webp"), vegan)

            assertThat(estimate.items).hasSize(2)
            assertThat(
                (
                    llm.requests
                        .single()
                        .conversation
                        .single() as LlmMessage.User
                ).image,
            ).isNotNull()
            assertThat(fast.requests.single().outputSchema).isEqualTo(MatchSchema.schema)
        }

    @Test
    fun `a photo that cannot be read with no words fails as unreadable without a call`() {
        val llm = ScriptedLlm()

        val error =
            assertThrows(EstimationException::class.java) {
                runBlocking { engine(llm).estimate(MealInput(" ", photoUri = "content://gone.webp"), vegan) }
            }

        assertThat(error.reason).isEqualTo(EstimationErrorReason.UNREADABLE)
        assertThat(llm.requests).isEmpty()
    }

    @Test
    fun `a refinement that leaves no food fails instead of emptying the meal`() {
        val meal = Meal(1, LocalTime.NOON, "Pane", MealState.Ready(listOf(bread)))
        val llm = ScriptedLlm(answer("""{"meal_title":"","items":[],"clarification":{"question":"","options":[]}}"""))

        val error =
            assertThrows(EstimationException::class.java) {
                runBlocking { engine(llm).refine(meal, "niente pane", vegan) }
            }

        assertThat(error.message).isEqualTo("No food recognised")
    }

    @Test
    fun `provider failures, refusals and non-meals end in an estimation error`() =
        runTest {
            val failing =
                object : LlmClient {
                    override suspend fun complete(request: LlmRequest): LlmTurn = throw LlmException(LlmException.Kind.NETWORK, "offline")

                    override suspend fun models() = emptyList<String>()
                }
            val refused = LlmTurn("", emptyList(), StopReason.REFUSED, JsonArray(emptyList()))
            val empty = answer("""{"meal_title":"","items":[],"clarification":{"question":"","options":[]}}""")

            for (llm in listOf(failing, ScriptedLlm(refused), ScriptedLlm(empty), ScriptedLlm(answer("sorry")))) {
                assertThrows(EstimationException::class.java) {
                    runBlocking { engine(llm).estimate(MealInput("x"), vegan) }
                }
            }
        }
}
