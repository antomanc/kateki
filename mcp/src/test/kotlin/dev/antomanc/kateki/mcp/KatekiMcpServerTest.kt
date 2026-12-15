package dev.antomanc.kateki.mcp

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncInboxResponse
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncMeal
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncPlanBudget
import dev.antomanc.kateki.core.sync.SyncReceipt
import dev.antomanc.kateki.core.sync.SyncReceiptStatus
import dev.antomanc.kateki.core.sync.SyncSettings
import dev.antomanc.kateki.core.sync.SyncSnapshotAckResponse
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class KatekiMcpServerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fixedClock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)

    private fun testConfig(stateDb: File) =
        McpConfig(
            mcpToken = "mcp-rw-secret",
            mcpReadOnlyToken = "mcp-ro-secret",
            syncToken = "sync-phone-secret",
            nutritionDbPath = nutritionDbPath(),
            stateDbPath = stateDb.absolutePath,
        )

    private fun nutritionDbPath(): String {
        val candidates =
            listOf(
                File("core/data/src/main/assets/nutrition_core.db"),
                File("../core/data/src/main/assets/nutrition_core.db"),
            )
        return candidates.first { it.isFile }.absolutePath
    }

    private fun sampleSnapshot(revision: Long = 1L): SyncSnapshotV1 {
        val breakfast =
            SyncMeal(
                id = "5001",
                date = "2026-12-15",
                time = "08:00",
                title = "Oats",
                status = MealStatus.READY,
                items =
                    listOf(
                        SyncMealItem(
                            foodKey = "usda_oats",
                            name = "Oats",
                            grams = 80.0,
                            weightState = WeightState.RAW,
                            kcalPer100g = 389.0,
                            proteinPer100g = 16.9,
                            carbsPer100g = 66.3,
                            fatPer100g = 6.9,
                            source = NutritionSource.USDA,
                        ),
                    ),
            )
        return SyncSnapshotV1(
            deviceId = "pixel-test",
            syncEpoch = "epoch-A",
            snapshotRevision = revision,
            capturedAt = "2026-12-15T08:15:00Z",
            zoneId = "UTC",
            settings = SyncSettings(dietProfile = DietaryProfile.VEGAN),
            meals = listOf(breakfast.copy(fingerprint = SyncFingerprint.of(breakfast))),
            planBudgets = listOf(SyncPlanBudget("2026-01-01", 2_000, 140, 220, 65)),
        )
    }

    private suspend fun HttpClient.callTool(
        name: String,
        argsJson: String,
        token: String = "mcp-rw-secret",
    ): JsonObject {
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$argsJson}}"""
        val response =
            post("/mcp") {
                header(HttpHeaders.Authorization, "Bearer $token")
                setBody(body)
            }
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        return SyncJson.parseToJsonElement(response.bodyAsText()).jsonObject["result"]!!.jsonObject
    }

    private suspend fun HttpClient.uploadSnapshot(
        upload: SyncSnapshotUpload,
        token: String = "sync-phone-secret",
    ) = put("/sync/snapshot") {
        header(HttpHeaders.Authorization, "Bearer $token")
        header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        setBody(SyncJson.encodeToString(SyncSnapshotUpload.serializer(), upload))
    }

    @Test
    fun `enforces separate sync and mcp tokens plus origin validation`() =
        testApplication {
            val stateDb = File(tempFolder.root, "state.db")
            val config = testConfig(stateDb)
            val store = StateStore(stateDb.absolutePath, clock = fixedClock)
            val core = NutritionCore(databasePath = { config.nutritionDbPath })
            val resolver = FoodResolver(core, BarcodeLookup { ProductLookup.NotFound }, BrandedFoodSearch { emptyList() })
            val protocol = McpProtocolHandler(McpToolExecutor(store, resolver, fixedClock))
            application { configureKatekiMcp(config, store, protocol) }

            val mcpWithSyncToken =
                client.post("/mcp") {
                    header(HttpHeaders.Authorization, "Bearer sync-phone-secret")
                    setBody("""{"jsonrpc":"2.0","id":1,"method":"ping"}""")
                }
            assertThat(mcpWithSyncToken.status).isEqualTo(HttpStatusCode.Unauthorized)

            val syncWithMcpToken = client.get("/sync/inbox") { header(HttpHeaders.Authorization, "Bearer mcp-rw-secret") }
            assertThat(syncWithMcpToken.status).isEqualTo(HttpStatusCode.Unauthorized)

            val badOrigin =
                client.post("/mcp") {
                    header(HttpHeaders.Authorization, "Bearer mcp-rw-secret")
                    header(HttpHeaders.Origin, "http://localhost.evil.example")
                    setBody("""{"jsonrpc":"2.0","id":1,"method":"ping"}""")
                }
            assertThat(badOrigin.status).isEqualTo(HttpStatusCode.Forbidden)

            val zeroPortOrigin =
                client.post("/mcp") {
                    header(HttpHeaders.Authorization, "Bearer mcp-rw-secret")
                    header(HttpHeaders.Origin, "http://localhost:0")
                    setBody("""{"jsonrpc":"2.0","id":1,"method":"ping"}""")
                }
            assertThat(zeroPortOrigin.status).isEqualTo(HttpStatusCode.Forbidden)

            val roRes = client.callTool("set_day_kind", """{"date":"2026-12-15","kind":"TRAINING"}""", token = "mcp-ro-secret")
            assertThat(roRes["isError"]!!.jsonPrimitive.boolean).isTrue()

            core.close()
            store.close()
        }

    @Test
    fun `searches real db, fits portions, queues meal with overlay, and syncs receipts`() =
        testApplication {
            val stateDb = File(tempFolder.root, "state2.db")
            val config = testConfig(stateDb)
            val store = StateStore(stateDb.absolutePath, clock = fixedClock)
            val core = NutritionCore(databasePath = { config.nutritionDbPath })
            val resolver = FoodResolver(core, BarcodeLookup { ProductLookup.NotFound }, BrandedFoodSearch { emptyList() })
            val protocol = McpProtocolHandler(McpToolExecutor(store, resolver, fixedClock))
            application { configureKatekiMcp(config, store, protocol) }

            val up = client.uploadSnapshot(SyncSnapshotUpload(sampleSnapshot(revision = 2L)))
            assertThat(up.status).isEqualTo(HttpStatusCode.OK)
            assertThat(client.uploadSnapshot(SyncSnapshotUpload(sampleSnapshot(revision = 1L))).status).isEqualTo(HttpStatusCode.Conflict)

            val tofuRef =
                client
                    .callTool("search_foods", """{"query":"tofu","limit":3}""")["structuredContent"]!!
                    .jsonObject["results"]!!
                    .jsonArray
                    .first()
                    .jsonObject["ref"]!!
                    .jsonPrimitive
                    .content
            assertThat(tofuRef).startsWith("db:")

            val fit = client.callTool("fit_portions", """{"items":[{"ref":"$tofuRef","grams":100}],"target_kcal":300}""")
            assertThat(fit["structuredContent"]!!.jsonObject["improved"]!!.jsonPrimitive.boolean).isTrue()

            val queueArgs =
                """{"date":"2026-12-16","time":"13:00","title":"Tofu Lunch","idempotency_key":"k-1",""" +
                    """"items":[{"ref":"$tofuRef","grams":200}]}"""
            val q1 = client.callTool("queue_meal", queueArgs)["structuredContent"]!!.jsonObject
            val q2 = client.callTool("queue_meal", queueArgs)["structuredContent"]!!.jsonObject
            assertThat(q1["commandId"]).isEqualTo(q2["commandId"])
            assertThat(q2["deduplicated"]!!.jsonPrimitive.boolean).isTrue()

            val day = client.callTool("get_day", """{"date":"2026-12-16"}""")["structuredContent"]!!.jsonObject
            assertThat(day["isFuturePreLog"]!!.jsonPrimitive.boolean).isTrue()
            assertThat(day["meals"]!!.jsonArray).hasSize(1)
            assertThat(day["consumed"]!!.jsonObject["kcal"]!!.jsonPrimitive.int).isGreaterThan(0)

            val inboxText = client.get("/sync/inbox") { header(HttpHeaders.Authorization, "Bearer sync-phone-secret") }.bodyAsText()
            val cmdId =
                SyncJson
                    .decodeFromString(SyncInboxResponse.serializer(), inboxText)
                    .commands
                    .single()
                    .commandId
            val receipt = SyncReceipt(cmdId, SyncReceiptStatus.APPLIED, resolvedMealId = "9001", processedAt = "2026-12-15T12:05:00Z")
            val ackText = client.uploadSnapshot(SyncSnapshotUpload(sampleSnapshot(revision = 3L), listOf(receipt))).bodyAsText()
            assertThat(SyncJson.decodeFromString(SyncSnapshotAckResponse.serializer(), ackText).pendingCommands).isEqualTo(0)

            val status = client.callTool("get_sync_status", """{"command_id":"$cmdId"}""")["structuredContent"]!!.jsonObject
            assertThat(status["command"]!!.jsonObject["status"]!!.jsonPrimitive.content).isEqualTo("APPLIED")
            assertThat(status["command"]!!.jsonObject["resolvedMealId"]!!.jsonPrimitive.content).isEqualTo("9001")

            // Targeting an already-APPLIED command_id is rejected (must use meal_id + fingerprint)
            val staleTargetRes = client.callTool("delete_or_replace_meal", """{"operation":"delete","command_id":"$cmdId"}""")
            assertThat(staleTargetRes["isError"]!!.jsonPrimitive.boolean).isTrue()

            // Backdated weight without measured_at_ms gets a timestamp matching that past date
            val pastWeight = client.callTool("queue_weight", """{"date":"2026-12-10","weight_kg":74.1}""")
            assertThat(pastWeight["isError"]!!.jsonPrimitive.boolean).isFalse()

            core.close()
            store.close()
        }

    @Test
    fun `simulation mode isolates state db path and refuses to overwrite live snapshot`() =
        testApplication {
            val liveDb = File(tempFolder.root, "live.db")
            val simConfig =
                McpConfig.fromEnvAndArgs(
                    args = arrayOf("--backup=/tmp/fake.zip"),
                    env = mapOf("KATEKI_STATE_DB" to liveDb.absolutePath),
                )
            assertThat(simConfig.stateDbPath).isNotEqualTo(liveDb.absolutePath)

            val liveStore = StateStore(liveDb.absolutePath, simulationMode = false, clock = fixedClock)
            liveStore.applySnapshotUpload(SyncSnapshotUpload(sampleSnapshot(revision = 1L)))
            liveStore.close()

            val simStoreOnLive = StateStore(liveDb.absolutePath, simulationMode = true, clock = fixedClock)
            val failed = runCatching { simStoreOnLive.seedSimulation(sampleSnapshot(revision = 1L).copy(deviceId = "simulation")) }
            assertThat(failed.isFailure).isTrue()
            simStoreOnLive.close()
        }
}
