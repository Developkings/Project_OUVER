import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Room writes each schema version here, so a later version can be tested against it (migrations).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// The prompt lists live in tests/ beside the other test content; only they are copied into the
// debug build's assets, never the rest of tests/.
val recordingPrompts = layout.buildDirectory.dir("generated/recordingPrompts")
val copyRecordingPrompts = tasks.register<Sync>("copyRecordingPrompts") {
    from(rootProject.file("tests")) { include("recording-prompts-*.txt") }
    into(recordingPrompts.map { it.dir("prompts") })
}
tasks.named("preBuild") { dependsOn(copyRecordingPrompts) }

// The captions model bench (M09e item 4) runs on a pt-PT test clip and on the user's «ma» and «na»
// takes; only those files are copied into the debug build's assets, under bench/.
val benchClips = layout.buildDirectory.dir("generated/benchClips")
val copyBenchClips = tasks.register<Sync>("copyBenchClips") {
    from(rootProject.file("tests/fixtures/audio/bench")) { include("*.wav") }
    from(rootProject.file("tests/fixtures/audio/trainer-user")) { include("user-ma-*.wav", "user-na-*.wav") }
    into(benchClips.map { it.dir("bench") })
}
tasks.named("preBuild") { dependsOn(copyBenchClips) }

// sherpa-onnx (Apache-2.0) for the bench: debug builds only, from its GitHub release (not on Maven
// Central), kept out of git and checked against this hash. `node scripts/get-sherpa-onnx.mjs` fetches it.
val sherpaOnnxAar = file("debug-libs/sherpa-onnx-2.0.3.aar")
val sherpaOnnxSha256 = "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50"
val checkSherpaOnnx = tasks.register("checkSherpaOnnx") {
    val aar = sherpaOnnxAar
    val want = sherpaOnnxSha256
    doLast {
        if (!aar.isFile) throw GradleException("Missing $aar: run node scripts/get-sherpa-onnx.mjs")
        val got = MessageDigest.getInstance("SHA-256").digest(aar.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (got != want) throw GradleException("$aar has SHA-256 $got, expected $want")
    }
}
tasks.matching { it.name == "preDebugBuild" }.configureEach { dependsOn(checkSherpaOnnx) }

android {
    namespace = "org.ouver.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.ouver.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // True only in the tester build; the About screen then names it a test build.
        resValue("bool", "test_build", "false")
    }

    // The tester build (M09d) is signed with a test key that lives outside the repository. Its
    // properties file (storeFile, storePassword, keyAlias, keyPassword) is git-ignored; without it
    // the beta APK comes out unsigned and the copy step refuses it.
    val testSigningFile = rootProject.file("test-signing.properties")
    signingConfigs {
        if (testSigningFile.isFile) {
            create("test") {
                val p = Properties().apply { testSigningFile.inputStream().use { load(it) } }
                storeFile = file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        // Release code with the test key, for the Portuguese testers before T1 (plan M09d item 6).
        // The final app uses another key, so testers uninstall it first and keep progress via the data copy.
        create("beta") {
            initWith(getByName("release"))
            versionNameSuffix = "-beta.2"
            resValue("bool", "test_build", "true")
            matchingFallbacks += "release"
            signingConfig = signingConfigs.findByName("test")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // The app's languages for Android 13's per-app language setting (M12d item 3): made from the
    // values-* folders, with English as res/resources.properties names it.
    androidResources {
        generateLocaleConfig = true
    }

    sourceSets {
        // The speech fixture lives in tests/ (test content stays out of production folders).
        // build/fixture-raw holds the raw takes of tests/tools/make-sample-takes.ps1, read only by
        // SampleSessionTest when the sample session is made again (tests/fixtures/README.md).
        getByName("androidTest").assets.srcDirs("../tests/fixtures/audio", "build/fixture-raw")
        // The recording test's prompt lists, debug builds only (docs/plan.md, M03).
        getByName("debug").assets.srcDir(recordingPrompts)
        // The bench's clips (M09e item 4), debug builds only.
        getByName("debug").assets.srcDir(benchClips)
        // The tester build is release code: it takes the release stubs of the debug-only features.
        getByName("beta").kotlin.srcDir("src/release/kotlin")
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    // The recording test is in debug builds only, and so is its file format.
    debugImplementation(project(":recording"))
    // The captions model bench (M09e item 4): debug builds only. scripts/check-release-bench.mjs
    // proves the release and beta APKs carry none of it.
    debugImplementation(files(sherpaOnnxAar))
    // Planted fault for that check only: -Pouver.plantBenchInRelease=true puts sherpa-onnx into the
    // release build, whose APK the check must then refuse. Never set for a real build.
    if (providers.gradleProperty("ouver.plantBenchInRelease").orNull == "true") {
        releaseImplementation(files(sherpaOnnxAar))
    }
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    // Vosk asks for JNA as an AAR; pinned here so the version is ours, not a transitive guess.
    implementation(libs.vosk.android) { exclude(group = "net.java.dev.jna") }
    implementation(libs.jna) { artifact { type = "aar" } }
    // BLE link to Ouver devices (docs/protocol.md).
    implementation(libs.kable)
    // Caption history, stored on the phone only (M04b).
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    // The USB cable monocle (M04b).
    implementation(libs.usb.serial)

    testImplementation(libs.junit)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    // The fake peripheral (core test fixtures): test sources only, never in the APK.
    androidTestImplementation(testFixtures(project(":core")))
    // Screen tests (M09d-b: About and the Portuguese trainer walk). The manifest part adds the empty
    // test activity to debug builds only; release builds never carry either.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
