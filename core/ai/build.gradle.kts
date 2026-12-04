plugins {
    id("kateki.jvm.library")
}

dependencies {
    api(projects.core.model)
    api(libs.ktor.client.core)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.ktor.client.mock)
}
