#!/usr/bin/env bash
set -euo pipefail

ndk_version="27.0.12077973"
sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk_root" ]]; then
  echo "ANDROID_HOME or ANDROID_SDK_ROOT must be set" >&2
  exit 1
fi

library="$(find native-bridge/build/intermediates/cxx -type f -name libmcjvm.so -print -quit)"
if [[ -z "$library" ]]; then
  echo "libmcjvm.so was not produced by the arm64 native build" >&2
  exit 1
fi

readelf="$sdk_root/ndk/$ndk_version/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
if [[ ! -x "$readelf" ]]; then
  echo "NDK llvm-readelf not found: $readelf" >&2
  exit 1
fi

alignments="$("$readelf" -lW "$library" | awk '$1 == "LOAD" { print $NF }')"
if [[ -z "$alignments" ]]; then
  echo "No ELF LOAD segments found in $library" >&2
  exit 1
fi

while IFS= read -r alignment; do
  value=$((16#${alignment#0x}))
  if (( value < 16384 )); then
    echo "ELF LOAD segment alignment $alignment is below 16 KB in $library" >&2
    exit 1
  fi
done <<< "$alignments"

echo "Verified 16 KB ELF LOAD alignment for $library"
