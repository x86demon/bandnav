#!/bin/bash
# Makes everything the tests need and git does not hold: maps, the example route and its watchface.
# Needs curl, python3 with the osmium package (pip install osmium), ImageMagick and rsvg-convert.
# PYTHON=/path/to/python chooses another Python. The maps are about 110 MB.
set -eu
cd "$(dirname "$0")/.."
PYTHON="${PYTHON:-python3}"
mkdir -p demo/data watchface/work
for region in kralovehradecky praha; do
  map="demo/data/$region.osm.pbf"
  [ -s "$map" ] && continue
  curl -fL --retry 3 -o "$map.part" "https://download.geofabrik.de/europe/czech-republic/$region-latest.osm.pbf"
  mv "$map.part" "$map"
done
cp demo/routes/snezka.gpx watchface/work/route.gpx
"$PYTHON" -I watchface/tools/near.py demo/data/kralovehradecky.osm.pbf watchface/work/route.gpx watchface/work/near.json > /dev/null
bash watchface/tools/assets.sh work/route.gpx work/near.json
for look in dark light; do
  bash watchface/tools/build.sh 167220001 "Sněžka loop" "$look" "work/$look/over.png" "work/$look.face"
done
