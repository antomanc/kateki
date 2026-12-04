package dev.antomanc.kateki.core.ai.agent

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.ai.llm.ToolCall
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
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
        )
    private val oil =
        pastaRaw.copy(
            id = "usda_171413",
            nameEn = "Olive oil",
            nameIt = "Olio EVO",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(884.0, 0.0, 0.0, 100.0),
            yieldFactor = null,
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

    private fun toolTurn(vararg queries: String) =
        LlmTurn(
            "",
            listOf(
                ToolCall(
                    "c1",
                    MealTools.SEARCH_DB,
                    buildJsonObject {
                        putJsonArray("queries") { queries.forEach { add(JsonPrimitive(it)) } }
                        put("weight_state_hint", "ANY")
                    },
                ),
            ),
            StopReason.TOOL_CALLS,
            JsonArray(emptyList()),
        )

    private fun engine(llm: LlmClient) = AgentMealEstimationEngine(llm, foods, personal, SequentialIds(100), Language.IT, photos = { null })

    private val vegan = DietPreferences(DietaryProfile.VEGAN)

    private val pastaAnswer =
        """
        {"meal_title":"Pasta all'olio","items":[
          {"name":"Pasta di semola","ref":"db:usda_169736","weight_state":"COOKED","portion_reasoning":"one plate","grams":200,
           "per_100g":{"kcal":999,"protein":0,"carbs":0,"fat":0},"is_added_fat":false},
          {"name":"Olio EVO","ref":"db:usda_171413","weight_state":"AS_SERVED","portion_reasoning":"glossy","grams":10,
           "per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0},"is_added_fat":true}
        ],"clarification":{"question":"","options":[]}}
        """.trimIndent()

    @Test
    fun `two turns ground every item in the database, converting raw values to cooked grams`() =
        runTest {
            val llm = ScriptedLlm(toolTurn("pasta", "olive oil"), answer(pastaAnswer))

            val estimate = engine(llm).estimate(MealInput("pasta all'olio"), vegan)

            val (pasta, oilItem) = estimate.items
            // 100 g cooked come from 40 g raw: 371 * 0.4 = 148.4 kcal, whatever the model wrote.
            assertThat(pasta.per100g.kcal).isWithin(0.01).of(148.4)
            assertThat(pasta.weightState).isEqualTo(WeightState.COOKED)
            assertThat(pasta.source).isEqualTo(NutritionSource.USDA)
            assertThat(pasta.foodKey).isEqualTo("usda_169736")
            assertThat(oilItem.per100g).isEqualTo(oil.per100g)
            assertThat(oilItem.isAddedFat).isTrue()
            assertThat(estimate.title).isEqualTo("Pasta all'olio")

            val second = llm.requests[1]
            assertThat(second.toolsEnabled).isFalse()
            val results = second.conversation.last() as LlmMessage.ToolResults
            assertThat(results.results.single().content).contains(""""ref":"db:usda_169736"""")
            assertThat(llm.requests[0].system).contains("mem:soy_drink")
        }

    @Test
    fun `a first turn that already answers ends the loop`() =
        runTest {
            val llm = ScriptedLlm(answer(pastaAnswer))
            engine(llm).estimate(MealInput("pasta"), vegan)
            assertThat(llm.requests).hasSize(1)
        }

    @Test
    fun `an item without a ref is an AI estimate with Atwater-checked kcal`() =
        runTest {
            val json =
                """{"meal_title":"Torta","items":[{"name":"Torta della nonna","ref":"","weight_state":"AS_SERVED","portion_reasoning":"slice",
                "grams":120,"per_100g":{"kcal":900,"protein":5,"carbs":50,"fat":15},"is_added_fat":false}],"clarification":{"question":"","options":[]}}"""
            val item = engine(ScriptedLlm(answer(json))).estimate(MealInput("torta"), vegan).items.single()

            assertThat(item.source).isEqualTo(NutritionSource.AI_ESTIMATE)
            assertThat(item.per100g.kcal).isEqualTo(4 * 5.0 + 4 * 50.0 + 9 * 15.0)
            assertThat(item.foodKey).isEqualTo("ai:torta_della_nonna")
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
    fun `clarification options become full item lists and the diet drops what it rules out`() =
        runTest {
            val json =
                """{"meal_title":"Pasta","items":[{"name":"Olio EVO","ref":"db:usda_171413","weight_state":"AS_SERVED","portion_reasoning":"",
                "grams":10,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0},"is_added_fat":true}],
                "clarification":{"question":"Quanto olio?","options":[
                  {"label":"Poco","is_current":true,"item_index":0,"name":"Olio EVO","ref":"db:usda_171413","weight_state":"AS_SERVED","grams":10,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0}},
                  {"label":"Tanto","is_current":false,"item_index":0,"name":"Olio EVO","ref":"db:usda_171413","weight_state":"AS_SERVED","grams":30,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0}},
                  {"label":"Parmigiano","is_current":false,"item_index":0,"name":"Parmigiano","ref":"db:usda_170848","weight_state":"AS_SERVED","grams":40,"per_100g":{"kcal":0,"protein":0,"carbs":0,"fat":0}}
                ]}}"""

            val clarification = engine(ScriptedLlm(answer(json))).estimate(MealInput("pasta"), vegan).clarification!!

            assertThat(clarification.options.map { it.label }).containsExactly("Poco", "Tanto").inOrder()
            assertThat(
                clarification.options[1]
                    .items
                    .single()
                    .grams,
            ).isEqualTo(30.0)
            assertThat(clarification.options[0].isCurrent).isTrue()
        }

    @Test
    fun `a refinement keeps untouched items by ref`() =
        runTest {
            val meal = Meal(1, LocalTime.NOON, "Pane", listOf(bread), MealStatus.READY)
            val json =
                """{"meal_title":"Pane","items":[{"name":"Pane","ref":"item:0","weight_state":"AS_SERVED","portion_reasoning":"",
                "grams":90,"per_100g":{"kcal":1,"protein":1,"carbs":1,"fat":1},"is_added_fat":false}],"clarification":{"question":"","options":[]}}"""

            val item = engine(ScriptedLlm(answer(json))).refine(meal, "90 g di pane", vegan).items.single()

            assertThat(item.per100g).isEqualTo(bread.per100g)
            assertThat(item.source).isEqualTo(NutritionSource.CURATED)
            assertThat(item.grams).isEqualTo(90.0)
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
