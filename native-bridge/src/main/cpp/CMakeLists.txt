cmake_minimum_required(VERSION 3.22.1)
project(mcjvm CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(mcjvm SHARED jvm_boot.cpp android_glue.cpp)
target_compile_options(mcjvm PRIVATE -Wall -Wextra)
# NDK r27 and lower require both ELF alignment options for 16 KB page devices.
target_link_options(mcjvm PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
)
target_link_libraries(mcjvm log dl)

# GLFW replacement that LWJGL loads in place of the desktop library.
add_library(glfw SHARED glfw/glfw.cpp glfw/selftest.cpp glfw/jni_input.cpp)
target_include_directories(glfw PRIVATE third_party)
target_compile_options(glfw PRIVATE -Wall -Wextra)
target_link_options(glfw PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
)
target_link_libraries(glfw EGL android dl)
