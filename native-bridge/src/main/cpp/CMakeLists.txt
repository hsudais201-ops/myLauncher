cmake_minimum_required(VERSION 3.22.1)
project(mcjvm CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(mcjvm SHARED jvm_boot.cpp android_glue.cpp)
target_compile_options(mcjvm PRIVATE -Wall -Wextra)
# NDK r27 and lower need both ELF segment alignment flags for 16 KB pages.
target_link_options(mcjvm PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
)
target_link_libraries(mcjvm log dl)
