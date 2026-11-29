plugins {
    alias(libs.plugins.spendsense.android.library)
    alias(libs.plugins.spendsense.hilt)
}

android {
    namespace = "app.spendsense.core.data"
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.database)

    implementation(libs.androidx.dataStore.preferences)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.room.runtime)
    testImplementation(projects.core.testing)
}
