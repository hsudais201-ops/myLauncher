#!/usr/bin/env bash
# Fetches Starling, the Rust edition's engine, at a pinned commit. Usage: fetch.sh <directory>
#
# Starling is third-party code under the PolyForm Shield License with the Starling Additional Terms
# (parts under MIT): see tools/starling/README.md. None of it is copied into this repository.
set -euo pipefail
commit=b10ad92cdbacb1da28dc3a34f2cae4b7205f2fd0
dir=${1:?directory}
git init -q "$dir"
git -C "$dir" fetch -q --depth 1 https://github.com/starling-client/starling "$commit"
git -C "$dir" checkout -q FETCH_HEAD
