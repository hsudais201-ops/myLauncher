// Starling, the Rust edition, built into the launcher. Its sources are not in this repository:
// tools/starling/build.sh stages them, and -PstarlingDir=<that directory> adds this module.
plugins {
    alias(libs.plugins.android.library)
}

val staged = rootProject.file(providers.gradleProperty("starlingDir").get())

android {
    // Starling's Java code imports its R class from this package.
    namespace = "io.github.juanluci.starling"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    sourceSets.getByName("main") {
        java.srcDir(staged.resolve("java"))
        res.srcDir(staged.resolve("res"))
        assets.srcDir(staged.resolve("assets"))
        jniLibs.srcDir(staged.resolve("jniLibs"))
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
