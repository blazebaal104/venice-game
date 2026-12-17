#!/usr/bin/env python3
"""Bake the bundled OpenStreetMap vector-map extract (core/OsmMapData.kt) for the minimap.

The minimap/full-screen map is vector geometry drawn at any zoom (ui/MapLayer), not a fixed
picture. Its detail layer is this extract: every road/calle, railway, landuse/park/water area
and building in Venice from OpenStreetMap (ODbL, (c) OpenStreetMap contributors), packed into
the APK, aligned to game world metres with the converter's equirectangular projection
(origin lat0/lon0 in venice.map), so player/route/vaporetti overlays line up with the world.
Offline and free; attribution "© OpenStreetMap contributors" is drawn on the map and in credits.

Reproduce the input (Overpass, one query per category to stay under server limits):
  bbox = 45.405,12.295,45.465,12.385   (historic centre, west, Giudecca, Murano, Lido north)
  way["highway"](bbox);            -> osm_highway.json
  way["railway"](bbox);            -> osm_railway.json
  way["building"](bbox);           -> osm_building.json
  (way["landuse"](bbox); way["leisure"~"park|garden|pitch|playground|marina"](bbox);
   way["natural"~"water|wood|scrub|grassland|sand|beach"](bbox);
   way["amenity"="parking"](bbox); way["man_made"~"pier|bridge"](bbox);); -> osm_areas.json
  way["waterway"~"canal|river|dock"](bbox); -> osm_waterway.json
  each: [out:json][timeout:120];<query>out geom;
Ways crossing the bbox come back whole (Ponte della Liberta to the mainland included).

Usage: make_osm_map_extract.py <dir-with-osm_*.json> <venice.map> [out.kt]
venice.map is used to drop OSM buildings that duplicate a game building footprint (the game
footprints are world-true and already rendered; OSM extras fill the gaps, e.g. new sheds).
West road/rail/tram/people-mover segments are flagged westOwned: ui/MapLayer draws those from
WestData instead, with the 3D world's suppressions/markings, so nothing is drawn twice.
"""
import json, math, os, struct, sys, zlib

LAT0, LON0 = 45.43397, 12.33901
_phi = math.radians(LAT0)
MLAT = 111132.954 - 559.822 * math.cos(2 * _phi) + 1.175 * math.cos(4 * _phi)
MLON = 111412.84 * math.cos(_phi) - 93.5 * math.cos(3 * _phi) + 0.118 * math.cos(5 * _phi)
def proj(lat, lon): return ((lon - LON0) * MLON, (lat - LAT0) * MLAT)

# west zones mirrored from core/WestOverlay.kt (keep in sync)
ZONE_A = [(-2900,-180),(-1820,-180),(-1820,1350),(-2900,1350)]
ZONE_B = [(-2050,230),(-1620,230),(-1560,430),(-1500,590),(-1390,720),(-1310,960),(-1280,1400),(-2050,1400)]
def in_poly(poly, x, y):
    inside = False; j = len(poly) - 1
    for i in range(len(poly)):
        xi, yi = poly[i]; xj, yj = poly[j]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi: inside = not inside
        j = i
    return inside
def in_west(x, y):
    if in_poly(ZONE_A, x, y) or in_poly(ZONE_B, x, y): return True
    ax, ay, bx, by = -1860, 1145, -4300, 3180   # Liberta causeway corridor
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((x-ax)*dx + (y-ay)*dy) / (dx*dx + dy*dy)))
    return math.hypot(x-(ax+dx*t), y-(ay+dy*t)) < 95

def simplify(pts, eps):
    if len(pts) < 3: return pts
    keep = [False]*len(pts); keep[0] = keep[-1] = True
    stack = [(0, len(pts)-1)]
    while stack:
        a, b = stack.pop()
        ax, ay = pts[a]; bx, by = pts[b]
        dx, dy = bx-ax, by-ay; L = math.hypot(dx, dy) or 1e-9
        worst, wi = eps, -1
        for i in range(a+1, b):
            d = abs((pts[i][0]-ax)*dy - (pts[i][1]-ay)*dx) / L
            if d > worst: worst, wi = d, i
        if wi > 0: keep[wi] = True; stack += [(a, wi), (wi, b)]
    return [p for p, k in zip(pts, keep) if k]

