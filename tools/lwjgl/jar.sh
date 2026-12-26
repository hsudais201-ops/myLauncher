#!/usr/bin/env bash
# Compiles the Java half of LWJGL that matches the natives from build.sh. The launcher puts
# this jar on the classpath in place of the game's own LWJGL jars.
# usage: jar.sh <source dir from fetch.sh> <output jar> [lwjgl2]
# With "lwjgl2" the jar also has the LWJGL 2 API, for Minecraft 1.12.2 and older. Its OpenGL
# classes differ from LWJGL 3's, so it is a second jar.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
src=$(cd "${1:?source dir}" && pwd)
jar_path=${2:?output jar}
mkdir -p "$(dirname "$jar_path")"
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT

api=${3:-lwjgl3}
lwjglx=$src/lwjglx/src/main/java
sources=()
for module in core egl freetype glfw jemalloc openal opengl opengles sdl shaderc spvc stb tinyfd vma vulkan; do
  for kind in main generated; do
    dir=$src/lwjgl3/modules/lwjgl/$module/src/$kind/java
    [ -d "$dir" ] && sources+=($(find "$dir" -name '*.java' ! -name module-info.java ! -name package-info.java \
      ! -name 'GLFWNative*.java'))
  done
done
# Java 8, because that is what Minecraft 1.16.5 and older run on.
# The file names go in a list: as arguments they are too long for the compiler to start.
printf '%s\n' "${sources[@]}" $(find "$root/tools/lwjgl/stubs" -name '*.java') >"$classes/sources.txt"
javac --release 8 -nowarn -Xlint:none -proc:none -encoding UTF-8 -d "$classes" "@$classes/sources.txt" \
  2>"$classes/javac.log" || { cat "$classes/javac.log"; exit 1; }
if [ "$api" = lwjgl2 ]; then
  # Compiled afterwards, so that its classes replace the LWJGL 3 classes of the same name and
  # its org.lwjgl.MemoryUtil does not make LWJGL 3's own sources ambiguous.
  javac --release 8 -nowarn -Xlint:none -proc:none -encoding UTF-8 -cp "$classes" -d "$classes" \
    $(find "$lwjglx" "$root/tools/lwjgl/stubs" -name '*.java') 2>"$classes/javac.log" ||
    { cat "$classes/javac.log"; exit 1; }
fi
# The stand-ins are for compiling only.
rm -rf "$classes/javax" "$classes/sun" "$classes/org/jspecify" "$classes/org/apache" "$classes/javac.log" "$classes/sources.txt"
jar cf "$jar_path" -C "$classes" .
echo "built $jar_path"
