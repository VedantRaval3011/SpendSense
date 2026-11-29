import app.spendsense.buildlogic.SpendSenseSdk
import app.spendsense.buildlogic.configureKotlinAndroid
import app.spendsense.buildlogic.libs
import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

abstract class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            apply(plugin = "com.android.application")

            extensions.configure<ApplicationExtension> {
                configureKotlinAndroid(this)
                defaultConfig.targetSdk = SpendSenseSdk.TARGET
                testOptions.unitTests.isIncludeAndroidResources = true
                lint.apply {
                    abortOnError = true
                    checkDependencies = true
                    xmlReport = true
                    htmlReport = true
                }
            }
            dependencies {
                "testImplementation"(libs.findLibrary("kotlin.test").get())
                "testImplementation"(libs.findLibrary("junit").get())
            }
        }
    }
}
