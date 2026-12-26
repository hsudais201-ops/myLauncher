#!/usr/bin/env bash
# Downloads the pinned LWJGL and libffi sources into $1. Nothing is stored in this repository.
set -euo pipefail
dir=${1:?usage: fetch.sh <dir>}
lwjgl_tag=3.4.3
lwjgl_commit=30fac9b95f99cda97312232be25ba55297bf9951
ffi_version=3.5.2
ffi_sha256=f3a3082a23b37c293a4fcd1053147b371f2ff91fa7ea1b2a52e335676bac82dc
mkdir -p "$dir"
if [ ! -d "$dir/lwjgl3" ]; then
  git -c advice.detachedHead=false clone -q --depth 1 --branch "$lwjgl_tag" https://github.com/LWJGL/lwjgl3 "$dir/lwjgl3"
fi
[ "$(git -C "$dir/lwjgl3" rev-parse HEAD)" = "$lwjgl_commit" ] || { echo "unexpected LWJGL commit"; exit 1; }
if [ ! -d "$dir/libffi" ]; then
  curl -sSfL -o "$dir/libffi.tar.gz" "https://github.com/libffi/libffi/releases/download/v$ffi_version/libffi-$ffi_version.tar.gz"
  echo "$ffi_sha256  $dir/libffi.tar.gz" | sha256sum -c --quiet
  mkdir "$dir/libffi"
  tar -xzf "$dir/libffi.tar.gz" -C "$dir/libffi" --strip-components=1
fi
# GL4ES translates desktop OpenGL 2.1 and older to OpenGL ES.
gl4es_commit=afa2a3466a91b6e84c284e95e7586107c4cbd869
if [ ! -d "$dir/gl4es" ]; then
  git init -q "$dir/gl4es"
  git -C "$dir/gl4es" fetch -q --depth 1 https://github.com/ptitSeb/gl4es "$gl4es_commit"
  git -C "$dir/gl4es" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/gl4es" rev-parse HEAD)" = "$gl4es_commit" ] || { echo "unexpected GL4ES commit"; exit 1; }
# OpenAL Soft plays the game's sound. LGPL: built as its own shared library.
openal_commit=dc7d7054a5b4f3bec1dc23a42fd616a0847af948
if [ ! -d "$dir/openal-soft" ]; then
  git init -q "$dir/openal-soft"
  git -C "$dir/openal-soft" fetch -q --depth 1 https://github.com/kcat/openal-soft "$openal_commit"
  git -C "$dir/openal-soft" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/openal-soft" rev-parse HEAD)" = "$openal_commit" ] || { echo "unexpected OpenAL commit"; exit 1; }
# OpenJDK's unpack200 (GPL-2.0 with Classpath exception) expands the .pack files that Java 8
# runtimes ship. Only the folders it needs are checked out.
jdk_commit=943a5ea328fd2fc8eed0aed4ec9b1957d41f8144
if [ ! -d "$dir/jdk8u" ]; then
  git init -q "$dir/jdk8u"
  git -C "$dir/jdk8u" remote add origin https://github.com/openjdk/jdk8u
  git -C "$dir/jdk8u" sparse-checkout set jdk/src/share/native/com/sun/java/util/jar/pack \
    jdk/src/share/native/common jdk/src/solaris/native/common
  git -C "$dir/jdk8u" fetch -q --depth 1 --filter=blob:none origin "$jdk_commit"
  git -C "$dir/jdk8u" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/jdk8u" rev-parse HEAD)" = "$jdk_commit" ] || { echo "unexpected JDK commit"; exit 1; }
# MobileGlues (LGPL-2.1) translates desktop OpenGL 3.2 and newer to OpenGL ES 3, for Minecraft
# 1.17+. Built as its own shared library. Only the submodules the build needs are fetched; their
# commits are fixed by the MobileGlues commit.
mg_commit=e341beb88fea57e9e4153d36efa0ba1333f77dc0
if [ ! -d "$dir/mobileglues" ]; then
  git init -q "$dir/mobileglues"
  git -C "$dir/mobileglues" remote add origin https://github.com/MobileGL-Dev/MobileGlues
  git -C "$dir/mobileglues" fetch -q --depth 1 origin "$mg_commit"
  git -C "$dir/mobileglues" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/mobileglues" rev-parse HEAD)" = "$mg_commit" ] || { echo "unexpected MobileGlues commit"; exit 1; }
