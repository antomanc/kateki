plugins {
    id("kateki.jvm.library")
    alias(libs.plugins.kotlin.serialization)
}

// Pure JVM sync contract shared by the Android bridge (:core:data) and the self-hosted MCP server (:mcp).
dependencies {
    api(projects.core.model)
    implementation(libs.kotlinx.serialization.json)
}
