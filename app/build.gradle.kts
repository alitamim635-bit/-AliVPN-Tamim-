plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    // The code package stays com.alitamim.alivpn; only the installed app id is new.
    namespace = "com.alitamim.alivpn"
    compileSdk = 35

    defaultConfig {
        // A new app id, so this app installs next to the other VPN apps instead of replacing them.
        applicationId = "com.alitamim.roghi"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "0.5.0"
        ndk {
            // arm64 only: smaller APK (almost all phones from the last years are arm64)
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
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
            // Unpack the native files at install time. The MASQUE and Tor cores (libusque.so, libtor.so
            // and the bridge programs) are programs that the app starts as separate processes, so they
            // must exist as real files.
            useLegacyPackaging = true
            // Do not strip the Go programs.
            keepDebugSymbols += setOf(
                "**/libusque.so",
                "**/libtor.so",
                "**/liblyrebird.so",
                "**/libsnowflake.so",
                "**/libwebtunnel.so"
            )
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

// Collects the Tor core (tor program, country files, bridge programs). Also never fails the build.
val buildTor = tasks.register<Exec>("buildTor") {
    val dest = layout.projectDirectory.dir("src/main/jniLibs/arm64-v8a").asFile
    val script = layout.projectDirectory.file("scripts/build-tor.sh").asFile
    onlyIf { !File(dest, "libtor.so").exists() }
    isIgnoreExitValue = true
    commandLine("bash", script.absolutePath, dest.absolutePath)
}

tasks.named("preBuild") { dependsOn(buildUsque, buildTor) }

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
