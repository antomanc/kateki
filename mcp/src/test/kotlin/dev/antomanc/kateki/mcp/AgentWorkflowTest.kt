package dev.antomanc.kateki.mcp

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncReceipt
import dev.antomanc.kateki.core.sync.SyncReceiptStatus
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class AgentWorkflowTest {
    @get:Rule val folder = TemporaryFolder()
    private val clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)
    private val core = NutritionCore(databasePath = { nutritionDbPath() })
    private val remote = mutableListOf<String>()
    private lateinit var store: StateStore
    private lateinit var tools: McpToolExecutor
    private val dinner = """{"date":"2026-12-15","time":"20:00","title":"Dinner","items":[
        {"ref":"ai","name":"Rice","grams":100,"kcal_per_100g":200,"protein_per_100g":5,"carbs_per_100g":45,"fat_per_100g":0},
        {"ref":"ai","name":"Oil","grams":10,"kcal_per_100g":900,"protein_per_100g":0,"carbs_per_100g":0,"fat_per_100g":100}]}"""

    @Before
    fun setup() {
        store = StateStore(folder.newFile().absolutePath, clock = clock)
        val resolver =
            FoodResolver(
                core,
                BarcodeLookup { ProductLookup.NotFound },
                BrandedFoodSearch {
                    remote.add(it)
                    listOf(
                        FoodCandidate(
                            "off_123",
                            "Cookies",
                            "Biscotti secchi",
                            "Snacks",
                            WeightState.AS_SERVED,
                            Nutrients(400.0, 5.0, 50.0, 20.0),
                            null,
                            DietClass.VEGETARIAN,
                            NutritionSource.OFF,
                        ),
                    )
                },
            )
        tools = McpToolExecutor(store, resolver, clock)
        runBlocking { store.applySnapshotUpload(SyncSnapshotUpload(sampleSnapshot())) }
    }

    @After
    fun close() {
        store.close()
        core.close()
    }

    private suspend fun call(name: String, args: String = "{}", error: Boolean = false, readOnly: Boolean = false): JsonObject {
        val result = tools.execute(name, SyncJson.parseToJsonElement(args).jsonObject, readOnly)
        com.google.common.truth.Truth
            .assertWithMessage(result.payload.toString())
            .that(result.isError)
            .isEqualTo(error)
        return result.payload.jsonObject
    }

    @Test
    fun `label transcription requires capability and restores saved products on re-pairing`() =
        runBlocking {
            val fields = """ "source":{"type":"label"},"label_nutrients_per_100g":{"fiber":3.5},"save_to_pantry":true,"""
            val args = dinner.replaceFirst(""""name":"Rice"""", fields + """"name":"Rice"""")
            call("queue_meal", args, error = true)
            val snap = sampleSnapshot().copy(capabilities = setOf("label_nutrients_v1"))
            store.applySnapshotUpload(SyncSnapshotUpload(snap))
            call("queue_meal", args.replaceFirst("label", "estimate"), error = true)
            val meal = call("queue_meal", args)
            assertThat(
                meal
                    .getValue("nutrients")
                    .jsonObject
                    .getValue("fiber")
                    .jsonObject
                    .str("amount"),
            ).isEqualTo("3.5")
            val ack = store.applySnapshotUpload(SyncSnapshotUpload(snap)) as SnapshotUploadOutcome.Accepted
            assertThat(ack.response.savedProducts).hasSize(1)
            store.applySnapshotUpload(SyncSnapshotUpload(snap.copy(syncEpoch = "restore", agentMemory = ack.response.savedProducts)))
            val saved =
                call("get_pantry_and_presets")
                    .getValue("customFoods")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(saved.str("source")).isEqualTo("USER_LABEL")
        }

    @Test
    fun `automatic suggestions reuse catalog meals and skip estimates without contacting external services`() =
        runBlocking {
            val snapshot = sampleSnapshot(2)
            val meal = snapshot.meals.single()
            val item = meal.items.single().copy(foodKey = "usda_167765")
            val recent = meal.copy(items = listOf(item), fingerprint = "")
            val estimate = recent.copy(id = "5002", items = listOf(item.copy(source = NutritionSource.AI_ESTIMATE, foodKey = "ai_rice")))
            store.applySnapshotUpload(SyncSnapshotUpload(snapshot.copy(meals = listOf(recent, estimate))))
            val day =
                call("plan_days", readOnly = true)
                    .getValue("days")
                    .jsonArray
                    .single()
                    .jsonObject
            val choice =
                day
                    .getValue("choices")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(
                choice
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
                    .str("ref"),
            ).isEqualTo("db:usda_167765")
            assertThat(remote).isEmpty()
            assertThat(store.pendingCommands()).isEmpty()
        }

    @Test
    fun `plans respect package increments and report infeasible constraints without writing`() =
        runBlocking {
            val ingredient = """{"ref":"db:usda_167765","grams":100,"min_grams":50,"max_grams":200,"step_grams":50}"""
            val args = """{"days":2,"alternatives":[[$ingredient]],"target_kcal":45,"min_protein":100}"""
            val plans = call("plan_days", args, readOnly = true).getValue("days").jsonArray
            assertThat(plans).hasSize(2)
            val choice =
                plans
                    .first()
                    .jsonObject
                    .getValue("choices")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(choice.str("meetsConstraints")).isEqualTo("false")
            assertThat(choice.getValue("unmet").toString()).contains("min_protein")
            val grams =
                choice
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
                    .str("grams")
                    .toDouble()
            assertThat(grams % 50.0).isEqualTo(0.0)
            call("plan_days", args.replaceFirst(":2,", ":29,"), error = true)
            assertThat(store.pendingCommands()).isEmpty()
        }

    @Test
    fun `food reports exclude incomplete days and compare finished periods`() =
        runBlocking {
            val result = call("get_report", """{"days":7,"compare":true}""")
            assertThat(result.getValue("period").jsonObject.str("completeDays")).isEqualTo("0")
            assertThat(result.getValue("previous").jsonObject.str("status")).isEqualTo("insufficient_data")
        }

    @Test
    fun `shopping for tomorrow excludes dinner today and respects expiry and package sizes`() =
        runBlocking {
            val snapshot = sampleSnapshot(2)
            val oats = snapshot.meals.single()
            val today = oats.copy(time = "20:00")
            val tomorrow = oats.copy(id = "5002", date = "2026-12-16")
            val state = snapshot.copy(capabilities = setOf("agent_memory_v1"), meals = listOf(today, tomorrow))
            store.applySnapshotUpload(SyncSnapshotUpload(state))
            val stock = """{"section":"pantry","name":"Oats","value":"usda_oats","grams":50,"package_grams":40,"expires":"2026-12-15"}"""
            call("manage_memory", stock)
            val request = """{"date":"2026-12-16"}"""
            val shopping = call("get_shopping_list", request, readOnly = true)
            assertThat(shopping.str("mealCount")).isEqualTo("1")
            val item =
                shopping
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(item.str("buyGrams")).isEqualTo("80.0")
            assertThat(item.str("packages")).isEqualTo("2")
            val tonight =
                call("get_shopping_list")
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(tonight.str("buyGrams")).isEqualTo("30.0")
            assertThat(store.pendingCommands()).hasSize(1)
        }

    @Test
    fun `memory respects permissions and explicit quantities override aliases`() =
        runBlocking {
            val args = """{"section":"alias","name":"estate","value":"cocomero","grams":250}"""
            call("manage_memory", args, error = true, readOnly = true)
            call("manage_memory", args, error = true)
            store.applySnapshotUpload(SyncSnapshotUpload(sampleSnapshot().copy(capabilities = setOf("agent_memory_v1"))))
            call("manage_memory", args)
            val hits = call("search_foods", """{"queries":["estate","80 g estate"]}""").getValue("queries").jsonArray
            val portions =
                hits.map {
                    it.jsonObject
                        .getValue("results")
                        .jsonArray
                        .first()
                        .jsonObject
                        .str("requestedGrams")
                }
            assertThat(portions).containsExactly("250.0", "80.0").inOrder()
            call("manage_memory", """{"section":"alias","name":"estate","forget":true}""")
            assertThat(call("get_pantry_and_presets").getValue("memory").jsonArray).isEmpty()
        }

    @Test
    fun `conflicts show the phone portion and proposal without offering undo`() =
        runBlocking {
            val snapshot = sampleSnapshot(2)
            val oats = snapshot.meals.single()
            val edit = call("adjust_meal", """{"meal_id":"5001","expected_fingerprint":"${oats.fingerprint}","set_grams":{"0":40}}""")
            val receipt = SyncReceipt(edit.str("commandId"), SyncReceiptStatus.CONFLICT, processedAt = clock.instant().toString())
            val ack = store.applySnapshotUpload(SyncSnapshotUpload(snapshot, listOf(receipt))) as SnapshotUploadOutcome.Accepted
            val event = ack.response.activity.single()
            assertThat(event.phone).contains("80.0 g")
            assertThat(event.proposal).contains("40.0 g")
            assertThat(event.canUndo).isFalse()
        }

    @Test
    fun `undo uses confirmed identity and protects later changes`() =
        runBlocking {
            val snapshot = sampleSnapshot()
            val oats = snapshot.meals.single()
            val edit = call("adjust_meal", """{"meal_id":"5001","expected_fingerprint":"${oats.fingerprint}","set_grams":{"0":40}}""")
            val id = edit.str("commandId")
            val args = """{"command_id":"$id","idempotency_key":"undo1"}"""
            call("undo", args, error = true)
            val receipt = SyncReceipt(id, SyncReceiptStatus.APPLIED, "5001", processedAt = clock.instant().toString())
            val changed = oats.copy(items = listOf(oats.items.single().copy(grams = 40.0)), fingerprint = edit.str("fingerprint"))
            store.applySnapshotUpload(SyncSnapshotUpload(snapshot.copy(meals = listOf(changed)), listOf(receipt)))
            val preview = call("undo", args.replaceFirst("{", """{"preview":true,"""))
            val change =
                preview
                    .getValue("changes")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(change.str("before")).contains("40.0 g")
            assertThat(change.str("after")).contains("80.0 g")
            assertThat(store.pendingCommands()).isEmpty()
            val undo = call("undo", args)
            assertThat(call("undo", args)["commandId"]).isEqualTo(undo["commandId"])
            assertThat(call("get_day").kcal("eaten")).isEqualTo(311)
            call("undo", args.replace("undo1", "undo2"), error = true)
            Unit
        }

    @Test
    fun `Italian and English portions resolve only on the correct products`() =
        runBlocking {
            val batch = call("search_foods", """{"queries":["2 uova","80 g cocomero","two tablespoons of oil"],"limit":1}""")
            val results =
                batch.getValue("queries").jsonArray.map {
                    it.jsonObject
                        .getValue("results")
                        .jsonArray
                        .first()
                        .jsonObject
                }
            assertThat(results.first().str("requestedGrams")).isEqualTo("100.0")
            assertThat(results[1].str("requestedGrams")).isEqualTo("80.0")
            assertThat(results[2].str("requestedGrams").toDouble()).isWithin(0.01).of(27.6)
        }

    @Test
    fun `batch preview projects totals and old phones never receive a partial batch`() =
        runBlocking {
            val snap = sampleSnapshot()
            val fp = snap.meals.single().fingerprint
            val edit = """{"operation":"edit","meal_id":"5001","expected_fingerprint":"$fp","set_grams":{"0":40}}"""
            val add = dinner.replaceFirst("{", """{"operation":"add",""")
            val args = """{"changes":[$edit,$add],"idempotency_key":"batch"}"""
            assertThat(call("edit_meal", args, error = true).str("code")).isEqualTo("UNSUPPORTED")
            assertThat(store.pendingCommands()).isEmpty()
            store.applySnapshotUpload(SyncSnapshotUpload(snap.copy(capabilities = setOf("meal_batch_v1"))))
            val preview = call("edit_meal", args.replaceFirst("{", """{"preview":true,"""))
            assertThat(
                preview
                    .getValue("days")
                    .jsonObject
                    .getValue("2026-12-15")
                    .jsonObject
                    .kcal("after"),
            ).isEqualTo(446)
            assertThat(store.pendingCommands()).isEmpty()
            val written = call("edit_meal", args)
            assertThat(call("edit_meal", args)["commandId"]).isEqualTo(written["commandId"])
            assertThat(store.pendingCommands().single()).isInstanceOf(SyncCommand.MealBatch::class.java)
            assertThat(call("get_day").kcal("planned")).isEqualTo(290)
        }

    @Test
    fun `nutrient coverage distinguishes unknown and measured zero across overlapping timing groups`() =
        runBlocking {
            val snapshot = sampleSnapshot()
            val oats = snapshot.meals.single()
            val item = oats.items.single().copy(nutrientsPer100g = mapOf("fiber" to 10.0, "sodium" to 0.0))
            store.applySnapshotUpload(SyncSnapshotUpload(snapshot.copy(meals = listOf(oats.copy(items = listOf(item), fingerprint = "")))))
            call("queue_meal", dinner)
            call("queue_meal", dinner.replace("20:00", "20:49"))
            val day = call("get_day", """{"nutrients":["all"]}""")
            val nutrients = day.getValue("nutrients").jsonObject
            val total = nutrients.getValue("total").jsonObject
            assertThat(total.getValue("fiber").jsonObject.str("amount")).isEqualTo("8.0")
            assertThat(total.getValue("sodium").jsonObject.str("amount")).isEqualTo("0.0")
            assertThat(total.getValue("fiber").jsonObject.str("knownItems")).isEqualTo("1")
            assertThat(total.getValue("fiber").jsonObject.str("totalItems")).isEqualTo("5")
            assertThat(total.getValue("fiber").jsonObject.str("complete")).isEqualTo("false")
            assertThat(nutrients.getValue("planned")).isEqualTo(nutrients.getValue("pendingSync"))
            assertThat(
                nutrients
                    .getValue("planned")
                    .jsonObject
                    .getValue("fiber")
                    .jsonObject
                    .str("amount"),
            ).isEqualTo("null")
            assertThat(day.getValue("hours").jsonArray).hasSize(2)
            val context = call("get_context", """{"nutrient_catalog":true}""", readOnly = true)
            assertThat(context.getValue("nutrientCatalog").jsonObject.keys).isEqualTo(total.keys)
            assertThat(context.getValue("tools").toString()).doesNotContain("queue_meal")
            assertThat(context.kcal("planned")).isEqualTo(580)
            call("queue_meal", dinner.replaceFirst("{", """{"nutrients":["bogus"],"""), error = true)
            assertThat(store.pendingCommands()).hasSize(2)
        }

    @Test
    fun `a delete key cannot acknowledge a replacement and stale meals cannot be queued`() =
        runBlocking {
            val fp = sampleSnapshot().meals.single().fingerprint
            val target = """"meal_id":"5001","expected_date":"2026-12-15","expected_fingerprint":"$fp""""
            val delete = """{"operation":"delete",$target,"idempotency_key":"same"}"""
            val replace = """{"operation":"replace",$target,"replacement":$dinner,"idempotency_key":"same"}"""
            call("delete_or_replace_meal", delete.replaceFirst("{", """{"preview":true,"""))
            assertThat(store.pendingCommands()).isEmpty()
            val accepted = call("delete_or_replace_meal", delete)
            store.close()
            assertThat(call("delete_or_replace_meal", replace, error = true).str("code")).isEqualTo("IDEMPOTENCY_CONFLICT")
            assertThat(call("delete_or_replace_meal", replace.replace("same", "other"), error = true).str("code")).isEqualTo("CONFLICT")
            assertThat(store.deliverPendingInbox()!!.commands).hasSize(1)
            assertThat(call("delete_or_replace_meal", delete).str("status")).isEqualTo("DELIVERED")
            store.applySnapshotUpload(SyncSnapshotUpload(sampleSnapshot().copy(syncEpoch = "restored")))
            assertThat(call("delete_or_replace_meal", replace)["commandId"]).isNotEqualTo(accepted["commandId"])
            assertThat(call("get_day").kcal("planned")).isEqualTo(290)
        }

    @Test
    fun `a changed portion cannot reuse an adjustment key`() =
        runBlocking {
            val q = call("queue_meal", dinner)
            val args = """{"command_id":${q["commandId"]},"expected_fingerprint":${q["fingerprint"]},
            "set_grams":{"0":50},"idempotency_key":"portion"}"""
            call("adjust_meal", args)
            val error = call("adjust_meal", args.replace(":50}", ":60}"), error = true)
            assertThat(error.str("code")).isEqualTo("IDEMPOTENCY_CONFLICT")
            assertThat(call("get_day").kcal("planned")).isEqualTo(190)
        }

    @Test
    fun `Italian synonym keeps the canonical label and translated hits include the source name`() =
        runBlocking {
            val alias = call("search_foods", """{"query":"cocomero","limit":1}""")["results"]!!.jsonArray.first().jsonObject
            assertThat(alias.str("ref")).isEqualTo("db:usda_167765")
            assertThat(alias.str("matchedAlias")).isEqualTo("cocomero")
            assertThat(alias.str("confidence")).isEqualTo("high")
            assertThat(alias.str("name")).isEqualTo("Anguria")
            val partial = call("search_foods", """{"query":"friarielli"}""")["results"]!!.jsonArray
            val tips = partial.map { it.jsonObject }.first { it.str("ref") == "db:usda_170381" }
            assertThat(tips.str("confidence")).isEqualTo("low")
            val hits = call("search_foods", """{"query":"ravanelli rossi"}""")["results"]!!.jsonArray
            val translated = hits.map { it.jsonObject }.first { it.str("ref") == "db:usda_2747665" }
            assertThat(translated.str("nameEn")).isEqualTo("Radishes, red, raw")
            assertThat(translated.getValue("nameTranslated").jsonPrimitive.content).isEqualTo("true")
            assertThat(translated.str("confidence")).isEqualTo("high")
        }

    @Test
    fun `midday totals and coach exclude dinner independently of pending sync`() =
        runBlocking {
            call("queue_meal", dinner)
            val day = call("get_day")
            assertThat(day.kcal("eaten")).isEqualTo(311)
            assertThat(day.kcal("consumed")).isEqualTo(311)
            assertThat(day.kcal("planned")).isEqualTo(290)
            assertThat(day.kcal("pendingSync")).isEqualTo(290)
            assertThat(day.kcal("remaining")).isEqualTo(1689)
            assertThat(day.kcal("remainingAfterPlanned")).isEqualTo(1399)
            val summary = call("get_day", """{"summary_only":true}""")
            val last =
                summary
                    .getValue("meals")
                    .jsonArray
                    .last()
                    .jsonObject
            assertThat(last.str("timing")).isEqualTo("planned")
            assertThat(last.keys).containsNoneOf("items", "fingerprint")
            assertThat(summary.toString().length).isLessThan(day.toString().length)
            val coach = call("get_coach_context")
            assertThat(coach.keys).doesNotContain("markdown")
            val metabolism = coach.getValue("metabolism").jsonObject
            assertThat(metabolism.str("estimator")).isEqualTo("ekf")
            assertThat(metabolism.keys).containsAtLeast("validIntakeDays", "weighInCount", "confidence")
            assertThat(
                coach
                    .getValue("days")
                    .jsonArray
                    .last()
                    .jsonObject
                    .kcal("consumed"),
            ).isEqualTo(311)
        }

    @Test
    fun `append to planned dinner previews without writing and retries exactly once`() =
        runBlocking {
            val dinnerId = call("queue_meal", dinner)
            val args = """{"command_id":${dinnerId["commandId"]},"expected_fingerprint":${dinnerId["fingerprint"]},
                "items":[{"ref":"db:usda_167765","grams":100}],"idempotency_key":"snack"}"""
            call("add_meal_items", args, error = true, readOnly = true)
            val preview = call("add_meal_items", args.replaceFirst("{", """{"preview":true,"""))
            assertThat(preview.kcal("totals")).isEqualTo(320)
            assertThat(call("get_day").kcal("planned")).isEqualTo(290)
            val edit = call("add_meal_items", args)
            assertThat(call("add_meal_items", args)["commandId"]).isEqualTo(edit["commandId"])
            assertThat(call("get_day").kcal("planned")).isEqualTo(320)
            call("add_meal_items", args.replace("snack", "stale"), error = true)
            Unit
        }

    @Test
    fun `adjust pending meal once with pinned oil and guard against retries and stale edits`() =
        runBlocking {
            val q = call("queue_meal", dinner)
            val args = """{"command_id":${q["commandId"]},"expected_fingerprint":${q["fingerprint"]},
            "target_day_kcal":501,"pinned_indices":[1],"idempotency_key":"fit"}"""
            call("adjust_meal", args, error = true, readOnly = true)
            val preview = call("adjust_meal", args.replace("{", """{"preview":true,"""))
            assertThat(preview.keys).doesNotContain("commandId")
            assertThat(call("get_day").kcal("planned")).isEqualTo(290)
            val adjusted = call("adjust_meal", args)
            assertThat(adjusted.kcal("dayTotals")).isEqualTo(501)
            assertThat(
                adjusted
                    .getValue("changes")
                    .jsonArray
                    .single()
                    .jsonObject
                    .str("name"),
            ).isEqualTo("Rice")
            assertThat(call("adjust_meal", args)["commandId"]).isEqualTo(adjusted["commandId"])
            call("adjust_meal", args.replace(""""fit"""", """"other""""), error = true)
            val meal = (store.pendingCommands().single() as SyncCommand.QueueMeal).meal
            assertThat(meal.items.last().grams).isEqualTo(10.0)
            assertThat(call("get_day").kcal("planned")).isEqualTo(190)
        }

    @Test
    fun `synced exact edit checks indices and supports chained changes`() =
        runBlocking {
            val fp = sampleSnapshot().meals.single().fingerprint
            val args = """{"meal_id":"5001","expected_fingerprint":"$fp","set_grams":{"0":100}}"""
            call("adjust_meal", args.replace("\"0\"", "\"8\""), error = true)
            assertThat(store.pendingCommands()).isEmpty()
            val edit = call("adjust_meal", args)
            assertThat(edit.kcal("totals")).isEqualTo(389)
            assertThat(call("get_day").kcal("eaten")).isEqualTo(389)
            call("adjust_meal", args, error = true)
            val next = """{"command_id":${edit["pendingCommandId"]},"expected_fingerprint":${edit["fingerprint"]},"target_kcal":200}"""
            call("adjust_meal", next)
            assertThat(call("get_day").kcal("eaten")).isIn(195..205)
        }

    @Test
    fun `adjustment remains visible when the phone acknowledges only the original command`() =
        runBlocking {
            val queued = call("queue_meal", dinner)
            val original = store.deliverPendingInbox()!!.commands.single() as SyncCommand.QueueMeal
            val args = """{"command_id":${queued["commandId"]},"expected_fingerprint":${queued["fingerprint"]},"set_grams":{"0":50}}"""
            call("adjust_meal", args)
            val snapshot = sampleSnapshot(2)
            val synced =
                snapshot.meals.first().copy(
                    id = "9001",
                    title = original.meal.title,
                    time = original.meal.time,
                    items = original.meal.items,
                    fingerprint = queued.str("fingerprint"),
                )
            val receipt = SyncReceipt(original.commandId, SyncReceiptStatus.APPLIED, "9001", processedAt = clock.instant().toString())
            store.applySnapshotUpload(SyncSnapshotUpload(snapshot.copy(meals = snapshot.meals + synced), listOf(receipt)))
            assertThat(call("get_day").kcal("planned")).isEqualTo(190)
            assertThat(store.pendingCommands()).hasSize(1)
        }

    @Test
    fun `batch distinguishes weak matches and only sends opted in misses once`() =
        runBlocking {
            val args = """{"queries":["biscotti","cantucci mandorle","biscotti secchi","tofu","biscotti"]}"""
            val results = call("search_foods", args).getValue("queries").jsonArray
            assertThat(remote).isEmpty()
            assertThat(results).hasSize(5)
            for (result in results.take(3)) {
                assertThat(result.jsonObject.str("confidence")).isIn(listOf("low", "none"))
                assertThat(result.jsonObject.keys).contains("hint")
            }
            assertThat(results[3].jsonObject.str("confidence")).isEqualTo("high")
            val online = call("search_foods", args.replace("{", """{"off_fallback":true,"""))
            val top =
                online
                    .getValue("queries")
                    .jsonArray
                    .first()
                    .jsonObject
                    .getValue("results")
                    .jsonArray
                    .first()
                    .jsonObject
            assertThat(top.str("ref")).isEqualTo("off:123")
            assertThat(top.str("confidence")).isEqualTo("high")
            assertThat(top.getValue("dietConflict").jsonPrimitive.content).isEqualTo("true")
            assertThat(remote).containsExactly("biscotti", "cantucci mandorle", "biscotti secchi").inOrder()
        }

    @Test
    fun `label survives retries and resolves from search without claiming verified nutrients`() =
        runBlocking {
            val label = """{"type":"label","barcode":"1234567890123","note":"bag"}"""
            val args =
                dinner
                    .replace("\"Rice\"", """"Red rice","source":$label,"save_to_pantry":true""")
                    .replace("\"title\"", """"idempotency_key":"label","title"""")
            val first = call("queue_meal", args)
            assertThat(call("queue_meal", args)["fingerprint"]).isEqualTo(first["fingerprint"])
            store.close()
            val results = call("search_foods", """{"queries":["Red rice","1234567890123"]}""").getValue("queries").jsonArray
            val hit =
                results
                    .last()
                    .jsonObject
                    .getValue("results")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(hit).isEqualTo(
                results
                    .first()
                    .jsonObject
                    .getValue("results")
                    .jsonArray
                    .first()
                    .jsonObject,
            )
            assertThat(hit.str("source")).isEqualTo("AI_ESTIMATE")
            val pantry = call("get_pantry_and_presets")
            assertThat(
                pantry
                    .getValue("customFoods")
                    .jsonArray
                    .single()
                    .jsonObject["ref"],
            ).isEqualTo(hit["ref"])
            assertThat(pantry.getValue("isInventory").jsonPrimitive.content).isEqualTo("false")
            val item =
                call("get_day")
                    .getValue("meals")
                    .jsonArray
                    .last()
                    .jsonObject
                    .getValue("items")
                    .jsonArray
                    .first()
                    .jsonObject
            assertThat(item["provenance"]).isEqualTo(SyncJson.parseToJsonElement(label))
            val fit = call("fit_portions", """{"items":[{"ref":${hit["ref"]},"grams":50}],"target_kcal":150}""")
            assertThat(fit.kcal("originalTotals")).isEqualTo(100)
            store.applySnapshotUpload(SyncSnapshotUpload(sampleSnapshot().copy(syncEpoch = "new")))
            assertThat(call("search_foods", """{"query":"1234567890123"}""").getValue("results").jsonArray).isEmpty()
        }

    @Test
    fun `mcp responses round floating-point noise without altering integers or trace values`() {
        val raw =
            SyncJson.parseToJsonElement(
                """{"fiber":28.444999999999997,"coverage":1.0,"trace":0.0042,"id":1797775253341,"nested":[12.3456,-0.0]}""",
            )
        val compact = compactJsonFloats(raw).jsonObject
        assertThat(compact.getValue("fiber").jsonPrimitive.content).isEqualTo("28.44")
        assertThat(compact.getValue("coverage").jsonPrimitive.content).isEqualTo("1.0")
        assertThat(compact.getValue("trace").jsonPrimitive.content).isEqualTo("0.004")
        assertThat(compact.getValue("id").jsonPrimitive.content).isEqualTo("1797775253341")
        val nested = compact.getValue("nested").jsonArray
        assertThat(nested[0].jsonPrimitive.content).isEqualTo("12.35")
        assertThat(nested[1].jsonPrimitive.content).isEqualTo("0.0")
    }
}

private fun JsonObject.kcal(field: String) =
    getValue(field)
        .jsonObject
        .getValue("kcal")
        .jsonPrimitive.int

private fun JsonObject.str(field: String) = getValue(field).jsonPrimitive.content
