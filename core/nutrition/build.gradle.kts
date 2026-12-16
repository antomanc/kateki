plugins {
    id("kateki.jvm.library")
}

// The food sources the estimator grounds in: the nutrition_core.db reader, on the bundled
// SQLite (FTS5 everywhere), and the Open Food Facts client. Plain JVM so the app (through
// core:data) and the :eval harness search the same foods the same way.
dependencies {
    api(projects.core.model)
    api(libs.sqlite.bundled)
    api(libs.ktor.client.core)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.ktor.client.mock)
}

// Integration tests open this file directly, outside the JVM test classpath.
tasks.named<Test>("test") {
    inputs.file(rootDir.resolve("core/data/src/main/assets/nutrition_core.db"))
}