git -C "$dir/mobileglues" submodule update -q --init --depth 1 MobileGlues-cpp/3rdparty/glslang \
  MobileGlues-cpp/3rdparty/SPIRV-Cross MobileGlues-cpp/3rdparty/xxhash MobileGlues-cpp/include/ska
# LTW (LGPL-3.0), the Large Thin Wrapper: another translator of OpenGL 3.2 core to OpenGL ES 3,
# selectable for Minecraft 1.17+. Built as its own shared library from unmodified sources.
ltw_commit=ec0e899247bf79e93159c9e63e01cad2a54449d4
if [ ! -d "$dir/ltw" ]; then
  git init -q "$dir/ltw"
  git -C "$dir/ltw" fetch -q --depth 1 https://github.com/MojoLauncher/LTW "$ltw_commit"
  git -C "$dir/ltw" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/ltw" rev-parse HEAD)" = "$ltw_commit" ] || { echo "unexpected LTW commit"; exit 1; }
# FreeType (FreeType License) renders the fonts of newer versions. This is VER-2-13-3.
ft_commit=42608f77f20749dd6ddc9e0536788eaad70ea4b5
if [ ! -d "$dir/freetype" ]; then
  git init -q "$dir/freetype"
  git -C "$dir/freetype" fetch -q --depth 1 https://github.com/freetype/freetype "$ft_commit"
  git -C "$dir/freetype" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/freetype" rev-parse HEAD)" = "$ft_commit" ] || { echo "unexpected FreeType commit"; exit 1; }
# Minecraft 26.2 and newer prepare their shaders with shaderc and SPIRV-Cross (both Apache-2.0).
# shaderc is v2025.5; the other commits are the ones its DEPS file names.
fetch_commit() {  # folder, repository, commit
  if [ ! -d "$dir/$1" ]; then
    git init -q "$dir/$1"
    git -C "$dir/$1" fetch -q --depth 1 "https://github.com/$2" "$3"
    git -C "$dir/$1" -c advice.detachedHead=false checkout -q FETCH_HEAD
  fi
  [ "$(git -C "$dir/$1" rev-parse HEAD)" = "$3" ] || { echo "unexpected $1 commit"; exit 1; }
}
fetch_commit shaderc google/shaderc c4b0af6c3664cd8b33ffddf452514e02a173b4d6
fetch_commit glslang KhronosGroup/glslang 7a47e2531cb334982b2a2dd8513dca0a3de4373d
fetch_commit spirv-headers KhronosGroup/SPIRV-Headers b824a462d4256d720bebb40e78b9eb8f78bbb305
fetch_commit spirv-tools KhronosGroup/SPIRV-Tools 262bdab48146c937467f826699a40da0fdfc0f1a
fetch_commit spirv-cross KhronosGroup/SPIRV-Cross a0fba56c34a6700f1724bf9b751da5b488a3775c
# SDL3 (zlib licence) is the window and input library of Minecraft 26.3 and newer. This is
# release-3.4.22, with the launcher's video driver added by sdl/patch.py.
fetch_commit sdl libsdl-org/SDL 4efb4a0d95e8187a77f2574d197e6843e483c5bf
python3 -I "$(cd "$(dirname "$0")" && pwd)/sdl/patch.py" "$dir/sdl"
# lwjglx (MIT) provides the LWJGL 2 API of Minecraft 1.12.2 and older on top of LWJGL 3.
lwjglx_commit=2f93aa6dca7efa461c19a8eee1a9ea33b34c9f37
if [ ! -d "$dir/lwjglx" ]; then
  git init -q "$dir/lwjglx"
  git -C "$dir/lwjglx" fetch -q --depth 1 https://github.com/WMCL-Development/lwjglx "$lwjglx_commit"
  git -C "$dir/lwjglx" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/lwjglx" rev-parse HEAD)" = "$lwjglx_commit" ] || { echo "unexpected lwjglx commit"; exit 1; }
python3 -I "$(cd "$(dirname "$0")" && pwd)/lwjglx.py" "$dir/lwjglx"
