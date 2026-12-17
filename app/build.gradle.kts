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
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // keep the map/mesh assets uncompressed-friendly
    androidResources { noCompress += listOf("map", "mesh", "gtc", "etc", "chr") }

    // the pre-baked city (see baker/): generated into build/, packaged as assets/tiles/*.gtc
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/baked"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

// No dependencies: the game uses only the Android platform and the Kotlin standard library.

// bake the city before the app is assembled
tasks.named("preBuild") { dependsOn(":baker:bakeTiles", ":baker:bakeFleet", ":baker:feedSample") }
