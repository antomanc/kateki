package dev.antomanc.kateki.mcp

import java.io.File

/** Runtime configuration for the self-hosted Kateki MCP & Sync server. */
data class McpConfig(
    val mcpToken: String?,
    val mcpReadOnlyToken: String?,
    val syncToken: String?,
    val nutritionDbPath: String,
    val stateDbPath: String,
    val bindHost: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT,
    val allowedOrigins: Set<String> = emptySet(),
    val backupFile: File? = null,
) {
    val simulationMode: Boolean get() = backupFile != null

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 8_787
        const val DEFAULT_NUTRITION_DB = "core/data/src/main/assets/nutrition_core.db"
        const val DEFAULT_STATE_DB = "kateki_mcp_state.db"
        const val DEFAULT_SIMULATION_STATE_DB = "kateki_mcp_simulation.db"

        fun fromEnvAndArgs(
            args: Array<String>,
            env: Map<String, String> = System.getenv(),
        ): McpConfig {
            val backupArg = args.firstOrNull { it.startsWith("--backup=") }?.removePrefix("--backup=")
            val backupPath = backupArg ?: env["KATEKI_BACKUP_FILE"]?.takeIf { it.isNotBlank() }
            val backupFile = backupPath?.let(::File)
            val stateDbPath = resolveStateDbPath(backupFile != null, env)
            val origins =
                env["KATEKI_ALLOWED_ORIGINS"]
                    .orEmpty()
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            return McpConfig(
                mcpToken = env["KATEKI_MCP_TOKEN"]?.takeIf { it.isNotBlank() },
                mcpReadOnlyToken = env["KATEKI_MCP_READONLY_TOKEN"]?.takeIf { it.isNotBlank() },
                syncToken = env["KATEKI_SYNC_TOKEN"]?.takeIf { it.isNotBlank() },
                nutritionDbPath = env["KATEKI_NUTRITION_DB"]?.takeIf { it.isNotBlank() } ?: DEFAULT_NUTRITION_DB,
                stateDbPath = stateDbPath,
                bindHost = env["KATEKI_BIND_HOST"]?.takeIf { it.isNotBlank() } ?: DEFAULT_HOST,
                port = env["KATEKI_PORT"]?.toIntOrNull() ?: DEFAULT_PORT,
                allowedOrigins = origins,
                backupFile = backupFile,
            )
        }

        /** Never lets simulation mode reuse the live `KATEKI_STATE_DB` file (even inside Docker). */
        private fun resolveStateDbPath(
            simulation: Boolean,
            env: Map<String, String>,
        ): String {
            val livePath = env["KATEKI_STATE_DB"]?.takeIf { it.isNotBlank() } ?: DEFAULT_STATE_DB
            if (!simulation) return livePath
            val explicitSim = env["KATEKI_SIMULATION_STATE_DB"]?.takeIf { it.isNotBlank() }
            if (explicitSim != null && explicitSim != livePath) return explicitSim
            val liveFile = File(livePath)
            val parent = liveFile.parentFile
            return if (parent != null) File(parent, DEFAULT_SIMULATION_STATE_DB).path else DEFAULT_SIMULATION_STATE_DB
        }
    }
}
