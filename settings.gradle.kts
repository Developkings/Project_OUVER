pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // usb-serial-for-android (the USB cable monocle) is published only on JitPack. JitPack builds
        // from source on demand, so it may serve that one group and nothing else.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.mik3y") }
        }
    }
}

rootProject.name = "Ouver"
include(":core", ":app", ":tools", ":recording")
// The recording analysis tool; `./gradlew :tools:run --args="<zip>"` (docs/plan.md, M03).
project(":tools").projectDir = file("tools/analyze")
// The recording test's file format, shared by tools/analyze and the app's debug build only.
project(":recording").projectDir = file("tools/recording")
