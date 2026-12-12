plugins {
    id("kateki.jvm.library")
    application
    alias(libs.plugins.kotlin.serialization)
}

application {
    mainClass = "dev.antomanc.kateki.eval.MainKt"
}

// Paths in the CLI (golden set, database, report) are relative to the repository root.
tasks.named<JavaExec>("run") {
    workingDir = rootDir
}

dependencies {
    implementation(projects.core.ai)
    implementation(projects.core.nutrition)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    // Ktor logs through SLF4J; the CLI prints its own progress and nothing else.
    runtimeOnly(libs.slf4j.nop)
}

tasks.register<JavaExec>("benchmarkLookup") {
    description = "Measure local food search on the bundled database, without a provider."
    group = "verification"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "dev.antomanc.kateki.eval.LookupBenchmarkKt"
    workingDir = rootDir
}

tasks.register<JavaExec>("benchmarkWorkbench") {
    description = "Measure local fitting, weighed pantry entries and label correction on synthetic data."
    group = "verification"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "dev.antomanc.kateki.eval.WorkbenchBenchmark"
    jvmArgs("-Xms256m", "-Xmx256m", "-Xbatch", "-XX:ActiveProcessorCount=2")
}
