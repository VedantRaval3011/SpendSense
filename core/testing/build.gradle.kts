plugins {
    alias(libs.plugins.spendsense.jvm.library)
}

// Test doubles shared by every module's unit tests: in-memory repositories and coroutine rules.

dependencies {
    api(projects.core.domain)
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
}
