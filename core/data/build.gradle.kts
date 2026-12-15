plugins {
    id("kateki.android.library")
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.antomanc.kateki.core.data"
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(projects.core.model)
    api(projects.core.nutrition)
    api(projects.core.sync)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    implementation(libs.datastore.preferences)
    api(libs.health.connect)
    ksp(libs.room.compiler)

    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.turbine)
    // Real android.database exceptions: Room reads their messages to resolve upsert conflicts,
    // and the android.jar stubs drop them.
    testImplementation(libs.robolectric)
    // The Android artifact ships only Android natives; host unit tests load the JVM one.
    testImplementation(libs.sqlite.bundled.jvm)
}
