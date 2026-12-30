#!/usr/bin/env bash
# Regression guard for Flame Launcher's single supported game integration.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"

if grep -R -n -E \
  'RustEditionButton|STARLING_RELEASES|STARLING_PACKAGES|io\\.github\\.juanluci\\.starling|dev\\.horizon\\.android|open_rust_edition|play_rust_edition' \
  app-ui/src/main; then
  echo "Unexpected Rust Edition / Starling integration remains in app-ui/src/main" >&2
  exit 1
fi

grep -Fxq '# Flame Launcher' README.md || {
  echo "README product title is not Flame Launcher" >&2
  exit 1
}
grep -Fq '<string name="app_name">Flame Launcher</string>' \
  app-ui/src/main/res/values/strings.xml || {
  echo "Android application label is not Flame Launcher" >&2
  exit 1
}

echo "Minecraft-only scope and Flame Launcher branding checks passed"
