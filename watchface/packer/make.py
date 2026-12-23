"""Make a watchface: python3 make.py <id> <name> <folder with main.lua> <picture.png as 230x328 BGRA file> <out.face>"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import facepack as fp
fid, name, folder, picture, out = sys.argv[1:6]
files = {"lua/" + n: open(os.path.join(folder, n), "rb").read() for n in os.listdir(folder)}
data = fp.pack(fid, name, files, open(picture, "rb").read())
back = fp.unpack(data)
assert back[0] == fid and back[1] == name and back[2] == files
open(out, "wb").write(data)
print(out, len(data))
