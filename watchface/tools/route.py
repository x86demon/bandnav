"""Turns a GPX and its surroundings into the data of a watchface: route.py route.gpx near.json out_dir.
Writes trailmap.lua (route, colours, turns, heights, points) and map_dark.svg / map_light.svg."""
import json, math, os, sys
import xml.etree.ElementTree as ET

MPP, TILE = 1.1, 180   # metres in one pixel, was 1.4
STEP = 5            # metres between the places where the route is examined
MATCH_M = 22        # how far a path may be from the route
HALF_W, HALF_H = 194 * MPP, 272 * MPP   # metres seen around the position, with 26 pixels more for a position beside the route
# On the map that follows the route you are lower: pixels seen ahead, behind (with the climb panel open) and to each side.
AHEAD, BEHIND, SIDE = 318, 272, 194
EDGE = AHEAD * MPP  # metres of map around the whole route: any side of it can be ahead
PLAN_BACK, PLAN_AHEAD, PLAN_LIMIT, PLAN_HOLD = 20, 80, 70, 60   # metres, metres, degrees, metres
OVERLAP_M = 30      # a turned map is there a little before and after its part
OVER_W, OVER_H, OVER_PAD = 336, 372, 28  # picture of the whole route

def load(path):
    p, name = [], None
    for e in ET.parse(path).iter():
        t = e.tag.split("}")[-1]
        if t in ("trkpt", "rtept"):
            h = next((c.text for c in e if c.tag.split("}")[-1] == "ele"), None)
            p.append((float(e.get("lat")), float(e.get("lon")), float(h) if h else None))
        elif t == "name" and name is None and e.text: name = e.text.strip()
    return p, name

def colour_of(rel):
    s = rel.get("osmc:symbol", "").split(":")
    for part in s[2:3] + s[:1] + [rel.get("colour", "")]:
        c = part.split("_")[0].lower()
        if c in ("red", "blue", "green", "yellow", "black"): return c

def nearest(px, py, a, b):
    dx, dy = b[0] - a[0], b[1] - a[1]
    l2 = dx * dx + dy * dy
    t = max(0, min(1, ((px - a[0]) * dx + (py - a[1]) * dy) / l2)) if l2 else 0
    return math.hypot(px - a[0] - t * dx, py - a[1] - t * dy)

def turn_angle(a, b): return (b - a + 540) % 360 - 180

