# Flame Launcher

Flame Launcher is an Android-first launcher for Minecraft: Java Edition, owned and maintained by **MFLegend**.

## Project direction

- Native Android application built with Kotlin and Jetpack Compose.
- Minecraft-only integration; no unrelated game launchers or desktop launcher targets.
- Touch-first phone and tablet experience with optional external keyboard and mouse support.
- Layered UI, domain, data, storage, and runtime boundaries as the project grows.
- Safe, verified game-file operations with explicit user control, cancellation, recovery, and tests.

## Rebuild status

The repository was intentionally reset for a clean rebuild. The current first stage restores a native Android application foundation:

- Android Gradle project and application module.
- Kotlin + Jetpack Compose dark-mode shell.
- Navigation destinations for Home, Versions, Game Library, Profiles, Mods & Packs, Java Runtime, and Settings.
- Unit tests for stable navigation keys and required Minecraft workflows.
- GitHub Actions workflow for Android unit tests and debug APK assembly.

This foundation is not yet a playable launcher. The storage layer now contains a verified artifact downloader, a preflight-gated install coordinator, ordered stage generation, and a SAF document adapter that stages, verifies, and promotes artifacts. The SAF adapter requires provider rename support and is not yet connected to an in-app install flow. Java runtime execution, renderer/input/audio integration, Microsoft authentication, and physical-device gameplay validation remain gated work. The UI must not imply that Play is ready until all launch prerequisites are implemented and verified.

### Installation pipeline status

- Manifest artifact metadata carries exact Minecraft-relative paths and HTTPS download URLs.
- Preflight checks persisted SAF read-and-write access, verified reusable files, and conservative storage requirements before workspace creation.
- Downloads stream to temporary SAF documents and verify exact byte count plus SHA-1 before promotion.
- Failed downloads are kept away from final artifact paths; temporary and backup documents are tracked for cleanup.
- GitHub Actions is the validation source for this branch. The SAF install adapter and coordinator passed Android CI run #151; the downloader zero-read and boundary regression stages passed runs #152 and #153. The capacity-recheck coordinator changes are under validation in PR #19. No local Gradle build or physical-device/provider compatibility claim is made.
- The install coordinator now requires a capacity-recheck callback: it rechecks the full remaining plan before workspace creation and remaining artifacts before later stages, with explicit confirmation for unknown readings. PR #19 adds this behavior; it is not yet wired into the app UI. A successful file install is not equivalent to a launch-ready Minecraft runtime.

## Established product requirements

- Minecraft: Java Edition is the sole game integration.
- Support a complete content-management direction for mods, modpacks, resource packs, shader packs, and datapacks, including Modrinth and CurseForge where supported.
- Account for Fabric, Forge, NeoForge, and Quilt compatibility, dependencies, version constraints, and safe install/update/uninstall flows.
- Keep world selection explicit for datapack operations.
- Preserve installation profiles and isolated game directories.
- Use Android Storage Access Framework (SAF) for user-selected game storage; do not broaden storage permissions unnecessarily.
- Retrieve Mojang version metadata and validate downloaded artifacts with published hashes and sizes.
- Treat storage capacity that cannot be reliably queried as unknown; warn and let the user decide rather than assuming sufficient space.
- Keep Microsoft/Xbox/Minecraft authentication, entitlement checks, Android-compatible JVM execution, native graphics/input/audio, lifecycle handling, and real-device gameplay behind explicit readiness gates.

## Build and test

The GitHub Actions workflow runs:

```bash
gradle --no-daemon testDebugUnitTest assembleDebug
```

Requirements: JDK 17 and Android SDK components for compile SDK 35.

## Ownership

**Product:** Flame Launcher  
**Owner / maintainer:** MFLegend
