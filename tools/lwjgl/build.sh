#!/usr/bin/env bash
# Builds LWJGL's native libraries for Android arm64 (or the host, for testing).
# usage: build.sh host|android <source dir from fetch.sh> <output dir>
# For android, ANDROID_NDK_HOME must point at an NDK.
set -euo pipefail
target=${1:?host or android}
src=$(cd "${2:?source dir}" && pwd)
mkdir -p "${3:?output dir}"
out=$(cd "$3" && pwd)
L=$src/lwjgl3/modules/lwjgl
work=$src/build-$target  # kept out of the output folder, which gets packaged

case $target in
  android)
    tool=${ANDROID_NDK_HOME:?}/toolchains/llvm/prebuilt/linux-x86_64/bin
    export CC=$tool/aarch64-linux-android26-clang AR=$tool/llvm-ar RANLIB=$tool/llvm-ranlib
    host=(--host=aarch64-linux-android)
    jni=()  # jni.h comes with the NDK
    ffi_headers=$L/core/src/main/c/libffi/aarch64
    link=(-Wl,-z,max-page-size=16384 -llog) ;;
  host)
    export CC=${CC:-gcc}
    host=()
    home=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
    jni=(-I"$home/include" -I"$home/include/linux")
    ffi_headers=$L/core/src/main/c/libffi/x86
    link=(-pthread) ;;
  *) echo "unknown target $target"; exit 1 ;;
esac

# libffi: LWJGL calls arbitrary native functions through it.
if [ ! -f "$work/ffi/.libs/libffi.a" ]; then
  mkdir -p "$work/ffi"
  (cd "$work/ffi" && "$src/libffi/configure" "${host[@]}" --disable-shared --enable-static --with-pic --disable-multi-os-directory \
    --disable-docs >configure.log && make -j"$(nproc)" >make.log 2>&1) || { tail -30 "$work/ffi"/*.log; exit 1; }
fi

flags=(-std=gnu11 -O2 -fPIC -w -DNDEBUG -DLWJGL_LINUX -D_GNU_SOURCE -D_FILE_OFFSET_BITS=64
  "${jni[@]}" -I"$L/core/src/main/c" -I"$L/core/src/main/c/linux" -I"$L/core/src/main/c/libffi" -I"$ffi_headers")
[ "$target" = android ] && flags+=(-DLWJGL_arm64) || flags+=(-DLWJGL_x64 -DX86_64)

# $1 library name, the rest are compiler inputs.
build() {
  local name=$1; shift
  "$CC" "${flags[@]}" -shared "$@" "${link[@]}" -o "$out/$name"
  echo "built $name"
}

# io_uring is left out: Android does not let apps use it.
mapfile -t linux < <(ls "$L"/core/src/generated/c/linux/*.c | grep -v liburing)
build liblwjgl.so "$L"/core/src/main/c/*.c "$L"/core/src/generated/c/*.c "${linux[@]}" "$work/ffi/.libs/libffi.a" -ldl
# WGL, GLX and CGL are the Windows, X11 and macOS parts of the OpenGL bindings.
mapfile -t gl < <(ls "$L"/opengl/src/generated/c/*.c | grep -Ev '_(WGL|GLX|CGL)')
build liblwjgl_opengl.so -I"$L/opengl/src/main/c" "${gl[@]}"
build liblwjgl_opengles.so -I"$L/opengles/src/main/c" "$L"/opengles/src/generated/c/*.c
# stb_dxt.h uses memcpy without including string.h, which newer compilers reject.
build liblwjgl_stb.so -include string.h -I"$L/stb/src/main/c" "$L"/stb/src/generated/c/*.c -lm
build liblwjgl_tinyfd.so -I"$L/tinyfd/src/main/c" "$L"/tinyfd/src/main/c/tinyfiledialogs.c "$L"/tinyfd/src/generated/c/*.c
