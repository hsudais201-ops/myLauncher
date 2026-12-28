pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "mclauncher"
include(":app-ui", ":core-launch", ":core-runtime", ":native-bridge", ":boot-probe", ":core-download", ":core-versions", ":core-auth", ":mods", ":input")
// The Rust edition needs Starling staged first: see tools/starling/build.sh.
if (providers.gradleProperty("starlingDir").isPresent) include(":rust-edition")
