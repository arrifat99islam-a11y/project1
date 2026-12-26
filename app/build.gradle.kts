plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.arrifat.call"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.arrifat.call"
        minSdk = 26
        multiDexEnabled = true
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        val relayUrl = System.getenv("RELAY_URL")?.takeIf { it.isNotBlank() } ?: "ws://10.0.2.2:8080"
        val relayToken = System.getenv("RELAY_TOKEN")?.takeIf { it.isNotBlank() } ?: "dev-token-change-me"
        buildConfigField("String", "RELAY_URL", "\"$relayUrl\"")
        buildConfigField("String", "RELAY_TOKEN", "\"$relayToken\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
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
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
