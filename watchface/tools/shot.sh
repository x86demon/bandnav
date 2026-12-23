#!/bin/bash
# Draws screen dumps of the tests as pictures: shot.sh dark|light <folder for the pictures> work/name.tsv ...
# The font is not the one of the band, so widths are only close.
set -eu
exec python3 -I - "$@" << 'PY'
import os, sys
from PIL import Image, ImageDraw, ImageFont
look, out = sys.argv[1:3]
def rgb(c): return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5))
for path in sys.argv[3:]:
    im = Image.new("RGB", (336, 480)); d = ImageDraw.Draw(im)
    for row in open(path, encoding="utf-8"):
        kind, x, y, w, h, bg, colour, size, align, radius, src, text = row.rstrip("\n").split("\t")
        x, y, w, h, size, radius = (int(float(v)) for v in (x, y, w, h, size, radius))
        if kind == "object": d.rounded_rectangle((x, y, x + w - 1, y + h - 1), min(radius, w // 2, h // 2), rgb(bg))
        elif kind == "image":
            i = Image.open(os.path.join("work", look, src)).convert("RGBA"); im.paste(i, (x, y), i)
        elif text:
            f = ImageFont.truetype("/usr/share/fonts/noto/NotoSans-Regular.ttf", size)
            tw = f.getlength(text)
            if tw > w: print(path, "text wider than its box:", text, round(tw), ">", w)
            d.text((x + {"1": 0, "2": (w - tw) / 2, "3": w - tw}[align], y + size * 1.1), text, rgb(colour), f, anchor="ls")
    im.save(os.path.join(out, os.path.basename(path)[:-4].removesuffix("_" + look) + "_" + look + ".png"))
PY
