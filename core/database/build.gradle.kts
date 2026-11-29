plugins {
    alias(libs.plugins.spendsense.android.library)
    alias(libs.plugins.spendsense.android.room)
    alias(libs.plugins.spendsense.hilt)
}

android {
    namespace = "app.spendsense.core.database"
}

dependencies {
    api(projects.core.model)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.sqlcipher.android)

    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
