# Third-party code

| Component | License | How it is used |
|---|---|---|
| GLFW header `glfw3.h` | zlib | Copied unmodified into `native-bridge/src/main/cpp/third_party/GLFW` with its license |
| LWJGL 3.3.3 | BSD-3-Clause | Downloaded at build time by `tools/lwjgl/fetch.sh`, compiled into `liblwjgl*.so` and `lwjgl.jar`, not modified |
| libffi 3.4.6 | MIT | Same, linked into `liblwjgl.so` |
| GL4ES | MIT | Downloaded at a pinned commit, compiled into `libgl4es.so`, not modified |
| OpenAL Soft 1.24.3 | LGPL-2.0-or-later | Downloaded at a pinned commit, built as the separate `libopenal.so`, not modified |
| unpack200 (OpenJDK 8) | GPL-2.0 with Classpath exception | Downloaded at a pinned commit, built as the separate program `libunpack200.so`, not modified |
| stb (inside LWJGL) | MIT or public domain | Compiled into `liblwjgl_stb.so` |
| tinyfiledialogs (inside LWJGL) | zlib | Compiled into `liblwjgl_tinyfd.so` |

An APK that ships the built libraries must include these license texts. For OpenAL Soft it must
also let people obtain its source and replace the library. For unpack200 it must offer the source
of the pinned commit in `tools/lwjgl/fetch.sh`.
No ZalithLauncher or PojavLauncher code is used.
