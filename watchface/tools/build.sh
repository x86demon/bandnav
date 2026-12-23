#!/bin/bash
# build.sh <id> <name> <dark|light> <screen dump for the preview> <out.face> [demo]
set -eu
cd "$(dirname "$0")/.."
S="work/$3"; T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir "$T/lua"; cp "$S"/*.png "$S"/*.lua "$T/lua/"
[ "${6:-}" = demo ] && cp tests/demo.lua "$T/lua/"
magick "$4" -resize '230x328!' -depth 8 "bgra:$T/p.bgra"
python3 -I packer/make.py "$1" "$2" "$T/lua" "$T/p.bgra" "$5"
