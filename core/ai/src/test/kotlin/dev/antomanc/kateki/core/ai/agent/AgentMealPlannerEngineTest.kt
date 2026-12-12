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
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.MealPlanTurn
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.PhaseContext
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TodayMealSummary
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentMealPlannerEngineTest {
    private val rice =
        FoodCandidate(
            id = "usda_rice",
            nameEn = "Rice, white, long-grain, raw",
            nameIt = "Riso bianco crudo",
            category = "Grains",
            weightState = WeightState.RAW,
            per100g = Nutrients(360.0, 7.0, 79.0, 0.6),
            yieldFactor = 3.0,
            dietClass = DietClass.PLANT,
            source = NutritionSource.USDA,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.FIBER to 1.3)),
        )
    private val oil =
        rice.copy(
            id = "usda_oil",
            nameEn = "Olive oil",
            nameIt = "Olio EVO",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(884.0, 0.0, 0.0, 100.0),
            yieldFactor = null,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.VITAMIN_E to 14.4)),
        )

    private val searches = mutableListOf<List<String>>()

    private val foods =
        object : FoodSearch {
            val all = listOf(rice, oil)

            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ): Map<String, List<FoodCandidate>> {
                searches += queries
                return queries.associateWith { q ->
                    all.filter { q.lowercase() in it.nameEn.lowercase() || q.lowercase() in it.nameIt!!.lowercase() }
                }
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

    private fun matches(vararg choices: Int) =
        answer(choices.mapIndexed { index, choice -> """{"index":$index,"choice":$choice}""" }.joinToString(",", """{"matches":[""", "]}"))

    private fun engine(
        main: LlmClient,
        fast: LlmClient,
        photos: PhotoReader = PhotoReader { null },
    ) = AgentMealPlannerEngine(main, foods, personal, SequentialIds(100), Language.IT, photos, fastLlm = fast)

    private val vegan = DietPreferences(DietaryProfile.VEGAN, "olio EVO")
    private val targets = Targets(kcal = 2000, protein = 120, carbs = 230, fat = 65)
    private val consumed = RoundedNutrients(1400, 85, 170, 45)
    private val summary = DaySummary(consumed, targets, remainingKcal = targets.kcal - consumed.kcal)

    private fun request(
        instruction: String = "riso con olio",
        target: MealPlanTarget = MealPlanTarget.Free,
        current: MealPlanProposal? = null,
        scanned: List<PlannedBarcodeProduct> = emptyList(),
        excluded: List<String> = emptyList(),
        history: List<MealPlanTurn> = emptyList(),
        photoUri: String? = null,
        phase: PhaseContext? = null,
    ) = MealPlanRequest(
        instruction = instruction,
        target = target,
        summary = summary,
        diet = vegan,
        photoUri = photoUri,
        todayMeals = listOf(TodayMealSummary("Colazione", RoundedNutrients(450, 20, 60, 12))),
        currentProposal = current,
        scannedProducts = scanned,
        excludedNames = excluded,
        history = history,
        phaseContext = phase,
    )

    private fun plan(
        vararg items: String,
        note: String = "Riso e un filo d'olio.",
    ) = answer("""{"meal_title":"Riso all'olio","items":[${items.joinToString(",")}],"note":"$note"}""")

    private fun item(
        name: String,
        search: String,
        grams: Int,
        ref: String = "",
        state: String = "RAW",
        per100g: String = """{"kcal":130,"protein":2.7,"carbs":28,"fat":0.3}""",
        addedFat: Boolean = false,
    ) = """{"name":"$name","search":"$search","brand":"","ref":"$ref","weight_state":"$state","grams":$grams,
        "per_100g":$per100g,"is_added_fat":$addedFat}"""

    private val riceItem = item("Riso", "rice", 100)
    private val oilItem =
        item(
            "Olio EVO",
            "olive oil",
            10,
            state = "AS_SERVED",
            per100g = """{"kcal":884,"protein":0,"carbs":0,"fat":100}""",
            addedFat = true,
        )

    private fun planned(
        id: Long,
        candidate: FoodCandidate,
        name: String,
        grams: Double,
        pinned: Boolean = false,
        addedFat: Boolean = false,
    ) = PlannedIngredient(
        MealItem(
            id,
            candidate.id,
            name,
            grams,
            candidate.per100g,
            candidate.weightState,
            candidate.source,
            addedFat,
            candidate.micronutrientsPer100g,
        ),
        pinned,
    )

    @Test
    fun `a fresh plan is grounded in the database, on the main model, with the day in the request`() =
        runTest {
            val main = ScriptedLlm(plan(riceItem, oilItem))
            val fast = ScriptedLlm(matches(0, 0))

            val proposal = engine(main, fast).plan(request())

            val (riceIt, oilIt) = proposal.items
            assertThat(riceIt.item.per100g).isEqualTo(rice.per100g)
            assertThat(riceIt.item.source).isEqualTo(NutritionSource.USDA)
            assertThat(riceIt.item.micronutrientsPer100g).isEqualTo(rice.micronutrientsPer100g)
            assertThat(riceIt.pinned).isFalse()
            assertThat(oilIt.item.isAddedFat).isTrue()
            assertThat(oilIt.item.per100g).isEqualTo(oil.per100g)
            assertThat(proposal.title).isEqualTo("Riso all'olio")
            assertThat(proposal.note).isEqualTo("Riso e un filo d'olio.")
            assertThat(proposal.totals).isEqualTo(RoundedNutrients(448, 7, 79, 11))

            val call = main.requests.single()
            assertThat(call.outputSchema).isEqualTo(MealPlanSchema.schema)
            assertThat(call.effort).isEqualTo(Effort.DEFAULT)
            assertThat(call.tools).isEmpty()
            assertThat(call.system).contains("vegan")
            assertThat(call.system).contains("olio EVO")
            assertThat(call.system).contains("mem:soy_drink")
            assertThat(call.system).contains(""""saved_meal":"Pane e hummus"""")
            val message = call.conversation.single() as LlmMessage.User
            assertThat(message.text).contains(""""remaining":{"kcal":600,"protein":35,"carbs":60,"fat":20}""")
            assertThat(message.text).contains(""""title":"Colazione"""")
            assertThat(message.text).contains("""{"mode":"FREE"}""")
            assertThat(message.text.trimEnd()).endsWith("riso con olio")
            // Matching runs on the fast model at low effort; no fine-tuning without a number to hit.
            assertThat(fast.requests.single().outputSchema).isEqualTo(MatchSchema.schema)
            assertThat(fast.requests.single().effort).isEqualTo(Effort.LOW)
        }

    @Test
    fun `the active phase adds one line of context after the day, and nothing without one`() =
        runTest {
            val cut = ScriptedLlm(plan(riceItem, oilItem))
            engine(cut, ScriptedLlm(matches(0, 0))).plan(request(phase = PhaseContext.CUT))
            val cutText =
                (
                    cut.requests
                        .single()
                        .conversation
                        .single() as LlmMessage.User
                ).text
            assertThat(cutText).contains("\nPhase: cut (calorie deficit). Favor satiety and volume")
            assertThat(cutText.indexOf("Phase: ")).isLessThan(cutText.indexOf("## Target"))

            val reload = ScriptedLlm(plan(riceItem, oilItem))
            engine(reload, ScriptedLlm(matches(0, 0))).plan(request(phase = PhaseContext.DIET_BREAK))
            assertThat(
                (
                    reload.requests
                        .single()
                        .conversation
                        .single() as LlmMessage.User
                ).text,
            ).contains("reload glycogen")

            val none = ScriptedLlm(plan(riceItem, oilItem))
            engine(none, ScriptedLlm(matches(0, 0))).plan(request())
            assertThat(
                (
                    none.requests
                        .single()
                        .conversation
                        .single() as LlmMessage.User
                ).text,
            ).doesNotContain("Phase:")
        }

    @Test
    fun `a scanned product doses against its label and grounds with no lookup`() =
        runTest {
            val label =
                MealItem(
                    7,
                    "off:8001234567890",
                    "Yogurt di soia",
                    125.0,
                    Nutrients(52.0, 4.1, 2.3, 2.6),
                    WeightState.AS_SERVED,
                    NutritionSource.OFF,
                    micronutrientsPer100g = Micronutrients(mapOf(Nutrient.CALCIUM to 120.0)),
                )
            val product = PlannedBarcodeProduct("8001234567890", label)
            val main =
                ScriptedLlm(
                    plan(
                        item(
                            "Yogurt di soia",
                            "soy yogurt",
                            250,
                            ref = "scan:0",
                            state = "AS_SERVED",
                            per100g = """{"kcal":52,"protein":4.1,"carbs":2.3,"fat":2.6}""",
                        ),
                    ),
                )
            val fast = ScriptedLlm()

            val proposal = engine(main, fast).plan(request(instruction = "", scanned = listOf(product)))

            val yogurt = proposal.items.single()
            assertThat(yogurt.item.grams).isEqualTo(250.0)
            assertThat(yogurt.item.per100g).isEqualTo(label.per100g)
            assertThat(yogurt.item.source).isEqualTo(NutritionSource.OFF)
            assertThat(yogurt.item.foodKey).isEqualTo("off:8001234567890")
            assertThat(yogurt.item.micronutrientsPer100g).isEqualTo(label.micronutrientsPer100g)
            assertThat(yogurt.item.id).isEqualTo(7)
            assertThat(yogurt.pinned).isFalse()
            assertThat(searches).isEmpty()
            assertThat(fast.requests).isEmpty()
            val message =
                (
                    main.requests
                        .single()
                        .conversation
                        .single() as LlmMessage.User
                ).text
            assertThat(message).contains(""""ref":"scan:0"""")
            assertThat(message).contains(""""barcode":"8001234567890"""")
            assertThat(message).contains(""""pack_grams":125""")
            assertThat(message).contains(""""per_100g":{"kcal":52.0,"protein":4.1,"carbs":2.3,"fat":2.6}""")
        }

    @Test
    fun `a refinement keeps pinned grams, restores a pinned item left out, and sends the session`() =
        runTest {
            val parmesan = oil.copy(id = "curated_yeast", nameEn = "Nutritional yeast", per100g = Nutrients(380.0, 50.0, 30.0, 5.0))
            val current =
                MealPlanProposal(
                    title = "Riso all'olio",
                    items =
                        listOf(
                            planned(1, rice, "Riso", 80.0, pinned = true),
                            planned(2, oil, "Olio EVO", 10.0, addedFat = true),
                            planned(3, parmesan, "Lievito alimentare", 10.0, pinned = true),
                            planned(4, parmesan.copy(id = "tofu"), "Tofu", 100.0, pinned = true),
                        ),
                    note = "",
                )
            val main =
                ScriptedLlm(
                    plan(
                        item("Riso", "rice", 120, ref = "item:0"),
                        item("Olio EVO", "olive oil", 5, ref = "item:1", state = "AS_SERVED", addedFat = true),
                        note = "Meno olio.",
                    ),
                )
            val fast = ScriptedLlm()

            val proposal =
                engine(main, fast).plan(
                    request(
                        instruction = "meno olio",
                        current = current,
                        excluded = listOf("Tofu", "Ceci"),
                        history = listOf(MealPlanTurn("riso con olio", hadPhoto = true, assistantNote = "Riso e un filo d'olio.")),
                    ),
                )

            assertThat(proposal.items.map { it.item.name }).containsExactly("Riso", "Olio EVO", "Lievito alimentare").inOrder()
            val (riceIt, oilIt, yeast) = proposal.items
            // The model asked for 120 g of a pinned item: it stays exactly as it was.
            assertThat(riceIt).isEqualTo(current.items[0])
            assertThat(oilIt.item.grams).isEqualTo(5.0)
            assertThat(oilIt.item.id).isEqualTo(2)
            assertThat(oilIt.pinned).isFalse()
            assertThat(yeast).isEqualTo(current.items[2])
            assertThat(proposal.note).isEqualTo("Meno olio.")
            assertThat(searches).isEmpty()
            assertThat(fast.requests).isEmpty()
            val message =
                (
                    main.requests
                        .single()
                        .conversation
                        .single() as LlmMessage.User
                ).text
            assertThat(message).contains(""""ref":"item:0","name":"Riso","weight_state":"RAW","grams":80""")
            assertThat(message).contains(""""pinned":true""")
            assertThat(message).contains("""["Tofu","Ceci"]""")
            assertThat(message).contains("""{"request":"riso con olio","with_photo":true,"your_note":"Riso e un filo d'olio."}""")
        }

    @Test
    fun `grounded totals off a custom target are dosed again on the fast model`() =
        runTest {
            val main = ScriptedLlm(plan(riceItem, oilItem))
            val fast =
                ScriptedLlm(
                    matches(0, 0),
                    answer("""{"items":[{"index":0,"grams":140}],"note":"Più riso per arrivare a 600 kcal."}"""),
                )

            val proposal = engine(main, fast).plan(request(target = MealPlanTarget.Custom(kcal = 600)))

            // 100 g of raw rice is 360 kcal, not the 130 the model dosed with: 448 kcal, 25 % short.
            assertThat(proposal.items.map { it.item.grams }).containsExactly(140.0, 10.0).inOrder()
            assertThat(proposal.items[0].item.per100g).isEqualTo(rice.per100g)
            assertThat(proposal.totals.kcal).isEqualTo(592)
            assertThat(proposal.note).isEqualTo("Più riso per arrivare a 600 kcal.")
            val recalibrate = fast.requests.last()
            assertThat(recalibrate.outputSchema).isEqualTo(RecalibrateSchema.schema)
            assertThat(recalibrate.effort).isEqualTo(Effort.LOW)
            val text = (recalibrate.conversation.single() as LlmMessage.User).text
            assertThat(text).contains(""""target":{"kcal":600}""")
            assertThat(text).contains(""""totals_now":{"kcal":448""")
            assertThat(text).contains(""""per_100g":{"kcal":360.0,"protein":7.0,"carbs":79.0,"fat":0.6}""")
        }

    @Test
    fun `fine-tuning never moves a pinned item or takes unusable grams`() =
        runTest {
            val current =
                MealPlanProposal(
                    "Riso all'olio",
                    listOf(planned(1, rice, "Riso", 100.0), planned(2, oil, "Olio EVO", 10.0, pinned = true, addedFat = true)),
                    "",
                )
            val main =
                ScriptedLlm(
                    plan(item("Riso", "rice", 100, ref = "item:0"), item("Olio EVO", "olive oil", 10, ref = "item:1", state = "AS_SERVED")),
                )
            val fast =
                ScriptedLlm(answer("""{"items":[{"index":0,"grams":140},{"index":1,"grams":30},{"index":5,"grams":10}],"note":""}"""))

            val proposal = engine(main, fast).plan(request(current = current, target = MealPlanTarget.Custom(kcal = 600)))

            assertThat(proposal.items.map { it.item.grams }).containsExactly(140.0, 10.0).inOrder()
            assertThat(proposal.items[1].pinned).isTrue()
            // An empty note keeps the plan's own.
            assertThat(proposal.note).isEqualTo("Riso e un filo d'olio.")
        }

    @Test
    fun `fine-tuning that lands further from the target is dropped`() =
        runTest {
            val main = ScriptedLlm(plan(riceItem, oilItem))
            val fast = ScriptedLlm(matches(0, 0), answer("""{"items":[{"index":1,"grams":80},{"index":0,"grams":-5}],"note":"x"}"""))

            val proposal = engine(main, fast).plan(request(target = MealPlanTarget.Custom(kcal = 600)))

            assertThat(proposal.items.map { it.item.grams }).containsExactly(100.0, 10.0).inOrder()
            assertThat(proposal.note).isEqualTo("Riso e un filo d'olio.")
        }

    @Test
    fun `no fine-tuning when the totals already sit on the target, or nothing is free to move`() =
        runTest {
            val within = ScriptedLlm(matches(0, 0))
            engine(ScriptedLlm(plan(riceItem, oilItem)), within).plan(request(target = MealPlanTarget.Custom(kcal = 470)))
            assertThat(within.requests).hasSize(1)

            val allPinned =
                MealPlanProposal("Riso", listOf(planned(1, rice, "Riso", 100.0, pinned = true)), "")
            val pinnedFast = ScriptedLlm()
            engine(ScriptedLlm(plan(item("Riso", "rice", 100, ref = "item:0"))), pinnedFast)
                .plan(request(current = allPinned, target = MealPlanTarget.Custom(kcal = 900)))
            assertThat(pinnedFast.requests).isEmpty()

            // The remaining day aims at 600 kcal, 35 g protein, 60 g carbs and 20 g fat.
            val remaining = ScriptedLlm(matches(0, 0), answer("""{"items":[],"note":""}"""))
            engine(ScriptedLlm(plan(riceItem, oilItem)), remaining).plan(request(target = MealPlanTarget.RemainingToday))
            assertThat(remaining.requests.last().outputSchema).isEqualTo(RecalibrateSchema.schema)
        }

    @Test
    fun `an item with impossible values fails the plan`() {
        val impossible = item("Barretta", "bar", 50, state = "AS_SERVED", per100g = """{"kcal":500,"protein":60,"carbs":50,"fat":10}""")
        val main = ScriptedLlm(plan(impossible))
        val fast = ScriptedLlm()

        assertThrows(EstimationException::class.java) { runBlocking { engine(main, fast).plan(request(instruction = "una barretta")) } }
    }

    @Test
    fun `a provider failure carries its reason`() {
        val failing =
            object : LlmClient {
                override suspend fun complete(request: LlmRequest): LlmTurn = throw LlmException(LlmException.Kind.RATE_LIMIT, "slow down")

                override suspend fun models() = emptyList<String>()
            }

        val error = assertThrows(EstimationException::class.java) { runBlocking { engine(failing, failing).plan(request()) } }

        assertThat(error.reason).isEqualTo(EstimationErrorReason.RATE_LIMIT)
    }

    @Test
    fun `a photo that cannot be read fails only when there is nothing else to plan from`() =
        runTest {
            val unread = ScriptedLlm()
            val error =
                runCatching { engine(unread, unread).plan(request(instruction = " ", photoUri = "file:///gone.webp")) }
                    .exceptionOrNull() as EstimationException
            assertThat(error.reason).isEqualTo(EstimationErrorReason.UNREADABLE)
            assertThat(unread.requests).isEmpty()

            val main = ScriptedLlm(plan(riceItem, oilItem))
            engine(main, ScriptedLlm(matches(0, 0))).plan(request(photoUri = "file:///gone.webp"))
            assertThat(
                (
                    main.requests
                        .single()
                        .conversation
                        .single() as LlmMessage.User
                ).image,
            ).isNull()
        }

    @Test
    fun `a readable photo goes to the main model with the request`() =
        runTest {
            val image = ImageInput("image/webp", "AAAA")
            val main = ScriptedLlm(plan(riceItem, oilItem))

            engine(main, ScriptedLlm(matches(0, 0)), photos = { image }).plan(request(instruction = "", photoUri = "file:///fridge.webp"))

            val message =
                main.requests
                    .single()
                    .conversation
                    .single() as LlmMessage.User
            assertThat(message.image).isSameInstanceAs(image)
            assertThat(message.text.trimEnd()).endsWith("(photo only)")
        }

    @Test
    fun `a pinned item rewritten without its ref still keeps its pinned grams and lock`() =
        runTest {
            val current =
                MealPlanProposal(
                    title = "Riso all'olio",
                    items =
                        listOf(
                            planned(1, rice, "Riso", 80.0, pinned = true),
                            planned(2, oil, "Olio EVO", 10.0, addedFat = true),
                        ),
                    note = "",
                )
            // Model rewrites rice with no ref and different grams, and drops oil to 0 g.
            val main =
                ScriptedLlm(
                    plan(
                        item("Riso", "white rice raw", 150, ref = ""),
                        item("Olio EVO", "olive oil", 0, ref = "item:1", state = "AS_SERVED", addedFat = true),
                    ),
                )
            val fast = ScriptedLlm(matches(0))

            val proposal = engine(main, fast).plan(request(instruction = "senza olio", current = current))

            assertThat(proposal.items).containsExactly(current.items[0])
        }

    @Test
    fun matchingAReachableMacroTargetDoesNotSpendARecalibrationCall() =
        runTest {
            val main = ScriptedLlm(plan(riceItem, oilItem))
            val fast = ScriptedLlm(matches(0, 0))
            val proposal = engine(main, fast).plan(request(target = MealPlanTarget.Custom(kcal = 600, carbs = 110, fat = 11)))
            assertThat(fast.requests).hasSize(1)
            assertThat(proposal.totals.kcal).isIn(558..642)
            assertThat(proposal.totals.carbs).isIn(104..116)
            assertThat(proposal.totals.fat).isIn(5..17)
            assertThat(proposal.note).isEmpty()
            assertThat(
                proposal.items
                    .first()
                    .item.per100g,
            ).isEqualTo(rice.per100g)
        }
}
