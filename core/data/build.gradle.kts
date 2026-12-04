plugins {
    id("kateki.android.library")
}

dependencies {
    api(projects.core.model)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.turbine)
}

android {
    namespace = "dev.antomanc.kateki.core.data"
}
