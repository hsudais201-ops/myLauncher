#!/usr/bin/env bash
# Downloads the pinned LWJGL and libffi sources into $1. Nothing is stored in this repository.
set -euo pipefail
dir=${1:?usage: fetch.sh <dir>}
lwjgl_tag=3.3.3
lwjgl_commit=f0ec1437a6149dae00eaa27c47268e5e4efb129f
ffi_version=3.4.6
ffi_sha256=b0dea9df23c863a7a50e825440f3ebffabd65df1497108e5d437747843895a4e
mkdir -p "$dir"
if [ ! -d "$dir/lwjgl3" ]; then
  git -c advice.detachedHead=false clone -q --depth 1 --branch "$lwjgl_tag" https://github.com/LWJGL/lwjgl3 "$dir/lwjgl3"
fi
[ "$(git -C "$dir/lwjgl3" rev-parse HEAD)" = "$lwjgl_commit" ] || { echo "unexpected LWJGL commit"; exit 1; }
if [ ! -d "$dir/libffi" ]; then
  curl -sSfL -o "$dir/libffi.tar.gz" "https://github.com/libffi/libffi/releases/download/v$ffi_version/libffi-$ffi_version.tar.gz"
  echo "$ffi_sha256  $dir/libffi.tar.gz" | sha256sum -c --quiet
  mkdir "$dir/libffi"
  tar -xzf "$dir/libffi.tar.gz" -C "$dir/libffi" --strip-components=1
fi
