"""Makes SDL3 build for the launcher: adds its video driver, and builds for Android as for Linux,
because the game's Java runtime has none of the Java classes SDL's Android code needs.
usage: patch.py <SDL source dir>"""
import pathlib
import shutil
import sys

sdl = pathlib.Path(sys.argv[1])
here = pathlib.Path(__file__).resolve().parent


def edit(path, old, new):
    text = (sdl / path).read_text()
    if new in text:
        return
    if text.count(old) != 1:
        sys.exit(f"patch.py: {path} does not look as expected")
    (sdl / path).write_text(text.replace(old, new))


(sdl / "src/video/mclauncher").mkdir(exist_ok=True)
shutil.copy(here / "SDL_mclvideo.c", sdl / "src/video/mclauncher")

edit("include/SDL3/SDL_platform_defines.h",
     "#if defined(ANDROID) || defined(__ANDROID__)\n",
     "#if (defined(ANDROID) || defined(__ANDROID__)) && !defined(MCL_SDL)\n")
# The game asks for desktop drivers by name; this build has only the launcher's.
edit("src/video/SDL_video.c",
     "    if (driver_name && *driver_name != 0) {\n        const char *driver_attempt = driver_name;\n        while (driver_attempt && *driver_attempt != 0 && !video) {",
     "    if (driver_name && *driver_name != 0 && false) {\n        const char *driver_attempt = driver_name;\n        while (driver_attempt && *driver_attempt != 0 && !video) {")

cmake = sdl / "CMakeLists.txt"
marker = "# mclauncher video driver"
text = cmake.read_text()
if marker not in text:
    # Before the build configuration header is written.
    at = text.index("configure_file(\"${SDL3_SOURCE_DIR}/include/build_config/SDL_build_config.h.cmake\"")
    addition = f"""{marker}
set(SDL_VIDEO_DRIVER_PRIVATE 1)
set(SDL_VIDEO_OPENGL 1)
set(SDL_VIDEO_OPENGL_ES2 1)
sdl_glob_sources("${{SDL3_SOURCE_DIR}}/src/video/mclauncher/*.c")
sdl_include_directories(PRIVATE SYSTEM "${{MCL_GLFW_INCLUDE}}")
sdl_link_dependency(mclglfw LIBS "${{MCL_GLFW_LIBRARY}}")

"""
    cmake.write_text(text[:at] + addition + text[at:])
