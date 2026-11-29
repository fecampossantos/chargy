plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.chargy.pet"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.chargy.pet"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0"
    }

    signingConfigs {
        create("sideload") {
            storeFile = file("chargy-sideload.jks")
            storePassword = "chargywatch"
            keyAlias = "chargy"
            keyPassword = "chargywatch"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sideload")
        }
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Lightweight Wear OS Watch Face Complication data source API (everything else is pure Android SDK + Kotlin stdlib)
    implementation("androidx.wear.watchface:watchface-complications-data-source:1.2.1")
}
