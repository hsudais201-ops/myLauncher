#!/usr/bin/env bash
# Regression guard for Flame Launcher's single supported game integration and release identity.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"

if grep -R -n -E \
  'RustEditionButton|STARLING_RELEASES|STARLING_PACKAGES|io[.]github[.]juanluci[.]starling|dev[.]horizon[.]android|open_rust_edition|play_rust_edition' \
  app-ui/src/main; then
  echo "Unexpected Rust Edition / Starling integration remains in app-ui/src/main" >&2
  exit 1
fi

if grep -n -i -E 'Rust Edition|Starling' README.md; then
  echo "README still advertises an unrelated game integration" >&2
  exit 1
fi

grep -Fxq '# Flame Launcher' README.md || {
  echo "README product title is not Flame Launcher" >&2
  exit 1
}

grep -Eq 'android:label="@string/app_name"' app-ui/src/main/AndroidManifest.xml || {
  echo "Android manifest does not use the shared application-name resource" >&2
  exit 1
}

grep -Fq '<string name="app_name">Flame Launcher</string>' \
  app-ui/src/main/res/values/strings.xml || {
  echo "Android application label is not Flame Launcher" >&2
  exit 1
}

# Keep the installed package and Kotlin namespace stable across the visible rename.
# Changing applicationId would make Android treat an update as a different app and
# strand existing app-private data unless a separate migration is deliberately designed.
build_config=app-ui/build.gradle.kts
grep -Eq '^[[:space:]]*namespace[[:space:]]*=[[:space:]]*"dev[.]mclauncher[.]app"[[:space:]]*$' "$build_config" || {
  echo "Android Kotlin namespace changed unexpectedly" >&2
  exit 1
}
grep -Eq '^[[:space:]]*applicationId[[:space:]]*=[[:space:]]*"dev[.]mclauncher"[[:space:]]*$' "$build_config" || {
  echo "Android application ID changed unexpectedly" >&2
  exit 1
}

updates=app-ui/src/main/kotlin/dev/mclauncher/app/Updates.kt
grep -Fq 'private const val PREFIX = "flame-launcher-v"' "$updates" || {
  echo "Update checker does not use the Flame Launcher release-tag prefix" >&2
  exit 1
}
if grep -Fq '"mclauncher-v"' "$updates"; then
  echo "Update checker still accepts the legacy MC Launcher release-tag prefix" >&2
  exit 1
fi

echo "Minecraft-only scope, Flame Launcher branding, stable Android identity, and release identity checks passed"