ALPH = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
def enc_ints(vals):
    out = []
    for v in vals:
        z = (v << 1) if v >= 0 else ((-v << 1) - 1)
        while True:
            c = z & 31; z >>= 5
            out.append(ALPH[c | (32 if z else 0)])
            if not z: break
    return "".join(out)
def enc_geom(records):
    vals = [len(records)]
    for kind, w, pts in records:
        vals += [kind, w, len(pts)]
        px = py = 0
        for i, (x, y) in enumerate(pts):
            ix, iy = round(x*10), round(y*10)
            if i == 0: vals += [ix, iy]
            else: vals += [ix-px, iy-py]
            px, py = ix, iy
    return enc_ints(vals)

# line kinds (core/OsmMap): 0 road, 1 rail, 2 tram, 3 path, 4 steps, 5 waterway; +8 = westOwned
ROAD_W = {"motorway":11,"motorway_link":7,"trunk":11,"trunk_link":7,"primary":9,"primary_link":7,
          "secondary":8,"secondary_link":6,"tertiary":7,"tertiary_link":6,"unclassified":6,
          "residential":6,"service":4.5,"living_street":5,"road":6,"busway":7,"construction":5}
PATH_W = {"pedestrian":3.0,"footway":2.0,"path":2.0,"cycleway":2.5,"track":3.0,"corridor":2.0,"bridleway":2.0}
# area kinds: 0 green, 1 pitch, 2 industrial/concrete, 3 railway ballast, 4 parking, 5 water,
#             6 sand, 7 built-up tint, 8 pier/platform concrete, 9 brownfield/construction
def area_kind(t):
    lu, le, na = t.get("landuse"), t.get("leisure"), t.get("natural")
    if t.get("amenity") == "parking": return 4
    if t.get("man_made") in ("pier", "bridge"): return 8
    if lu == "railway": return 3
    if lu in ("industrial", "commercial", "port", "retail"): return 2
    if lu in ("residential",): return 7
    if lu in ("brownfield", "construction"): return 9
    if lu in ("grass", "meadow", "forest", "village_green", "recreation_ground", "farmland",
              "vineyard", "orchard", "allotments", "cemetery", "greenfield"): return 0
    if le in ("park", "garden", "playground"): return 0
    if le == "pitch": return 1
    if le == "marina": return 5
    if na == "water": return 5
    if na in ("wood", "scrub", "grassland"): return 0
    if na in ("sand", "beach"): return 6
    return None
# roof colour indices (core/OsmMap.ROOFS)
def roof_idx(t, cx, cy):
    b = t.get("building", "")
    if b in ("church", "chapel", "cathedral", "mosque", "synagogue", "temple"): return 8
    if b in ("industrial", "warehouse", "hangar", "shed", "garage", "garages", "roof"): return 9
    if b in ("train_station", "transportation", "terminal"): return 10
    if b in ("school", "university", "hospital", "government", "public", "civic"): return 11
    if b in ("hotel", "retail", "commercial", "office"): return 12
    h = hash((round(cx), round(cy))) & 0xffffffff
    return h % 8

