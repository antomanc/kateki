plugins {
    id("kateki.jvm.library")
}

dependencies {
    api(projects.core.model)
    implementation(libs.kotlinx.coroutines.core)
}
