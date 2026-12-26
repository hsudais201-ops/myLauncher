#!/usr/bin/env bash
# Regression tests for the APK 16 KB ZIP-alignment wrapper.
# Uses a fake zipalign executable; no Android SDK or APK tooling is required.
set -euo pipefail
repo_root=$(cd "$(dirname "$0")" && pwd)
checker="$repo_root/check-apk-zip-alignment.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/sdk/build-tools/35.0.0" "$tmp/sdk/build-tools/36.0.0"
touch "$tmp/app.apk"
cat > "$tmp/zipalign" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$@" > "$ZIPALIGN_LOG"
exit "${ZIPALIGN_EXIT:-0}"
MOCK
chmod +x "$tmp/zipalign"
export ZIPALIGN="$tmp/zipalign"
export ZIPALIGN_LOG="$tmp/args"
bash "$checker" "$tmp/app.apk" >/dev/null
expected=$(printf '%s\n' '-c' '-P' '16' '-v' '4' "$tmp/app.apk")
actual=$(cat "$tmp/args")
[[ "$actual" == "$expected" ]] || { echo "FAIL: unexpected zipalign arguments" >&2; exit 1; }

if bash "$checker" "$tmp/missing.apk" >/dev/null 2>&1; then
  echo "FAIL: accepted a missing APK" >&2; exit 1
fi
if bash "$checker" >/dev/null 2>&1; then
  echo "FAIL: accepted missing arguments" >&2; exit 1
fi
export ZIPALIGN_EXIT=7
if bash "$checker" "$tmp/app.apk" >/dev/null 2>&1; then
  echo "FAIL: swallowed zipalign verification failure" >&2; exit 1
fi
unset ZIPALIGN ZIPALIGN_EXIT
original_path=$PATH
mkdir -p "$tmp/minimal-path"
for command in find sort tail; do ln -s "$(command -v "$command")" "$tmp/minimal-path/$command"; done
unset ANDROID_HOME ANDROID_SDK_ROOT
if PATH="$tmp/minimal-path" "$BASH" "$checker" "$tmp/app.apk" >/dev/null 2>&1; then
  echo "FAIL: accepted a missing zipalign tool" >&2; exit 1
fi
export ANDROID_HOME="$tmp/sdk"
# The script should discover an executable build-tools zipalign when no override is set.
cat > "$tmp/sdk/build-tools/36.0.0/zipalign" <<'MOCK'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$ZIPALIGN_LOG"
MOCK
chmod +x "$tmp/sdk/build-tools/36.0.0/zipalign"
PATH="$tmp/minimal-path" "$BASH" "$checker" "$tmp/app.apk" >/dev/null
export PATH="$original_path"
grep -Fxq "$tmp/app.apk" "$tmp/args"
echo "APK 16 KB ZIP-alignment wrapper tests passed"
