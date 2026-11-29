pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "SpendSense"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":core:domain")
include(":core:parser")
include(":core:security")
include(":core:database")
include(":core:data")
include(":core:testing")
include(":core:ui")
include(":feature:accounts")
include(":feature:analytics")
include(":feature:categories")
include(":feature:dashboard")
include(":feature:review")
include(":feature:settings")
include(":feature:transactions")

check(JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_17)) {
    "SpendSense requires JDK 17+, but Gradle is running on JDK ${JavaVersion.current()}."
}
