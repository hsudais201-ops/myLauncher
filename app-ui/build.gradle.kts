plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.mclauncher.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.mclauncher"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true }
    // Java and LWJGL load libraries by path, so they must be real files on the device.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // The Rust edition brings the C++ runtime too.
            pickFirsts += "**/libc++_shared.so"
        }
    }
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
    if (findProject(":rust-edition") != null) implementation(project(":rust-edition"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
}
