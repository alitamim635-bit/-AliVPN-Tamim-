plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.alitamim.alivpn"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.alitamim.alivpn"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "0.4.0"
        manifestPlaceholders["appLabel"] = "jabaltamim"
        ndk {
            // arm64 only: smaller APK (almost all phones from the last years are arm64)
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        debug {
            // Separate id and name, so the test build installs next to the old app.
            applicationIdSuffix = ".next"
            manifestPlaceholders["appLabel"] = "jabaltamim 2"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // X25519 key generation for the WARP (WireGuard) account.
    implementation("com.google.crypto.tink:tink-android:1.13.0")
    // Xray-core (gomobile AAR) is downloaded into app/libs by the CI workflow.
    implementation(fileTree("libs") { include("*.aar") })
    debugImplementation("androidx.compose.ui:ui-tooling")
}
