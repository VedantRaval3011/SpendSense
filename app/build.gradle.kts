plugins {
    alias(libs.plugins.spendsense.android.application)
    alias(libs.plugins.spendsense.android.application.compose)
    alias(libs.plugins.spendsense.hilt)
}

android {
    namespace = "app.spendsense"

    defaultConfig {
        applicationId = "app.spendsense"
        versionCode = 8
        versionName = "0.8.0"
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
