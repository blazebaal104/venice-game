plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.blazebaal.venice"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.blazebaal.venice"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        // MapTiler satellite key (free account), set as the GitHub secret MAPTILER_KEY; empty = Esri fallback
        buildConfigField("String", "MAPTILER_KEY", "\"${System.getenv("MAPTILER_KEY") ?: ""}\"")
    }

    buildFeatures { buildConfig = true }

    // Fixed key committed to the repo so every build can be installed over the previous one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("venice-debug.keystore")
            storePassword = "venice"
            keyAlias = "venice"
            keyPassword = "venice"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("debug") }
        // What the players get (build.yml). Every release up to build 433 was the *debug* build: on a debuggable app
        // Android runs CheckJNI (every GL call of the frame checked), never compiles the code ahead of time and leaves
        // most of the JIT's optimisations off. Same key and application id: it installs over the old builds.
        // No R8: the crash reports need real line numbers.
        getByName("release") {
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // (assembleRelease would run lint first, minutes for nothing here)
    lint { checkReleaseBuilds = false; abortOnError = false }

    // keep the map/mesh assets uncompressed-friendly
    androidResources { noCompress += listOf("map", "mesh", "gtc", "chr") }     // (deflated already; .etc halves)

    // the pre-baked city (see baker/): generated into build/, packaged as assets/tiles/*.gtc
    // and src/main/assets as baker/PackAssets.kt repacks them
    sourceSets["main"].assets.setSrcDirs(listOf(layout.buildDirectory.dir("generated/packed"), layout.buildDirectory.dir("generated/baked")))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
    // no runtime null checks on every parameter of every call (all callers are Kotlin, checked by the compiler)
    compilerOptions { freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions") }
}

// No dependencies: the game uses only the Android platform and the Kotlin standard library.

// bake the city before the app is assembled
tasks.named("preBuild") { dependsOn(":baker:bakeTiles", ":baker:bakeFleet", ":baker:feedSample", ":baker:packAssets") }
