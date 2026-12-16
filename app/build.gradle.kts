plugins {
    id("kateki.android.application")
    id("kateki.android.compose")
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "dev.antomanc.kateki"

    defaultConfig {
        applicationId = "dev.antomanc.kateki"
        versionCode = 30
        versionName = "2.0.0-beta.6"
        // Open Food Facts asks apps for a contact in the User-Agent. It comes from the builder's
        // ~/.gradle/gradle.properties (kateki.offContact=...), never from the repository.
        val offContact = providers.gradleProperty("kateki.offContact").orElse("").get()
        buildConfigField("String", "OFF_CONTACT", "\"${offContact.replace("\"", "")}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    androidResources {
        localeFilters += listOf("en", "it", "es", "fr", "de", "pt-rBR")
    }

    // Release signing comes from the environment: the release workflow decodes the keystore from the
    // repository secrets (docs/releasing.md). Without KATEKI_KEYSTORE_PATH the release APK stays
    // unsigned, as F-Droid style rebuilds expect; it is never signed with the debug key.
    val keystorePath = providers.environmentVariable("KATEKI_KEYSTORE_PATH").orNull
    if (keystorePath != null) {
        signingConfigs {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("KATEKI_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("KATEKI_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("KATEKI_KEY_PASSWORD").get()
            }
        }
    }

    // Only the GitHub workflow opts in. Store builds and independent rebuilds keep their own update channel.
    val githubUpdates = providers.gradleProperty("kateki.githubUpdates").orNull == "true"
    if (githubUpdates) {
        sourceSets.getByName("release") {
            manifest.srcFile("src/github/AndroidManifest.xml")
            res.directories.add("src/github/res")
        }
    }
    buildTypes {
        debug {
            buildConfigField("boolean", "GITHUB_UPDATES", "false")
            applicationIdSuffix = ".debug"
        }
        release {
            buildConfigField("boolean", "GITHUB_UPDATES", githubUpdates.toString())
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.ai)
    implementation(projects.core.data)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.compose)
    implementation(libs.zxing.core)
    implementation(libs.work.runtime)
    implementation(libs.glance.appwidget)
    implementation(libs.appfunctions)
    ksp(libs.appfunctions.compiler)

    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.turbine)
    testImplementation(libs.glance.appwidget.testing)
    testImplementation(libs.appfunctions.testing)
    kspTest(libs.appfunctions.compiler)
    debugImplementation(libs.compose.ui.test.manifest)
}
