#!/bin/bash
# Position arrows of the overview, the weather icons, the north sign and the icons of the settings: small-icons.sh dark|light <out folder>
set -eu
OUT="$2"
if [ "$1" = dark ]; then C='#C3C8D1'; B='#000000'; W='#FFFFFF'; P='#1B1F27'; E='#7D8490'; G='#9AA0AA'; Y='#FFC800'; F='#5C626C'; else C='#4A515C'; B='#F6F4EE'; W='#15181D'; P='#E2DFD6'; E='#6B7280'; G='#5B626E'; Y='#A85400'; F='#A9ADB4'; fi
Z="${3:-1}" # how much larger than on the Band 9 Pro
px() { echo $(( ($1 * ${Z/./} * (${#Z} > 1 ? 1 : 100) + 50) / 100 )); } # Z has two digits after the point, or is 1
draw() { rsvg-convert -z "$Z" -o "$OUT/$1.png"; }
# White edge as on the map, and a dark line around it: readable on a blue trail and on a pale map.
for i in $(seq 0 15); do
  for k in "o #2F6BFF" "q #7F7F7F"; do
    set -- $k
    draw "$1$i" <<< "<svg xmlns='http://www.w3.org/2000/svg' width='36' height='36' viewBox='0 0 48 48'><g transform='rotate($(bc <<< "$i*22.5") 24 24) translate(24 24) scale(0.94) translate(-24 -24)' stroke-linejoin='round'>
<path d='M24,7 L37,39 L24,31 L11,39 Z' fill='none' stroke='#15181D' stroke-width='11'/><path d='M24,7 L37,39 L24,31 L11,39 Z' fill='$2' stroke='#FFFFFF' stroke-width='7' paint-order='stroke'/></g></svg>"
  done
done
# Each weather icon in two sizes: x 36 pixels for Trip, with the drawing in the upper right corner, and y 26 pixels for Ahead.
icon() {
  local svg="<svg xmlns='http://www.w3.org/2000/svg' width='22' height='22' viewBox='0 0 22 22' fill='none' stroke='$C' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'>$2</svg>"
  rsvg-convert -w $(px 36) -h $(px 36) <<< "$svg" | magick - -background none -trim +repage -gravity NorthEast -extent $(px 36)x$(px 36) "$OUT/x$1.png"
  rsvg-convert -w $(px 26) -h $(px 26) -o "$OUT/y$1.png" <<< "$svg"
}
cloud() { echo "<path transform='translate(0,$1)' d='M6,14 H16 A4,4 0 0 0 16.5,6.2 A5.5,5.5 0 0 0 6,6.2 A4,4 0 0 0 6,14 Z' $2/>"; }
FILL="fill='$C'"
icon c "<circle cx='11' cy='11' r='4' $FILL/><path d='M11,1.5 V4 M11,18 V20.5 M1.5,11 H4 M18,11 H20.5 M4.3,4.3 L6,6 M16,16 L17.7,17.7 M4.3,17.7 L6,16 M16,6 L17.7,4.3'/>"
icon p "<circle cx='14.5' cy='7.5' r='3.5' $FILL/><path d='M14.5,1 V1.6 M20.4,7.5 H21 M19,3 L18.7,3.3'/><g stroke='$B' stroke-width='5'>$(cloud 5 "fill='$B'")</g>$(cloud 5 "$FILL")"
icon o "$(cloud 3 "$FILL")"
icon r "$(cloud -1 "$FILL")<path d='M7,16.5 L6,20 M11.5,16.5 L10.5,20 M16,16.5 L15,20'/>"
icon s "$(cloud -1 "$FILL")<g stroke='none' $FILL><circle cx='6' cy='17' r='1.5'/><circle cx='11' cy='19.5' r='1.5'/><circle cx='16' cy='17' r='1.5'/></g>"
icon l "$(cloud -1 "$FILL")<path d='M7,16.5 L6,20 M16,16.5 L15,20'/><circle cx='11' cy='18.5' r='1.5' stroke='none' $FILL/>"
icon t "$(cloud -1 "$FILL")<path d='M12.5,9 L6.5,16.5 H10.5 L9,22 L15.5,14 H11.5 Z' stroke='$B' stroke-width='2.5' $FILL/>"
icon f "<path d='M3,5 H19 M5,9 H17 M3,13 H19 M6,17 H16'/>"
icon w "<path d='M2,8 H13 A3,3 0 1 0 10,5 M2,12 H17 A3,3 0 1 1 14,15.5 M2,16 H9'/>"
icon m "<path d='M18,13.6 A7.8,7.8 0 1 1 9.4,3.6 A6.2,6.2 0 0 0 18,13.6 Z' $FILL/>"
# The north sign of the map, for each side of the world that can be up, and the one of the map that does not turn.
draw zn <<< "<svg xmlns='http://www.w3.org/2000/svg' width='40' height='40'><circle cx='20' cy='20' r='18' fill='$B' stroke='$E' stroke-width='2'/><path d='M14.5,27.5 V12.5 L25.5,27.5 V12.5' fill='none' stroke='$W' stroke-width='3.2' stroke-linejoin='round' stroke-linecap='round'/></svg>"
for a in 0 90 180 270; do
  draw "z$a" <<< "<svg xmlns='http://www.w3.org/2000/svg' width='40' height='40'><circle cx='20' cy='20' r='18' fill='$B' stroke='$E' stroke-width='2'/><g transform='rotate(-$a 20 20)'><path d='M20,6 L25,20 H15 Z' fill='#FF3B30'/><path d='M20,34 L25,20 H15 Z' fill='$G'/></g></svg>"
done
# Which way a place near the route is. Yellow, because the white arrows say where to walk.
for i in $(seq 0 15); do
  draw "j$i" <<< "<svg xmlns='http://www.w3.org/2000/svg' width='30' height='30' fill='none' stroke='$Y' stroke-width='4' stroke-linecap='round' stroke-linejoin='round'><g transform='rotate($(bc <<< "$i*22.5") 15 15)'><path d='M15,3 V27 M6.500,11.500 L15,3 L23.500,11.500'/></g></svg>"
done
# Settings: map that follows the route, north up, GPS, vibration on and off.
big() { draw "$1" <<< "<svg xmlns='http://www.w3.org/2000/svg' width='44' height='44' fill='none' stroke='$W' stroke-width='3.7' stroke-linecap='round' stroke-linejoin='round'>$2</svg>"; }
phone="<rect x='14.5' y='6' width='15' height='32' rx='4'/>"
big sa "<path d='M22,2.6 L37.8,40.5 L22,31.7 L6.2,40.5 Z' fill='$W' stroke='none'/>"
big sn "<path d='M22,1.8 L30,22 H14 Z' fill='#FF3B30' stroke='none'/><path d='M22,42.2 L30,22 H14 Z' fill='$W' stroke='none'/>"
big sg "<circle cx='22' cy='22' r='12'/><circle cx='22' cy='22' r='4.4' fill='$W' stroke='none'/><path d='M22,2 V9 M22,35 V42 M2,22 H9 M35,22 H42'/>"
big sv "$phone<path d='M8.8,14 V30 M35.2,14 V30 M3,18.5 V25.5 M41,18.5 V25.5'/>"
big so "$phone<path d='M5,39 L39,5' stroke='$P' stroke-width='11'/><path d='M5,39 L39,5'/>"
# Without a choice the button is pale.
pale() { sed "s/$W/$F/g"; }
big da "$(pale <<< "<path d='M22,2.6 L37.8,40.5 L22,31.7 L6.2,40.5 Z' fill='$W' stroke='none'/>")"
big dn "$(pale <<< "<path d='M22,1.8 L30,22 H14 Z M22,42.2 L30,22 H14 Z' fill='$W' stroke='none'/>")"
draw dp <<< "$(pale <<< "<svg xmlns='http://www.w3.org/2000/svg' width='44' height='44' fill='none' stroke='$W' stroke-width='3.7' stroke-linecap='round' stroke-linejoin='round'><rect x='14.5' y='11' width='15' height='29' rx='4'/><path d='M14,6.5 Q22,0.5 30,6.5'/></svg>")"
# The phone sends the place: on the settings, and in the top line green, amber when it is silent, grey before the first place.
big sp "<rect x='14.5' y='11' width='15' height='29' rx='4'/><path d='M14,6.5 Q22,0.5 30,6.5'/>"
for k in "cg #35D07F #0A7A3C" "cy #FFB300 #A85400" "cs #9AA0AA #5B626E"; do
  set -- $k; if [ "$W" = '#FFFFFF' ]; then c="$2"; else c="$3"; fi
  draw "$1" <<< "<svg xmlns='http://www.w3.org/2000/svg' width='22' height='22' fill='none' stroke='$c' stroke-width='2.4' stroke-linecap='round'><rect x='5' y='1.500' width='12' height='19' rx='3'/><path d='M9.500,16.500 H12.500'/></svg>"
done
for f in "$OUT"/{o,q,j}[0-9]*.png "$OUT"/[xy][cporsltfwm].png "$OUT"/z{0,90,180,270,n}.png "$OUT"/s{a,n,g,v,o,p}.png "$OUT"/d{a,n,p}.png "$OUT"/c{g,y,s}.png; do magick "$f" -depth 8 "PNG32:$f"; done
# Large arrows for the screen Next turn, with the numbers of the small ones.
turn() { draw "h$1" <<< "<svg xmlns='http://www.w3.org/2000/svg' width='128' height='128' fill='none' stroke='$W' stroke-width='19' stroke-linejoin='round'>$2</svg>"; }
flip() { echo "<g transform='translate(128,0) scale(-1,1)'>$1</g>"; }
right="<path d='M34,120 V66 Q34,46 54,46 H82'/><path d='M78,10 L122,46 L78,82 Z' fill='$W' stroke='none'/>"
bear="<path d='M42,120 V84 Q42,74 49,67 L82,34'/><path d='M112,8 L104,66 L54,16 Z' fill='$W' stroke='none'/>"
back="<path d='M30,120 V48 Q30,18 60,18 Q90,18 90,48 V78'/><path d='M54,74 H126 L90,118 Z' fill='$W' stroke='none'/>"
turn 1 "<path d='M64,120 V48'/><path d='M64,6 L102,54 H26 Z' fill='$W' stroke='none'/>"
turn 2 "$(flip "$right")"; turn 3 "$right"; turn 4 "$(flip "$bear")"; turn 5 "$bear"; turn 8 "$(flip "$back")"; turn 9 "$back"
turn 14 "<path d='M36,10 V120' stroke-width='11'/><path d='M36,12 L112,42 L36,72 Z' fill='$W' stroke='none'/>"
for f in "$OUT"/h[0-9]*.png; do magick "$f" -depth 8 "PNG32:$f"; done
