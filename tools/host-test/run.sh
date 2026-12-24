#!/usr/bin/env bash
# Runs the real bootstrap code against a desktop JDK. Needs g++ and a JDK.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
home=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
out=$(mktemp -d)
cpp=$root/native-bridge/src/main/cpp
inc=(-I"$home/include" -I"$home/include/linux" -I"$cpp")
g++ -std=c++17 -Wall -Wextra "${inc[@]}" -I"$root/tools/host-test/stub" -fsyntax-only "$cpp/android_glue.cpp"
g++ -std=c++17 -Wall -Wextra "${inc[@]}" "$cpp/jvm_boot.cpp" "$root/tools/host-test/main.cpp" -o "$out/host_test" -ldl -pthread
javac --release 8 -Xlint:-options -d "$out/classes" "$root/boot-probe/src/main/java/dev/mclauncher/probe/Probe.java"
jar cf "$out/probe.jar" -C "$out/classes" .
for args in "" "exit 3" "throw"; do
  echo "===== probe $args"
  set +e; "$out/host_test" "$home" "$out/probe.jar" $args; echo "process status: $?"; set -e
done
echo "===== bad java home"
"$out/host_test" /nonexistent "$out/probe.jar" || echo "process status: $?"

if [ -f /usr/include/EGL/egl.h ]; then
  echo "===== glfw layer"
  glfw=(-I"$cpp/third_party" -I"$cpp")
  g++ -std=c++17 -Wall -Wextra -fPIC -shared "${glfw[@]}" "$cpp/glfw/glfw.cpp" "$cpp/glfw/selftest.cpp" \
    -o "$out/libglfw.so" -lEGL -ldl -pthread
  g++ -std=c++17 -Wall -Wextra "${glfw[@]}" "$root/tools/host-test/glfw_test.cpp" \
    -o "$out/glfw_test" -L"$out" -lglfw -pthread
  EGL_PLATFORM=surfaceless LD_LIBRARY_PATH="$out" timeout 60 "$out/glfw_test"
  echo "===== every function in glfw3.h is exported"
  missing=$(comm -23 \
    <(grep '^GLFWAPI' "$cpp/third_party/GLFW/glfw3.h" | grep -o 'glfw[A-Za-z0-9]*(' | tr -d '(' | sort) \
    <(nm -D --defined-only "$out/libglfw.so" | awk '$2 == "T" {print $3}' | sort))
  [ -z "$missing" ] || { echo "missing: $missing"; exit 1; }
else
  echo "===== glfw layer skipped: install libegl-dev and libegl-mesa0"
fi
