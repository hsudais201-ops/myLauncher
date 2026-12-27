#!/usr/bin/env bash
# Downloads the pinned LWJGL and libffi sources into $1. Nothing is stored in this repository.
set -euo pipefail
dir=${1:?usage: fetch.sh <dir>}
lwjgl_tag=3.3.3
lwjgl_commit=f0ec1437a6149dae00eaa27c47268e5e4efb129f
ffi_version=3.4.6
ffi_sha256=b0dea9df23c863a7a50e825440f3ebffabd65df1497108e5d437747843895a4e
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
# FreeType (FreeType License) renders the fonts of newer versions. This is VER-2-13-3.
ft_commit=42608f77f20749dd6ddc9e0536788eaad70ea4b5
if [ ! -d "$dir/freetype" ]; then
  git init -q "$dir/freetype"
  git -C "$dir/freetype" fetch -q --depth 1 https://github.com/freetype/freetype "$ft_commit"
  git -C "$dir/freetype" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/freetype" rev-parse HEAD)" = "$ft_commit" ] || { echo "unexpected FreeType commit"; exit 1; }
# NG-GL4ES, also called Krypton Wrapper (MIT, with some code from the LGPL MobileGlues): an
# optional second translator of desktop OpenGL. Its submodule commits are fixed by this commit.
ng_commit=6e153a1622a8d9ef903f7975aafbef2453571bab
if [ ! -d "$dir/nggl4es" ]; then
  git init -q "$dir/nggl4es"
  git -C "$dir/nggl4es" remote add origin https://github.com/BZLZHH/NG-GL4ES
  git -C "$dir/nggl4es" fetch -q --depth 1 origin "$ng_commit"
  git -C "$dir/nggl4es" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
[ "$(git -C "$dir/nggl4es" rev-parse HEAD)" = "$ng_commit" ] || { echo "unexpected NG-GL4ES commit"; exit 1; }
git -C "$dir/nggl4es" submodule update -q --init --depth 1 3rdparty/glslang 3rdparty/SPIRV-Cross
