#!/usr/bin/env bash
# Builds LWJGL's native libraries for Android arm64 (or the host, for testing).
# usage: build.sh host|android <source dir from fetch.sh> <output dir>
# For android, ANDROID_NDK_HOME must point at an NDK.
set -euo pipefail
target=${1:?host or android}
here=$(cd "$(dirname "$0")" && pwd)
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

# GL4ES: the libGL that LWJGL's OpenGL bindings load. Enough for Minecraft 1.16.5 and older.
cmake_args=(-DNOX11=ON -DDEFAULT_ES=2 -DCMAKE_BUILD_TYPE=Release)
if [ "$target" = android ]; then
  cmake_args+=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26
    -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384)
fi
rm -rf "$src/gl4es/lib"/libGL*  # both targets write here
{ cmake -S "$src/gl4es" -B "$work/gl4es" "${cmake_args[@]}" && cmake --build "$work/gl4es" -j"$(nproc)"; } \
  >"$work/gl4es.log" 2>&1 || { tail -30 "$work/gl4es.log"; exit 1; }
# Android only packages files named lib*.so.
cp "$(ls "$src"/gl4es/lib/libGL.so* | head -1)" "$out/libgl4es.so"
echo "built libgl4es.so"

# OpenAL Soft: LWJGL's OpenAL bindings load it as libopenal.so.
al_args=(-DALSOFT_UTILS=OFF -DALSOFT_EXAMPLES=OFF -DALSOFT_INSTALL=OFF -DCMAKE_BUILD_TYPE=Release)
if [ "$target" = android ]; then
  al_args+=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static
    -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384)
fi
{ cmake -S "$src/openal-soft" -B "$work/openal" "${al_args[@]}" && cmake --build "$work/openal" -j"$(nproc)"; } \
  >"$work/openal.log" 2>&1 || { tail -30 "$work/openal.log"; exit 1; }
cp -L "$work/openal/libopenal.so" "$out/libopenal.so"
echo "built libopenal.so"

# unpack200 is a program, not a library. It is named lib*.so so that Android installs it where
# apps are allowed to run it.
jdk=$src/jdk8u/jdk/src
pack=$jdk/share/native/com/sun/java/util/jar/pack
if [ "$target" = android ]; then
  cxx=$CC++
  cxx_flags=(-static-libstdc++ -Wl,-z,max-page-size=16384)
else
  cxx=g++
  cxx_flags=()
fi
"$cxx" -std=gnu++98 -O2 -w -fPIE -pie -DNO_JNI "${jni[@]}" -I"$pack" -I"$jdk/share/native/common" \
  -I"$jdk/solaris/native/common" "$pack"/{bands,bytes,coding,main,unpack,utils,zip}.cpp \
  "${cxx_flags[@]}" -lz -o "$out/libunpack200.so"
echo "built libunpack200.so"

# MobileGlues: the libGL for Minecraft 1.17 and newer.
mg_args=(-DCMAKE_BUILD_TYPE=Release)
if [ "$target" = android ]; then
  mg_args+=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static
    -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384)
fi
{ cmake -S "$src/mobileglues/MobileGlues-cpp" -B "$work/mobileglues" "${mg_args[@]}" &&
  cmake --build "$work/mobileglues" -j"$(nproc)" --target mobileglues; } \
  >"$work/mobileglues.log" 2>&1 || { grep -m20 -i error "$work/mobileglues.log"; tail -15 "$work/mobileglues.log"; exit 1; }
cp "$work/mobileglues/libmobileglues.so" "$out/libmobileglues.so"
echo "built libmobileglues.so"

# LTW: the other libGL for Minecraft 1.17 and newer. -Bsymbolic-functions keeps its own EGL calls
# from being taken over by the system's EGL, which it wraps.
ltw_flags=-Wl,-Bsymbolic-functions
# LTW's EGL wrappers name Wayland types that the headers leave undeclared, which Clang rejects.
ltw_args=(-DCMAKE_BUILD_TYPE=Release)
c_flags="-include $here/ltw-wayland-types.h"
if [ "$target" = android ]; then
  ltw_args+=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static)
  ltw_flags+=,-z,max-page-size=16384
else
  # Clang, as on Android: GCC puts the code after LTW's top-level asm into its data section.
  ltw_args+=(-DCMAKE_C_COMPILER=clang -DCMAKE_CXX_COMPILER=clang++)
  c_flags+=" -I$here/host-include"
fi
{ cmake -S "$src/ltw/ltw/src/main/tinywrapper" -B "$work/ltw" "${ltw_args[@]}" -DCMAKE_C_FLAGS_RELEASE="-O2 -DNDEBUG $c_flags" -DCMAKE_SHARED_LINKER_FLAGS="$ltw_flags" &&
  cmake --build "$work/ltw" -j"$(nproc)" --target ltw; } \
  >"$work/ltw.log" 2>&1 || { grep -m20 -i error "$work/ltw.log"; tail -15 "$work/ltw.log"; exit 1; }
cp "$work/ltw/libltw.so" "$out/libltw.so"
echo "built libltw.so"

# FreeType: LWJGL's bindings call it directly, so there is no liblwjgl_freetype.
ft_args=(-DBUILD_SHARED_LIBS=ON -DCMAKE_BUILD_TYPE=Release -DFT_DISABLE_ZLIB=ON -DFT_DISABLE_BZIP2=ON
  -DFT_DISABLE_PNG=ON -DFT_DISABLE_HARFBUZZ=ON -DFT_DISABLE_BROTLI=ON)
if [ "$target" = android ]; then
  ft_args+=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26
    -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384)
