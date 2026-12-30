plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.yhcramo.watchlink"
    compileSdk = 37

    defaultConfig {
        // Must match the phone app exactly, otherwise the Wearable Data Layer
        // cannot route messages between the two apps.
        applicationId = "com.yhcramo.watchlink"
        // Wear OS 3.x (the Xiaomi Watch 2 Pro ships Wear OS 3.5) == API 30+
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    // Activity Result APIs need fragment >= 1.3.0 (play-services-basement pins 1.1.0).
    implementation(libs.androidx.fragment)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)

    implementation(libs.androidx.health.services.client)
    implementation(libs.androidx.wear.watchface)
    // Restores the passive-monitoring registration after a reboot.
    implementation(libs.androidx.work.runtime.ktx)
}
