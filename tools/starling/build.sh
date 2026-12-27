#!/usr/bin/env bash
# Builds Starling's native libraries for arm64 with its own build script. No APK is made.
# Usage: build.sh <directory filled by fetch.sh>
# Needs ANDROID_HOME with build-tools 35.0.0, platform 36 and NDK 28.2.13676358, rustup and cargo-ndk.
set -euo pipefail
dir=${1:?directory}
ndk=${ANDROID_HOME:?}/ndk/28.2.13676358
cd "$dir"
bash tools/ci/rustup_install.sh --profile minimal --component rust-src --target aarch64-linux-android
ANDROID_NDK_HOME=$ndk python3 packaging/android/build_apk.py --library-only
lib=target/android/libsunrise_android.so
# Read whole before matching: grep -q on a pipe makes llvm-readelf fail under pipefail.
header=$("$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -h "$lib")
[[ $header == *AArch64* ]] || { echo "$lib is not arm64"; exit 1; }
ls -l "$lib"
