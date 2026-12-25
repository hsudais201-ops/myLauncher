#!/usr/bin/env bash
# Verify every Android shared library produced for the app has 16 KB ELF LOAD alignment.
# usage: check-16kb-elf.sh <directory> [directory ...]
set -euo pipefail

if (( $# == 0 )); then
  echo "Usage: $0 <directory> [directory ...]" >&2
  exit 2
fi

ndk_version="27.0.12077973"
ndk_root="${ANDROID_NDK_HOME:-}"
if [[ -z "$ndk_root" ]]; then
  sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  [[ -n "$sdk_root" ]] || { echo "ANDROID_NDK_HOME or Android SDK root must be set" >&2; exit 1; }
  ndk_root="$sdk_root/ndk/$ndk_version"
fi
readelf="$ndk_root/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
[[ -x "$readelf" ]] || { echo "NDK llvm-readelf not found: $readelf" >&2; exit 1; }

libraries=()
for directory in "$@"; do
  [[ -d "$directory" ]] || { echo "Missing native output directory: $directory" >&2; exit 1; }
  while IFS= read -r library; do libraries+=("$library"); done < <(find "$directory" -type f -name '*.so' -print)
done
(( ${#libraries[@]} > 0 )) || { echo "No shared libraries found in supplied output directories" >&2; exit 1; }

for library in "${libraries[@]}"; do
  alignments="$("$readelf" -lW "$library" | awk '$1 == "LOAD" { print $NF }')"
  [[ -n "$alignments" ]] || { echo "No ELF LOAD segments found in $library" >&2; exit 1; }
  while IFS= read -r alignment; do
    value=$((16#${alignment#0x}))
    if (( value < 16384 )); then
      echo "ELF LOAD segment alignment $alignment is below 16 KB: $library" >&2
      exit 1
    fi
  done <<< "$alignments"
  echo "16 KB ELF alignment: $library"
done
