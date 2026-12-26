#!/usr/bin/env bash
# Regression tests for check-16kb-elf.sh. Uses a fake NDK llvm-readelf;
# no Android SDK/NDK or compiled ELF inputs are required.
set -euo pipefail
repo_root=$(cd "$(dirname "$0")" && pwd)
checker="$repo_root/check-16kb-elf.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
ndk="$tmp/ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
mkdir -p "$ndk" "$tmp/good" "$tmp/bad" "$tmp/no-load" "$tmp/empty"
cat > "$ndk/llvm-readelf" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
case "${2##*/}" in
  good.so) printf '  LOAD 0x000000 0x000000 0x000000 0x001000 0x001000 R E 0x4000\n' ;;
  large.so) printf '  LOAD 0x000000 0x000000 0x000000 0x001000 0x001000 R E 0x10000\n' ;;
  bad.so) printf '  LOAD 0x000000 0x000000 0x000000 0x001000 0x001000 R E 0x1000\n' ;;
  no-load.so) printf 'There are no program headers.\n' ;;
  *) exit 3 ;;
esac
MOCK
chmod +x "$ndk/llvm-readelf"
touch "$tmp/good/good.so" "$tmp/good/large.so" "$tmp/bad/bad.so" "$tmp/no-load/no-load.so"
export ANDROID_NDK_HOME="$tmp/ndk"
bash "$checker" "$tmp/good" >/dev/null
if bash "$checker" "$tmp/bad" >/dev/null 2>&1; then echo 'FAIL: accepted 4 KB LOAD alignment' >&2; exit 1; fi
if bash "$checker" "$tmp/no-load" >/dev/null 2>&1; then echo 'FAIL: accepted input without LOAD segments' >&2; exit 1; fi
if bash "$checker" "$tmp/empty" >/dev/null 2>&1; then echo 'FAIL: accepted empty output directory' >&2; exit 1; fi
if bash "$checker" "$tmp/missing" >/dev/null 2>&1; then echo 'FAIL: accepted missing output directory' >&2; exit 1; fi
if bash "$checker" >/dev/null 2>&1; then echo 'FAIL: accepted missing arguments' >&2; exit 1; fi
echo '16 KB ELF checker tests passed'
