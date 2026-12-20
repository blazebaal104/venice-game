"""Ranieri Shadow 19 - an aggressive little Italian bowrider (5.70 m x 2.25 m), black hull with a red swoosh.
Built from scratch from a table of offsets, as a naval architect draws one: half-breadths and heights at nine
stations and six waterlines/buttocks, interpolated with Catmull-Rom splines both along the boat and round each section.
On deck: the bow seating with its cushions, the split wrap-around screen with the walk-through, two sport buckets,
the aft lounge and sun pad over the engine well, the stainless ski-tow eye; red swoosh graphics on the black topsides.
  python3 shadow19.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.70

def cr(p0, p1, p2, p3, t):
    return 0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (-p0 + 3 * p1 - 3 * p2 + p3) * t ** 3)
def spline(vals, s):
    """Catmull-Rom through equally spaced vals at parameter s in [0, 1]"""
    n = len(vals) - 1; f = min(max(s, 0.0), 1.0) * n; i = min(int(f), n - 1); t = f - i
    p = [vals[max(i - 1, 0)], vals[i], vals[i + 1], vals[min(i + 2, n)]]
    v = cr(*p, t)
    return min(max(v, min(p[1], p[2])), max(p[1], p[2]))     # no overshoot between the two nearest offsets

# table of offsets: 9 stations from the transom (x = -2.75) to the stem (x = +2.95); each section given as 7 points
# (y, z) from the keel to the gunwale: keel, two along the V, chine, chine lip, topside, gunwale
SX = [-2.75, -2.05, -1.35, -0.65, 0.05, 0.75, 1.45, 2.20, 2.95]
TAB = [
    [(0, -0.30), (0.40, -0.17), (0.80, -0.03), (0.98, 0.04), (1.02, 0.07), (1.08, 0.45), (1.06, 0.74)],
    [(0, -0.31), (0.40, -0.18), (0.80, -0.04), (1.00, 0.03), (1.04, 0.06), (1.11, 0.45), (1.10, 0.76)],
    [(0, -0.31), (0.40, -0.17), (0.80, -0.03), (1.00, 0.04), (1.04, 0.07), (1.12, 0.46), (1.12, 0.78)],
    [(0, -0.30), (0.38, -0.15), (0.76, 0.00), (0.97, 0.07), (1.01, 0.10), (1.10, 0.48), (1.11, 0.80)],
    [(0, -0.27), (0.34, -0.10), (0.68, 0.06), (0.88, 0.14), (0.92, 0.17), (1.02, 0.52), (1.04, 0.83)],
    [(0, -0.20), (0.27, -0.01), (0.54, 0.16), (0.72, 0.26), (0.76, 0.29), (0.86, 0.58), (0.89, 0.87)],
    [(0, -0.07), (0.18, 0.12), (0.36, 0.30), (0.50, 0.40), (0.53, 0.43), (0.62, 0.66), (0.66, 0.92)],
    [(0, 0.14), (0.08, 0.30), (0.17, 0.46), (0.24, 0.55), (0.26, 0.58), (0.32, 0.76), (0.36, 0.98)],
    [(0, 0.55), (0.005, 0.65), (0.01, 0.75), (0.015, 0.82), (0.017, 0.85), (0.02, 0.95), (0.022, 1.04)],
]
def hull_point(s, t):
    """s: 0 transom .. 1 stem; t: 0 keel .. 1 gunwale"""
    ys = [spline([sec[j][0] for sec in TAB], s) for j in range(7)]
    zs = [spline([sec[j][1] for sec in TAB], s) for j in range(7)]
    return spline(ys, t), spline(zs, t)
def xs(s): return spline(SX, s) + 0.18 * max(0.0, s - 0.88) / 0.12 * 0      # straight interpolation in x

S.reset()
M = S.mat
M('black', (0.03, 0.03, 0.035), rough=0.08, coat=1.0, gloss=0.92)
M('red', (0.80, 0.06, 0.06), rough=0.12, coat=1.0, gloss=0.9)
M('white', (0.95, 0.95, 0.94), rough=0.15, coat=0.9)
M('bottom', (0.92, 0.92, 0.90), rough=0.35)
M('nonskid', (0.80, 0.81, 0.80), rough=0.85)
M('steel', (0.88, 0.89, 0.91), rough=0.07, metal=1.0, gloss=0.95)
M('cush', (0.96, 0.95, 0.92), rough=0.45, coat=0.2)
M('cush_r', (0.75, 0.07, 0.07), rough=0.45, coat=0.2)
M('cush_k', (0.08, 0.08, 0.09), rough=0.5, coat=0.2)
M('smoke', (0.10, 0.11, 0.12), rough=0.02, alpha=0.45, gloss=0.95, glass=True)
M('dash', (0.05, 0.05, 0.055), rough=0.5)
M('screen', (0.02, 0.05, 0.08), rough=0.05, coat=1.0, emit=0.2)
M('gauge', (0.92, 0.92, 0.88), rough=0.2, coat=0.9)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('shadow19')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

NS_, NT = 150, 36
SS = [0.5 - 0.5 * math.cos(math.pi * j / NS_) for j in range(NS_ + 1)]
TT = [k / NT for k in range(NT + 1)]
def swoosh(x, z):
    """the red graphic: a band sweeping from low aft up to the bow along the topsides"""
    c = 0.30 + 0.30 * ((x + 2.75) / 5.7) ** 1.5
    w = 0.05 + 0.05 * ((x + 2.75) / 5.7)
    return abs(z - c) < w and x > -2.4 and x < 2.2
rows = []
for s in SS:
    x = xs(s)
    sec = [hull_point(s, t) for t in TT]
    rows.append([(x, -y, z) for (y, z) in reversed(sec)] + [(x, y, z) for (y, z) in sec[1:]])
V, F, FM = [], [], []
quads(V, F, rows)
n = len(rows[0])
for r in range(len(rows) - 1):
    for i in range(n - 1):
        k = (NT - 1 - i) if i < NT else (i - NT)
        p = rows[r][i]; q = rows[r + 1][i + 1]
        x = (p[0] + q[0]) / 2; z = (p[2] + q[2]) / 2
        tmid = (k + 0.5) / NT
        if tmid < 3.0 / 6: FM.append('bottom')
        else: FM.append('black')
ci = len(V); V.append((SX[0], 0, 0.25))
for i in range(n - 1): F.append((ci, i + 1, i)); FM.append('black' if rows[0][i][2] > 0.05 else 'bottom')
F.append((ci, 0, n - 1)); FM.append('black')
S.obj('hull', V, F, FM, C, sharp=35.0, subdiv=1)

def gun(x):
    s = 0.0
    lo, hi = 0.0, 1.0
    for _ in range(30):
        m = (lo + hi) / 2
        if xs(m) < x: lo = m
        else: hi = m
    return hull_point(lo, 1.0)
def s_of(x):
    lo, hi = 0.0, 1.0
    for _ in range(30):
        m = (lo + hi) / 2
        if xs(m) < x: lo = m
        else: hi = m
    return lo
def side_y(x, z):
    sv = s_of(x)
    lo, hi = 0.0, 1.0                  # z rises with t round the section: bisect for the height
    if hull_point(sv, 1.0)[1] <= z: return hull_point(sv, 1.0)[0]
    if hull_point(sv, 0.0)[1] >= z: return 0.0
    for _ in range(30):
        m = (lo + hi) / 2
        if hull_point(sv, m)[1] < z: lo = m
        else: hi = m
    return hull_point(sv, lo)[0]
# the red swoosh: its own strip standing a hair proud of the black topsides
for sd in (1, -1):
    sv_, sf_ = [], []
    rr = []
    for k in range(80):
        x = -2.35 + 4.5 * k / 79
        c = 0.30 + 0.30 * ((x + 2.75) / 5.7) ** 1.5; w = 0.04 + 0.05 * ((x + 2.75) / 5.7) * math.sin(math.pi * k / 79) ** 0.3
        row = []
        for q in range(4):
            z = c - w + 2 * w * q / 3
            row.append((x, sd * (side_y(x, z) + 0.004), z))
        rr.append(row)
    quads(sv_, sf_, rr, flip=(sd > 0)); S.obj('swoosh', sv_, sf_, 'red', C)
# deck: a white moulding from the gunwale to the cockpit, the bow and stern decks closed
DV, DF, DM = [], [], []
SOLE = 0.25
drows = []
for k in range(121):
    x = -2.72 + 5.62 * k / 120
    y, z = gun(x)
    wall = 0.20
    yi = max(y - wall, 0.0)
    sl = max(SOLE, hull_point(s_of(x), 0.0)[1] + 0.12)
    yb = max(0.0, min(yi - 0.02, side_y(x, sl + 0.02) - 0.04))
    yi = max(yb, min(yi, side_y(x, z - 0.03) - 0.04))
    drows.append([(x, y, z), (x, y - 0.02, z + 0.02), (x, yi + 0.02, z + 0.02), (x, yi, z - 0.03), (x, yb, sl), (x, 0.0, sl),
                  (x, -yb, sl), (x, -yi, z - 0.03), (x, -(yi + 0.02), z + 0.02), (x, -(y - 0.02), z + 0.02), (x, -y, z)])
quads(DV, DF, drows, flip=True)
for r in range(120):
    for i in range(10): DM.append('nonskid' if i in (4, 5) else 'white')
S.obj('deck', DV, DF, DM, C, sharp=40.0)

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

# bow seating: a U of cushions in the open bow, shaped to the hull at seat height
for sd in (1, -1):
    for (x0, x1) in ((1.0, 1.45), (1.45, 1.90)):
        xm = (x0 + x1) / 2; yi = min(side_y(x0, SOLE + 0.05), side_y(x1, SOLE + 0.05)) - 0.06
        block('bow_seat', (xm, sd * (yi - 0.15), SOLE + 0.17), ((x1 - x0) / 2, 0.14, 0.17), 'white', 0.02)
        block('bow_cush', (xm, sd * (yi - 0.15), SOLE + 0.39), ((x1 - x0) / 2 - 0.01, 0.14, 0.05), 'cush', 0.04)
        yb = min(side_y(x0, SOLE + 0.5), side_y(x1, SOLE + 0.5)) - 0.27
        block('bow_back', (xm, sd * yb, SOLE + 0.58), ((x1 - x0) / 2 - 0.02, 0.035, 0.11), 'cush_r', 0.03)
block('bow_filler', (2.10, 0, SOLE + 0.36), (0.18, max(0.08, side_y(2.2, SOLE + 0.1) - 0.10), 0.05), 'cush', 0.04)
# the split windscreen: two curved smoked halves with a centre opening (walk-through), a stainless frame
WX = 0.75
for s in (1, -1):
    rows_ = []
    for q in range(2):
        row = []
        for k in range(13):
            u = k / 12
            yy = s * (0.15 + (gun(WX - 0.25)[0] - 0.22) * u)
            xx = WX + 0.05 - 0.40 * u ** 2.2 - q * 0.18
            row.append((xx, yy, gun(WX)[1] + 0.02 + q * 0.34 - 0.04 * u))
        rows_.append(row)
    gv, gf = [], []; quads(gv, gf, rows_, flip=(s < 0)); S.obj('screen', gv, gf, 'smoke', C, solidify=0.008)
    rod(rows_[1], 0.010, 'steel', 8, name='screen_top')
    rod([rows_[0][0], rows_[1][0]], 0.010, 'steel', 8, name='screen_post')
# the starboard helm console (behind the screen), the dash with two screens, the wheel; the port companion console
for s, helm in ((-1, True), (1, False)):
    cy = s * 0.48
    block('console', (WX - 0.30, cy, SOLE + 0.38), (0.25, 0.24, 0.38), 'white', 0.04)
    block('console_top', (WX - 0.36, cy, SOLE + 0.78), (0.20, 0.23, 0.03), 'dash', 0.02)
    if helm:
        block('mfd', (WX - 0.36, cy + 0.08, SOLE + 0.815), (0.10, 0.12, 0.004), 'screen', 0.003)
        for yy in (cy - 0.16, cy - 0.06):
            rod([(WX - 0.40, yy, SOLE + 0.81), (WX - 0.40, yy, SOLE + 0.82)], 0.03, 'gauge', 14, name='gauge')
        wc = (WX - 0.62, cy - 0.02, SOLE + 0.80)
        rod([(wc[0] - 0.17 * math.sin(a) * 0.5, wc[1] + 0.17 * math.cos(a), wc[2] + 0.17 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.016, 'cush_k', 10, True, 'wheel')
        rod([wc, (WX - 0.52, cy - 0.02, SOLE + 0.76)], 0.026, 'steel', 12, name='hub')
        rod([(WX - 0.50, cy + 0.29, SOLE + 0.70), (WX - 0.62, cy + 0.33, SOLE + 0.85)], 0.010, 'steel', 8, name='throttle')
    else:
        block('glovebox', (WX - 0.56, cy, SOLE + 0.55), (0.01, 0.22, 0.12), 'dash', 0.01)
        rod([(WX - 0.56, cy - 0.15, SOLE + 0.72), (WX - 0.60, cy - 0.15, SOLE + 0.78), (WX - 0.60, cy + 0.15, SOLE + 0.78), (WX - 0.56, cy + 0.15, SOLE + 0.72)], 0.010, 'steel', 8, name='grab')
    # sport bucket on a pedestal behind each console
    bx = WX - 1.10
    rod([(bx, cy, SOLE), (bx, cy, SOLE + 0.35)], 0.04, 'steel', 12, name='pedestal')
    block('bucket', (bx, cy, SOLE + 0.42), (0.24, 0.24, 0.06), 'cush', 0.05)
    block('bucket_back', (bx - 0.22, cy, SOLE + 0.72), (0.05, 0.24, 0.26), 'cush', 0.05)
    block('bucket_bol', (bx - 0.18, cy, SOLE + 0.70), (0.02, 0.25, 0.20), 'cush_r', 0.015)
# the aft lounge and the sun pad over the engine well
gyA, gzA = gun(-2.0)
block('aft_seat', (-1.95, 0, SOLE + 0.20), (0.24, gyA - 0.24, 0.20), 'white', 0.03)
block('aft_cush', (-1.95, 0, SOLE + 0.44), (0.24, gyA - 0.26, 0.05), 'cush', 0.04)
block('aft_back', (-2.18, 0, SOLE + 0.64), (0.04, gyA - 0.28, 0.15), 'cush_r', 0.03)
block('sunpad', (-2.48, 0, gzA + 0.06), (0.22, gyA - 0.26, 0.05), 'cush', 0.04)
for k in range(3):
    block('sunpad_roll', (-2.48, -0.55 + k * 0.55, gzA + 0.115), (0.20, 0.24, 0.01), 'cush_k', 0.008)
# bow: cleat, nav lights, a stainless rubbing strip; aft: ski-tow eye, cleats, the outboard pad, swim ladder
gyB, gzB = gun(2.75)
block('bow_cleat', (2.80, 0, gzB + 0.02), (0.06, 0.014, 0.01), 'steel', 0.006)
for s in (1, -1):
    y, z = gun(2.4)
    block('nav', (2.4, s * (y + 0.004), z - 0.05), (0.06, 0.006, 0.018), 'lamp_r' if s > 0 else 'lamp_g', 0.004)
    rod([(x, s * (gun(x)[0] + 0.012), gun(x)[1] - 0.015) for x in [-2.7 + 5.5 * k / 60 for k in range(61)]], 0.012, 'steel', 6, name='rubstrip')
    y, z = gun(-2.55)
    block('cleat', (-2.55, s * (y - 0.08), z + 0.02), (0.06, 0.014, 0.01), 'steel', 0.006)
rod([(-2.78, 0, 0.62), (-2.86, 0, 0.62)], 0.022, 'steel', 10, name='ski_eye')
block('ob_pad', (-2.78, 0, 0.42), (0.03, 0.22, 0.16), 'black', 0.01)
for yy in (0.60, 0.82):
    rod([(-2.76, yy, 0.55), (-2.92, yy, 0.57), (-2.95, yy, -0.25)], 0.011, 'steel', 8, name='ladder')
for k in range(3):
    rod([(-2.93, 0.60, 0.25 - 0.2 * k), (-2.93, 0.82, 0.25 - 0.2 * k)], 0.013, 'steel', 8, name='rung')
rod([(-2.5, -0.75, gzA), (-2.5, -0.75, gzA + 0.85)], 0.01, 'steel', 8, name='stern_pole')
block('stern_lamp', (-2.5, -0.75, gzA + 0.88), (0.022, 0.022, 0.032), 'lamp_w', 0.014)

S.export(C, os.path.join(OUT, 'shadow19'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'shadow19', L)
