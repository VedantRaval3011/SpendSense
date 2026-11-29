plugins {
    alias(libs.plugins.spendsense.android.feature)
}

android {
    namespace = "app.spendsense.feature.review"
}

dependencies {
    implementation(projects.core.parser)
}

dependencies {
    implementation(libs.androidx.activity.compose)
}
