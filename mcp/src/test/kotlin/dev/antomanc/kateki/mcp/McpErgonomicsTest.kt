package dev.antomanc.kateki.mcp

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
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

class McpErgonomicsTest {
    @get:Rule val folder = TemporaryFolder()
    private val clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)
    private val core = NutritionCore(databasePath = { nutritionDbPath() })
    private lateinit var store: StateStore
    private lateinit var tools: McpToolExecutor

    private val dinner = """{"date":"2026-12-15","time":"20:00","title":"Dinner","items":[
        {"ref":"ai","name":"Rice","grams":100,"kcal_per_100g":200,"protein_per_100g":5,"carbs_per_100g":45,"fat_per_100g":0},
        {"ref":"ai","name":"Oil","grams":10,"kcal_per_100g":900,"protein_per_100g":0,"carbs_per_100g":0,"fat_per_100g":100}]}"""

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

    private suspend fun call(name: String, args: String = "{}", error: Boolean = false): JsonObject {
        val result = tools.execute(name, SyncJson.parseToJsonElement(args).jsonObject, readOnly = false)
        assertWithMessage(result.payload.toString()).that(result.isError).isEqualTo(error)
        return result.payload.jsonObject
    }

    @Test
    fun `label source promotes to USER_LABEL without label_nutrients and deduplicates by barcode`() =
        runBlocking {
            val snap = sampleSnapshot().copy(capabilities = setOf("label_nutrients_v1"))
            store.applySnapshotUpload(SyncSnapshotUpload(snap))
            val first =
                """{"date":"2026-12-15","time":"13:00","title":"Lunch","items":[
                    {"ref":"ai","name":"Fusilli piselli","grams":1,"kcal_per_100g":340,"protein_per_100g":22,"carbs_per_100g":50,
                     "fat_per_100g":2,"source":{"type":"label","barcode":"8001234567890"},"save_to_pantry":true}]}"""
            call("queue_meal", first)
            val savedFirst =
                call("get_pantry_and_presets")
                    .getValue("customFoods")
                    .jsonArray
                    .single()
                    .jsonObject
            assertThat(savedFirst.str("source")).isEqualTo("USER_LABEL")
            assertThat(savedFirst.keys).doesNotContain("typicalGrams")
            val ref = savedFirst.str("ref")

            val second =
                """{"date":"2026-12-15","time":"19:00","title":"Dinner","items":[
                    {"ref":"ai","name":"Fusilli piselli","grams":80,"kcal_per_100g":340,"protein_per_100g":22,"carbs_per_100g":50,
                     "fat_per_100g":2,"source":{"type":"label","barcode":"8001234567890"}}]}"""
            call("queue_meal", second)
            val savedAll = call("get_pantry_and_presets").getValue("customFoods").jsonArray
            assertThat(savedAll).hasSize(1)
            assertThat(savedAll.single().jsonObject.str("ref")).isEqualTo(ref)
            assertThat(
                savedAll
                    .single()
                    .jsonObject
                    .getValue("typicalGrams")
                    .jsonPrimitive.content,
            ).isEqualTo("80.0")

            val offHit = call("lookup_off", """{"barcode":"8001234567890"}""")
            assertThat(offHit.getValue("found").jsonPrimitive.content).isEqualTo("true")
            assertThat(
                offHit
                    .getValue("results")
                    .jsonArray
                    .single()
                    .jsonObject
                    .str("ref"),
            ).isEqualTo(ref)
        }

    @Test
    fun `search, lookup_off, get_day, and get_sync_status use compact defaults and expose explicit signals`(): Unit =
        runBlocking {
            val defaultSearch = call("search_foods", """{"query":"cacao amaro"}""")
            val cacao =
                defaultSearch
                    .getValue("results")
                    .jsonArray
                    .first()
                    .jsonObject
            assertThat(cacao.str("ref")).isEqualTo("db:usda_169593")
            assertThat(cacao.getValue("dietConflict").jsonPrimitive.content).isEqualTo("false")
            assertThat(cacao.keys).doesNotContain("nutrientsPer100g")

            val withFiber = call("search_foods", """{"query":"cacao amaro","nutrients":["fiber"]}""")
            val cacaoFiber =
                withFiber
                    .getValue("results")
                    .jsonArray
                    .first()
                    .jsonObject
                    .getValue("nutrientsPer100g")
                    .jsonObject
            assertThat(cacaoFiber.keys).containsExactly("fiber")

            val coffee = call("search_foods", """{"query":"caffè americano"}""")
            assertThat(
                coffee
                    .getValue("results")
                    .jsonArray
                    .first()
                    .jsonObject
                    .str("ref"),
            ).isEqualTo("db:usda_171890")

            val offFallbackMiss = call("search_foods", """{"query":"fusilli piselli verdi piacersi conad","off_fallback":true}""")
            assertThat(offFallbackMiss.getValue("offAttempted").jsonPrimitive.content).isEqualTo("true")
            assertThat(offFallbackMiss.getValue("offResultCount").jsonPrimitive.content).isEqualTo("0")

            val missingOff = call("lookup_off", """{"barcode":"9999999999999"}""")
            assertThat(missingOff.getValue("found").jsonPrimitive.content).isEqualTo("false")
            assertThat(missingOff.str("suggestedAction")).isEqualTo("use_label")

            val minimalDay = call("get_day", """{"summary_only":true,"include_meals":false}""")
            assertThat(minimalDay.keys).containsNoneOf("meals", "hours")
            assertThat(minimalDay.keys).containsAtLeast("targets", "eaten", "planned", "remaining", "remainingAfterPlanned")

            val compactSync = call("get_sync_status", """{"recent_limit":0}""")
            assertThat(compactSync.keys).doesNotContain("recentCommands")
            assertThat(compactSync.keys).containsAtLeast("hasSnapshot", "pendingInboxCount")
        }

    @Test
    fun `edit_meal supports reordering items and updating title in one operation`() =
        runBlocking {
            val queued = call("queue_meal", dinner)
            val edited =
                call(
                    "edit_meal",
                    """{"changes":[{"operation":"edit","command_id":${queued["commandId"]},
                        "expected_fingerprint":${queued["fingerprint"]},"title":"Oil then Rice","reorder":[1,0]}]}""",
                )
            assertThat(
                edited
                    .getValue("changes")
                    .jsonArray
                    .single()
                    .jsonObject
                    .str("title"),
            ).isEqualTo("Oil then Rice")
            val items =
                call("get_day")
                    .getValue("meals")
                    .jsonArray
                    .last()
                    .jsonObject
                    .getValue("items")
                    .jsonArray
            assertThat(items[0].jsonObject.str("name")).isEqualTo("Oil")
            assertThat(items[1].jsonObject.str("name")).isEqualTo("Rice")
        }

    @Test
    fun `tool schemas expose standard MCP annotations`() {
        val toolsList = McpToolSchemas.allTools(readOnly = false)
        assertThat(toolsList).isNotEmpty()
        for (entry in toolsList) {
            val annotations = entry.jsonObject.getValue("annotations").jsonObject
            assertThat(annotations.keys).containsAtLeast("readOnlyHint", "destructiveHint", "idempotentHint", "openWorldHint")
        }
        val lookupOff =
            toolsList
                .first { it.jsonObject.str("name") == "lookup_off" }
                .jsonObject
                .getValue("annotations")
                .jsonObject
        assertThat(lookupOff.getValue("readOnlyHint").jsonPrimitive.content).isEqualTo("true")
        assertThat(lookupOff.getValue("openWorldHint").jsonPrimitive.content).isEqualTo("true")
    }
}

private fun JsonObject.str(field: String) = getValue(field).jsonPrimitive.content