fi
{ cmake -S "$src/freetype" -B "$work/freetype" "${ft_args[@]}" && cmake --build "$work/freetype" -j"$(nproc)"; } \
  >"$work/freetype.log" 2>&1 || { tail -30 "$work/freetype.log"; exit 1; }
cp -L "$work/freetype/libfreetype.so" "$out/libfreetype.so"
echo "built libfreetype.so"

# The parts Minecraft 26.2 and newer add. VMA manages Vulkan memory; shaderc and SPIRV-Cross
# translate shaders, and are used with OpenGL too.
extra_args=(-DCMAKE_BUILD_TYPE=Release)
if [ "$target" = android ]; then
  extra_args+=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static
    -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384)
  cxx_static=(-static-libstdc++)
else
  cxx_static=()
fi
"$cxx" -std=c++17 -O2 -w -fPIC -shared -DNDEBUG -DLWJGL_LINUX "${jni[@]}" -I"$L/core/src/main/c" \
  -I"$L/core/src/main/c/linux" -I"$L/vma/src/main/c" -I"$L/vulkan/src/main/c" "$L"/vma/src/generated/c/*.cpp \
  "${cxx_static[@]}" "${link[@]}" -o "$out/liblwjgl_vma.so"
echo "built liblwjgl_vma.so"

{ cmake -S "$src/shaderc" -B "$work/shaderc" "${extra_args[@]}" -DSHADERC_SKIP_TESTS=ON -DSHADERC_SKIP_EXAMPLES=ON \
    -DSHADERC_SKIP_COPYRIGHT_CHECK=ON -DSPIRV_SKIP_EXECUTABLES=ON \
    -DSHADERC_GLSLANG_DIR="$src/glslang" -DSHADERC_SPIRV_TOOLS_DIR="$src/spirv-tools" \
    -DSHADERC_SPIRV_HEADERS_DIR="$src/spirv-headers" &&
  cmake --build "$work/shaderc" -j"$(nproc)" --target shaderc_shared; } \
  >"$work/shaderc.log" 2>&1 || { grep -m20 -i error "$work/shaderc.log"; tail -15 "$work/shaderc.log"; exit 1; }
cp -L "$work/shaderc/libshaderc/libshaderc_shared.so" "$out/libshaderc.so"
echo "built libshaderc.so"

{ cmake -S "$src/spirv-cross" -B "$work/spirv-cross" "${extra_args[@]}" -DSPIRV_CROSS_SHARED=ON \
    -DSPIRV_CROSS_CLI=OFF -DSPIRV_CROSS_ENABLE_TESTS=OFF &&
  cmake --build "$work/spirv-cross" -j"$(nproc)" --target spirv-cross-c-shared; } \
  >"$work/spirv-cross.log" 2>&1 || { grep -m20 -i error "$work/spirv-cross.log"; tail -15 "$work/spirv-cross.log"; exit 1; }
cp -L "$work/spirv-cross/libspirv-cross-c-shared.so" "$out/libspirv-cross.so"
echo "built libspirv-cross.so"

# SDL3 for Minecraft 26.3 and newer. Its video driver draws through the launcher's GLFW layer, so it
# is linked against a libglfw.so. The one built here is only for linking: the launcher ships its own.
cpp=$here/../../native-bridge/src/main/cpp
mkdir -p "$work/glfw-link"
glfw_libs=(-lEGL -ldl)
[ "$target" = android ] && glfw_libs+=(-landroid)
"$cxx" -std=c++17 -w -fPIC -shared -Wl,-soname,libglfw.so -I"$cpp/third_party" -I"$cpp" "$cpp/glfw/glfw.cpp" \
  "${cxx_static[@]}" "${glfw_libs[@]}" -o "$work/glfw-link/libglfw.so"
sdl_args=(-DCMAKE_BUILD_TYPE=Release -DCMAKE_SKIP_RPATH=ON -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST_LIBRARY=OFF
  -DSDL_UNIX_CONSOLE_BUILD=ON -DMCL_GLFW_INCLUDE="$cpp/third_party" -DMCL_GLFW_LIBRARY="$work/glfw-link/libglfw.so")
for off in X11 WAYLAND KMSDRM OFFSCREEN DUMMYVIDEO OPENGL OPENGLES VULKAN GPU RENDER_GPU HIDAPI CAMERA DBUS IBUS \
  LIBUDEV ALSA PULSEAUDIO PIPEWIRE JACK SNDIO OSS TRAY; do
  sdl_args+=(-DSDL_$off=OFF)
done
if [ "$target" = android ]; then
  # Not the NDK's toolchain file: SDL has to see an ordinary Linux (see sdl/patch.py).
  sysroot=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot
  sdl_args+=(-DCMAKE_SYSTEM_NAME=Linux -DCMAKE_SYSTEM_PROCESSOR=aarch64 -DCMAKE_C_COMPILER="$CC"
    -DCMAKE_AR="$AR" -DCMAKE_RANLIB="$RANLIB" -DCMAKE_C_FLAGS=-DMCL_SDL -DCMAKE_FIND_ROOT_PATH="$sysroot"
    -DCMAKE_FIND_ROOT_PATH_MODE_LIBRARY=ONLY -DCMAKE_FIND_ROOT_PATH_MODE_INCLUDE=ONLY
    -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384)
fi
{ cmake -S "$src/sdl" -B "$work/sdl" "${sdl_args[@]}" && cmake --build "$work/sdl" -j"$(nproc)"; } \
  >"$work/sdl.log" 2>&1 || { grep -m20 -i error "$work/sdl.log"; tail -15 "$work/sdl.log"; exit 1; }
cp -L "$work/sdl/libSDL3.so" "$out/libSDL3.so"
echo "built libSDL3.so"
