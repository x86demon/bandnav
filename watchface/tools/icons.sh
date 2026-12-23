#!/bin/bash
# Icons for the points of interest, dark or light: icons.sh dark|light <folder of the screen icons> <out folder>
set -eu
IN="$2"; OUT="$3"; mkdir -p "$OUT"
if [ "$1" = dark ]; then F='#FFFFFF'; B='#2A2F3A'; else F='#15181D'; B='#D9DDE4'; fi
cp "$IN"/{n,r,k,m,g}[0-9]*.png "$IN"/{es,eh,ef,ef2,eu,ed,iw,iv,ib,ig,iy,is,if}.png "$OUT"/
mk() { local n="$1" s="$2"; shift 2; magick -size 176x176 xc:none "$@" -resize "$s" -depth 8 "PNG32:$OUT/$n.png"; }
mk ev 44x44 -fill none -stroke "$F" -strokewidth 11 -draw 'path "M 24,88 Q 88,28 152,88 Q 88,148 24,88 Z"' -stroke none -fill "$F" -draw 'circle 88,88 88,68'
mk ew 44x44 -fill "$F" -draw 'path "M 88,30 C 70,64 46,86 46,110 A 42,42 0 0 0 130,110 C 130,86 106,64 88,30 Z"' -fill none -stroke "$B" -strokewidth 8 -draw 'path "M 66,112 A 22,22 0 0 0 86,132"'
mk et 44x44 -fill "$F" -draw 'polygon 88,34 158,80 18,80' -draw 'rectangle 36,80 48,142 rectangle 128,80 140,142 rectangle 48,112 128,122'
# A shop and something to eat.
mk ea 44x44 -fill "$F" -draw 'polygon 18,74 158,74 136,156 40,156' -fill none -stroke "$F" -strokewidth 13 -draw 'line 48,76 78,26' -draw 'line 128,76 98,26'
mk ez 44x44 -fill none -stroke "$F" -strokewidth 13 -draw 'line 58,20 58,158' -draw 'line 32,20 32,62' -draw 'line 84,20 84,62' -draw 'line 28,62 88,62' -fill "$F" -strokewidth 8 -draw 'path "M 118,158 L 118,20 Q 152,46 146,104 L 128,104 L 128,158 Z"'
magick "$OUT/es.png" -trim +repage -resize 22x22 -background none -gravity center -extent 22x22 -depth 8 "PNG32:$OUT/im.png"
# The same points for the row at the bottom of the map.
for i in h s v w t a z; do magick "$OUT/e$i.png" -trim +repage -resize 28x28 -background none -gravity center -extent 30x30 -depth 8 "PNG32:$OUT/p$i.png"; done
# The same points for the map itself: with an edge in the colour of the ground, so that lines do not run into them.
if [ "$1" = dark ]; then E='#000000'; else E='#EFECE7'; fi
for i in h s v w t a z; do
  magick "$OUT/e$i.png" -background none -gravity center -extent 50x50 '(' +clone -alpha extract -morphology Dilate Disk:3 -background "$E" -alpha shape ')' +swap -compose Over -composite -depth 8 "PNG32:$OUT/b$i.png"
done
# Landmarks of a city, only for the map, with the same edge.
lm() { local n="$1"; shift; magick -size 176x176 xc:none -fill "$F" "$@" -resize 40x40 -background none -gravity center -extent 50x50 '(' +clone -alpha extract -morphology Dilate Disk:3 -background "$E" -alpha shape ')' +swap -compose Over -composite -depth 8 "PNG32:$OUT/b$n.png"; }
lm c -draw 'rectangle 75,8 101,168 rectangle 38,46 138,72'
lm p -draw 'circle 88,66 88,10 rectangle 77,110 99,168'
lm m -draw 'polygon 88,10 166,54 166,68 10,68 10,54' -draw 'rectangle 24,68 48,140 rectangle 76,68 100,140 rectangle 128,68 152,140 rectangle 10,140 166,164'
lm k -draw 'polygon 22,14 52,14 52,38 73,38 73,14 103,14 103,38 124,38 124,14 154,14 154,164 108,164 108,118 68,118 68,164 22,164'
lm r -draw 'path "M 58,8 L 118,8 Q 146,8 146,36 L 146,112 Q 146,134 124,134 L 52,134 Q 30,134 30,112 L 30,36 Q 30,8 58,8 Z M 50,36 L 50,72 L 126,72 L 126,36 Z M 52,96 L 52,114 L 70,114 L 70,96 Z M 106,96 L 106,114 L 124,114 L 124,96 Z"' -draw 'polygon 52,142 72,142 56,168 34,168 polygon 124,142 104,142 120,168 142,168'
lm o -draw 'polygon 88,8 106,32 112,128 64,128 70,32' -draw 'rectangle 48,128 128,144' -draw 'rectangle 30,144 146,166'
# Small arrows for the next street.
for i in 1 2 3 4 5 8 9; do magick "$OUT/n$i.png" -trim +repage -resize 28x28 -background none -gravity center -extent 30x30 -depth 8 "PNG32:$OUT/pn$i.png"; done