def load_game_buildings(path):
    """building outer rings (world metres) from venice.map, bucketed for dedupe"""
    d = open(path, "rb").read()
    magic, ver, lat0, lon0, minx, miny, tx, ty, tile, n = struct.unpack(">iid d f f i i i i".replace(" ", ""), d[:48])
    off = 48; dirs = {}
    for _ in range(n):
        a, b, o, l = struct.unpack(">iiii", d[off:off+16]); off += 16; dirs[(a, b)] = (o, l)
    blob = d[off:]
    rings = []
    for (a, b), (o, l) in dirs.items():
        raw = zlib.decompress(blob[o:o+l]); i = 0
        def i32():
            nonlocal i; v = struct.unpack(">i", raw[i:i+4])[0]; i += 4; return v
        def i16():
            nonlocal i; v = struct.unpack(">h", raw[i:i+2])[0]; i += 2; return v
        ox, oy = minx + a*256, miny + b*256
        mask = i32()
        if mask > 0: i += mask*mask*3
        for _ in range(i32()):
            m = i32(); i += m*2*4
        for _ in range(i32()):
            i += 1; i += 4; i += 4
            nr = i16(); sizes = [i16() for _ in range(nr)]
            xy = struct.unpack(">%df" % (sum(sizes)*2), raw[i:i+sum(sizes)*8]); i += sum(sizes)*8
            nt = i32(); i += nt*2
            if sizes and sizes[0] >= 3:
                rings.append([(xy[k*2]+ox, xy[k*2+1]+oy) for k in range(sizes[0])])
        # rest of tile not needed
    buckets = {}
    for r in rings:
        cx = sum(p[0] for p in r)/len(r); cy = sum(p[1] for p in r)/len(r)
        buckets.setdefault((int(cx//60), int(cy//60)), []).append((cx, cy, r))
    return buckets

def duplicates_game(buckets, cx, cy, ring):
    for gx in range(int(cx//60)-1, int(cx//60)+2):
        for gy in range(int(cy//60)-1, int(cy//60)+2):
            for (bx, by, br) in buckets.get((gx, gy), []):
                if abs(bx-cx) > 90 or abs(by-cy) > 90: continue
                if in_poly(br, cx, cy) or in_poly(ring, bx, by): return True
    return False

def main():
    src = sys.argv[1]; vmap = sys.argv[2]
    out = sys.argv[3] if len(sys.argv) > 3 else "OsmMapData.kt"
    def elements(name):
        p = os.path.join(src, name)
        return json.load(open(p))["elements"] if os.path.exists(p) else []
    lines, areas, buildings = [], [], []
    # ---- highways + railways + waterways (split at the west boundary for westOwned flagging)
    def add_line(kind, width_m, pts, west_ownable=True):
        if len(pts) < 2: return
        pts = simplify(pts, 0.4)
        if len(pts) < 2: return
        if not west_ownable:
            lines.append((kind, round(width_m*10), pts)); return
        run = [pts[0]]; run_west = None
        for a, b in zip(pts, pts[1:]):
            w = in_west((a[0]+b[0])/2, (a[1]+b[1])/2)
            if run_west is None: run_west = w
            if w != run_west:
                if len(run) >= 2: lines.append((kind + (8 if run_west else 0), round(width_m*10), run))
                run = [a]; run_west = w
            run.append(b)
        if len(run) >= 2: lines.append((kind + (8 if run_west else 0), round(width_m*10), run))
    for e in elements("osm_highway.json"):
        t = e.get("tags", {}); g = e.get("geometry", [])
        if len(g) < 2 or t.get("tunnel") in ("yes", "building_passage") or t.get("indoor") == "yes": continue
        hw = t.get("highway")
        if hw in ("proposed", "abandoned", "raceway", "escape", "bus_stop", "elevator"): continue
        pts = [proj(p["lat"], p["lon"]) for p in g]
        closed = len(pts) > 3 and math.hypot(pts[0][0]-pts[-1][0], pts[0][1]-pts[-1][1]) < 0.5
        if closed and hw in ("pedestrian", "service", "unclassified", "residential"):
            areas.append((2 if hw != "pedestrian" else 8, 0, simplify(pts[:-1], 0.8))); continue
        if hw in ROAD_W:
            w = ROAD_W[hw]
            if t.get("lanes", "").isdigit(): w = max(w, int(t["lanes"])*3.4 + 1.0)
            try: w = min(24.0, float(t["width"]))
            except Exception: pass
            add_line(0, w, pts)
        elif hw == "steps":
            add_line(4, 2.0, pts, west_ownable=False)
        elif hw in PATH_W:
            add_line(3, PATH_W[hw], pts)
    for e in elements("osm_railway.json"):
        t = e.get("tags", {}); g = e.get("geometry", [])
        if len(g) < 2 or t.get("tunnel") == "yes": continue
        rw = t.get("railway")
        if rw not in ("rail", "tram", "light_rail", "funicular", "narrow_gauge"): continue
        if t.get("service") in ("yard", "siding", "spur") and rw == "rail":
            pass  # yard tracks are exactly what Ferrovia was missing: keep them
        pts = [proj(p["lat"], p["lon"]) for p in g]
        add_line(1 if rw in ("rail", "narrow_gauge") else 2, 4.6 if rw == "rail" else 3.4, pts)
    for e in elements("osm_waterway.json"):
        t = e.get("tags", {}); g = e.get("geometry", [])
        if len(g) < 2 or t.get("tunnel") == "yes": continue
        pts = [proj(p["lat"], p["lon"]) for p in g]
        closed = len(pts) > 3 and math.hypot(pts[0][0]-pts[-1][0], pts[0][1]-pts[-1][1]) < 0.5
        if closed:
            areas.append((5, 0, simplify(pts[:-1], 0.8)))
        else:
            try: w = float(t.get("width", 8))
            except Exception: w = 8.0
            add_line(5, min(60.0, w), pts, west_ownable=False)
    # ---- areas
    for e in elements("osm_areas.json"):
        t = e.get("tags", {}); g = e.get("geometry", [])
        if len(g) < 4: continue
        pts = [proj(p["lat"], p["lon"]) for p in g]
        if math.hypot(pts[0][0]-pts[-1][0], pts[0][1]-pts[-1][1]) > 0.5: continue
        kind = area_kind(t)
        if kind is None: continue
        ring = simplify(pts[:-1], 0.8)
        if len(ring) >= 3: areas.append((kind, 0, ring))
    # ---- buildings (extras only: game footprints already render world-true)
    buckets = load_game_buildings(vmap)
    kept = dropped = 0
    for e in elements("osm_building.json"):
        t = e.get("tags", {}); g = e.get("geometry", [])
        if len(g) < 4 or t.get("building") == "roof": continue
        pts = [proj(p["lat"], p["lon"]) for p in g]
        if math.hypot(pts[0][0]-pts[-1][0], pts[0][1]-pts[-1][1]) > 0.5: continue
        ring = pts[:-1]
        area = abs(sum(ring[i][0]*ring[(i+1) % len(ring)][1] - ring[(i+1) % len(ring)][0]*ring[i][1]
                       for i in range(len(ring))))/2
        if area < 15: continue
        cx = sum(p[0] for p in ring)/len(ring); cy = sum(p[1] for p in ring)/len(ring)
        # hero footprints replace these (station / garage drawn from MapVector)
        if math.hypot(cx+1418, cy-790) < 110 or math.hypot(cx+2239, cy-952) < 95:
            dropped += 1; continue
        if duplicates_game(buckets, cx, cy, ring):
            dropped += 1; continue
        ring = simplify(ring, 0.5)
        if len(ring) >= 3:
            buildings.append((roof_idx(t, cx, cy), 0, ring)); kept += 1
    def chunks(s, n=110):
        return "\n".join('        "%s" +' % s[i:i+n] for i in range(0, len(s), n))[:-2]
    kt = f"""// GENERATED by tools/west/make_osm_map_extract.py from OpenStreetMap (ODbL, (c) OpenStreetMap contributors).
// Do not edit by hand. Bundled Venice extract for the vector minimap: roads/calli, railways,
// landuse/park/water areas, extra buildings. Packed records, decoded by core/OsmMap: zigzag
// varints, 5 bits per char, coordinates in decimetres east/north of the map origin, delta-coded.
// Record: kind, widthDm, nPts, x0, y0, dx, dy...  Line kind +8 = west-owned (drawn from WestData).
package com.blazebaal.venice.core

object OsmMapData {{
    val LINES: String =
{chunks(enc_geom(lines))}
    val AREAS: String =
{chunks(enc_geom(areas))}
    val BUILDINGS: String =
{chunks(enc_geom(buildings))}
}}
"""
    open(out, "w").write(kt)
    print(f"lines {len(lines)} ({sum(len(p) for _,_,p in lines)} pts) areas {len(areas)} "
          f"({sum(len(p) for _,_,p in areas)} pts) extra buildings {kept} (dropped dup/hero {dropped}) "
          f"-> {out} {len(kt)} chars")

if __name__ == "__main__":
    main()
