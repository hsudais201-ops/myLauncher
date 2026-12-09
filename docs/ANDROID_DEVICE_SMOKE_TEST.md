# Android device smoke-test guide

**Purpose:** verify that the Flame Launcher Android shell installs and that its current file-management screens behave correctly on a real device. This is not a Minecraft gameplay test.

## Important compatibility note for Dell Chromebook 11 3180

The Dell Chromebook 11 3180 uses an Intel x86-64 platform. The current Flame Launcher Java-runtime importer is deliberately ARM64-only. Therefore:

- The APK may install and the Compose interface may run if the Chromebook's Android environment meets the app's minimum Android API level.
- The current ARM64 Java runtime import button is expected to remain unavailable on an x86-64 Android process.
- Do not download or import an ARM64-only JRE and expect it to run on this Chromebook.
- Use Settings > Java Runtime to record the actual **Primary ABI**, **Supported ABIs**, **App process**, and **Android API** reported by the Android container. Those live diagnostics take precedence over assumptions about the hardware model.
- This device test can validate the app shell and SAF file access, but cannot validate the current ARM64 JVM path or prove Minecraft gameplay.

## Get the debug APK

1. Open the [latest successful MFLegend CI run](https://github.com/hsudais201-ops/myLauncher/actions/runs/47681990188).
2. In the Artifacts section, download **flame-launcher-android-debug**.
3. Extract the ZIP and locate the APK and **SHA256SUMS.txt** inside it.
4. If you have the ChromeOS Linux development environment enabled, open a terminal in the extracted artifact folder and run:
   `sha256sum -c SHA256SUMS.txt`
   Continue only if the output reports the APK as **OK**. If the checksum tool is unavailable, do not install a file that came from an untrusted mirror; download the artifact again directly from the GitHub Actions run.
5. Transfer the APK to the Chromebook if the workflow page was opened on another device.
6. Open the APK using the Chromebook's Files app and follow the Android installation prompt. If ChromeOS blocks the install, stop and use the device's supported app-install settings; do not disable device security protections globally.

The artifact is a debug build for testing, not a signed production release. The checksum detects accidental or in-transit changes; it does not prove who built the APK or replace a trusted release signature.

## Smoke-test checklist

Record pass, fail, or not applicable for each item.

| Check | Expected result |
|---|---|
| Install and open | App installs and opens without crashing. |
| Home screen | Flame Launcher branding and Android edition status appear. |
| Bottom navigation | Home, Games, Versions, Library, and Settings tabs open. |
| Folder permission | Settings lets you choose a test folder and retains the granted permission. |
| Library browsing | The selected folder can be opened and browsed without a crash. |
| Version catalog | Versions screen loads the public Mojang version manifest when network access is available. |
| Runtime diagnostics | Settings displays Android API, primary/supported ABI, process bitness, memory class, and processor count. |
| Play safety | Minecraft Play remains disabled; no unsupported runtime is reported as ready. |

## What to send back

Please share:
- Whether installation succeeded.
- A screenshot of Settings > Java Runtime showing Android API, Primary ABI, Supported ABIs, and App process.
- Any error text or crash behavior.
- Whether the folder picker and Library browsing worked.

Hide personal folder names or other private information in screenshots.

## Exit criteria

A successful smoke test means only that the APK shell and the tested Android UI/storage flows work on that device. It does **not** mean the JVM loaded, native libraries resolved, graphics/input/audio worked, account authentication succeeded, or Minecraft launched.

A separate x86-64 runtime and renderer integration would be required before this Intel Chromebook could be considered for Minecraft Java gameplay. The existing ARM64 path must remain gated until tested on an ARM64 Android device.
