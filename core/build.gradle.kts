plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

/** Shared by the TV and phone apps: the channel list, user settings and the live player. */
android {
    namespace = "com.livenews.core"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 26

        // URL of the hosted channel list (JSON), read at each launch: lineup/channels.json on this
        // repo's main branch, so pushing it updates installed apps. Logos load from the URLs in it.
        // Nothing is bundled: the apps need this (or their last downloaded copy) to show channels.
        buildConfigField(
            "String",
            "CHANNEL_LIST_URL",
            "\"https://raw.githubusercontent.com/cpremoshis/live-tv-news/main/lineup/channels.json\"",
        )
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)

    api(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)

    implementation(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
}
