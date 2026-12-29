"""Every bridge of the game against the real one: where it stands, how long and wide it is, what it is made of, how the canal
under it runs in the game. Writes survey.json, which place.py turns into bridges.txt.
  sources: OpenStreetMap (outlines, steps; (c) OpenStreetMap contributors, ODbL), Wikidata (span, width, height, material; CC0)
  python3 survey.py OSM_DIR WIKIDATA.csv DUMP_DIR BRIDGES.txt OUT.json       (DUMP_DIR: baker.CanalDumpKt)"""
import sys, glob, math, json, csv, collections
import xml.etree.ElementTree as ET
import numpy as np
osm, wd, dump, btxt, out = sys.argv[1:6]
LAT0, LON0 = 45.43397, 12.33901; p = math.radians(LAT0)
MLAT = 111132.954 - 559.822 * math.cos(2 * p) + 1.175 * math.cos(4 * p); MLON = 111412.84 * math.cos(p) - 93.5 * math.cos(3 * p) + 0.118 * math.cos(5 * p)
gx, gy, C, NX, NY = [float(v) for v in open(dump + '/grid.txt').read().split()]; NX = int(NX); NY = int(NY)
def bits(n): return np.unpackbits(np.fromfile(dump + '/' + n, np.uint8), bitorder='little').reshape(NY, NX)
LAND = bits('land.bits'); HOUSE = bits('house.bits')
def at(m, x, y):
    i = int((x - gx) / C); j = int((y - gy) / C); return bool(m[j, i]) if 0 <= i < NX and 0 <= j < NY else False

N = {}; W = {}
for f in glob.glob(osm + '/*.osm'):
    r = ET.parse(f).getroot()
    for n in r.iter('node'): N[n.get('id')] = ((float(n.get('lon')) - LON0) * MLON, (float(n.get('lat')) - LAT0) * MLAT)
    for w in r.iter('way'):
        t = {q.get('k'): q.get('v') for q in w.findall('tag')}
        if t.get('bridge') not in (None, 'no') or t.get('man_made') == 'bridge': W[w.get('id')] = ([x.get('ref') for x in w.findall('nd')], t)
def inside(q, x, y):
    r = False; j = len(q) - 1
    for i in range(len(q)):
        if (q[i][1] > y) != (q[j][1] > y) and x < (q[j][0] - q[i][0]) * (y - q[i][1]) / (q[j][1] - q[i][1]) + q[i][0]: r = not r
        j = i
    return r