def main(gpx, near, out):
    pts, name = load(gpx)
    near = json.load(open(near))
    lat0, lon0 = pts[0][:2]
    ky, kx = 111320.0, 111320.0 * math.cos(math.radians(lat0))
    xy = lambda la, lo: ((lo - lon0) * kx, (la - lat0) * ky)
    P, H = [], []
    for la, lo, h in pts:
        q = xy(la, lo)
        if not P or math.hypot(q[0] - P[-1][0], q[1] - P[-1][1]) > 0.5: P.append(q); H.append(h)
    cum = [0.0]
    for a, b in zip(P, P[1:]): cum.append(cum[-1] + math.hypot(b[0] - a[0], b[1] - a[1]))
    total = cum[-1]

    def seg(s):
        lo, hi = 0, len(cum) - 1
        while hi - lo > 1:
            m = (lo + hi) // 2
            if cum[m] <= s: lo = m
            else: hi = m
        return lo, max(0, min(1, (s - cum[lo]) / max(1e-9, cum[hi] - cum[lo])))
    def at(s):
        i, k = seg(s); a, b = P[i], P[i + 1]
        return a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k
    def bearing(s, t):
        a, b = at(max(0, min(total, s))), at(max(0, min(total, t)))
        return math.degrees(math.atan2(b[0] - a[0], b[1] - a[1])) % 360

    # Paths in a grid of 100 m cells, so that only close ones are compared.
    grid, degree = {}, {}
    for w in near["ways"]:
        w["p"] = [xy(g[0], g[1]) for g in w["g"]]
        w["colours"] = sorted({c for c in (colour_of(near["rels"][str(r)]) for r in w["rels"]) if c})
        if w["highway"]:
            for i, g in enumerate(w["g"]):
                degree[g[2]] = [degree.get(g[2], [0])[0] + (1 if i in (0, len(w["g"]) - 1) else 2), w["p"][i]]
        for a, b in zip(w["p"], w["p"][1:]):
            for cx in range(int(min(a[0], b[0]) - 25) // 100, int(max(a[0], b[0]) + 25) // 100 + 1):
                for cy in range(int(min(a[1], b[1]) - 25) // 100, int(max(a[1], b[1]) + 25) // 100 + 1):
                    grid.setdefault((cx, cy), []).append((a, b, w))

    # Trail colours that run along the route at each place.
    n = int(total // STEP) + 1
    marks = []
    for i in range(n):
        s = i * STEP; x, y = at(s); b = bearing(s - 10, s + 10); found = set()
        for a, c, w in grid.get((int(x // 100), int(y // 100)), ()):
            if not w["colours"] or nearest(x, y, a, c) > MATCH_M: continue
            d = abs(turn_angle(b, math.degrees(math.atan2(c[0] - a[0], c[1] - a[1])))) % 180
            if min(d, 180 - d) <= 35: found |= set(w["colours"])
        marks.append(found)
    # Close small holes, then follow one colour as far as it goes.
    for c in ("red", "blue", "green", "yellow", "black"):
        last = None
        for i in range(n):
            if c in marks[i]:
                if last is not None and 1 < i - last <= 80 // STEP:
                    for j in range(last + 1, i): marks[j].add(c)
                last = i
    runs, i = [], 0
    while i < n:
        best, end = "none", i
        for c in ("red", "blue", "green", "yellow", "black"):   # fixed order: the same route always gives the same colours
            if c not in marks[i]: continue
            j = i
            while j < n and c in marks[j]: j += 1
            if j > end: best, end = c, j
        if best == "none":
            end = i
            while end < n and not marks[end]: end += 1
        runs.append([best, i * STEP, end * STEP]); i = end
    k = 0
    while k < len(runs) and len(runs) > 1:      # parts shorter than 80 m join the longer neighbour
        if runs[k][2] - runs[k][1] < 80:
            left, right = runs[k - 1] if k else None, runs[k + 1] if k + 1 < len(runs) else None
            if left and (not right or left[2] - left[1] >= right[2] - right[1]): left[2] = runs[k][2]
            else: right[1] = runs[k][1]
            runs.pop(k); k = 0; continue
        if k and runs[k - 1][0] == runs[k][0]: runs[k - 1][2] = runs[k][2]; runs.pop(k); k = 0; continue
        k += 1
    # When the next trail is the longer one, change to it as soon as it joins the path.
    for a, b in zip(runs, runs[1:]):
        if "none" in (a[0], b[0]) or b[2] - b[1] <= a[2] - a[1]: continue
        i = b[1] // STEP
        while i > 0 and b[0] in marks[i - 1] and (i - 1) * STEP >= a[1] + 80: i -= 1
        a[2] = b[1] = i * STEP
    runs[-1][2] = math.ceil(total)

    # Turns: a clear change of direction where paths meet. Bends of the same path are not turns.
    junctions = [v[1] for v in degree.values() if v[0] >= 3]
    jgrid = {}
    for j in junctions: jgrid.setdefault((int(j[0] // 50), int(j[1] // 50)), []).append(j)
    def junction(x, y):
        cx, cy = int(x // 50), int(y // 50)
        return any(math.hypot(x - j[0], y - j[1]) <= 18 for a in (-1, 0, 1) for b in (-1, 0, 1) for j in jgrid.get((cx + a, cy + b), ()))
    bend = [turn_angle(bearing(i * STEP - 25, i * STEP - 3), bearing(i * STEP + 3, i * STEP + 25)) for i in range(n)]
    turns, i = [], 5
    while i < n - 5:
        if abs(bend[i]) >= 35 and abs(bend[i]) == max(abs(v) for v in bend[max(0, i - 5):i + 6]) and (abs(bend[i]) >= 140 or junction(*at(i * STEP))):
            turns.append([i * STEP, bend[i]]); i += 6
        else: i += 1
    merged = []
    for s, a in turns:
        if merged and s - merged[-1][0] <= 35:
            first = merged[-1][0]; net = turn_angle(bearing(first - 25, first - 3), bearing(s + 3, s + 25))
            merged.pop()
            if abs(net) >= 35: merged.append([first, net])
        else: merged.append([s, a])
    def action(a):
        v = abs(a)
        return (5 if a > 0 else 4) if v < 60 else (3 if a > 0 else 2) if v < 140 else (9 if a > 0 else 8)

    # Heights every 25 m, smoothed; ups and downs under 2 m are noise.
    heights = []
    if all(h is not None for h in H) and max(H) - min(H) >= 10:
        def raw(s): i, k = seg(s); return H[i] + (H[i + 1] - H[i]) * k
        S = [min(total, j * 25) for j in range(int(total // 25) + 1)] + [total]
        R = [raw(s) for s in S]
        R = [sum(R[max(0, j - 1):j + 2]) / len(R[max(0, j - 1):j + 2]) for j in range(len(R))]
        ref, up, down = R[0], 0, 0
        for s, h in zip(S, R):
            if h - ref >= 2: up += h - ref; ref = h
            elif ref - h >= 2: down += ref - h; ref = h
            heights.append((round(s), round(h, 1), round(up), round(down)))

    # Points close to the route.
    def short(t): return t if len(t) <= 17 else t[:16].rstrip() + "."
    points, seen = [], set()
    for p in near["pois"]:
        x, y = xy(*p["at"])
        reach = {"peak": 60, "saddle": 40, "viewpoint": 60, "spring": 30, "shelter": 40}.get(p["kind"], 90)
        d, s = min((math.hypot(x - q[0], y - q[1]), j * STEP) for j, q in ((j, at(j * STEP)) for j in range(n)))
        if d > reach or (p["kind"] in ("shelter", "spring") and not p["name"] and any(abs(s - q[0]) < 150 for q in points)): continue
        kind = {"alpine_hut": "hut", "wilderness_hut": "hut"}.get(p["kind"], p["kind"])
        points.append((s, kind, short(p["name"]) if p["name"] else None, p["ele"]))
    points.sort(key=lambda p: p[0])

    # Fewer points on straight parts.
    def rdp(a, b):
        worst, k = 0, None
        for i in range(a + 1, b):
            v = nearest(P[i][0], P[i][1], P[a], P[b])
            if v > worst: worst, k = v, i
        return rdp(a, k)[:-1] + rdp(k, b) if worst > 3 else [a, b]
    sys.setrecursionlimit(10000)
    mid = max(range(len(P)), key=lambda i: math.hypot(P[i][0] - P[0][0], P[i][1] - P[0][1]))
    keep = (rdp(0, mid)[:-1] + rdp(mid, len(P) - 1)) if 0 < mid < len(P) - 1 else rdp(0, len(P) - 1)

    left, right = min(p[0] for p in P) - EDGE, max(p[0] for p in P) + EDGE
    top, bottom = max(p[1] for p in P) + EDGE, min(p[1] for p in P) - EDGE
    size = TILE * MPP
    cols, rows = math.ceil((right - left) / size), math.ceil((top - bottom) / size)
    have = set()
    for j in range(n):
        x, y = at(j * STEP)
        for r in range(max(0, int((top - y - HALF_H) // size)), min(rows - 1, int((top - y + HALF_H) // size)) + 1):
            for c in range(max(0, int((x - HALF_W - left) // size)), min(cols - 1, int((x + HALF_W - left) // size)) + 1): have.add(r * cols + c)
    # Where the map that follows the route turns, in quarters of a circle: the way ahead must differ for a while, and the turn begins at the bend.
    apart = lambda a, b: abs(turn_angle(a, b))
    quarter = lambda b: int(b / 90 + 0.5) % 4 * 90
    up, since = quarter(bearing(0, 40)), None
    plan = [(0, up)]
    for s in range(int(total) + 1):
        way = bearing(s - PLAN_BACK, s + PLAN_AHEAD)
        if apart(way, up) <= PLAN_LIMIT: since = None; continue
        if since is None: since = s
        if s - since < PLAN_HOLD: continue
        new = quarter(way)
        if new != up:
            begin = next((k for k in range(since, min(int(total), s + PLAN_AHEAD)) if apart(bearing(k - 3, k + 20), new) < apart(bearing(k - 3, k + 20), up)), since)
            plan.append((max(begin, plan[-1][0] + 1), new)); up = new
        since = None
    # The tiles of the turned maps. They keep the number they have with north up.
    turned, full_w, full_h = {}, cols * TILE, rows * TILE
    for j in range(n):
        s = j * STEP; x, y = at(s)
        for k, (start, up) in enumerate(plan):
            if s < start - OVERLAP_M or k + 1 < len(plan) and s > plan[k + 1][0] + OVERLAP_M: continue
            px, py = (x - left) / MPP, (top - y) / MPP
            u, v, uc, vr = {0: (px, py, cols, rows), 90: (py, full_w - px, rows, cols), 180: (full_w - px, full_h - py, cols, rows), 270: (full_h - py, px, rows, cols)}[up]
            for r in range(max(0, int((v - AHEAD) // TILE)), min(vr - 1, int((v + BEHIND) // TILE)) + 1):
                for c in range(max(0, int((u - SIDE) // TILE)), min(uc - 1, int((u + SIDE) // TILE)) + 1):
                    row, col = {0: (r, c), 90: (c, cols - 1 - r), 180: (rows - 1 - r, cols - 1 - c), 270: (rows - 1 - c, r)}[up]
                    turned.setdefault(up, set()).add(row * cols + col)
    # MAPS: both (default), route or north.
    maps = os.environ.get("MAPS", "both")
    if maps == "north": plan, turned = [], {}
    if maps == "route": have = set()
    have |= turned.pop(0, set())
    q = lambda t: json.dumps(t, ensure_ascii=False)
    lua = ["-- Generated by route.py from a GPX and OpenStreetMap (c) OpenStreetMap contributors.", "return {",
        "  name = %s," % q(name or "Hike"),
        "  lat0 = %.6f, lon0 = %.6f, kx = %.3f, ky = %d," % (lat0, lon0, kx, ky),
        "  left = %.1f, top = %.1f, mpp = %s, tile = %d, cols = %d, rows = %d, total = %d," % (left, top, MPP, TILE, cols, rows, round(total)),
        "  tiles = { %s }," % ", ".join("[%d] = true" % t for t in sorted(have)),
        "  north = %s, plan = { %s }," % ("false" if maps == "route" else "true", ", ".join("{%d,%d}" % p for p in plan)),
        "  turned = { %s }," % ", ".join("[%d] = { %s }" % (a, ", ".join("[%d] = true" % t for t in sorted(turned[a]))) for a in sorted(turned)),
        "  pts = { %s }," % ",".join("{%.1f,%.1f,%d}" % (P[i][0], P[i][1], round(cum[i])) for i in keep),
        "  sections = { %s }," % ", ".join('{ colour = "%s", from = %d, to = %d }' % tuple(r) for r in runs),
        "  turns = { %s }," % ", ".join("{ at = %d, action = %d }" % (s, action(a)) for s, a in merged),
        "  points = { %s }," % ", ".join("{ at = %d, kind = %s%s }" % (s, q(k), ", name = " + q(t) if t else "") for s, k, t, _ in points)]
    # Heights that hardly change give no climb view, only a note with their range.
    if not heights and all(h is not None for h in H): lua.append("  flat = %d," % int(max(H) - min(H) + 0.5))
    if heights: lua.append("  heights = { %s }," % ",".join("{%d,%s,%d,%d}" % h for h in heights))
    # Whole route in one picture.
    x0, x1, y0, y1 = min(p[0] for p in P), max(p[0] for p in P), min(p[1] for p in P), max(p[1] for p in P)
    over = max((x1 - x0) / (OVER_W - 2 * OVER_PAD), (y1 - y0) / (OVER_H - 2 * OVER_PAD), 0.5)
    oleft, otop = (x0 + x1) / 2 - over * OVER_W / 2, (y0 + y1) / 2 + over * OVER_H / 2
    lua.append("  over = { left = %.1f, top = %.1f, mpp = %.3f }," % (oleft, otop, over))
    open(os.path.join(out, "trailmap.lua"), "w").write("\n".join(lua + ["}", ""]))

    LOOK = {
        "dark": dict(ink="#FFFFFF", bg="#000000", road="#5A6272", big="#6B7280", path="#8A7A55", water="#1E4E79", case="#000000", dot="#FFFFFF",
            trail=dict(red="#FF3B30", blue="#3B82F6", green="#22C55E", yellow="#FFD500", black="#9CA3AF", none="#22D3EE")),
        "light": dict(ink="#15181D", bg="#F6F4EE", road="#A9B0BC", big="#8E96A4", path="#C79A5B", water="#8DBBE0", case="#15181D", dot="#FFFFFF",
            trail=dict(red="#E02418", blue="#1D5FD6", green="#15913F", yellow="#FFC800", black="#4A4F59", none="#0A8CAB"))}
    W, HH = cols * TILE, rows * TILE
    X = lambda p: ((p[0] - left) / MPP, (top - p[1]) / MPP)
    def line(ps, colour, width): return '<polyline points="%s" fill="none" stroke="%s" stroke-width="%s" stroke-linecap="round" stroke-linejoin="round"/>' % (" ".join("%.1f,%.1f" % X(p) for p in ps), colour, width)
    def part(a, b): return [at(a)] + [P[i] for i in range(len(P)) if a < cum[i] < b] + [at(min(b, total))]
    PATHS = ("path", "footway", "track", "steps", "bridleway", "cycleway")
    BIG = ("motorway", "trunk", "primary", "secondary", "tertiary")
    for look, c in LOOK.items():
        s = ['<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d"><rect width="100%%" height="100%%" fill="%s"/>' % (W, HH, c["bg"])]
        s += [line([xy(*p) for p in w], c["water"], 3.5) for w in near["water"]]
        for w in near["ways"]:
            if w["highway"] and w["highway"] not in ("service", "proposed", "construction"):
                s.append(line(w["p"], c["path"] if w["highway"] in PATHS else c["big"] if w["highway"] in BIG else c["road"], 3.5 if w["highway"] in PATHS else 7 if w["highway"] in BIG else 5))
        s.append(line(P, c["case"], 15 if look == "dark" else 13))   # a dark edge keeps yellow strong; white made it pale
        # The black trail is grey on a dark map; a white edge tells it from a road.
        for k, a, b in runs:
            edge = k == "black" and look == "dark"
            s += [line(part(a, b), "#FFFFFF" if edge else c["case"], 13), line(part(a, b), c["trail"][k], 8.5 if edge else 9.5)]
        for e in (0, total):
            x, y = X(at(e)); s.append('<circle cx="%.1f" cy="%.1f" r="8" fill="%s"/><circle cx="%.1f" cy="%.1f" r="4.5" fill="%s"/>' % (x, y, c["case"], x, y, c["dot"]))
        open(os.path.join(out, "map_%s.svg" % look), "w").write("".join(s) + "</svg>")
        X = lambda p: ((p[0] - oleft) / over, (otop - p[1]) / over)
        s = ['<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d"><rect width="100%%" height="100%%" fill="%s"/>' % (OVER_W, OVER_H, c["bg"])]
        s += [line([xy(*p) for p in w], c["water"], 1.2) for w in near["water"]]
        s += [line(w["p"], c["road"], 2) for w in near["ways"] if w["highway"] in BIG]
        for k, a, b in runs: s += [line(part(a, b), c["case"], 9), line(part(a, b), c["trail"][k], 5.5)]
        for q in points:
            x, y = X(at(q[0])); s.append('<circle cx="%.1f" cy="%.1f" r="5" fill="%s"/><circle cx="%.1f" cy="%.1f" r="3" fill="%s"/>' % (x, y, c["case"], x, y, c["dot"]))
        x, y = X(P[0]); s.append('<circle cx="%.1f" cy="%.1f" r="8" fill="%s"/><circle cx="%.1f" cy="%.1f" r="5" fill="#22C55E"/>' % (x, y, c["dot"], x, y))
        x, y = X(P[-1]); f = c["ink"]; s.append('<path d="M %.1f,%.1f v -22 l 15,6 l -15,6" fill="%s" stroke="%s" stroke-width="2.5" stroke-linejoin="round"/>' % (x, y, f, f))
        open(os.path.join(out, "over_%s.svg" % look), "w").write("".join(s) + "</svg>")
        X = lambda p: ((p[0] - left) / MPP, (top - p[1]) / MPP)
    print("name", name, "| km %.2f | tiles %d of %d (%d x %d) | points kept %d of %d" % (total / 1000, len(have), cols * rows, cols, rows, len(keep), len(P)))
    print("map", maps, "| plan", plan, "| turned tiles", {a: len(t) for a, t in turned.items()})
    print("sections", runs); print("turns", [(s, round(a), action(a)) for s, a in merged]); print("points", points)
    if heights: print("height", min(h[1] for h in heights), max(h[1] for h in heights), "up", heights[-1][2], "down", heights[-1][3])

main(*sys.argv[1:4])
