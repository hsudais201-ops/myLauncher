# Third-party code

| Component | License | How it is used |
|---|---|---|
| GLFW header `glfw3.h` | zlib | Copied unmodified into `native-bridge/src/main/cpp/third_party/GLFW` with its license |
| LWJGL 3.3.3 | BSD-3-Clause | Downloaded at build time by `tools/lwjgl/fetch.sh`, compiled, not modified |
| libffi 3.4.6 | MIT | Same, linked into `liblwjgl.so` |
| GL4ES | MIT | Downloaded at a pinned commit, compiled into `libgl4es.so`, not modified |
| stb (inside LWJGL) | MIT or public domain | Compiled into `liblwjgl_stb.so` |
| tinyfiledialogs (inside LWJGL) | zlib | Compiled into `liblwjgl_tinyfd.so` |

An APK that ships the built libraries must include these license texts.
No ZalithLauncher or PojavLauncher code is used.
