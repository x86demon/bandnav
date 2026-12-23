"""Makes the demo routes: the shortest walk through a few places, on marked trails where there are any.
Usage: route.py <folder with .osm.pbf and .hgt> <out folder>"""
import heapq, math, os, struct, sys
import osmium

data, out = sys.argv[1:3]
ROUTES = [
    ("snezka", "Sněžka loop", "kralovehradecky", 0.55, [(50.6946, 15.7345), (50.7215, 15.7268), (50.7361, 15.7400, "goal"), (50.7397, 15.7260), (50.7342, 15.6968), (50.7185, 15.6880), (50.7087, 15.6836), (50.6946, 15.7345)]),
    ("labe", "Spring of the Elbe", "kralovehradecky", 0.55, [(50.7262, 15.6095), (50.7600, 15.5640), (50.7705, 15.5458), (50.7757, 15.5363, "goal"), (50.7700, 15.5780), (50.7262, 15.6095)]),
    ("praha", "Prague walk", "praha", 0.95, [(50.0874, 14.4212), (50.0865, 14.4114), (50.0880, 14.4036), (50.0903, 14.4000), (50.0863, 14.3893), (50.0835, 14.3950), (50.0818, 14.4045), (50.0812, 14.4137), (50.0815, 14.4265)]),
]
NO = {"motorway", "motorway_link", "trunk", "trunk_link", "construction", "proposed", "raceway", "bus_guideway", "corridor", "elevator", "via_ferrata"}

def metres(a, b):
    return math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))

def height(p, cache={}):
    name = "N%02dE%03d.hgt" % (int(p[0]), int(p[1]))
    d = cache.setdefault(name, open(os.path.join(data, name), "rb").read())
    y, x = (1 - p[0] % 1) * 3600, p[1] % 1 * 3600
    r, c = min(int(y), 3599), min(int(x), 3599)
    h = lambda i, j: struct.unpack_from(">h", d, 2 * (i * 3601 + j))[0]
    fy, fx = y - r, x - c
    return (h(r, c) * (1 - fx) + h(r, c + 1) * fx) * (1 - fy) + (h(r + 1, c) * (1 - fx) + h(r + 1, c + 1) * fx) * fy

for file, name, region, love, via in ROUTES:
    box = (min(p[0] for p in via) - .02, max(p[0] for p in via) + .02, min(p[1] for p in via) - .03, max(p[1] for p in via) + .03)
    marked, at, graph = set(), {}, {}

    class Trails(osmium.SimpleHandler):
        def relation(self, r):
            if r.tags.get("type") == "route" and r.tags.get("route") in ("hiking", "foot"):
                marked.update(m.ref for m in r.members if m.type == "w")

    class Ways(osmium.SimpleHandler):
        def way(self, w):
            kind = w.tags.get("highway")
            if kind is None or kind in NO or w.tags.get("foot") in ("no", "private") or w.tags.get("access") in ("no", "private") and w.tags.get("foot") not in ("yes", "designated"): return
            line = [(n.ref, (n.lat, n.lon)) for n in w.nodes if n.location.valid()]
            if not any(box[0] <= p[0] <= box[1] and box[2] <= p[1] <= box[3] for _, p in line): return
            k = love if w.id in marked else 1.0 if kind in ("footway", "path", "pedestrian", "steps", "track", "living_street") else 1.5
            for (a, p), (b, q) in zip(line, line[1:]):
                at[a], at[b] = p, q
                d = metres(p, q)
                graph.setdefault(a, []).append((b, d * k)); graph.setdefault(b, []).append((a, d * k))

    pbf = os.path.join(data, region + ".osm.pbf")
    Trails().apply_file(pbf)
    Ways().apply_file(pbf, locations=True)

    def way(a, b):
        best, prev, heap = {a: 0}, {}, [(0, a)]
        while heap:
            d, n = heapq.heappop(heap)
            if n == b: break
            if d > best[n]: continue
            for m, k in graph[n]:
                if d + k < best.get(m, 1e18): best[m] = d + k; prev[m] = n; heapq.heappush(heap, (d + k, m))
        line = [b]
        while line[-1] != a: line.append(prev[line[-1]])
        return line[::-1]

    # Small pieces of the map without a link to the rest are no use.
    seen, part = set(), None
    for s in graph:
        if s in seen: continue
        group, todo = {s}, [s]
        while todo:
            for m, _ in graph[todo.pop()]:
                if m not in group: group.add(m); todo.append(m)
        seen |= group
        if part is None or len(group) > len(part): part = group
    stops = [min(part, key=lambda n: metres(at[n], p)) for p in via]
    goals = {s for s, p in zip(stops, via) if len(p) > 2}
    line = [stops[0]]
    for a, b in zip(stops, stops[1:]): line += way(a, b)[1:]
    # A stop beside the way would make a spur of there and back: cut it, unless it is a real goal.
    i = 1
    while i < len(line) - 1:
        if line[i - 1] == line[i + 1] and line[i] not in goals: del line[i:i + 2]; i = max(1, i - 1)
        else: i += 1
    pts = [at[n] for n in line]
    total = sum(map(metres, pts, pts[1:]))
    with open(os.path.join(out, file + ".gpx"), "w") as f:
        f.write('<?xml version="1.0" encoding="UTF-8"?>\n<gpx version="1.1" creator="BandNav demo" xmlns="http://www.topografix.com/GPX/1/1">\n<trk><name>%s</name><trkseg>\n' % name)
        for p in pts: f.write('<trkpt lat="%.6f" lon="%.6f"><ele>%.1f</ele></trkpt>\n' % (*p, height(p)))
        f.write("</trkseg></trk>\n</gpx>\n")
    hs = [height(p) for p in pts]
    print(file, len(pts), "points", round(total), "m, stops off by", [round(metres(at[s], p)) for s, p in zip(stops, via)], "heights", round(min(hs)), round(max(hs)))
