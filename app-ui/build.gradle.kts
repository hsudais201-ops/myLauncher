plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.mclauncher.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.mclauncher"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true }
    // Java and LWJGL load libraries by path, so they must be real files on the device.
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core-runtime"))
    implementation(project(":core-launch"))
    implementation(project(":core-versions"))
    implementation(project(":core-auth"))
    implementation(project(":mods"))
    implementation(project(":input"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    // Pin the AndroidX native path library to its current stable 16 KB-compatible release.
    implementation("androidx.graphics:graphics-path:1.1.0")
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
}
