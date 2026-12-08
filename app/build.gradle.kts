plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sam.cinema"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sam.cinema"
        minSdk = 23
        targetSdk = 34
        versionCode = 4
        versionName = "1.3"
        // Android TVs use ARM chips (many run 32-bit Android even on 64-bit hardware)
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") } // 32- and 64-bit TVs (Haier, Sony, …)
    }

    signingConfigs {
        // Kept in the project so every future update installs over the old one (no uninstall needed).
        create("sam") {
            storeFile = rootProject.file("signing/sam-cinema.keystore")
            storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("sam")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // Keep native libs inside the APK (no extracted copies -> less TV storage)
    packaging { jniLibs { useLegacyPackaging = false } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    implementation("androidx.media3:media3-extractor:1.9.0")
    compileOnly("org.checkerframework:checker-qual:3.48.3") // annotations used by the patched MKV reader
    implementation("androidx.media3:media3-datasource-okhttp:1.9.0")
    // FFmpeg audio fallback (AC3/E-AC3/DTS/TrueHD) for TVs whose chip can't decode them
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
}
