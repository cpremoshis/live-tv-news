plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.livenews.tv"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.livenews.tv"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        // URL of the hosted channel list (JSON), read at each launch: lineup/channels.json on this
        // repo's main branch, so pushing it updates installed apps. Logos load from the URLs in it.
        // Nothing is bundled: the app needs this (or its last downloaded copy) to show channels.
        buildConfigField(
            "String",
            "CHANNEL_LIST_URL",
            "\"https://raw.githubusercontent.com/cpremoshis/live-tv-news/main/lineup/channels.json\"",
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with this Mac's debug key so it installs over debug builds and keeps settings.
            // Use this build on the TVs: Android can't fully compile debug builds, which makes
            // fast guide scrolling stutter. A Play Store release would need its own key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    androidResources {
        // assets/channels.json is only a copy for builds from before 2026-12-21, which download
        // the list from that path. Keep it out of the APK; delete it once no such build is in use.
        ignoreAssetsPatterns += "!channels.json"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui.compose)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
}
