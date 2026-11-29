plugins {
    alias(libs.plugins.spendsense.jvm.library)
}

// Turns bank SMS and payment-app notifications into Detections. Pure Kotlin, no Android:
// the capture module hands it plain text, so every parser rule is unit-tested on the JVM.

dependencies {
    api(projects.core.domain)
}

dependencies {
    testImplementation(projects.core.testing)
}
