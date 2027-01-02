# MC Launcher

**Minecraft has never been started with it on a phone.** A first launch path for old and new versions (1.12.2 and older, 1.13 to 26.4) is
written and its parts are tested on desktop, but expect it to fail at first.

## Status
| Feature | State |
|---|---|
| JVM bootstrap in `:game` process (M1) | Written; native loader tested on desktop Java 21 |
| Version list, verified resumable downloads, mirror, instances (M2) | Compiles; not run |
| Launch command builder, preview only (M3) | Compiles; not run |
| Offline and Microsoft accounts (M4). A signed-in Microsoft account can start the game without internet | Compiles; not run. Needs your own Azure client ID |
| Fabric and Quilt install | Compiles; not run |
| Modrinth mod search and install, `.mrpack` import | Compiles; not run |
| Log export | Compiles; not run |
| Log viewer (search, problems only, copy), crash hints, token redaction | Compiles; unit tests; screen not run |
| Content manager (mods on/off, resource packs, shaders, world import); asks before deleting | Compiles; not run |
| Modrinth mod updates, CurseForge search and install (your API key) | Compiles; not run |
| Automatic Java selection with per-instance override | Compiles; not run |
| Third-party login servers (authlib-injector) | Compiles; not run. Ely.by and LittleSkin addresses unverified |
| Settings backup and restore | Compiles; not run |
| Touch control layout editor (drag, size, opacity, sticky, import/export) | Compiles; layout format unit-tested |
| File manager per instance, skin change | Compiles; not run |
| Offline skin and cape (seen only by you); cape choice for Microsoft accounts | Local skin server unit-tested; **never seen in a running game** |
| Rendering bridge (M5): GLFW layer on EGL/OpenGL ES | Desktop test passes; arm64 build in CI; **not run on a device** |
| Rendering bridge (M5): LWJGL 3.4.3 natives (core, OpenGL, OpenGL ES, stb, tinyfd, VMA), FreeType, shaderc and SPIRV-Cross | Desktop test passes with real LWJGL; arm64 build in CI; **not run on a device** |
| Rendering bridge (M5): GL4ES for OpenGL 2.1 (Minecraft 1.13 to 1.16.5) | Desktop test passes through LWJGL; arm64 build in CI; **not run on a device** |
| Rendering bridge (M5): MobileGlues for OpenGL 3.2+ (Minecraft 1.17 and newer) | Desktop test passes through LWJGL; arm64 build in CI; **not run on a device** |
| Rendering bridge (M5): LWJGL jar swapped in for the game's own; OpenAL Soft for sound | Desktop tests pass; **not run on a device** |
| Game screen: Play button, touch controls from your layout, look, tap, hold | Compiles; gestures unit-tested; **not run on a device** |
| On-screen keyboard in game | Compiles; never run on a phone |
| Gamepad, with button remapping from the in-game Gamepad button | Compiles; never tried with a controller |
| Gyroscope aiming | Compiles; never tried on a phone |
| Minecraft 1.12.2 and older: the LWJGL 2 API from [lwjglx](https://github.com/WMCL-Development/lwjglx) (MIT) over LWJGL 3, drawn by GL4ES | Desktop test of the calls such a game makes; **no real game run**, on a device or elsewhere |
| Minecraft 26.3+: SDL3 with the launcher's own video driver, on the GLFW layer (`tools/lwjgl/sdl/`) | Desktop test passes through LWJGL; arm64 build in CI; **not run on a device** |
| Physical keyboard and mouse into the GLFW layer | Compiles; not tried on a device |
| Renderer choice per instance (GL4ES, MobileGlues, [LTW](https://github.com/MojoLauncher/LTW) (LGPL-3.0, 1.17+), or an imported OpenGL ES-based `.so`); no Zink or ANGLE | Compiles; MobileGlues on 1.16.5 and older is untried |
| CurseForge modpack import, skin heads, theme setting, Run a JAR file | Compiles; not run |
| Forge and NeoForge install (runs the official installer), mod search for both | Compiles; unit tests; installer never run on a device |
| Rust Edition: Starling built into the launcher, started from the Install tab (`tools/starling/`) | Compiles in CI; never run on a phone |
| OptiFine (you supply its jar; Install tab) | Compiles; jar reading unit-tested with a stand-in; **never run with a real OptiFine jar** |
| 3D skin preview (tap the face on the Accounts tab) | Compiles; model unit-tested; not run on a device |
| Update check (a button in Settings; releases must be tagged `mclauncher-vX.Y.Z`, none exist yet) | Compiles; version comparison unit-tested |
| Urdu translation (screens, dialogs, most messages, game-screen buttons; download progress and some labels are still English) | Compiles; needs a check by a native speaker |
| Spanish, Portuguese (Brazil), Russian, Chinese (Simplified) and Indonesian translations | Machine-written; needs a check by a native speaker |
| Game screen settings: resolution scale, look sensitivity, joystick, tap the hotbar, FPS counter, notch area, steady performance | Compiles; hotbar and joystick maths unit-tested; **not run on a device** |
| Join a server on start; play time per instance; export an instance as `.mrpack` | Unit-tested except the screens; **not run on a device** |
| Play with friends over the internet: a Mods tab button installs [e4mc](https://modrinth.com/mod/e4mc) (MIT, third-party relay) after explaining it; use Open to LAN in game | Compiles; **never tried on a device** |
| Search and install resource packs, shader packs and modpacks from Modrinth | Compiles; **never run against Modrinth** |
| Screenshot gallery (preview, save, delete) and world export as zip | World export unit-tested; screens **not run on a device** |
| Share a log as a link through mclo.gs, only after you confirm | Compiles; **upload never tried** |
| Separate touch buttons per instance; pin instances to the top of the list | Pinning unit-tested; **not run on a device** |
| Own background picture; vibration on touch buttons; adjustable long-press time | Compiles; **not run on a device** |
| Hide the touch buttons during play; phone details shown with the game log | Compiles; **not run on a device** |
| Gamepad speed; reversed up and down aiming | Gamepad part unit-tested; **not run on a device** |
| Saved server list per instance; choice of launcher colour | Server list storage unit-tested; **not run on a device** |
| World search and download from CurseForge (your API key); own gamepad pointer picture | Compiles; **never run** |
| Extra game arguments per instance; warning on phones without 64-bit ARM | Arguments unit-tested; **not run on a device** |
| Starred search results; frame-rate chart beside the FPS counter | Stars unit-tested; **not run on a device** |
| Zink and ANGLE renderers; game folder on external storage; other translations | Not started |

## Test the new features (after it compiles)
1. Install tab: Load versions, then tap a release. Expect progress counts, then "Done".
2. Play tab: add an account first, then **Command**. Expect the Java version and arguments, token shown as `***`.
3. Turn off the network mid-download, then use **Repair** or retry. Finished files must be skipped.
4. Create a fabric instance, search "sodium" in Mods and install it.
5. With a Java 21 runtime added, create a neoforge instance on 1.21.1, then a forge one on 1.20.1
   (Java 17). The installer runs on a "JVM running..." screen. If it fails, export the logs.

## Test graphics and input
Settings tab, **Test graphics and input**. A square should follow your finger and change colour
while you hold it. Press Home and return: the picture must come back. Back ends the test.
If it fails: `adb logcat -s MCJVM AndroidRuntime DEBUG libc`.

The GLFW layer uses the official `glfw3.h` header (zlib license, unmodified) in
`native-bridge/src/main/cpp/third_party/GLFW`. The implementation is this project's own.

---

# Milestone 1 details (JVM bootstrap)

Goal: run a Java program inside an Android app, in a separate `:game` process, with
logs and exit code reported back. No Minecraft yet.

## What has and has not been verified
| Part | Status |
|---|---|
| `jvm_boot.cpp` (load libjvm, create VM, run main, exit/exception) | Run on desktop Linux, Java 21 |
| `android_glue.cpp` | Syntax-checked with a stub log header |
| Probe.java | Compiled and run |
| Kotlin and native arm64 code | Compiled by the `Compile check` workflow; unit tests cover version rules, launch arguments, instances and content import |
| APK and anything on a phone | **Not run** |

The code compiles in CI, but nothing has run on a phone yet.

## Layout
    app-ui/         Compose UI and ViewModel (application module)
    core-launch/    GameActivity (:game process), log/status files
    core-runtime/   Runtime download, SHA-256 check, tar.xz extraction, validation
    native-bridge/  libmcjvm.so: jvm_boot.cpp (portable), android_glue.cpp (JNI)
    boot-probe/     Test jar
    tools/host-test/ Desktop test of the native loader

## You need
- Android Studio with SDK 35, NDK 27.0.12077973, CMake 3.22.1, JDK 17 or newer
- An arm64 phone with USB debugging
- Nothing for Java: pressing Play downloads Java 8, 17, 21 or 25 to match the Minecraft version (about
  14 to 38 MB, checked against fixed SHA-256 sums; OpenJDK builds by the FoldCraftLauncher team).
  Not tried on a device. You can still add your own runtime **built for Android** (bionic) as
  `.tar.xz`. Desktop Linux JDKs will not work.
  Java 8 builds with `.pack` files need the `tools/lwjgl` build steps.

The Play tab shows a short getting-started list until there is an account and an instance (compiles; not tried on a device).

Versions up to 1.16.5 are started with Mojang's logging configuration, which closes the Log4Shell\nhole (a chat message could run code on your device).\n\n## Build and install
The LWJGL libraries are built from source first (Linux, with `ANDROID_NDK_HOME` set):

    bash tools/lwjgl/fetch.sh build/lwjgl
    bash tools/lwjgl/build.sh android build/lwjgl app-ui/src/main/jniLibs/arm64-v8a
    bash tools/lwjgl/jar.sh build/lwjgl app-ui/src/main/assets/lwjgl.jar
    bash tools/lwjgl/jar.sh build/lwjgl app-ui/src/main/assets/lwjgl2.jar lwjgl2
    ./gradlew :app-ui:installDebug

## Test
    adb logcat -c
    adb logcat -s MCJVM AndroidRuntime DEBUG libc

1. Open MC Launcher. Set Name `jre-17`. Either enter URL + SHA-256 and press Download, or press
   "Import files" and select the archive(s). If a build is split (universal + arm64), select both.
2. A card "jre-17: Java 17 (aarch64)" appears.
3. Press **Run probe**. Expected logcat (untested on device; versions and paths will differ):

        I MCJVM : [boot] loaded /data/.../runtimes/jre-17/lib/server/libjvm.so
        I MCJVM : [boot] loaded /data/.../runtimes/jre-17/lib/libjava.so
        I MCJVM : [boot] JVM created
        I MCJVM : PROBE java.version=17...
        I MCJVM : PROBE os.arch=aarch64
        I MCJVM : PROBE maxMemoryMB=...
        I MCJVM : PROBE stderr works
        I MCJVM : PROBE done
        I MCJVM : [boot] exit code 0

4. **Exit 3** must show "Last run: exit code 3". **Throw** must show a stack trace and exit code 1.
5. Run probe three times in a row. Every run must work (proves the process restarts).

## Likely failures
| Symptom | Likely cause and fix |
|---|---|
| `dlopen failed: ... is for EM_X86_64` or `not found: libc.so.6` | Desktop or wrong-arch runtime. Use an Android arm64 build. |
| `dlopen failed: library "libX.so" not found` | A dependency loads too late. Add it to the preload list in `jvm_boot.cpp`, before the library that needs it. |
| `dlopen failed: ... not accessible for the namespace` | The path is outside app storage. Keep runtimes in `filesDir`. |
| `... program alignment ... 16384` | 16 KB page device with a 4 KB-aligned runtime. Needs a runtime built for 16 KB pages. |
| `JNI_CreateJavaVM failed: -1`, or `-4` | Read the lines above it. `-4` is out of memory: lower `-Xmx` in `GameActivity`. |
| Native crash (SIGSEGV) right after "loaded libjvm.so" or during creation | Possible clash between HotSpot and ART signal handlers. Send the `DEBUG` tombstone and `files/logs/hs_err_pid*.log`. This is the biggest open risk. |
| `Error occurred during initialization of VM` | Incomplete runtime (for example only one half of a split build was imported). |
| "process died without an exit code" | Native crash or the system killed the process. Check `DEBUG` and `libc` tags. |

Pull logs from a debug build:

    adb shell run-as dev.mclauncher cat files/logs/latest.log

## Licensing
No Zalith or PojavLauncher source was copied or adapted. Libraries used: AndroidX and
kotlinx.coroutines (Apache-2.0), Commons Compress (Apache-2.0), XZ for Java.
authlib-injector (AGPL-3.0) is downloaded at runtime, not bundled.
A Java runtime you install has its own license (OpenJDK: GPLv2 with Classpath Exception).
