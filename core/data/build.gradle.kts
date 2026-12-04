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
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    implementation(libs.datastore.preferences)
    implementation(libs.ktor.client.core)
    api(libs.health.connect)
    ksp(libs.room.compiler)

    testImplementation(libs.turbine)
    testImplementation(libs.ktor.client.mock)
    // Real android.database exceptions: Room reads their messages to resolve upsert conflicts,
    // and the android.jar stubs drop them.
    testImplementation(libs.robolectric)
    // The Android artifact ships only Android natives; host unit tests load the JVM one.
    testImplementation(libs.sqlite.bundled.jvm)
}
