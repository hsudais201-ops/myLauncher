# Flame Launcher — physical ARM64 JVM test protocol

**Product:** Flame Launcher  
**Creator:** MFLegend  
**Scope:** Isolated Android ARM64 runtime validation  
**Status:** Test protocol only — no runtime is approved or bundled

This protocol turns the ARM64 JVM spike plan into a repeatable device test. It deliberately tests a candidate runtime outside Minecraft first.

## 0. Entry gates

Do not begin execution until all are true:
- [ ] Candidate source commit and every native dependency revision are pinned.
- [ ] Candidate JRE artifact has a recorded source workflow/run, artifact identifier, Java major/update, ABI, and SHA-256.
- [ ] License and redistribution review is complete for the intended distribution model.
- [ ] Required notices and source obligations are documented.
- [ ] Candidate is stored in an isolated test location; production assets and the Play flow are unchanged.

If any item is unchecked, stop at static inspection. Do not load the library.

## 1. Record the test environment

| Field | Value |
|---|---|
| Test date (UTC) | TBD |
| Device manufacturer/model | TBD |
| Android version / API level | TBD |
| CPU ABI (`arm64-v8a`) | TBD |
| Available RAM before test | TBD |
| Free storage before test | TBD |
| Flame Launcher commit | TBD |
| Runtime source commit | TBD |
| Runtime artifact ID / workflow run | TBD |
| Runtime Java version | TBD |
| Runtime SHA-256 | TBD |

Do not record account tokens, personal files, or other sensitive device data in this report.

## 2. Staged test cases

| ID | Test | Expected result | Result |
|---|---|---|---|
| STATIC-01 | Verify runtime archive/extracted file hashes | All hashes match the approved manifest | Not run |
| STATIC-02 | Verify every native object is AArch64 ELF64 | No unexpected ABI or malformed ELF files | Not run |
| STATIC-03 | Compare DT_NEEDED entries with the dependency manifest | Every dependency is accounted for; no unexplained RPATH/RUNPATH or TEXTREL | Not run |
| LOAD-01 | Load JVM through the candidate's documented Android entry point | No linker namespace or missing-symbol failure | Blocked |
| JVM-01 | Start a harmless Java diagnostic class | Correct Java version and expected output | Blocked |
| JVM-02 | Repeat startup and clean shutdown 10 times | 10/10 clean cycles; no leaked process | Blocked |
| JVM-03 | Capture peak memory and startup duration | Within an explicitly chosen device budget | Blocked |
| LIFE-01 | Background and resume the diagnostic app | No stale surface, dead process, or corrupted state | Blocked |
| LIFE-02 | Force-stop and relaunch | Clean recovery without persistent partial state | Blocked |

“Blocked” is the correct status until the entry gates and physical-device access are satisfied. Never mark a test passed from a desktop build or ELF metadata alone.

## 3. Diagnostic Java class

Use a harmless class with no Minecraft, network, filesystem, or native-library dependencies:

```java
public final class RuntimeSmokeTest {
    public static void main(String[] args) {
        System.out.println("FLAME_JVM_SMOKE_OK");
        System.out.println("java.version=" + System.getProperty("java.version"));
        System.out.println("os.arch=" + System.getProperty("os.arch"));
        System.out.println("java.vm.name=" + System.getProperty("java.vm.name"));
    }
}
```

The Android harness must invoke this using the runtime's documented Android/JNI integration path. Do not assume that running a desktop `java` executable or calling `dlopen` directly is a valid Android JVM startup method.

## 4. Evidence to retain

- Sanitized logcat excerpt around load, startup, and shutdown.
- Exact test harness commit and build variant.
- Runtime manifest and SHA-256 values.
- Test table with pass/fail/blocked and concise failure notes.
- Memory measurements and repeat count.
- Any crash tombstone or linker error with personal paths and identifiers redacted.

## 5. Stop conditions

Stop immediately and keep Minecraft Play disabled if there is an unresolved license, unknown native dependency, checksum mismatch, unexpected ABI, linker namespace failure, native crash, process leak, or inability to shut down cleanly. Do not work around these by disabling Android linker protections or copying arbitrary system libraries into the app.

## 6. Promotion gate

A successful JVM smoke test does not prove renderer or Minecraft compatibility. Promotion requires separate physical-device milestones for:

1. Android surface creation and renderer initialization.
2. Touch, keyboard/controller input, and audio.
3. Pause/resume, orientation changes, process death, and recovery.
4. A known Minecraft version with legally distributable assets/runtime dependencies.
5. Repeated end-to-end gameplay and crash/thermal/memory checks.

Only after these are reviewed may a production adapter be proposed. Keep the existing Kotlin/Compose app shell and installation pipeline intact.

## 7. Chromebook / ChromeOS test-device qualification

A Chromebook running the Android app through ARC/ARCVM is useful for checking the Compose interface, storage picker, and general Android app behavior. It is **not automatically a valid ARM64 JVM test device**.

Before selecting any Chromebook as the JVM test target, install the same APK and read the Settings diagnostic values:
- The app process must report **64-bit**.
- Supported ABIs must include **arm64-v8a**.
- The imported runtime must be AArch64 ELF64 and match the app process ABI.
- The Android environment must expose the documented native loading/JNI path required by the candidate runtime.

If the Chromebook reports x86/x86_64 only, or a 32-bit app process, use it only for UI/storage testing. Do not attempt to load an ARM64 runtime there and do not treat a successful UI test as evidence of ARM64 JVM compatibility. A separate ARM64 Android phone or tablet is then required for the JVM milestone.

Record the actual diagnostic output; do not infer the Android container ABI from the Chromebook model or ChromeOS host CPU.
