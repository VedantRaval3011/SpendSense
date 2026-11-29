plugins {
    alias(libs.plugins.spendsense.android.library)
}

android {
    namespace = "app.spendsense.core.security"
}

// Key management (Android Keystore) and, later, the biometric app lock.
