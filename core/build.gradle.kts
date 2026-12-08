// Pure Kotlin module: no Android imports, so everything here runs in plain JVM tests.
plugins {
    alias(libs.plugins.kotlin.jvm)
    // Test fixtures hold the fake peripheral, shared by core's tests and the app's instrumented tests.
    `java-test-fixtures`
}

// Bytecode for Java 17, the level the Android app compiles to. Built with the installed JDK.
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
    implementation(libs.kotlinx.coroutines.core)
    testFixturesImplementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
