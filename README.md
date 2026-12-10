# Flame Launcher

**Flame Launcher** is an Android-first launcher for **Minecraft: Java Edition**, owned and maintained by **MFLegend**.

The product is Minecraft-only. It does not bundle or launch unrelated games. The goal is a polished, touch-friendly Android app for managing Minecraft versions, installations, profiles, Java runtimes, mods, resource packs, worlds and skins, and eventually launching Minecraft Java when the complete Android runtime and native integration are proven.

## Current status

This repository is being rebuilt from a clean Android-native foundation. The first milestone provides:

- Native Android application shell built with Kotlin and Jetpack Compose.
- Navigation for Home, Versions, Game Library, Profiles, Mods & Packs, Java Runtime and Settings.
- Android Storage Access Framework folder selection with persisted read/write URI permission.
- Persistent dark/light theme preference.
- An official Mojang version catalog browser with HTTPS metadata URL validation and a bounded manifest response.
- Selected-version metadata validation for the main class, client JAR and asset-index descriptors.
- A fail-closed, unit-tested storage preflight estimation policy.
- Clear launch-readiness messaging: the Play action is not available until runtime, graphics, input, audio, authentication and physical-device requirements are satisfied.

The current app is a foundation build, **not yet a playable Minecraft launcher**. Version downloads, full game-file installation, Microsoft authentication, Android JVM execution, renderer/input/audio integration and gameplay validation are future stages.

## Product requirements

- Android phones and tablets are the primary target; no desktop launcher behavior.
- Minecraft: Java Edition only.
- Touch-first UI, with optional external keyboard and mouse support.
- Use Android SAF for user-selected game storage; do not request broad filesystem access.
- Verify downloaded files before promoting them to final destinations.
- Reuse verified files and content-addressed assets.
- Keep installation profiles and game directories isolated.
- Never enable Play based only on a detected Java version or CPU architecture.
- Authentication must use Microsoft's supported account flow and verify Minecraft entitlement before online play.
- Do not bundle proprietary game content or bypass purchase, account, region or device requirements.
- Primary physical gameplay test target: Samsung Galaxy S24 Ultra. Read actual API, ABI, RAM and free storage from the test device; never hardcode assumptions.

## Build

Requirements: JDK 17, Android SDK platform 35, and Gradle 8.9.

```bash
gradle --no-daemon testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`.

## Development stages

1. Android foundation, navigation, theme and SAF folder selection.
2. Mojang version catalog, verified downloads and complete SAF-backed vanilla installation, including low-storage preflight.
3. Isolated installation profiles and game library.
4. Mod-loader, mods, resource packs, worlds and skin management.
5. Android Java runtime import, ABI/native dependency assessment and lifecycle integration.
6. Microsoft sign-in, Xbox/Minecraft services and entitlement checks.
7. JVM execution, graphics renderer, touch/keyboard/mouse, audio and process lifecycle.
8. Physical-device gameplay validation, performance, thermal and stability testing.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/ROADMAP.md](docs/ROADMAP.md).
