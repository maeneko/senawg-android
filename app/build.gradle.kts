import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The release key lives outside the repository: ~/.config/senawg-android/signing.properties (storeFile, storePassword,
// keyAlias, keyPassword). Without it the release build is left unsigned.
val signing = Properties().apply {
    val f = File(System.getProperty("user.home"), ".config/senawg-android/signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "org.maeneko.senawg"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.maeneko.senawg"
        minSdk = 26
        targetSdk = 36
        versionCode = 903 // major·10000 + minor·100 + patch
        versionName = "0.9.3"
        // scripts/update-demo.sh builds a «newer» debug copy to update into; a release never sets these.
        providers.gradleProperty("demoVersionName").orNull?.let { versionName = it }
        providers.gradleProperty("demoVersionCode").orNull?.let { versionCode = it.toInt() }
    }

    signingConfigs {
        if (signing.isNotEmpty()) {
            create("release") {
                storeFile = File(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            // Phones only: x86 is for emulators, which run the debug build (every ABI).
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
    }

    // The libraries (the Go engine, ML Kit) are stored compressed: a smaller download, extracted at install.
    packaging {
        jniLibs.useLegacyPackaging = true
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(bom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    // The frosted bar over the wallpaper (the desktop's «Размытие навигации»).
    implementation("dev.chrisbanes.haze:haze:1.7.2")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Master keys are refreshed in the background even when the process is gone.
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // QR scanner: CameraX for the picture, ML Kit's bundled model (no Google Play services needed) for the code.
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    testImplementation("junit:junit:4.13.2")
    // Ed25519 and X25519 on the JVM for the unit tests; the app itself takes them from the Go engine.
    testImplementation("org.bouncycastle:bcprov-jdk18on:1.80")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")

    // engine.aar собирается scripts/build-engine.sh (gomobile bind).
    implementation(files("libs/engine.aar"))
}
