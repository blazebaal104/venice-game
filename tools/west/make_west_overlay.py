#!/usr/bin/env python3
"""Bake the west-Venice overlay data (core/WestData.kt) from OpenStreetMap.

Why an overlay instead of regenerating venice.map: the converter
(tools/converter) needs venice_osm_tile*.json + veneto_edifici.geojson
(Regione Veneto) + a Copernicus block-height .tif + landmarks.txt, none of
which are in the repo. All are re-downloadable, but a full regen would move
every building/height in the shipped map and lose the landmark exclusion
zones. The west (Tronchetto / Piazzale Roma / Santa Croce port + rail) only
needs what the converter never read: highway / railway / parking / landuse
and building *types*. So those are baked here from OSM and applied at
runtime, gated to the west zones (core/WestOverlay.kt). The converter has
also been taught the new ground classes for a future regen.

Reproduce the input (Overpass, ODbL, (c) OpenStreetMap contributors):
  [out:json][timeout:60];
  (
   way["highway"](45.4325,12.2850,45.4470,12.3250);
   way["railway"](45.4325,12.2850,45.4470,12.3250);
   way["amenity"="parking"](45.4325,12.2850,45.4470,12.3250);
   way["landuse"~"industrial|railway|port|commercial"](45.4325,12.2850,45.4470,12.3250);
   way["building"](45.4325,12.3000,45.4470,12.3250);
  );
  out geom;
Ways crossing the bbox come back whole, which is how the Ponte della
Liberta causeway (to the map edge and beyond) is included.

Usage: make_west_overlay.py osm.json [out.kt]
Coordinates: metres east/north of the map origin (lat0/lon0 in venice.map),
same equirectangular projection as the converter / Places.project.
"""
import json, math, sys

LAT0, LON0 = 45.43397, 12.33901
_phi = math.radians(LAT0)
MLAT = 111132.954 - 559.822 * math.cos(2 * _phi) + 1.175 * math.cos(4 * _phi)
MLON = 111412.84 * math.cos(_phi) - 93.5 * math.cos(3 * _phi) + 0.118 * math.cos(5 * _phi)
def proj(lat, lon): return ((lon - LON0) * MLON, (lat - LAT0) * MLAT)

# zones mirrored from core/WestOverlay.kt (keep in sync)
ZONE_A = [(-2900,-180),(-1820,-180),(-1820,1350),(-2900,1350)]
ZONE_B = [(-2050,230),(-1620,230),(-1560,430),(-1500,590),(-1390,720),(-1310,960),(-1280,1400),(-2050,1400)]
def in_poly(poly, x, y):
    inside = False; j = len(poly) - 1
    for i in range(len(poly)):
        xi, yi = poly[i]; xj, yj = poly[j]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi: inside = not inside
        j = i
    return inside
def in_zone(x, y, margin=0):
    if in_poly(ZONE_A, x, y) or in_poly(ZONE_B, x, y): return True
    # Liberta causeway corridor
    ax, ay, bx, by = -1860, 1145, -4300, 3180
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((x-ax)*dx + (y-ay)*dy) / (dx*dx + dy*dy)))
    return math.hypot(x-(ax+dx*t), y-(ay+dy*t)) < 95 + margin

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
        z = (v << 1) if v >= 0 else ((-v << 1) - 1)   # zigzag
        while True:
            c = z & 31; z >>= 5
            out.append(ALPH[c | (32 if z else 0)])
            if not z: break
    return "".join(out)

def enc_geom(records):
    """records: (kind, width_dm, [(x,y)...]) -> packed string"""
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

ROAD_W = {"trunk":11.0,"trunk_link":7.0,"primary":9.0,"primary_link":7.0,"secondary":8.0,
          "tertiary":7.0,"unclassified":6.0,"residential":6.0,"service":5.5,"road":6.0,
          "busway":7.0,"living_street":5.0}
# line kinds: 0 road, 1 rail, 2 tram, 3 people mover, 4 path (concrete)
# poly kinds: 0 parking, 1 concrete (landuse/pier/platform), 2 ballast, 3 asphalt area
# special building kinds: 1 warehouse, 2 terminal, 3 slab, 4 parking deck, 5 station, 9 keep historic
SPECIAL = {"industrial":1,"warehouse":1,"terminal":2,"transportation":2,"government":3,"office":3,
           "university":3,"school":3,"hotel":3,"retail":3,"commercial":3,"train_station":5,
           "church":9,"chapel":9,"cathedral":9}

