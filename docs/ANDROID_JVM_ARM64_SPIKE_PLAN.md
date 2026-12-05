# Flame Launcher — ARM64 JVM proof-of-concept plan

**Product:** Flame Launcher  
**Creator / maintainer:** MFLegend  
**Target:** Android arm64-v8a only for the first runtime spike  
**Status:** Planning only; no third-party source or binaries are integrated.

## Verified project baseline (2026-12-05)

- The Android debug APK build, frontend build, and legacy Rust check all pass in [GitHub Actions run 532](https://github.com/hsudais201-ops/myLauncher/actions/runs/47490178630), for commit `c12ae881680c51b555087d8c37b7103dc4c20635`.
- The Android runtime importer accepts user-supplied extracted ARM64 Java runtimes into app-private storage.
- The ELF inspector and bounded runtime scanner inventory native dependencies without loading or executing them.
- This is not evidence that a JVM can start on Android or that Minecraft can run. The Play readiness gate remains disabled until every required runtime, renderer, input/audio, lifecycle, account/entitlement, and physical-device check passes.

## Verified project baseline (2026-12-05)

- GitHub Actions run [#535](https://github.com/hsudais201-ops/myLauncher/actions/runs/47535685895) completed successfully for commit `ef07b0a49cd1aa5a0a3aba89208735d0c10c21ab`; Android build/unit tests, frontend build, and Rust check all passed.
- The Android debug APK build in [run #534](https://github.com/hsudais201-ops/myLauncher/actions/runs/47535505647) also passed; the subsequent #535 run validates the Chromebook test-qualification documentation update.
- The physical-device test protocol is documented in [ANDROID_ARM64_JVM_DEVICE_TEST_PROTOCOL.md](ANDROID_ARM64_JVM_DEVICE_TEST_PROTOCOL.md), including a check that a Chromebook's actual Android app process ABI is ARM64/64-bit before it is considered for JVM testing.
- The Android runtime importer accepts user-supplied extracted ARM64 Java runtimes into app-private storage.
- The ELF inspector and bounded runtime scanner inventory native dependencies without loading or executing them.
- **Current blocker:** no exact JRE artifact has passed provenance, dependency, and redistribution review, and no physical-device JVM smoke test has been run. Therefore no real JVM loading adapter has been implemented or validated.
- CI success proves repository build/tests only. It is not evidence that a JVM can start on Android or that Minecraft can run. The Play readiness gate remains disabled until every required runtime, renderer, input/audio, lifecycle, account/entitlement, and physical-device check passes.

## Upstream evidence

The [Amethyst Android README](https://github.com/AngelAuraMC/Amethyst-Android/blob/v3_openjdk/README.md) documents Android OpenJDK 8, 17, and 21 ports for ARM64, as well as an Android game surface, OpenGL, OpenAL, and native input. It describes consuming prebuilt JRE artifacts from CI or building the runtime separately. This makes it a useful engineering reference, not an automatically approved dependency.

The same README lists mixed licensing and unresolved components, including ANGLE as “All Rights Reserved” and LWJGLX as unknown license. Its dependency list also includes GPL/LGPL components. The [OpenJDK build documentation](https://wiki.angelauramc.dev/wiki/getting_started/BUILD-FROM-SOURCE.html) describes an older, specialized NDK-based build process. Do not assume that a CI artifact may be redistributed or that the current artifact is reproducible from those older instructions.

## First spike: isolate JVM loading from the launcher

1. Select one exact Amethyst source commit and record all submodule revisions; do not track a moving branch.
2. Audit the exact ARM64 JRE artifact: source commit, build workflow/run, SHA-256, Java major, included native libraries, notices, and redistribution terms.
3. Resolve all “unknown” and “all rights reserved” dependencies before copying or bundling anything. Keep this spike in a separate experimental branch/module.
4. On a physical ARM64 Android device, build a minimal diagnostic harness that loads the candidate JVM using the upstream-supported loading path and starts a harmless Java class. Do not connect Minecraft files or expose a Play button in this spike.
5. Capture Android API level, device ABI, linker errors, loaded-library provenance, JVM startup output, memory use, and clean shutdown behavior.
6. Only after the isolated JVM test passes, assess the renderer/surface bridge, audio, input, pause/resume, and crash recovery separately.
7. Integrate the smallest reviewed adapter into Flame Launcher only after the source and binary license audit is complete. Keep the existing Kotlin/Compose UI and SAF installation pipeline.

## Acceptance criteria

- The candidate runtime is pinned, checksummed, reproducibly traceable, and legally cleared for the intended distribution model.
- All required native dependencies are accounted for; no unresolved dependency or unsafe RPATH/RUNPATH remains unexplained.
- The JVM starts and exits repeatedly on a physical ARM64 Android device without linker crashes or leaked processes.
- A renderer milestone is tested separately before Minecraft integration.
- Minecraft Play remains disabled until the full readiness gate and a real physical-device gameplay test pass.

## Explicit non-goals

- No bundling of an unreviewed JRE or Amethyst APK.
- No copying of Amethyst source or native libraries into the production app during the first spike.
- No claim of Minecraft compatibility based only on ELF metadata, Java release metadata, or a successful APK build.
- No desktop launcher target; Flame Launcher remains an Android mobile launcher.
