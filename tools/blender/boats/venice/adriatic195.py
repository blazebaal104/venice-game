"""Adriatic 19.5 - the sporty 5.90 m open that fills the lagoon rental pontoons (40 hp, no licence needed), 2.20 m beam.
Modelled from scratch by longitudinal lofting: eight control lines run the length of the boat (keel, two strakes, chine,
knuckle, two topside lines, gunwale), each a smooth Catmull-Rom curve through its own control points in profile and
plan; the skin is woven across them station by station. A high, sharp bow with a flare and knuckle, a two-tone hull
(ice-white over a steel-blue topside band with a silver arrow), the centre console with a wrap screen and a stainless
grab frame, a double helm seat, the bow sun pad, the U bench aft, a ladder on the transom.
  python3 adriatic195.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.90
XT, XB = -2.80, 3.10

def crs(pts, x):
    """Catmull-Rom through (x, v) control points, evaluated at x (clamped, no overshoot past neighbours)"""
    if x <= pts[0][0]: return pts[0][1]
    if x >= pts[-1][0]: return pts[-1][1]
    for i in range(len(pts) - 1):
        if pts[i][0] <= x <= pts[i + 1][0]: break
    p0 = pts[max(i - 1, 0)]; p1 = pts[i]; p2 = pts[i + 1]; p3 = pts[min(i + 2, len(pts) - 1)]
    t = (x - p1[0]) / (p2[0] - p1[0])
    v = 0.5 * ((2 * p1[1]) + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t * t + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t ** 3)
    return min(max(v, min(p1[1], p2[1])), max(p1[1], p2[1]))

# the eight longitudinal lines: (name, plan control points (x, y), profile control points (x, z))
LINES = [
    ('keel',    [(XT, 0.0), (XB, 0.0)],                                         [(XT, -0.30), (-0.5, -0.32), (1.2, -0.26), (2.3, -0.02), (2.85, 0.30), (XB, 0.62)]),
    ('strake1', [(XT, 0.30), (0.0, 0.30), (1.5, 0.24), (2.6, 0.10), (2.88, 0.048), (XB, 0.004)], [(XT, -0.21), (-0.5, -0.22), (1.2, -0.15), (2.3, 0.10), (2.85, 0.40), (XB, 0.66)]),
    ('strake2', [(XT, 0.60), (0.0, 0.62), (1.5, 0.50), (2.6, 0.20), (2.88, 0.096), (XB, 0.006)], [(XT, -0.10), (-0.5, -0.11), (1.2, -0.03), (2.3, 0.22), (2.85, 0.48), (XB, 0.70)]),
    ('chine',   [(XT, 0.86), (0.0, 0.90), (1.5, 0.76), (2.6, 0.32), (2.88, 0.154), (XB, 0.008)], [(XT, 0.02), (-0.5, 0.02), (1.2, 0.09), (2.3, 0.33), (2.85, 0.56), (XB, 0.74)]),
    ('knuckle', [(XT, 0.95), (0.0, 1.02), (1.5, 0.94), (2.6, 0.52), (2.88, 0.250), (XB, 0.010)], [(XT, 0.30), (-0.5, 0.32), (1.2, 0.40), (2.3, 0.56), (2.85, 0.72), (XB, 0.82)]),
    ('top1',    [(XT, 0.99), (0.0, 1.07), (1.5, 1.01), (2.6, 0.60), (2.88, 0.288), (XB, 0.011)], [(XT, 0.48), (-0.5, 0.50), (1.2, 0.58), (2.3, 0.73), (2.85, 0.86), (XB, 0.94)]),
    ('top2',    [(XT, 1.01), (0.0, 1.09), (1.5, 1.03), (2.6, 0.62), (2.88, 0.298), (XB, 0.012)], [(XT, 0.62), (-0.5, 0.64), (1.2, 0.72), (2.3, 0.86), (2.85, 0.97), (XB, 1.03)]),
    ('gunwale', [(XT, 0.99), (0.0, 1.07), (1.5, 1.01), (2.6, 0.60), (2.88, 0.288), (XB, 0.012)], [(XT, 0.74), (-0.5, 0.76), (1.2, 0.84), (2.3, 0.97), (2.85, 1.06), (XB, 1.12)]),
]
def line_pt(k, x):
    _, plan, prof = LINES[k]; return crs(plan, x), crs(prof, x)

S.reset()
M = S.mat
M('ice', (0.95, 0.96, 0.96), rough=0.14, coat=0.9)
M('steel_blue', (0.20, 0.30, 0.40), rough=0.12, coat=1.0, gloss=0.9)
M('silver', (0.78, 0.80, 0.82), rough=0.2, metal=0.8, gloss=0.8)
M('bottom', (0.88, 0.89, 0.89), rough=0.35)
M('nonskid', (0.82, 0.83, 0.82), rough=0.85)
M('steel', (0.88, 0.89, 0.91), rough=0.07, metal=1.0, gloss=0.95)
M('cush', (0.94, 0.93, 0.90), rough=0.45, coat=0.15)
M('cush_g', (0.20, 0.30, 0.40), rough=0.45, coat=0.15)
M('glass', (0.30, 0.34, 0.38), rough=0.02, alpha=0.4, gloss=0.95, glass=True)
M('dash', (0.05, 0.05, 0.055), rough=0.5)
M('screen', (0.02, 0.05, 0.08), rough=0.05, coat=1.0, emit=0.2)
M('gauge', (0.92, 0.92, 0.88), rough=0.2, coat=0.9)
M('teak', (0.55, 0.38, 0.20), rough=0.55, grain=((0.42, 0.27, 0.13), (0.66, 0.48, 0.28), (0.3, 45, 45)))
M('black', (0.03, 0.03, 0.03), rough=0.4)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('adriatic195')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

# weave the skin: between consecutive lines a few interpolated points (a cubic blend gives soft panels, crisp at the
# chine and the knuckle where the lines are close)
SUB = [4, 4, 3, 1, 3, 2, 3]       # points between line k and k+1
NX = 150
XS = [XT + (XB - XT) * (0.5 - 0.5 * math.cos(math.pi * j / NX)) for j in range(NX + 1)]
def half_section(x):
    pts = []; tags = []
    for k in range(len(LINES) - 1):
        a = line_pt(k, x); b = line_pt(k + 1, x)
        for q in range(SUB[k]):
            t = q / SUB[k]
            # panels bulge out a touch between lines (convex bottom, full topsides)
            bul = 0.012 * math.sin(math.pi * t) if k in (0, 1, 4, 5) else 0.0
            pts.append((a[0] + (b[0] - a[0]) * t + bul, a[1] + (b[1] - a[1]) * t - bul * 0.5)); tags.append(LINES[k][0])
    pts.append(line_pt(len(LINES) - 1, x)); tags.append('gunwale')
    return pts, tags
rows = []
sec0, TAGS = half_section(0.0)
for x in XS:
    sec, _ = half_section(x)
    rows.append([(x, -y, z) for (y, z) in reversed(sec)] + [(x, y, z) for (y, z) in sec[1:]])
V, F, FM = [], [], []
quads(V, F, rows)
n = len(rows[0]); half = len(sec0) - 1
for r in range(len(rows) - 1):
    for i in range(n - 1):
        k = (half - 1 - i) if i < half else (i - half)
        tag = TAGS[k]
        z = (rows[r][i][2] + rows[r + 1][i + 1][2]) / 2
        if tag in ('keel', 'strake1', 'strake2'): FM.append('bottom')
        elif tag in ('top1', 'top2') and rows[r][i][0] < 2.4: FM.append('steel_blue')
        else: FM.append('ice')
ci = len(V); V.append((XT, 0, 0.25))
for i in range(n - 1): F.append((ci, i + 1, i)); FM.append('ice')
F.append((ci, 0, n - 1)); FM.append('ice')
S.obj('hull', V, F, FM, C, sharp=28.0, subdiv=1)

def gun(x): return line_pt(len(LINES) - 1, x)
def inner(x, z):
    sec, _ = half_section(x); best = 0.0
    for (y, zz) in sec:
        if zz <= z: best = max(best, y)
    return best - 0.06
# silver arrow graphic on the blue band
for side in (1, -1):
    pts = []
    for k in range(40):
        x = -2.2 + 4.2 * k / 39
        y, z = line_pt(5, x)
        pts.append((x, side * (y + 0.006), z + 0.06 + 0.03 * k / 39))
    v, f = [], []
    rr = [[(p[0], p[1], p[2] - 0.012 * (k / 39)), (p[0], p[1], p[2] + 0.012 * (k / 39))] for k, p in enumerate(pts)]
    quads(v, f, rr, flip=(side > 0)); S.obj('arrow', v, f, 'silver', C, smooth=False)

# deck moulding: gunwale tops, inner walls down to a self-draining sole
SOLE = 0.30
dv, df, dm = [], [], []
drows = []
for x in XS[2:-20]:
    y, z = gun(x)
    yi = max(0.05, y - 0.16)
    yb = max(0.04, min(yi - 0.02, inner(x, SOLE + 0.03)))
    drows.append([(x, y, z), (x, y - 0.02, z + 0.015), (x, yi, z + 0.015), (x, yi - 0.01, z - 0.03), (x, yb, SOLE), (x, 0, SOLE),
                  (x, -yb, SOLE), (x, -(yi - 0.01), z - 0.03), (x, -yi, z + 0.015), (x, -(y - 0.02), z + 0.015), (x, -y, z)])
quads(dv, df, drows, flip=True)
for r in range(len(drows) - 1):
    for i in range(10): dm.append('nonskid' if i in (4, 5) else 'ice')
S.obj('deck', dv, df, dm, C, sharp=40.0)
FD = XS[-21]
fd = []
for x in XS[-21:]:
    y, z = gun(x)
    fd.append([(x, y * (1 - 2 * j / 12), z + 0.004 + 0.05 * (1 - (1 - 2 * j / 12) ** 2)) for j in range(13)])
fv, ff = [], []; quads(fv, ff, fd, flip=True); S.obj('foredeck', fv, ff, 'ice', C, sharp=40.0)

def rod(pts, r, mt, segs=10, closed=False, name='rod'):
    vs = [Vector(p) for p in pts]; nP = len(vs); prev = None; rings = []
    for i in range(nP):
        a = vs[(i - 1) % nP] if closed else vs[max(i - 1, 0)]; b = vs[(i + 1) % nP] if closed else vs[min(i + 1, nP - 1)]
        t = (b - a).normalized()
        if prev is None:
            ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0)); prev = t.cross(ref).cross(t).normalized()
        nrm = (prev - t * prev.dot(t)).normalized(); prev = nrm; bi = t.cross(nrm)
        rings.append([tuple(vs[i] + r * (math.cos(2 * math.pi * k / segs) * nrm + math.sin(2 * math.pi * k / segs) * bi)) for k in range(segs)])
    if closed: rings.append(rings[0])
    v, f = [], []
    quads(v, f, rings, closed=True)
    if not closed:
        c0 = len(v); v.append(tuple(pts[0])); c1 = len(v); v.append(tuple(pts[-1])); last = (len(rings) - 1) * segs
        for k in range(segs): f.append((c0, (k + 1) % segs, k)); f.append((c1, last + k, last + (k + 1) % segs))
    return S.obj(name, v, f, mt, C, sharp=70.0)

def block(name, c, h, mt, bev=0.02):
    x, y, z = c; a, b, d = h
    v = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

# console: tapered in plan, raked dash, wrap screen, stainless grab frame around it
CX = 0.30
cv, cf = [], []
rr = []
prof = [(-0.30, 0.0), (-0.30, 0.82), (-0.20, 0.90), (0.24, 0.98), (0.36, 0.70), (0.40, 0.0)]
for k in range(9):
    u = -1 + 2 * k / 8
    w = 0.36 * (1 - 0.10 * u * u)
    rr.append([(CX + px * (1 - 0.15 * abs(u) ** 3), u * w * (1 - 0.15 * pz / 0.98), SOLE + pz) for (px, pz) in prof])
quads(cv, cf, rr)
S.obj('console', cv, cf, 'ice', C, sharp=35.0, subdiv=1)
block('console_side_l', (CX + 0.05, 0.34, SOLE + 0.45), (0.33, 0.012, 0.42), 'ice', 0.01)
block('console_side_r', (CX + 0.05, -0.34, SOLE + 0.45), (0.33, 0.012, 0.42), 'ice', 0.01)
block('dash', (CX - 0.02, 0, SOLE + 0.95), (0.20, 0.28, 0.008), 'dash', 0.005)
block('mfd', (CX + 0.02, 0.08, SOLE + 0.96), (0.09, 0.12, 0.004), 'screen', 0.003)
for yy in (-0.12, -0.22):
    rod([(CX - 0.05, yy, SOLE + 0.955), (CX - 0.05, yy, SOLE + 0.965)], 0.032, 'gauge', 14, name='gauge')
wc = (CX - 0.44, -0.06, SOLE + 0.92)
rod([(wc[0] - 0.17 * math.sin(a) * 0.5, wc[1] + 0.17 * math.cos(a), wc[2] + 0.17 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.016, 'black', 10, True, 'wheel')
rod([wc, (CX - 0.30, -0.06, SOLE + 0.86)], 0.024, 'steel', 12, name='hub')
rod([(CX - 0.28, 0.28, SOLE + 0.82), (CX - 0.40, 0.31, SOLE + 0.96)], 0.010, 'steel', 8, name='throttle')
ws = []
for q in range(2):
    ws.append([(CX + 0.32 - q * 0.14 - 0.18 * abs(1 - 2 * k / 12) ** 2, 0.42 * (1 - 2 * k / 12), SOLE + 0.97 + q * 0.32) for k in range(13)])
gv, gf = [], []; quads(gv, gf, ws); S.obj('screen', gv, gf, 'glass', C, solidify=0.008)
rod(ws[1], 0.011, 'steel', 8, name='screen_top')
for s in (1, -1):
    rod([(CX - 0.32, s * 0.42, SOLE + 0.30), (CX - 0.34, s * 0.44, SOLE + 1.00), (CX + 0.10, s * 0.44, SOLE + 1.30), (CX + 0.16, s * 0.40, SOLE + 1.30)], 0.014, 'steel', 8, name='grab_frame')
rod([(CX + 0.16, 0.40, SOLE + 1.30), (CX + 0.16, -0.40, SOLE + 1.30)], 0.014, 'steel', 8, name='grab_top')
# double helm seat with a backrest, the U bench aft with cushions, the bow pad
block('helm_base', (CX - 0.85, 0, SOLE + 0.22), (0.22, 0.46, 0.22), 'ice', 0.03)
block('helm_cush', (CX - 0.85, 0, SOLE + 0.49), (0.24, 0.47, 0.05), 'cush', 0.045)
block('helm_back', (CX - 1.08, 0, SOLE + 0.74), (0.05, 0.46, 0.18), 'cush', 0.045)
block('helm_welt', (CX - 1.03, 0, SOLE + 0.74), (0.01, 0.40, 0.14), 'cush_g', 0.008)
xa = XT + 0.40
block('aft_bench', (xa, 0, SOLE + 0.20), (0.26, inner(xa, SOLE + 0.05) - 0.02, 0.20), 'ice', 0.03)
block('aft_cush', (xa + 0.02, 0, SOLE + 0.45), (0.25, inner(xa, 0.5) - 0.06, 0.05), 'cush', 0.04)
block('aft_back', (XT + 0.17, 0, SOLE + 0.66), (0.04, inner(XT + 0.17, 0.6) - 0.08, 0.15), 'cush_g', 0.035)
for s in (1, -1):
    block('side_bench', (-1.65, s * (inner(-1.65, SOLE + 0.05) - 0.20), SOLE + 0.20), (0.45, 0.18, 0.20), 'ice', 0.03)
    block('side_cush', (-1.65, s * (inner(-1.65, SOLE + 0.05) - 0.20), SOLE + 0.45), (0.45, 0.18, 0.05), 'cush', 0.04)
for k, (x0, x1) in enumerate(((1.55, 2.15), (2.15, 2.55))):
    xm = (x0 + x1) / 2; y, z = gun(xm)
    block('bow_pad', (xm, 0, z + 0.10), ((x1 - x0) / 2 - 0.01, y - 0.22 - 0.06 * k, 0.05), 'cush', 0.045)
block('bow_pad_base', (1.82, 0, SOLE + 0.25), (0.35, inner(1.82, SOLE + 0.05) - 0.02, 0.25), 'ice', 0.03)
# bow rail, cleats, nav lights, rub strip, transom ladder and pad, stern light
for s in (1, -1):
    rail = [(x, s * (gun(x)[0] - 0.06), gun(x)[1] + 0.34) for x in [1.3 + 1.55 * k / 12 for k in range(13)]]
    rod(rail + [(XB - 0.12, 0, gun(XB - 0.12)[1] + 0.36)], 0.013, 'steel', 10, name='bow_rail')
    for x in (1.35, 2.0, 2.6):
        rod([(x, s * (gun(x)[0] - 0.06), gun(x)[1]), (x, s * (gun(x)[0] - 0.06), gun(x)[1] + 0.34)], 0.011, 'steel', 8, name='stanchion')
    for x in (2.55, -2.55, -0.6):
        block('cleat', (x, s * (gun(x)[0] - 0.06), gun(x)[1] + 0.02), (0.06, 0.014, 0.01), 'steel', 0.006)
    y, z = line_pt(5, 2.4); block('nav', (2.4, s * (y + 0.004), z), (0.05, 0.006, 0.018), 'lamp_r' if s > 0 else 'lamp_g', 0.004)
    rod([(x, s * (gun(x)[0] + 0.012), gun(x)[1] - 0.012) for x in [XT + 0.02 + (XB - 0.05 - XT) * k / 70 for k in range(71)]], 0.016, 'black', 8, name='rubrail')
block('ob_pad', (XT - 0.03, 0, 0.55), (0.03, 0.22, 0.16), 'ice', 0.01)
for yy in (0.55, 0.75):
    rod([(XT + 0.05, yy, 0.76), (XT - 0.12, yy, 0.78), (XT - 0.16, yy, -0.25)], 0.011, 'steel', 8, name='ladder')
for k in range(3):
    rod([(XT - 0.14, 0.55, 0.25 - 0.2 * k), (XT - 0.14, 0.75, 0.25 - 0.2 * k)], 0.013, 'steel', 8, name='rung')
rod([(XT + 0.25, -0.75, gun(XT + 0.25)[1]), (XT + 0.25, -0.75, gun(XT + 0.25)[1] + 0.85)], 0.01, 'steel', 8, name='stern_pole')
block('stern_lamp', (XT + 0.25, -0.75, gun(XT + 0.25)[1] + 0.88), (0.022, 0.022, 0.032), 'lamp_w', 0.014)
for k in range(8):
    y = -0.60 + k * 0.155
    block('sole_teak', (-1.65, y, SOLE + 0.006), (0.55, 0.07, 0.006), 'teak', 0.003)

S.export(C, os.path.join(OUT, 'adriatic195'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'adriatic195', L)
