// The recording test's file format (prompt lists, manifest, export zip). Pure Kotlin.
// Used by tools/analyze and by the app's debug build only, so release builds carry none of it
// (docs/plan.md, M03 guardrail: the recording mode is absent from release builds).
plugins {
    alias(libs.plugins.kotlin.jvm)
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

dependencies {
    api(project(":core"))
    testImplementation(libs.junit)
}
