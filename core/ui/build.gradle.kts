plugins {
    alias(libs.plugins.spendsense.android.library)
    alias(libs.plugins.spendsense.android.library.compose)
}

android {
    namespace = "app.spendsense.core.ui"
}

// Shared Compose building blocks: theme, money formatting, icons and common components.

dependencies {
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.material.iconsCore)
    api(libs.androidx.compose.ui)
    implementation(projects.core.domain)
    // App lock: BiometricPrompt needs a FragmentActivity; the explicit fragment version keeps
    // it in step with the activity library Compose uses.
    api(libs.androidx.biometric)
    api(libs.androidx.fragment.ktx)
}
