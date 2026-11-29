plugins {
    alias(libs.plugins.spendsense.jvm.library)
}

// Domain layer: models, accounting rules and (later) repository interfaces and use cases.
// Pure Kotlin: no Android, no persistence, no I/O.
