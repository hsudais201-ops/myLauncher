# Android native dependency compatibility report

**Product:** Flame Launcher  
**Owner:** MFLegend  
**Target:** Android arm64-v8a  
**Status:** Static inventory capability exists; device compatibility is NOT verified  
**Last reviewed:** 2026-12-06

## Executive decision

**Do not enable Minecraft Play.** The current ELF scanner is a bounded, data-only inventory tool. It reports dependencies and risky ELF metadata but does not resolve Android linker namespaces, API-level symbol availability, runtime provenance, JNI startup, graphics/audio/input support, or gameplay.

No user-supplied runtime scan output or physical-device linker trace is attached to this report. Therefore this report does not claim that any particular imported runtime is compatible.

## Evidence currently available

- Flame Launcher can import an already-extracted ARM64 Java runtime into private app storage.
- Import and scan validate runtime paths, release metadata, ABI, and the ELF64/AArch64 header of `libjvm.so`.
- `ElfDynamicMetadataInspector` extracts `DT_NEEDED`, `DT_SONAME`, `DT_RPATH`, `DT_RUNPATH`, and `DT_TEXTREL` using bounded, data-only parsing.
- `RuntimeNativeLibraryScanner` inventories shared objects without following symbolic links and reports dependency names, search paths, text relocations, rejected files, truncation, and traversal warnings.
- No ELF library is loaded or executed by these inspection steps.
- The ELF metadata inspector and scanner can also be invoked explicitly for x86-64 to support Chromebook investigation. This is diagnostic-only: x86-64 Android system-library names are deliberately left unresolved until ABI/API/device evidence exists, and the runtime importer/manager still accepts ARM64 only.

See `ANDROID_RUNTIME_INTEGRATION_ASSESSMENT.md` and `AMETHYST_DEPENDENCY_AUDIT.md` for the runtime and third-party provenance gates.

## x86-64 diagnostic boundary

The explicit x86-64 scan path validates ELF machine type and extracts metadata only. It does not make x86-64 a supported runtime target. In particular, the x86-64 dependency assessment does not classify `libc.so`, `liblog.so`, or other ARM64 public-NDK name candidates as available Android libraries. The current runtime importer, installed-runtime manager, JVM selection policy, and Play gate remain on the ARM64 path. Chromebook support requires a separate x86-64 runtime import policy, ABI-specific Android linker/API verification, compatible JVM build, renderer/input/audio integration, and physical-device gameplay tests.

## Required dependency classifications

Every `DT_NEEDED` entry must be assigned one of these evidence-based categories. A category is triage, not a compatibility certification.

| Category | Meaning | Required evidence | Decision |
|---|---|---|---|
| Android public NDK candidate | Name appears on the reviewed Android NDK public-library allowlist | Minimum Android API level, target device API, linker namespace visibility, and successful device resolution | Candidate only until device test |
| Android platform/private or vendor library | Library is not established as a public NDK API, or is device/vendor-specific | Exact device image, API level, namespace visibility, and redistribution/provenance review | Block by default |
| Java runtime component | JVM/JDK native dependency or runtime-private library | Exact JDK build, source commit, ABI, build recipe, notices, license, and dependency closure | Block until provenance and device tests |
| Third-party native dependency | Renderer, audio, input, graphics, or other external library | Exact source revision, build flags, license, notices, ABI, and transitive dependency closure | Block until audited |
| Missing / unresolved | No matching library is found in the staged runtime or approved Android public API set | Device linker trace and a reviewed source for the dependency | Block |
| Unsafe ELF search path | RPATH/RUNPATH is present or references paths outside the app's controlled runtime layout | Parsed path values and a design proving they cannot escape private app storage or rely on host paths | Block pending review |
| Text relocations | ELF advertises `DT_TEXTREL` | Exact binary provenance and compatibility on supported Android versions | Block pending review |

## Required report output per imported runtime

For each runtime candidate, retain:

1. Runtime identifier, Java version/vendor metadata, ABI, and import timestamp.
2. A complete list of scanned `.so` paths and their SHA-256 hashes.
3. For each ELF file: SONAME, every `DT_NEEDED` entry, RPATH/RUNPATH values, and TEXTREL state.
4. Classification and evidence for every dependency, including the Android API level at which it is expected to resolve.
5. Missing dependencies, duplicate SONAME conflicts, rejected files, traversal warnings, and scan truncation state.
6. Exact runtime source/build provenance and license/notice evidence.
7. Physical-device test results: linker resolution, JVM startup, JNI calls, renderer surface creation, audio, input, pause/resume, and clean shutdown.

A truncated or warning-bearing scan is incomplete and must never be treated as a pass.

## Stop conditions

- Any unresolved `DT_NEEDED` entry.
- Any dependency available only through an undocumented/private platform library.
- Unknown runtime or third-party binary provenance or redistribution rights.
- RPATH/RUNPATH that has not been proven safe for the app's private directory layout.
- TEXTREL without a reviewed compatibility decision.
- Scanner rejection, traversal warning, or truncation.
- JVM load/startup failure on a physical supported device.
- Missing graphics, audio, input, lifecycle, authentication, entitlement, or gameplay acceptance tests.

## Next engineering sequence

1. Run the scanner against a user-imported, legally obtained ARM64 runtime and export its complete structured report. Do not upload or redistribute the runtime binary as part of the report.
2. Resolve every dependency against the Android public NDK API list and the target device's API level; classify all remaining entries as private/vendor, Java runtime, third-party, or unresolved.
3. Add automated tests for the classification rules, unknown dependencies, duplicate SONAMEs, unsafe search paths, TEXTREL, and incomplete scans.
4. Run linker/JVM smoke tests on a physical ARM64 Android device using only a runtime whose provenance and redistribution terms have been reviewed.
5. Keep the Play readiness gate disabled until the full gameplay acceptance criteria pass.

## Current result

**Compatibility: NOT ESTABLISHED.**  
**Minecraft Play: MUST REMAIN DISABLED.**  
**APK: CI debug artifact exists, but physical-device installation/gameplay verification remains outstanding.**
