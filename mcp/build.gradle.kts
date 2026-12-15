plugins {
    id("kateki.jvm.library")
    application
    alias(libs.plugins.kotlin.serialization)
}

application {
    mainClass = "dev.antomanc.kateki.mcp.MainKt"
}

tasks.named<JavaExec>("run") {
    workingDir = rootDir
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.nutrition)
    implementation(projects.core.sync)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.sqlite.bundled.jvm)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    runtimeOnly(libs.slf4j.nop)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock)
}
