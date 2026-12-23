"""Hiking data around a GPX: near.py region.osm.pbf route.gpx out.json. Paths, marked trails, streams, points of interest."""
import json, sys
import xml.etree.ElementTree as ET
import osmium

pbf, gpx, out = sys.argv[1:4]
pts = [(float(e.get("lat")), float(e.get("lon"))) for e in ET.parse(gpx).iter() if e.tag.split("}")[-1] in ("trkpt", "rtept")]
M = 0.008
box = (min(p[0] for p in pts) - M, max(p[0] for p in pts) + M, min(p[1] for p in pts) - M * 1.6, max(p[1] for p in pts) + M * 1.6)
inside = lambda a, b: box[0] <= a <= box[1] and box[2] <= b <= box[3]
KEEP = ("name", "ref", "route", "network", "colour", "osmc:symbol")

def poi(t):
    if t.get("natural") in ("peak", "saddle", "spring"): return t.get("natural")
    if t.get("tourism") in ("alpine_hut", "wilderness_hut", "viewpoint"): return t.get("tourism")
    if t.get("amenity") == "shelter" and t.get("shelter_type") != "public_transport": return "shelter"  # not the bus stops
    if t.get("waterway") == "waterfall": return "waterfall"

rels, member = {}, {}
for r in osmium.FileProcessor(pbf, osmium.osm.RELATION):
    if r.tags.get("type") == "route" and r.tags.get("route") in ("hiking", "foot"):
        rels[r.id] = {k: r.tags[k] for k in KEEP if k in r.tags}
        for m in r.members:
            if m.type == "w": member.setdefault(m.ref, []).append(r.id)
ways, pois, water = [], [], []
for o in osmium.FileProcessor(pbf, osmium.osm.NODE | osmium.osm.WAY).with_locations():
    k = poi(o.tags) if len(o.tags) else None
    if o.is_node():
        if k and inside(o.lat, o.lon): pois.append({"kind": k, "name": o.tags.get("name"), "ele": o.tags.get("ele"), "at": (o.lat, o.lon)})
        continue
    hw, ww = o.tags.get("highway"), o.tags.get("waterway")
    if not (k or hw or o.id in member or ww in ("river", "stream")): continue
    g = [(n.lat, n.lon, n.ref) for n in o.nodes if n.location.valid()]
    if not any(inside(a, b) for a, b, _ in g): continue
    if k: pois.append({"kind": k, "name": o.tags.get("name"), "ele": o.tags.get("ele"), "at": (sum(p[0] for p in g) / len(g), sum(p[1] for p in g) / len(g))})
    elif hw or o.id in member: ways.append({"highway": hw, "rels": member.get(o.id, []), "g": g})
    else: water.append([p[:2] for p in g])
used = {r for w in ways for r in w["rels"]}
json.dump({"rels": {r: rels[r] for r in used}, "ways": ways, "pois": pois, "water": water}, open(out, "w"))
print(len(ways), "ways,", len(used), "trails,", len(pois), "points,", len(water), "streams")
for r in used: print(" ", rels[r])
for p in pois: print("  ", p["kind"], p["name"], p["ele"])
