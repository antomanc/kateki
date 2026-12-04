import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

internal val Project.libs
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun Project.version(alias: String): String = libs.findVersion(alias).get().requiredVersion

internal fun Project.lib(alias: String) = libs.findLibrary(alias).get()

internal fun Project.configureKotlin() {
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
            freeCompilerArgs.addAll("-opt-in=kotlin.RequiresOptIn", "-Xconsistent-data-class-copy-visibility")
        }
    }
    tasks.withType<Test>().configureEach {
        maxHeapSize = "2g"
    }
}

/** detekt on every module, with the shared config in `config/detekt/detekt.yml`. */
internal fun Project.configureDetekt() {
    pluginManager.apply("dev.detekt")
    extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        parallel.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        source.setFrom(files("src/main/kotlin", "src/test/kotlin"))
    }
    dependencies { add("detektPlugins", lib("compose-rules-detekt")) }
}

internal fun Project.addUnitTestLibraries() {
    dependencies {
        add("testImplementation", lib("junit"))
        add("testImplementation", lib("truth"))
        add("testImplementation", lib("kotlinx-coroutines-test"))
    }
}

/** Pure Kotlin module: domain model, engine, eval. No Android dependency, fast unit tests. */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("org.jetbrains.kotlin.jvm")
            extensions.configure<JavaPluginExtension> {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            configureKotlin()
            configureDetekt()
            addUnitTestLibraries()
            // One entry point for every module: `./gradlew testDebugUnitTest` also runs plain JVM tests.
            tasks.register("testDebugUnitTest") {
                group = "verification"
                description = "Runs the unit tests (alias of `test` for JVM modules)."
                dependsOn("test")
            }
            Unit
        }
}

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("com.android.library")
            extensions.configure<LibraryExtension> {
                compileSdk {
                    version =
                        release(version("compileSdk").toInt()) {
                            minorApiLevel = version("compileSdkMinor").toInt()
                        }
                }
                defaultConfig {
                    minSdk = version("minSdk").toInt()
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                testOptions {
                    unitTests.isIncludeAndroidResources = true
                    unitTests.isReturnDefaultValues = true
                }
                lint {
                    abortOnError = true
                    disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "ObsoleteLintCustomCheck")
                }
            }
            configureKotlin()
            configureDetekt()
            addUnitTestLibraries()
        }
}

class AndroidComposeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
            pluginManager.withPlugin("com.android.library") {
                extensions.configure<LibraryExtension> { buildFeatures { compose = true } }
            }
            pluginManager.withPlugin("com.android.application") {
                extensions.configure<ApplicationExtension> { buildFeatures { compose = true } }
            }
            dependencies {
                val bom = platform(lib("compose-bom"))
                add("implementation", bom)
                add("implementation", lib("compose-ui"))
                add("implementation", lib("compose-foundation"))
                add("implementation", lib("compose-animation"))
                add("implementation", lib("compose-material3"))
                add("implementation", lib("compose-ui-tooling-preview"))
                add("debugImplementation", lib("compose-ui-tooling"))
                add("testImplementation", bom)
            }
        }
}

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("com.android.application")
            extensions.configure<ApplicationExtension> {
                compileSdk {
                    version =
                        release(version("compileSdk").toInt()) {
                            minorApiLevel = version("compileSdkMinor").toInt()
                        }
                }
                defaultConfig {
                    minSdk = version("minSdk").toInt()
                    targetSdk = version("targetSdk").toInt()
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                testOptions {
                    unitTests.isIncludeAndroidResources = true
                }
                lint {
                    abortOnError = true
                    disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "ObsoleteLintCustomCheck")
                }
            }
            configureKotlin()
            configureDetekt()
            addUnitTestLibraries()
        }
}
