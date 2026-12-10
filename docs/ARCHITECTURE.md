# Flame Launcher architecture

## Platform and product boundary

Flame Launcher is a native Kotlin Android app for Minecraft: Java Edition. It is not a desktop launcher and it does not act as a catalog for unrelated games. The Android app uses Jetpack Compose for its UI and Android's Storage Access Framework (SAF) for user-selected game storage.

## Layers

- **UI:** Compose screens render immutable state and send user actions.
- **Application/domain:** version resolution, install planning, storage preflight, profile selection and launch-readiness policies. These policies should remain pure and unit-testable wherever possible.
- **Data:** repositories coordinate Mojang metadata, verified downloads, SAF documents, preferences, authentication and runtime inspection.
- **Platform integration:** SAF, Android lifecycle, runtime loading, renderer, input and audio are isolated behind explicit interfaces.

Repositories own data access. UI composables must not directly implement network, file-copy or game-launch operations. Long-running I/O belongs off the main thread and must expose progress and cancellation.

## Storage rules

- Request access only through Android's system document-tree picker.
- Persist the URI read/write grant when the provider supports it.
- Treat provider capacity as unknown when it cannot be measured reliably.
- Estimate only missing, non-reusable destinations; deduplicate identical storage keys.
- Include one largest in-flight temporary file and a conservative reserve in preflight.
- Write to temporary documents, verify expected size/hash, then promote to final destinations.
- Preserve verified completed files so interrupted installs can resume safely.

## Play readiness

Play remains disabled unless all required gates are satisfied:

1. Supported Android Java runtime is installed and its execution is proven.
2. Native dependencies resolve for the device ABI and Android API level.
3. Graphics renderer, input bridge and audio integration are available.
4. Microsoft/Xbox/Minecraft authentication is complete and Minecraft entitlement is verified.
5. Launch arguments, classpath and game directory are valid.
6. The target version passes a real physical-device gameplay test.

A runtime folder import, ELF header check, architecture match or diagnostic candidate report is not proof that the JVM can load or run. Do not silently treat desktop Linux artifacts as Android-compatible.

## Account and licensing

Use supported Microsoft/Xbox/Minecraft authentication. Do not collect passwords directly, bypass account security, bundle proprietary Minecraft assets, or bypass purchase/region/device requirements. Third-party runtime and renderer reuse requires license and security review.
