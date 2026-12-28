#!/bin/bash
# Pictures and scripts for both looks: assets.sh route.gpx near.json
set -eu
cd "$(dirname "$0")/.."
python3 -I tools/route.py "$1" "$2" work
for th in dark light; do mkdir -p work/$th; cp icons/$th/*.png work/$th/; done
for th in dark light; do
  rm -f work/$th/[tuvw][0-9]*.png work/$th/w[a-z].png
  bash tools/tiles.sh work/map_$th.svg work/trailmap.lua work/$th
  rsvg-convert work/over_$th.svg -o work/over.png 2>/dev/null || magick work/over_$th.svg work/over.png
  magick work/over.png -depth 8 -colors 128 PNG8:work/$th/over.png
  cp src/{main,hike,ahead,trail,trip,walk,weather,settings,buzz,phone,friends}.lua src/$th/theme.lua work/trailmap.lua work/$th/
done
du -cb work/dark/* | tail -1