def edge(q, x, y):
    b = 1e9
    for (ax, ay), (bx, by) in zip(q, q[1:] + q[:1]):
        l = (bx - ax) ** 2 + (by - ay) ** 2; t = 0 if l < 1e-9 else min(1, max(0, ((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / l)); b = min(b, math.hypot(ax + (bx - ax) * t - x, ay + (by - ay) * t - y))
    return b
polys = []; ways = []
for i, (nd, t) in W.items():
    q = [N[k] for k in nd if k in N]
    if len(q) < 2: continue
    if t.get('man_made') == 'bridge': polys.append((i, q[:-1] if q[0] == q[-1] else q, t))
    elif t.get('highway'): ways.append((i, q, t))
real = {}
for r in csv.DictReader(open(wd)):
    c = r['c'][6:-1].split(); d = real.setdefault(r['b'], dict(n=r['bLabel'], x=(float(c[0]) - LON0) * MLON, y=(float(c[1]) - LAT0) * MLAT, l=r['len'], w=r['wid'], h=r['hei'], m=[], cat=r['cat']))
    if r['matLabel'] and r['matLabel'] not in d['m']: d['m'].append(r['matLabel'])
def num(v):
    try: return float(v)
    except ValueError: return None

SPECIAL = ('accademia', 'scalzi', 'guglie', 'costituzione', 'bowstring', 'ribbon')
rows = []
def survey(li, name, x, y, rot, L0, W0):
    c, s = math.cos(rot), math.sin(rot)
    best = None
    for pid, q, t in polys:
        if abs(q[0][0] - x) > 90 or abs(q[0][1] - y) > 90: continue
        d = 0 if inside(q, x, y) else edge(q, x, y)
        if d < 5 and (best is None or d < best[0]): best = (d, pid, q, t)
    q = best[2] if best else None; ww = []
    for wid, wq, t in ways:
        mx = sum(a[0] for a in wq) / len(wq); my = sum(a[1] for a in wq) / len(wq)
        if (q and (inside(q, mx, my) or edge(q, mx, my) < 1.2)) or (not q and min(math.hypot(a[0] - x, a[1] - y) for a in wq + [(mx, my)]) < max(4, L0 * .55)): ww.append((wid, wq, t))
    # the way across: the pieces of path running as the bridge was placed
    dx = dy = 0.0
    for wid, wq, t in ww:
        for a, b in zip(wq, wq[1:]):
            ex, ey = b[0] - a[0], b[1] - a[1]
            if ex * c + ey * s < 0: ex, ey = -ex, -ey
            if ex * c + ey * s > 0.8 * math.hypot(ex, ey): dx += ex; dy += ey
    if math.hypot(dx, dy) > 1: rot = math.atan2(dy, dx); c, s = math.cos(rot), math.sin(rot)
    # a bridge wider than long is easily taken the wrong way round: it crosses its canal where that is narrow
    def span(px, py, a):
        r = 0
        for g in (-1, 1):
            d = 0.25
            while d < 30 and not at(LAND, px + math.cos(a) * d * g, py + math.sin(a) * d * g): d += 0.25
            r += d
        return r
    cx, cy = (sum(k[0] for k in q) / len(q), sum(k[1] for k in q) / len(q)) if q else (x, y)
    if not at(LAND, cx, cy):
        along = span(cx, cy, rot); nar = min((span(cx, cy, k * math.pi / 36), k * math.pi / 36) for k in range(36))
        if along > 1.6 * nar[0] and along - nar[0] > 3.5:
            rot = nar[1]; c, s = math.cos(rot), math.sin(rot)
    uv = lambda px, py: ((px - x) * c + (py - y) * s, -(px - x) * s + (py - y) * c)
    a0 = a1 = None; wq_ = None; name_ = None
    if q:
        u = [uv(*k) for k in q]; a0 = min(k[0] for k in u); a1 = max(k[0] for k in u); v0 = min(k[1] for k in u); v1 = max(k[1] for k in u)
        area = abs(sum(u[i][0] * u[(i + 1) % len(u)][1] - u[(i + 1) % len(u)][0] * u[i][1] for i in range(len(u)))) / 2; wq_ = min(v1 - v0, area / max(1, a1 - a0) * 1.04); vm = (v0 + v1) / 2
        name_ = best[3].get('name')
    on = [k for wid, wq, t in ww for k in wq]
    if on:
        u = [uv(*k) for k in on if abs(uv(*k)[1]) < 6]
        if u and a0 is None: a0 = min(k[0] for k in u); a1 = max(k[0] for k in u)
        if u and a0 is None or not q: vm = sum(k[1] for k in u) / len(u) if u else 0
    road = sum(t['highway'] in ('tertiary', 'secondary', 'primary', 'unclassified', 'residential', 'service', 'living_street') for _, _, t in ww) * 2 >= max(1, len(ww))
    # an outline that turns corners (a bridge with stairs round the houses): only its part over the water is the bridge, straight across
    odd = False
    if q:
        A = abs(sum(q[i][0] * q[(i + 1) % len(q)][1] - q[(i + 1) % len(q)][0] * q[i][1] for i in range(len(q)))) / 2; u = [uv(*k) for k in q]; full = (max(k[0] for k in u) - min(k[0] for k in u)) * (max(k[1] for k in u) - min(k[1] for k in u))
        if A / max(1, full) < .63 and not road:
            xs = np.arange(min(k[0] for k in q), max(k[0] for k in q), .25); ys = np.arange(min(k[1] for k in q), max(k[1] for k in q), .25); m = [(px, py) for px in xs for py in ys if inside(q, px, py) and not at(LAND, px, py)]
            if len(m) > 40:
                ox, oy = np.mean(m, 0)
                if at(LAND, ox, oy): ox, oy = min(m, key=lambda k: math.hypot(k[0] - ox, k[1] - oy))
                n = min((span(ox, oy, k * math.pi / 36), k * math.pi / 36) for k in range(36)); odd = True; x, y = float(ox), float(oy); rot = n[1]
                if math.cos(rot) * c + math.sin(rot) * s < 0: rot += math.pi
                c, s = math.cos(rot), math.sin(rot); a0, a1, vm = -n[0] / 2 - 2.0, n[0] / 2 + 2.0, 0; wq_ = min(9, max(1.6, len(m) / 16 / max(2, n[0])))
    names = collections.Counter(t.get('name') for _, _, t in ww if t.get('name')); name_ = name_ or (names.most_common(1)[0][0] if names else None)
    if a0 is None: a0, a1, vm = -L0 / 2, L0 / 2, 0
    if abs(vm) > 3.5: vm = 0
    # onto its axis
    mu = (a0 + a1) / 2; x, y = x + mu * c - vm * s, y + mu * s + vm * c; half = (a1 - a0) / 2
    r = None
    for d in real.values():
        e = math.hypot(d['x'] - x, d['y'] - y)
        if e < 14 and (r is None or e < r[0]): r = (e, d)
    r = r[1] if r else None
    w = (r and num(r['w'])) or None
    if w and wq_ and not 0.6 < w / wq_ < 1.6: w = None
    tw = [num(t.get('width', '')) for _, _, t in ww]; tw = [k for k in tw if k]
    width = wq_ or w or (max(tw) if tw else W0); width = max(1.3, min(width, 14))
    def P(u, v): return x + u * c - v * s, y + u * s + v * c
    def wet(v):
        """the water across the axis at v, nearest the middle"""
        us = np.arange(-half - 9, half + 9.01, 0.25); m = [not at(LAND, *P(u, v)) for u in us]
        runs = []; i = 0
        while i < len(us):
            if m[i]:
                j = i
                while j + 1 < len(us) and m[j + 1]: j += 1
                runs.append((us[i] - .12, us[j] + .12)); i = j
            i += 1
        runs = [k for k in runs if k[1] - k[0] > 0.9]
        if not runs: return None
        return min(runs, key=lambda k: (max(0, k[0], -k[1]), -(k[1] - k[0])))
    hw = width / 2 - 0.05; e = [wet(v) for v in (-hw, 0, hw)]
    rec = dict(road=road, odd=odd, line=li, mesh=name, x=x, y=y, rot=math.degrees(rot), W=width, real=[a0 - mu, a1 - mu], name=name_, osm=bool(best), steps=sum(int(t['step_count']) for _, _, t in ww if t.get('step_count', '').isdigit()),
               surface=[t.get('surface') for _, _, t in ww if t.get('surface')], struct=best[3].get('bridge:structure') if best else None, wd=None if not r else dict(n=r['n'], l=num(r['l']), w=num(r['w']), h=num(r['h']), m=r['m'], cat=r['cat']), nways=len(ww))
    if all(e):
        k0 = (e[2][0] - e[0][0]) / (2 * hw); k1 = (e[2][1] - e[0][1]) / (2 * hw); rec.update(water=[e[1][0], e[1][1]], banks=[k0, k1], wet=[list(k) for k in e])
    elif e[1]: rec.update(water=list(e[1]), banks=[0, 0], wet=[list(k) if k else None for k in e])
    else: rec.update(water=None)
    # houses beside its ends
    def house(u, v): return at(HOUSE, *P(u, v))
    rec['house'] = [next((abs(u) for u in np.arange(0, 1.6 * half + 4, 0.25) if sum(house(g * u, v) for v in (-hw * .5, 0, hw * .5)) >= 2), None) for g in (-1, 1)]
    return rec
if __name__ == '__main__':
    for li, l in enumerate(open(btxt)):
        k = l.split()
        if not k or k[0].startswith('#'): continue
        n = k[0][7:]
        if any(n.startswith(q) for q in SPECIAL) or n.startswith('timber'): continue
        x, y, rot, sx, sy = map(float, k[1:6]); T = {'balustrade': (9, 3.3), 'balustrade_l': (19, 3.8), 'brick': (7, 2.8), 'brick_l': (16, 3.5), 'brick_m': (11, 3.1), 'castiron': (14, 3.4), 'irongate': (12, 3.7), 'irongate_l': (23, 4.2), 'noparapet': (8, 3), 'stucco': (6, 2.5), 'stucco_m': (10, 2.9), 'stucco_s': (4.2, 2.2)}
        if n not in T: print('?', l.strip()); continue
        rows.append(survey(li, n, x, y, math.radians(rot), T[n][0] * sx, T[n][1] * sy))
    # the real bridges over the game's water that nothing stands on
    miss = []
    for pid, q, t in polys:
        cx = sum(a[0] for a in q) / len(q); cy = sum(a[1] for a in q) / len(q)
        miss.append(dict(id=pid, name=t.get('name'), x=cx, y=cy, struct=t.get('bridge:structure'), q=[[round(a[0], 1), round(a[1], 1)] for a in q]))
    json.dump(dict(rows=rows, polys=miss), open(out, 'w'))
