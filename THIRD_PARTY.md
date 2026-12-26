# Third-party code

| Component | License | How it is used |
|---|---|---|
| GLFW header `glfw3.h` | zlib | Copied unmodified into `native-bridge/src/main/cpp/third_party/GLFW` with its license |
| LWJGL 3.4.3 | BSD-3-Clause | Downloaded at build time by `tools/lwjgl/fetch.sh`, compiled into `liblwjgl*.so` and `lwjgl.jar`, not modified |
| libffi 3.5.2 | MIT | Same, linked into `liblwjgl.so` |
| GL4ES | MIT | Downloaded at a pinned commit, compiled into `libgl4es.so`, not modified |
| OpenAL Soft 1.24.3 | LGPL-2.0-or-later | Downloaded at a pinned commit, built as the separate `libopenal.so`, not modified |
| FreeType 2.13.3 | FreeType License (credit required) | Downloaded at a pinned commit, built as `libfreetype.so`, not modified. Portions of this software are copyright The FreeType Project (www.freetype.org). All rights reserved. |
| MobileGlues | LGPL-2.1 | Downloaded at a pinned commit, built as the separate `libmobileglues.so`, not modified |
| glslang, SPIRV-Cross, xxHash, cJSON, flat_hash_map, FSR1 (inside MobileGlues) | BSD-style and others for glslang, Apache-2.0, BSD-2-Clause, MIT, BSL-1.0, MIT | Compiled into `libmobileglues.so` |
| unpack200 (OpenJDK 8) | GPL-2.0 with Classpath exception | Downloaded at a pinned commit, built as the separate program `libunpack200.so`, not modified |
| lwjglx | MIT | Downloaded at a pinned commit and **altered** by `tools/lwjgl/lwjglx.py` (keys without a character are no longer lost), compiled into `lwjgl2.jar`. It contains code from LWJGL 2 (BSD-3-Clause) |
| SDL 3.4.22 | zlib | Downloaded at a pinned commit and **altered** by `tools/lwjgl/sdl/patch.py` (adds the launcher's video driver, builds for Android as for Linux), built as `libSDL3.so` |
| shaderc 2025.5, glslang, SPIRV-Tools, SPIRV-Headers | Apache-2.0; BSD-style and others for glslang | Downloaded at pinned commits, built as `libshaderc.so`, not modified |
| SPIRV-Cross (Vulkan SDK 1.4.341.0) | Apache-2.0 | Downloaded at a pinned commit, built as `libspirv-cross.so`, not modified |
| Vulkan Memory Allocator and Vulkan headers (inside LWJGL) | MIT; Apache-2.0 | Compiled into `liblwjgl_vma.so` |
| stb (inside LWJGL) | MIT or public domain | Compiled into `liblwjgl_stb.so` |
| tinyfiledialogs (inside LWJGL) | zlib | Compiled into `liblwjgl_tinyfd.so` |

An APK that ships the built libraries must include these license texts. For OpenAL Soft and MobileGlues it must
also let people obtain its source and replace the libraries. For unpack200 it must offer the source
of the pinned commit in `tools/lwjgl/fetch.sh`.
No ZalithLauncher or PojavLauncher code is used.
