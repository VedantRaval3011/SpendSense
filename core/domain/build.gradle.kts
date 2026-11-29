plugins {
    alias(libs.plugins.spendsense.jvm.library)
}

// Domain layer: models, accounting rules, validation, repository interfaces and use cases.
// Pure Kotlin: no Android, no persistence, no I/O.

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.javax.inject)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(projects.core.testing)
}