def main():
    src = sys.argv[1]; out = sys.argv[2] if len(sys.argv) > 2 else "WestData.kt"
    els = json.load(open(src))["elements"]
    lines, polys, specials = [], [], []
    for e in els:
        t = e.get("tags", {}); g = e.get("geometry", [])
        if len(g) < 2: continue
        pts = [proj(p["lat"], p["lon"]) for p in g]
        closed = len(pts) > 3 and math.hypot(pts[0][0]-pts[-1][0], pts[0][1]-pts[-1][1]) < 0.5
        if closed: pts = pts[:-1]
        cx = sum(p[0] for p in pts)/len(pts); cy = sum(p[1] for p in pts)/len(pts)
        hw, rw = t.get("highway"), t.get("railway")
        if t.get("building") or t.get("amenity") == "parking" and t.get("parking") == "multi-storey":
            if not (in_poly(ZONE_A, cx, cy) or in_poly(ZONE_B, cx, cy)): continue
            area = abs(sum(pts[i][0]*pts[(i+1)%len(pts)][1] - pts[(i+1)%len(pts)][0]*pts[i][1]
                           for i in range(len(pts))))/2
            if t.get("parking") == "multi-storey": kind = 4
            else: kind = SPECIAL.get(t.get("building"), 0)
            if kind and area > 60:
                r = max(14.0, min(95.0, math.sqrt(area/math.pi)*1.35))
                specials.append((kind, round(cx*10), round(cy*10), round(r*10)))
            continue
        if t.get("amenity") == "parking" and closed:
            if any(in_zone(x, y, 20) for x, y in pts):
                polys.append((0, 0, simplify(pts, 0.8)))
            continue
        if closed and (t.get("landuse") in ("industrial","commercial","port") or t.get("man_made") == "pier"
                       or rw == "platform" or t.get("public_transport") == "platform"):
            if any(in_zone(x, y, 20) for x, y in pts): polys.append((1, 0, simplify(pts, 0.8)))
            continue
        if closed and t.get("landuse") == "railway":
            if any(in_zone(x, y, 20) for x, y in pts): polys.append((2, 0, simplify(pts, 0.8)))
            continue
        if closed and hw in ("pedestrian","service","unclassified") :
            if any(in_zone(x, y, 10) for x, y in pts): polys.append((3 if hw != "pedestrian" else 1, 0, simplify(pts, 0.8)))
            continue
        if closed: continue
        if not any(in_zone(x, y, 30) for x, y in pts): continue
        if rw == "rail":
            lines.append((1, 46, simplify(pts, 0.35)))
        elif rw == "tram":
            lines.append((2, 34, simplify(pts, 0.35)))
        elif rw == "funicular":
            lines.append((3, 30, simplify(pts, 0.5)))
        elif hw in ROAD_W:
            w = ROAD_W[hw]
            lanes = t.get("lanes")
            if lanes and lanes.isdigit(): w = max(w, int(lanes)*3.4 + 1.0)
            if t.get("width"):
                try: w = float(t["width"])
                except ValueError: pass
            # service roads inside the historic streets of zone B's east edge are calli, not roads:
            # keep only where the segment itself is in the west zones (runtime gates per segment anyway)
            lines.append((0, round(w*10), simplify(pts, 0.35)))
        elif hw in ("pedestrian","footway","cycleway","path"):
            if in_poly(ZONE_A, cx, cy) or (in_poly(ZONE_B, cx, cy) and cx < -1600):
                w = 30 if hw == "pedestrian" else 22
                lines.append((4, w, simplify(pts, 0.6)))
    # hand additions (satellite): Piazzale Roma bus apron, Tronchetto coach park apron
    polys.append((3, 0, [(-1830,560),(-1560,600),(-1540,680),(-1700,700),(-1850,640)]))   # P.le Roma terminal apron
    polys.append((0, 0, [(-2760,600),(-2620,560),(-2580,640),(-2700,700)]))               # Tronchetto coach park
    def chunks(s, n=110):
        return "\n".join('        "%s" +' % s[i:i+n] for i in range(0, len(s), n))[:-2]
    sp = enc_ints([len(specials)] + [v for s in specials for v in s])
    kt = f"""// GENERATED by tools/west/make_west_overlay.py from OpenStreetMap (ODbL, (c) OpenStreetMap contributors).
// Do not edit by hand. Packed records, decoded by core/WestOverlay: zigzag varints, 5 bits per char,
// coordinates in decimetres east/north of the map origin, delta-coded per record.
// LINES/POLYS record: kind, widthDm, nPts, x0, y0, dx, dy...   SPECIALS record: kind, cx, cy, r.
package com.blazebaal.venice.core

object WestData {{
    val LINES: String =
{chunks(enc_geom(lines))}
    val POLYS: String =
{chunks(enc_geom(polys))}
    val SPECIALS: String =
{chunks(sp)}
}}
"""
    open(out, "w").write(kt)
    print(f"lines {len(lines)} ({sum(len(p) for _,_,p in lines)} pts) polys {len(polys)} "
          f"({sum(len(p) for _,_,p in polys)} pts) specials {len(specials)} -> {out} {len(kt)} chars")

if __name__ == "__main__":
    main()
