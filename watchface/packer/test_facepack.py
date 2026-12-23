"""Run: python3 test_facepack.py <folder with .face files> <folder with projects>. Compares with the Windows compiler."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import facepack as fp
out, work = sys.argv[1:3]
bad = 0
for f in sorted(os.listdir(out)):
    if not f.endswith(".face"):
        continue
    ref = open(os.path.join(out, f), "rb").read()
    fid, name, files, preview, size = fp.unpack(ref)
    src, base = {}, os.path.join(work, f[:-5], "app", "lua")
    if os.path.isdir(base):
        src = {"lua/" + n: open(os.path.join(base, n), "rb").read() for n in os.listdir(base)}
    got = fp.pack(fid, name, files, preview)
    same = got == ref
    where = next((i for i in range(min(len(got), len(ref))) if got[i] != ref[i]), None)
    fromsrc = fp.pack(fid, name, src, preview) == ref if "lua/main.lua" in src else None
    bad += not same
    print(f, fid, repr(name), len(files), "files", size, "IDENTICAL" if same else "DIFFERENT at %s, sizes %d %d" % (where and hex(where), len(got), len(ref)), "| from project files:", fromsrc)
for broken, what in ((("1", "x", {"lua/main.lua": b""}), "short id"), (("167210071", "x", {}), "no main.lua")):
    try:
        fp.pack(*broken, bytes(230 * 328 * 4)); bad += 1; print("FAIL accepted", what)
    except ValueError:
        pass
print("failed:", bad); sys.exit(bad > 0)
