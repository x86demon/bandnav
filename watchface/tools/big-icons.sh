#!/bin/bash
# The icons of a large screen, 1.15 times those of the others, only the ones that are larger there: big-icons.sh dark|light <folder of all icons> <out folder>
set -eu
cd "$(dirname "$0")/.."
all="$2"; out="$3"; tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
mkdir -p "$out"
bash tools/small-icons.sh "$1" "$tmp" 1.15
cp "$tmp"/{j,h}[0-9]*.png "$tmp"/z*.png "$tmp"/[xy][a-z].png "$tmp"/s?.png "$tmp"/d?.png "$tmp"/c?.png "$out"/
# These have no drawing with lines.
for f in "$all"/{n,r}[0-9]*.png "$all"/pn[0-9].png "$all"/[eip][a-z].png "$all"/ef2.png "$all"/end.png; do
  magick "$f" -filter Lanczos -resize 115% -depth 8 "PNG32:$out/$(basename "$f")"
done
