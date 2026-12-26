#!/usr/bin/env bash
# Desktop end-to-end test: LWJGL (Java and natives built here) on top of the launcher's GLFW layer.
# usage: test.sh <source dir from fetch.sh> <work dir>
# Needs a JDK, g++, libegl-dev, libgles-dev, libegl-mesa0 and libvulkan-dev.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
src=$(cd "${1:?source dir}" && pwd)
mkdir -p "${2:?work dir}"
work=$(cd "$2" && pwd)
cpp=$root/native-bridge/src/main/cpp

bash "$root/tools/lwjgl/build.sh" host "$src" "$work/natives"
g++ -std=c++17 -fPIC -shared -I"$cpp/third_party" -I"$cpp" "$cpp/glfw/glfw.cpp" "$cpp/glfw/selftest.cpp" \
  -o "$work/natives/libglfw.so" -Wl,-soname,libglfw.so -lEGL -ldl -pthread

# The same jar the launcher ships, so the test covers it.
bash "$root/tools/lwjgl/jar.sh" "$src" "$work/lwjgl.jar"
rm -rf "$work/classes"
javac --release 8 -nowarn -Xlint:none -proc:none -cp "$work/lwjgl.jar" -d "$work/classes" \
  "$root"/tools/lwjgl/test/*.java
cp="$work/classes:$work/lwjgl.jar"

MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless timeout 60 java -cp "$cp" \
  -Dorg.lwjgl.librarypath="$work/natives" -Dorg.lwjgl.opengles.libname=libGLESv2.so.2 -Dorg.lwjgl.egl.libname=libEGL.so.1 \
  -Dorg.lwjgl.system.allocator=system LwjglTest

# shaderc, SPIRV-Cross and VMA, for Minecraft 26.2 and newer.
MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless timeout 60 java -cp "$cp" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.shaderc.libname="$work/natives/libshaderc.so" -Dorg.lwjgl.spvc.libname="$work/natives/libspirv-cross.so" \
  -Dorg.lwjgl.system.allocator=system ShaderTest

# Desktop OpenGL calls, translated by GL4ES.
# Mesa's shader cache is off: with a cached program, GL4ES's glLinkProgram succeeds but leaves a
# stray GL_INVALID_OPERATION behind (drawing is still correct). Unknown for Android drivers.
export MESA_SHADER_CACHE_DISABLE=true
MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless LIBGL_ES=2 LIBGL_GL=21 LIBGL_NOBANNER=1 \
  MCL_GL_LIBRARY="$work/natives/libgl4es.so" \
  timeout 60 java -cp "$cp" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.opengl.libname="$work/natives/libgl4es.so" -Dorg.lwjgl.system.allocator=system GlTest

# OpenGL 3.2, translated by MobileGlues.
# It looks for the GLES library under the name Android uses, which desktop Mesa does not have.
mkdir -p "$work/mg"
gles=$(ldconfig -p | awk '/libGLESv2\.so\.2 /{print $NF; exit}')
ln -sf "$gles" "$work/mg/libGLESv3.so"
LD_LIBRARY_PATH="$work/mg" MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless MG_DIR_PATH="$work/mg" MCL_GL_LIBRARY="$work/natives/libmobileglues.so" \
  timeout 60 java -cp "$cp" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.opengl.libname="$work/natives/libmobileglues.so" -Dorg.lwjgl.system.allocator=system Gl32Test

# The same calls, translated by LTW.
MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless LIBGL_EGL=libEGL.so.1 MCL_GL_LIBRARY="$work/natives/libltw.so" \
  timeout 60 java -cp "$cp" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.opengl.libname="$work/natives/libltw.so" -Dorg.lwjgl.system.allocator=system Gl32Test

# SDL3, for Minecraft 26.3 and newer, on the same GLFW layer. libSDL3.so looks for libglfw.so.
LD_LIBRARY_PATH="$work/natives:$work/mg" MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless MG_DIR_PATH="$work/mg" \
  MCL_GL_LIBRARY="$work/natives/libmobileglues.so" timeout 60 java -cp "$cp" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.glfw.libname="$work/natives/libglfw.so" -Dorg.lwjgl.sdl.libname="$work/natives/libSDL3.so" \
  -Dorg.lwjgl.opengl.libname="$work/natives/libmobileglues.so" -Dorg.lwjgl.system.allocator=system SdlTest

# The LWJGL 2 jar, for Minecraft 1.12.2 and older, on GL4ES.
bash "$root/tools/lwjgl/jar.sh" "$src" "$work/lwjgl2.jar" lwjgl2
mkdir -p "$work/classes2"
javac -encoding UTF-8 -cp "$work/lwjgl2.jar" -d "$work/classes2" "$root"/tools/lwjgl/test2/*.java
MCL_HOST_SURFACE=64x32 EGL_PLATFORM=surfaceless LIBGL_ES=2 LIBGL_GL=21 MCL_GL_LIBRARY="$work/natives/libgl4es.so" \
  ALSOFT_DRIVERS=null timeout 60 java -cp "$work/classes2:$work/lwjgl2.jar" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.opengl.libname="$work/natives/libgl4es.so" -Dorg.lwjgl.openal.libname="$work/natives/libopenal.so" \
  -Dorg.lwjgl.system.allocator=system Lwjgl2Test

# Sound, with OpenAL Soft's silent driver: there is no sound card here.
ALSOFT_DRIVERS=null timeout 60 java -cp "$cp" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.openal.libname="$work/natives/libopenal.so" -Dorg.lwjgl.system.allocator=system AlTest

# FreeType, with a font that most Linux systems have.
timeout 60 java -cp "$cp" -Dorg.lwjgl.librarypath="$work/natives" \
  -Dorg.lwjgl.freetype.libname="$work/natives/libfreetype.so" -Dorg.lwjgl.system.allocator=system \
  FtTest /usr/share/fonts/truetype/dejavu/DejaVuSans.ttf

# unpack200: pack a small program with a JDK 8, unpack it with ours and run it.
jdk8=$(ls -d /usr/lib/jvm/java-8-openjdk* 2>/dev/null | head -1 || true)
if [ -n "$jdk8" ]; then
  rm -rf "$work/pack" && mkdir -p "$work/pack/classes"
  "$jdk8/bin/javac" -d "$work/pack/classes" "$root/tools/lwjgl/pack/Packed.java"
  "$jdk8/bin/jar" cf "$work/pack/in.jar" -C "$work/pack/classes" .
  "$jdk8/bin/pack200" --no-gzip "$work/pack/in.pack" "$work/pack/in.jar"
  "$work/natives/libunpack200.so" --log-file=- "$work/pack/in.pack" "$work/pack/out.jar"
  timeout 60 "$jdk8/bin/java" -cp "$work/pack/out.jar" Packed
else
  echo "skipped the unpack200 test: no JDK 8 here"
fi
