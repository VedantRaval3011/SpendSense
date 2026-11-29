package app.spendsense.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

/** Shared SDK levels. targetSdk 36 is the Google Play minimum for new apps since 31 Aug 2026. */
object SpendSenseSdk {
    const val COMPILE = 36
    const val TARGET = 36
    const val MIN = 26
}
