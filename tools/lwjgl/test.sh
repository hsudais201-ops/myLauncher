#!/usr/bin/env bash
# Desktop end-to-end test: LWJGL (Java and natives built here) on top of the launcher's GLFW layer.
# usage: test.sh <source dir from fetch.sh> <work dir>
# Needs a JDK, g++, libegl-dev and libegl-mesa0.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
src=$(cd "${1:?source dir}" && pwd)
mkdir -p "${2:?work dir}"
work=$(cd "$2" && pwd)
cpp=$root/native-bridge/src/main/cpp

bash "$root/tools/lwjgl/build.sh" host "$src" "$work/natives"
g++ -std=c++17 -fPIC -shared -I"$cpp/third_party" -I"$cpp" "$cpp/glfw/glfw.cpp" "$cpp/glfw/selftest.cpp" \
  -o "$work/natives/libglfw.so" -lEGL -ldl -pthread

sources=()
for module in core egl glfw opengl opengles stb; do
  for kind in main generated; do
    dir=$src/lwjgl3/modules/lwjgl/$module/src/$kind/java
    [ -d "$dir" ] && sources+=($(find "$dir" -name '*.java' ! -name module-info.java ! -name package-info.java ! -name GLFWVulkan.java ! -name 'GLFWNative*.java'))
  done
done
rm -rf "$work/classes"
javac -nowarn -Xlint:none -proc:none -d "$work/classes" "${sources[@]}" \
  $(find "$root/tools/lwjgl/test" -name '*.java') 2>&1 | grep -v '^Note:' || true

MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless timeout 60 java -cp "$work/classes" \
  -Dorg.lwjgl.librarypath="$work/natives" -Dorg.lwjgl.opengles.libname=libGLESv2.so.2 -Dorg.lwjgl.egl.libname=libEGL.so.1 \
  -Dorg.lwjgl.system.allocator=system LwjglTest

# Desktop OpenGL calls, translated by GL4ES.
MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless LIBGL_ES=2 LIBGL_GL=21 LIBGL_NOBANNER=1 \
  MCL_GL_LIBRARY="$work/natives/libgl4es.so" \
  timeout 60 java -cp "$work/classes" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.opengl.libname="$work/natives/libgl4es.so" -Dorg.lwjgl.system.allocator=system GlTest
