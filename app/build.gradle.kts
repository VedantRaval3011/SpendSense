plugins {
    alias(libs.plugins.spendsense.android.application)
    alias(libs.plugins.spendsense.android.application.compose)
    alias(libs.plugins.spendsense.hilt)
}

android {
    namespace = "app.spendsense"

    defaultConfig {
        applicationId = "app.spendsense"
        versionCode = 13
        versionName = "0.10.0"
    }

    signingConfigs {
        // A shared debug key, committed on purpose, so every CI test build installs over the
        // previous one and keeps its data. It is never used for Play releases.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    // full: sideloaded, can read bank SMS (and notifications).
    // play: for Google Play, notifications and statements only; no SMS permission or code.
    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
        }
        create("play") {
            dimension = "distribution"
            applicationIdSuffix = ".play"
            versionNameSuffix = "-play"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.core.parser)
    implementation(projects.core.ui)
    implementation(projects.feature.accounts)
    implementation(projects.feature.analytics)
    implementation(projects.feature.categories)
    implementation(projects.feature.dashboard)
    implementation(projects.feature.review)
    implementation(projects.feature.settings)
    implementation(projects.feature.transactions)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.androidx.lifecycle.viewModelCompose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
}
