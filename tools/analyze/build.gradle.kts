// Recording analysis on the PC: reads export zips of the recording test and writes report.md.
// Uses only core/ (no Android), so it runs on any JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

application {
    mainClass.set("org.ouver.tools.analyze.MainKt")
}

// Paths on the command line are read from the repository root, as written in docs/plan.md.
tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
}

dependencies {
    implementation(project(":recording"))
    testImplementation(libs.junit)
}
