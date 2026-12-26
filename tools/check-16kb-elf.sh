#!/usr/bin/env bash
# Verify Android shared libraries have 16 KB LOAD alignment and safe GNU_RELRO placement.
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
  program_headers="$("$readelf" -lW "$library")"
  alignments="$(awk '$1 == "LOAD" { print $NF }' <<< "$program_headers")"
  [[ -n "$alignments" ]] || { echo "No ELF LOAD segments found in $library" >&2; exit 1; }
  while IFS= read -r alignment; do
    [[ "$alignment" =~ ^0x[0-9a-fA-F]+$ ]] || { echo "Invalid ELF LOAD alignment '$alignment': $library" >&2; exit 1; }
    value=$((16#${alignment#0x}))
    if (( value < 16384 )); then
      echo "ELF LOAD segment alignment $alignment is below 16 KB: $library" >&2
      exit 1
    fi
  done <<< "$alignments"

  relro="$(awk '$1 == "GNU_RELRO" { print $3, $6; exit }' <<< "$program_headers")"
  if [[ -z "$relro" ]]; then
    # Android's guidance explicitly accepts ELF files without a GNU_RELRO segment.
    echo "16 KB LOAD alignment (no GNU_RELRO): $library"
    continue
  fi
  read -r relro_address relro_size <<< "$relro"
  [[ "$relro_address" =~ ^0x[0-9a-fA-F]+$ && "$relro_size" =~ ^0x[0-9a-fA-F]+$ ]] || {
    echo "Invalid GNU_RELRO address/size in $library: $relro" >&2
    exit 1
  }
  relro_end=$((relro_address + relro_size))
  if (( relro_end % 16384 != 0 )); then
    # Android's 16 KB guidance permits an unaligned RELRO end only when RELRO
    # consumes the rest of its containing writable LOAD segment. Otherwise
    # writable data could share the page that the linker makes read-only.
    writable_loads="$(awk '$1 == "LOAD" && ($7 ~ /W/ || $8 ~ /W/) { print $3, $6 }' <<< "$program_headers")"
    relro_reaches_writable_end=false
    while read -r load_address load_size; do
      [[ -n "${load_address:-}" && -n "${load_size:-}" ]] || continue
      [[ "$load_address" =~ ^0x[0-9a-fA-F]+$ && "$load_size" =~ ^0x[0-9a-fA-F]+$ ]] || {
        echo "Invalid writable LOAD address/size in $library: $load_address $load_size" >&2
        exit 1
      }
      load_start=$((load_address))
      load_end=$((load_start + load_size))
      if (( relro_address >= load_start && relro_end == load_end )); then
        relro_reaches_writable_end=true
        break
      fi
    done <<< "$writable_loads"
    if [[ "$relro_reaches_writable_end" != true ]]; then
      printf 'GNU_RELRO end 0x%x is not 16 KB aligned and does not end its writable LOAD segment: %s\n' "$relro_end" "$library" >&2
      exit 1
    fi
  fi
  echo "16 KB LOAD and GNU_RELRO alignment: $library"
done
