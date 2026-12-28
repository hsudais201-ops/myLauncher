#!/usr/bin/env bash
# Builds Starling's parts for the launcher (arm64). No APK is made.
# Usage: build.sh <directory filled by fetch.sh> <output directory>
# Needs ANDROID_HOME with build-tools 35.0.0, platform 36 and NDK 28.2.13676358, rustup, cargo-ndk
# and JDK 25.
set -euo pipefail
dir=$(realpath "${1:?directory}")
out=$(realpath -m "${2:?output directory}")
here=$(dirname "$(realpath "$0")")
export ANDROID_NDK_HOME=${ANDROID_HOME:?}/ndk/28.2.13676358
# The rustup script and cargo read the checkout's pinned Rust version.
cd "$dir"
bash tools/ci/rustup_install.sh --profile minimal --component rust-src --target aarch64-linux-android
python3 -I "$here/stage.py" "$dir" "$out"
