#!/usr/bin/env python3
"""Builds Starling's parts for the :rust-edition Gradle module, with Starling's own build script.
No APK is made. Usage: stage.py <Starling checkout from fetch.sh> <output directory>

The changes made to Starling's sources are all here, so they are public with the launcher:
its self-updater and shared-folder offer are turned off, its telemetry and pings are turned off, Microsoft sign-in uses
the app ID entered in the launcher (none if empty), and its icon is left out.
"""

import os
import re
import shutil
import sys
from pathlib import Path

starling, out = (Path(a).resolve() for a in sys.argv[1:3])
sys.path.insert(0, str(starling / "packaging" / "android"))
import build_apk as b  # noqa: E402  (third-party, from the pinned checkout)


def replace(path, old, new):
    text = path.read_text(encoding="utf-8")
    if text.count(old) != 1:
        sys.exit(f"stage: expected {old!r} once in {path}")
    path.write_text(text.replace(old, new), encoding="utf-8")


shutil.rmtree(out, ignore_errors=True)
work = out / "work"
libs = out / "jniLibs" / b.ABI
work.mkdir(parents=True)
libs.mkdir(parents=True)

# The launcher does not ask for access to all files, so the game's offers to move its folder to
# shared storage would lead nowhere: they are not made.
setup = starling / "crates/sunrise-client-gameplay/src/game/starling"
replace(setup / "setup/mod.rs",
        "if !private || setup.folder_later || declined().exists() {",
        'if !private || setup.folder_later || declined().exists() || cfg!(target_os = "android") {')
replace(setup / "files_offer.rs",
        "if private && !declined().exists() {",
        'if private && !declined().exists() && cfg!(not(target_os = "android")) {')
replace(setup / "files_offer.rs", "        offer.asked = true;\n", """        offer.asked = true;
        if cfg!(target_os = "android") {
            offer.stage = None;
        }
""")

sdk = b.sdk_dir()
ndk = sdk / "ndk" / b.NDK
b.build_library("quick", ndk, sdk)
built = starling / "target" / b.TARGETS[b.ABI][0] / "quick" / f"lib{b.LIBRARY}.so"
b.run(b.ndk_tool(ndk, "llvm-strip"), "--strip-unneeded", "-o", libs / built.name, built)
header = b.subprocess.check_output([str(b.ndk_tool(ndk, "llvm-readelf")), "-h", str(libs / built.name)], text=True)
if "AArch64" not in header:
    sys.exit("stage: the engine is not arm64")
for name, path in {**b.build_launchers(ndk, work), **b.build_adrenotools(ndk, work)}.items():
    shutil.copyfile(path, libs / name)

shutil.copytree(b.assets(work, b.ABI), out / "assets")
# The licence asks that the terms and notices travel with every copy.
notices = out / "assets" / "starling-licenses"
shutil.copytree(starling / "LICENSES", notices / "LICENSES")
for name in ("LICENSE", "LICENSING.md", "THIRD_PARTY_NOTICES.md"):
    shutil.copyfile(starling / name, notices / name)

android = starling / "packaging" / "android"
res = out / "res"
for name in ("values/diagnostics.xml", "values/folders.xml", "values/themes.xml", "values-v31/themes.xml"):
    (res / name).parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(android / "res" / name, res / name)
replace(res / "values-v31/themes.xml",
        '        <item name="android:windowSplashScreenAnimatedIcon">@mipmap/ic_launcher</item>\n', "")
theme = (starling / "crates/sunrise-theme/src/lib.rs").read_text(encoding="utf-8")
dark = theme.split("pub const DARK: Palette = Palette {", 1)[1].split("};", 1)[0]
colors = dict(re.findall(r"(\w+): 0x([0-9a-fA-F]{6})", dark))
(res / "values/starling-colors.xml").write_text(
    "<resources>\n" + "".join(
        f'<color name="starling_{n}">#{colors[n]}</color>\n'
        for n in ("page", "rule", "ink", "ink_soft", "accent", "on_accent")
    ) + "</resources>\n", encoding="utf-8")

shutil.copytree(android / "java", out / "java")
activity = out / "java/io/github/juanluci/starling/StarlingActivity.java"
replace(activity, "    private void loadGame() {\n", """    private void loadGame() {
        // Launcher change: nothing is sent to Starling's or Sunrise's servers about play, and
        // Microsoft sign-in uses the launcher's app ID, never Starling's.
        try {
            Os.setenv("SUNRISE_TELEMETRY_URL", "off", true);
            Os.setenv("STARLING_MSA_CLIENT_ID",
                    getSharedPreferences("settings", MODE_PRIVATE).getString("clientId", ""), true);
        } catch (ErrnoException e) {
            throw new IllegalStateException(e);
        }
""")
# Only a "release" offers Starling's own updates.
replace(activity, """        return (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
                == 0;
""", """        return false; // Launcher change: no self-update.
""")
shutil.rmtree(work)
