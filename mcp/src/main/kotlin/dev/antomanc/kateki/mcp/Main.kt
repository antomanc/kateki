package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.OpenFoodFacts
import dev.antomanc.kateki.core.sync.BackupV7Importer
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.runBlocking
import java.io.File

/** Self-hosted Kateki MCP & Snapshot+Inbox sync server entrypoint. */
fun main(args: Array<String>) {
    val config = McpConfig.fromEnvAndArgs(args)
    require(!config.mcpToken.isNullOrBlank() || !config.mcpReadOnlyToken.isNullOrBlank()) {
        "Set KATEKI_MCP_TOKEN (and/or KATEKI_MCP_READONLY_TOKEN) before starting kateki-mcp."
    }
    if (!config.simulationMode) {
        require(!config.syncToken.isNullOrBlank()) {
            "Set KATEKI_SYNC_TOKEN in live mode (separate from KATEKI_MCP_TOKEN), or pass --backup=<file> for simulation."
        }
        require(config.syncToken != config.mcpToken && config.syncToken != config.mcpReadOnlyToken) {
            "KATEKI_SYNC_TOKEN must be distinct from KATEKI_MCP_TOKEN / KATEKI_MCP_READONLY_TOKEN."
        }
    }
    val nutritionFile = File(config.nutritionDbPath)
    require(nutritionFile.isFile) { "nutrition_core.db not found at ${nutritionFile.absolutePath}" }

    val nutritionCore = NutritionCore(databasePath = { nutritionFile.absolutePath })
    val httpClient = OpenFoodFacts.httpClient(OkHttp.create(), userAgent = "KatekiMCP/0.2 (+https://github.com/antomanc/kateki)")
    val off = OpenFoodFacts(httpClient)
    val stateStore = StateStore(dbPath = config.stateDbPath, simulationMode = config.simulationMode)

    config.backupFile?.let { backup ->
        require(backup.isFile) { "Backup file not found at ${backup.absolutePath}" }
        val snapshot = BackupV7Importer.importFile(backup)
        runBlocking { stateStore.seedSimulation(snapshot) }
        println("kateki-mcp: simulation mode seeded from ${backup.name} (${snapshot.meals.size} meals)")
    }

    val resolver = FoodResolver(foodSearch = nutritionCore, barcodeLookup = off, brandedSearch = off)
    val executor = McpToolExecutor(store = stateStore, resolver = resolver)
    val protocol = McpProtocolHandler(executor = executor)

    val modeLabel = if (config.simulationMode) "simulation" else "live"
    println("kateki-mcp ($modeLabel) listening on http://${config.bindHost}:${config.port} (MCP: /mcp, Sync: /sync/*)")
    val server =
        embeddedServer(CIO, host = config.bindHost, port = config.port) {
            configureKatekiMcp(config, stateStore, protocol)
        }
    Runtime.getRuntime().addShutdownHook(
        Thread {
            nutritionCore.close()
            stateStore.close()
            httpClient.close()
        },
    )
    server.start(wait = true)
}
