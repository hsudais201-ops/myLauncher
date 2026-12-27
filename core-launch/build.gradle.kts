plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.mclauncher.launch"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

// Ships the probe jar as an asset.
abstract class CopyProbe : DefaultTask() {
    @get:InputFiles abstract val jar: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @TaskAction fun copy() {
        jar.singleFile.copyTo(outputDir.get().file("probe.jar").asFile, overwrite = true)
    }
}

val probe: Configuration by configurations.creating { isTransitive = false }
dependencies {
    testImplementation(libs.junit)
    probe(project(mapOf("path" to ":boot-probe", "configuration" to "runtimeElements")))
    implementation(project(":native-bridge"))
    implementation(project(":input"))
    implementation(project(":core-auth"))
}
val copyProbe = tasks.register<CopyProbe>("copyProbe") { jar.from(probe) }
androidComponents.onVariants {
    it.sources.assets?.addGeneratedSourceDirectory(copyProbe, CopyProbe::outputDir)
}
