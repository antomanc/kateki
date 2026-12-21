package dev.antomanc.kateki.mcp

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncMeal
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncReceipt
import dev.antomanc.kateki.core.sync.SyncReceiptStatus
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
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

class AgentOptimizationTest {
    @get:Rule val folder = TemporaryFolder()
    private val clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)
    private val core = NutritionCore(databasePath = { nutritionDbPath() })
    private lateinit var store: StateStore
    private lateinit var tools: McpToolExecutor

    @Before
    fun setup() {
        store = StateStore(folder.newFile().absolutePath, clock = clock)
        val resolver = FoodResolver(core, BarcodeLookup { ProductLookup.NotFound }, BrandedFoodSearch { emptyList() })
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
    fun `adjust_meal raises protein with max_kcal and max_fiber constraints`() =
        runBlocking {
            val snap = sampleSnapshot(2).copy(capabilities = setOf("label_nutrients_v1"))
            store.applySnapshotUpload(SyncSnapshotUpload(snap))
            val meal =
                call(
                    "queue_meal",
                    """{"date":"2026-12-15","time":"19:00","title":"Bowl","items":[
                        {"ref":"ai","name":"Tofu","grams":100,"kcal_per_100g":140,"protein_per_100g":16,
                         "carbs_per_100g":2,"fat_per_100g":8,"source":{"type":"label"},"label_nutrients_per_100g":{"fiber":1.0}},
                        {"ref":"ai","name":"Lentils","grams":150,"kcal_per_100g":120,"protein_per_100g":9,
                         "carbs_per_100g":20,"fat_per_100g":0.5,"source":{"type":"label"},"label_nutrients_per_100g":{"fiber":8.0}}]}""",
                )
            val id = meal.str("commandId")
            val fp = meal.str("fingerprint")
            val req =
                """{"command_id":"$id","expected_fingerprint":"$fp",""" +
                    """"target_protein":33,"max_kcal":330,"max_fiber":11.0,"preview":true}"""
            val preview = call("adjust_meal", req)
            assertThat(preview.str("preview")).isEqualTo("true")
            assertThat(preview.str("meetsConstraints")).isEqualTo("true")
            val totals = preview.getValue("totals").jsonObject
            assertThat(totals.getValue("protein").jsonPrimitive.int).isAtLeast(31)
            assertThat(totals.getValue("kcal").jsonPrimitive.int).isAtMost(330)
            val fiber =
                preview
                    .getValue("nutrients")
                    .jsonObject
                    .getValue("fiber")
                    .jsonObject
                    .str("amount")
                    .toDouble()
            assertThat(fiber).isAtMost(11.0)
        }

    @Test
    fun `solve_alternatives applies realistic default bounds and flags clamped items`() =
        runBlocking {
            val snap = sampleSnapshot(2).copy(capabilities = setOf("label_nutrients_v1"))
            store.applySnapshotUpload(SyncSnapshotUpload(snap))
            val customRef = saveDrySoyChunks()
            val subReq =
                """{"original":{"ref":"db:usda_167765","grams":300},""" +
                    """"alternatives":[[{"ref":"$customRef","grams":50,"weight_state":"RAW"}]],"min_protein":50}"""
            val bounded = call("solve_alternatives", subReq, readOnly = true)
            assertThat(bounded.str("preview")).isEqualTo("true")
            assertThat(bounded.str("mode")).isEqualTo("substitution")
            val choice =
                bounded
                    .getValue("choices")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(choice.str("clamped")).isEqualTo("true")
            val item =
                choice
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(item.str("grams").toDouble()).isAtMost(75.0)
            assertThat(item.str("clamped")).isEqualTo("max")
            assertThat(item.getValue("bounds").jsonObject.str("source")).isEqualTo("default")

            val overrideReq =
                """{"original":{"ref":"db:usda_167765","grams":300},""" +
                    """"alternatives":[[{"ref":"$customRef","grams":50,"weight_state":"RAW","max_grams":120}]],"min_protein":50}"""
            val overridden = call("solve_alternatives", overrideReq, readOnly = true)
            val overrideItem =
                overridden
                    .getValue("choices")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(overrideItem.str("grams").toDouble()).isAtLeast(100.0)
        }

    @Test
    fun `optimize_day previews diffs, applies atomically with MealBatch, respects pins, and supports undo`() =
        runBlocking {
            val snap = threeMealDaySnapshot()
            store.applySnapshotUpload(SyncSnapshotUpload(snap))
            call("optimize_day", """{"min_protein":95,"max_kcal":1350}""", error = true, readOnly = true)

            val preview = call("optimize_day", """{"scope":"planned","min_protein":95,"max_kcal":1350,"preview":true}""")
            assertThat(preview.str("preview")).isEqualTo("true")
            assertThat(preview.str("meetsConstraints")).isEqualTo("true")
            assertThat(
                preview
                    .getValue("after")
                    .jsonObject
                    .getValue("protein")
                    .jsonPrimitive.int,
            ).isAtLeast(95)
            assertThat(
                preview
                    .getValue("after")
                    .jsonObject
                    .getValue("kcal")
                    .jsonPrimitive.int,
            ).isAtMost(1350)
            assertThat(preview.getValue("meals").jsonArray.map { it.jsonObject.str("mealId") }).doesNotContain("5001")
            assertThat(store.pendingCommands()).isEmpty()

            val applied = call("optimize_day", """{"scope":"planned","min_protein":95,"max_kcal":1350,"idempotency_key":"opt-1"}""")
            assertThat(applied.str("preview")).isEqualTo("false")
            val commandId = applied.str("commandId")
            val batch = store.pendingCommands().single()
            confirmBatchOnPhone(snap, batch)

            val undone = call("undo", """{"command_id":"$commandId"}""")
            assertThat(undone.str("commandId")).isNotEmpty()
            assertThat(store.pendingCommands()).hasSize(1)
        }

    @Test
    fun `get_context supports include_coach and tool descriptions clearly declare mode`() =
        runBlocking {
            val ctx = call("get_context", """{"include_coach":true,"coach_days":7}""", readOnly = true)
            assertThat(ctx.containsKey("coach")).isTrue()
            assertThat(ctx.getValue("coach").jsonObject.containsKey("plan")).isTrue()
            val toolsList = McpToolSchemas.allTools(readOnly = false).map { it.jsonObject }
            val names = toolsList.map { it.str("name") }
            assertThat(names).contains("optimize_day")
            assertThat(names).contains("solve_alternatives")
            assertThat(names).doesNotContain("plan_days")
            assertThat(names).doesNotContain("find_substitutions")
            assertThat(names).doesNotContain("get_coach_context")
            for (tool in toolsList) {
                val desc = tool.str("description")
                val valid =
                    desc.startsWith("[READ]") ||
                        desc.startsWith("[PREVIEW — no writes]") ||
                        desc.startsWith("[WRITE — supports preview=true]")
                assertThat(valid).isTrue()
            }
        }

    private suspend fun saveDrySoyChunks(): String {
        val meal =
            """{"date":"2026-12-15","time":"19:00","title":"Dry Soy","items":[
                {"ref":"ai","name":"Soy chunks dry","grams":50,"weight_state":"RAW",
                 "kcal_per_100g":340,"protein_per_100g":50,"carbs_per_100g":26,"fat_per_100g":4,
                 "source":{"type":"label"},"save_to_pantry":true}]}"""
        assertThat(call("queue_meal", meal).str("status")).isEqualTo("QUEUED")
        return call("get_pantry_and_presets")
            .getValue("customFoods")
            .jsonArray
            .single()
            .jsonObject
            .str("ref")
    }

    private fun threeMealDaySnapshot(): SyncSnapshotV1 {
        val base = sampleSnapshot(2)
        val breakfast = base.meals.single().copy(id = "5001", time = "08:00", title = "Breakfast")
        val template = breakfast.items.single()
        val lunch =
            breakfast.copy(
                id = "5002",
                time = "13:00",
                title = "Lunch",
                items =
                    listOf(
                        template.copy(
                            foodKey = "usda_tofu",
                            name = "Tofu",
                            grams = 150.0,
                            kcalPer100g = 140.0,
                            proteinPer100g = 16.0,
                            carbsPer100g = 2.0,
                            fatPer100g = 8.0,
                        ),
                        template.copy(
                            foodKey = "usda_rice",
                            name = "Rice",
                            grams = 120.0,
                            kcalPer100g = 130.0,
                            proteinPer100g = 2.5,
                            carbsPer100g = 28.0,
                            fatPer100g = 0.3,
                        ),
                    ),
            )
        val dinner =
            breakfast.copy(
                id = "5003",
                time = "20:00",
                title = "Dinner",
                items =
                    listOf(
                        template.copy(
                            foodKey = "usda_seitan",
                            name = "Seitan",
                            grams = 120.0,
                            kcalPer100g = 150.0,
                            proteinPer100g = 25.0,
                            carbsPer100g = 6.0,
                            fatPer100g = 2.0,
                        ),
                        template.copy(
                            foodKey = "usda_pasta",
                            name = "Pasta",
                            grams = 100.0,
                            kcalPer100g = 350.0,
                            proteinPer100g = 12.0,
                            carbsPer100g = 70.0,
                            fatPer100g = 2.0,
                        ),
                    ),
            )
        return base.copy(capabilities = setOf("meal_batch_v1"), meals = listOf(breakfast, lunch, dinner))
    }

    private suspend fun confirmBatchOnPhone(snap: SyncSnapshotV1, batch: SyncCommand) {
        val replacements =
            when (batch) {
                is SyncCommand.MealBatch -> batch.changes.filterIsInstance<SyncCommand.ReplaceMeal>()
                is SyncCommand.ReplaceMeal -> listOf(batch)
                else -> emptyList()
            }
        val receipts =
            buildList {
                if (batch is SyncCommand.MealBatch) {
                    add(SyncReceipt(batch.commandId, SyncReceiptStatus.APPLIED, null, "ok", "2026-12-15T12:01:00Z"))
                }
                replacements.forEach { rep ->
                    val mid = (rep.target as SyncMealTarget.SyncedMeal).mealId
                    add(SyncReceipt(rep.commandId, SyncReceiptStatus.APPLIED, mid, "ok", "2026-12-15T12:01:00Z"))
                }
            }
        val updatedMeals: List<SyncMeal> =
            snap.meals.map { meal ->
                val rep = replacements.firstOrNull { (it.target as SyncMealTarget.SyncedMeal).mealId == meal.id }?.replacement
                if (rep == null) meal else meal.copy(items = rep.items, fingerprint = SyncFingerprint.of(rep))
            }
        store.applySnapshotUpload(
            SyncSnapshotUpload(snap.copy(snapshotRevision = 3, meals = updatedMeals), receipts = receipts),
        )
    }
}

private fun JsonObject.str(field: String) = getValue(field).jsonPrimitive.content
