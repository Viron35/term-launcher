plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Chiave di release e password stanno fuori dal repo: le crea scripts/crea-chiave.sh.
val keyDir = file(System.getenv("TERM_LAUNCHER_KEYS") ?: "${System.getProperty("user.home")}/.term-launcher")
val releaseKey = keyDir.resolve("release.jks")
val passwordFile = keyDir.resolve("password")

android {
    namespace = "io.github.termlauncher"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.termlauncher"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "0.3.3"
    }
    signingConfigs {
        if (releaseKey.exists() && passwordFile.exists()) {
            create("release") {
                storeFile = releaseKey
                storePassword = passwordFile.readText().trimEnd('\n')
                keyAlias = "term-launcher"
                keyPassword = storePassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Senza chiave l'APK viene prodotto non firmato.
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
