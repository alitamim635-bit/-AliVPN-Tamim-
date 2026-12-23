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

    packaging {
        jniLibs {
            // Unpack the native files at install time. The MASQUE core (libusque.so) is a
            // program that the app starts as a separate process, so it must exist as a real file.
            useLegacyPackaging = true
            // Do not strip the Go program.
            keepDebugSymbols += "**/libusque.so"
        }
    }
}

// Builds the MASQUE core (usque) with the Go toolchain of the build machine. It never fails the
// build: if Go or the download is missing, the app still builds and MASQUE reports "core missing".
val buildUsque = tasks.register<Exec>("buildUsque") {
    val out = layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/libusque.so").asFile
    val script = layout.projectDirectory.file("scripts/build-usque.sh").asFile
    onlyIf { !out.exists() }
    isIgnoreExitValue = true
    commandLine("bash", script.absolutePath, out.absolutePath)
}
tasks.named("preBuild") { dependsOn(buildUsque) }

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
