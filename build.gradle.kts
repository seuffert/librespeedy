// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.google.dagger.hilt.android) apply false
    alias(libs.plugins.google.devtools.ksp) apply false
    alias(libs.plugins.spotless)
}

spotless {
    kotlin {
        // All Kotlin source files under the app module
        target("app/src/**/*.kt")
        ktfmt("0.54").kotlinlangStyle()
        trimTrailingWhitespace()
        endWithNewline()
    }
    kotlinGradle {
        // Root and app-level Gradle Kotlin scripts
        target("*.gradle.kts", "app/*.gradle.kts")
        ktfmt("0.54").kotlinlangStyle()
        trimTrailingWhitespace()
        endWithNewline()
    }
}
