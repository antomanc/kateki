plugins {
    id("kateki.jvm.library")
}

// The nutrition_core.db reader, on the bundled SQLite (FTS5 everywhere). Plain JVM so the app
// (through core:data) and the :eval harness search the same foods the same way.
dependencies {
    api(projects.core.model)
    api(libs.sqlite.bundled)
    implementation(libs.kotlinx.coroutines.core)
}
