import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.dagger.hilt.android)
    alias(libs.plugins.google.devtools.ksp)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties =
    Properties().apply {
        if (keystorePropertiesFile.exists()) {
            load(FileInputStream(keystorePropertiesFile))
        }
    }

android {
    namespace = "org.seuffert.librespeedy"
    // noinspection GradleDependency
    compileSdk = 36

    defaultConfig {
        applicationId = "org.seuffert.librespeedy"
        minSdk = 31
        // noinspection OldTargetApi
        targetSdk = 36
        // also change in fastlane metadata
        versionCode = 501
        versionName = "0.5.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
        getByName("debug") {
            isDebuggable = true
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }

    bundle {
        language {
            // Disable per-language APK splits so all locale resources are always
            // present on-device. Without this, Play Store delivers language resources
            // as separate splits that may not yet be downloaded when the user switches
            // language via LocaleManager, causing a silent fallback to the default locale.
            @Suppress("UnstableApiUsage")
            enableSplit = false
        }
    }

    lint {
        // Capture existing warnings as a one-time baseline; re-run
        // `./gradlew updateLintBaseline` to refresh after intentional changes.
        baseline = file("lint-baseline.xml")
        disable.add("GradleDependency") // <--- Add this line
        warningsAsErrors = true
        abortOnError = true
        // CI runs lintDebug explicitly; skip the implicit release lint pass.
        checkReleaseBuilds = false
        xmlReport = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

detekt {
    // Only scan hand-written sources; exclude KSP/Hilt generated code.
    source.setFrom("src/main/java", "src/test/java")
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
    allRules = false
    // Fail the build on warnings and above (replaces 1.x build.maxIssues).
    failOnSeverity.set(dev.detekt.gradle.extensions.FailOnSeverity.Warning)
    // Capture existing findings as a one-time baseline; re-run
    // `./gradlew detektBaseline` to refresh after intentional changes.
    baseline = file("$projectDir/config/detekt/baseline.xml")
}

// Detekt embeds Kotlin compiler which needs JVM target pinned to 17
// (JDK 25 would be picked up from the Gradle daemon otherwise).
tasks.withType<dev.detekt.gradle.Detekt>().configureEach { jvmTarget.set("17") }

tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>().configureEach { jvmTarget.set("17") }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.hilt.android)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.maxmind.db)
    implementation(libs.material)
    implementation(libs.androidx.compose.ui.text)
    implementation(libs.androidx.core.splashscreen)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.hilt.android.testing)
    androidTestImplementation(libs.androidx.runner)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    ksp(libs.hilt.android.compiler)
    ksp(libs.hilt.compiler)
}
