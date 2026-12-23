#!/bin/bash
# Cuts the map into the tiles the route needs, and turns those of the map that follows the route: tiles.sh map.svg trailmap.lua <out folder>
set -eu
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
rsvg-convert --unlimited "$1" -o "$T/map.png" 2>/dev/null || magick "$1" "$T/map.png"
magick "$T/map.png" -crop 180x180 +repage -depth 8 -colors 64 "PNG8:$T/t%d.png"
numbers() { grep -oE '\[[0-9]+\] = true' | grep -oE '[0-9]+' || true; }
for i in $(grep -E '^  tiles = ' "$2" | numbers); do cp "$T/t$i.png" "$3/"; done
# The side that is up, the letter, and the turn of the picture clockwise.
for k in "90 u 270" "180 v 180" "270 w 90"; do
  set -- "$1" "$2" "$3" $k
  for i in $(grep -E '^  turned = ' "$2" | grep -oE "\[$4\] = \{[^}]*\}" | sed 's/^[^{]*{//' | numbers); do magick "$T/t$i.png" -rotate "$6" +repage "PNG8:$3/$5$i.png"; done
done
