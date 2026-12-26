#!/usr/bin/env bash
# Verify that uncompressed native libraries in an APK are aligned for 16 KB pages.
# usage: check-apk-zip-alignment.sh <apk>
set -euo pipefail

if (( $# != 1 )); then
  echo "Usage: $0 <apk>" >&2
  exit 2
fi

apk=$1
[[ -f "$apk" ]] || { echo "APK does not exist: $apk" >&2; exit 1; }

zipalign="${ZIPALIGN:-}"
if [[ -z "$zipalign" ]]; then
  if command -v zipalign >/dev/null 2>&1; then
    zipalign=$(command -v zipalign)
  else
    sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [[ -n "$sdk_root" && -d "$sdk_root/build-tools" ]]; then
      zipalign=$(find "$sdk_root/build-tools" -type f -name zipalign -print | sort -V | tail -n 1)
    fi
  fi
fi

[[ -n "$zipalign" && -x "$zipalign" ]] || {
  echo "Android zipalign was not found; set ZIPALIGN or ANDROID_HOME/ANDROID_SDK_ROOT" >&2
  exit 1
}

# -P 16 checks uncompressed .so entries at 16 KiB boundaries; -c is verify-only.
"$zipalign" -c -P 16 -v 4 "$apk"
