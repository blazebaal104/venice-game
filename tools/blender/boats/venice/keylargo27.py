"""Sessa Key Largo 27 - the sporty Italian open that fills the lagoon marinas (7.80 m x 2.64 m, twin outboards).
Built from scratch here, its own way: the hull is lofted between four longitudinal lines (keel, chine, knuckle and
gunwale) with a stepped deep-V bottom and a flared bow knuckle; anthracite topsides with long dark hull windows over
a white bottom band, a white moulded deck, the sheer sweeping down aft into a swim platform with a ladder;
the starboard helm console with a smoked wrap-around screen, the stainless radar arch, the bow sun pad, the U lounge
aft with its table, stainless rails, pop-up cleats, LED navigation lights; the twin-engine transom brackets (no engines).
  python3 keylargo27.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
import mathutils
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 7.80; X0 = -3.62; X1 = 4.18      # transom .. stem head (the platform hangs aft of X0)

def sm(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)
def lerp(a, b, t): return a + (b - a) * t

# ------------------------------------------------------------------ the four longitudinal lines (y, z) along x
def keel_z(x): return -0.46 + 0.58 * sm(0.8, X1, x) ** 1.6
def chine(x):          # hard chine
    f = sm(-0.5, X1, x)
    return (1.10 * (1 - f ** 2.6) ** 0.7 + 0.02, keel_z(x) + 0.36 + 0.16 * f ** 1.5)
def knuckle(x):        # the flared bow knuckle / spray line, fading aft into the topsides
    f = sm(-1.0, X1 - 0.05, x)
    return (1.30 * (1 - f ** 2.3) ** 0.62 + 0.012, 0.08 + 0.24 * f ** 1.6 + 0.04)
def gunwale(x):        # the sheer: sweeping down aft, a crisp rise to the bow
    f = sm(-0.3, X1, x)
    y = 1.25 * (1 - f ** 2.1) ** 0.55 + 0.01 - 0.05 * (1 - sm(X0, X0 + 1.2, x))
    z = 0.74 + 0.30 * sm(-1.5, X1, x) ** 1.8 + 0.10 * sm(2.8, X1, x) ** 2 - 0.05 * (1 - sm(X0, -1.0, x))
    return (y, z)

NX = 140
XS = [X0 + (X1 - X0) * (0.5 - 0.5 * math.cos(math.pi * j / NX)) for j in range(NX + 1)]
def section(x):
    """keel -> chine: V with two lifting strakes; chine flat; chine -> knuckle; knuckle -> gunwale (tumble-in)"""
    kz = keel_z(x); cy, cz = chine(x); ky, kz2 = knuckle(x); gy, gz = gunwale(x)
    kz2 = min(max(kz2, cz + 0.06), gz - 0.10)
    pts = []
    for i in range(13):
        t = i / 12
        y = cy * t; z = kz + (cz - kz) * t * (1 + 0.08 * (1 - t))
        # two lifting strakes: little steps down and out
        pts.append((y, z))
    pts.append((cy + 0.05, cz - 0.004))                     # the chine flat
    pts.append((cy + 0.06, cz + 0.01))
    for i in range(1, 9):
        t = i / 8; pts.append((lerp(cy + 0.06, ky, math.sin(t * math.pi / 2)), lerp(cz + 0.01, kz2, t)))
    pts.append((ky + 0.008, kz2 + 0.012))                    # the knuckle lip
    for i in range(1, 11):
        t = i / 10; pts.append((lerp(ky + 0.008, gy, t) + 0.025 * math.sin(math.pi * t), lerp(kz2 + 0.012, gz, t)))
    return pts

# ------------------------------------------------------------------ materials
S.reset()
M = S.mat
M('anthracite', (0.17, 0.18, 0.20), rough=0.12, coat=1.0, gloss=0.9)
M('white', (0.95, 0.95, 0.94), rough=0.15, coat=0.9)
M('antifoul', (0.06, 0.07, 0.10), rough=0.6)
M('deck_ns', (0.90, 0.90, 0.88), rough=0.75)
M('teak', (0.55, 0.38, 0.20), rough=0.6, grain=((0.42, 0.27, 0.13), (0.66, 0.48, 0.28), (0.3, 45, 45)))
M('caulk_black', (0.04, 0.04, 0.04), rough=0.6)
M('steel', (0.88, 0.89, 0.91), rough=0.08, metal=1.0, gloss=0.95)
M('smoke', (0.12, 0.14, 0.16), rough=0.02, alpha=0.45, gloss=0.95, glass=True)
M('hullwin', (0.02, 0.025, 0.03), rough=0.03, coat=1.0, gloss=0.95)
M('cushion', (0.95, 0.94, 0.90), rough=0.45, coat=0.15)
M('cushion_g', (0.55, 0.56, 0.57), rough=0.45, coat=0.15)
M('dash', (0.05, 0.05, 0.055), rough=0.5)
M('screen', (0.02, 0.05, 0.08), rough=0.05, coat=1.0, emit=0.2)
M('rubber', (0.08, 0.08, 0.08), rough=0.7)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
M('logo', (0.75, 0.62, 0.30), rough=0.2, metal=1.0)
C = S.collection('keylargo27')

def add_grid(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)
    return base

# ------------------------------------------------------------------ hull
HV, HF = [], []
rows = []
for x in XS:
    sec = section(x)
    kz0 = keel_z(x); top = gunwale(x)[1]
    rk = lambda z: 0.45 * sm(2.6, X1, x) * max(0.0, (z - kz0) / max(top - kz0, 0.1))
    rows.append([(x + rk(z), y, z) for (y, z) in reversed(sec)] + [(x + rk(z), -y, z) for (y, z) in sec[1:]])
add_grid(HV, HF, rows, flip=True)
nsec = len(section(0.0)); ncol = len(rows[0])
# materials per face from height and the line it sits between
HM = []
NCH = 12 + 2           # bottom faces up to the chine flat (per half section)
NKN = NCH + 8 + 1      # .. up to the knuckle lip
half = nsec - 1
for r in range(len(rows) - 1):
    for i in range(ncol - 1):
        k = (half - 1 - i) if i < half else (i - half)      # index of the face along the half section (0 at the keel)
        z = (rows[r][i][2] + rows[r + 1][i + 1][2] + rows[r][i + 1][2] + rows[r + 1][i][2]) / 4
        if k < NCH: HM.append('antifoul' if z < 0.03 else 'white')
        elif k < NKN: HM.append('white')
        else: HM.append('anthracite')
# the flat transom with a white face
tr = rows[0]
ci = len(HV); HV.append((X0, 0.0, sum(p[2] for p in tr) / len(tr)))
for i in range(ncol - 1): HF.append((ci, i, i + 1)); HM.append('white')
HF.append((ci, ncol - 1, 0)); HM.append('white')
S.obj('hull', HV, HF, HM, C, sharp=30.0, subdiv=1)

# lifting strakes: two each side, running from the transom to the forefoot
for s_ in (1, -1):
    for fr in (0.36, 0.70):
        pts = []
        for x in XS[2:-12:2]:
            cy, cz = chine(x); kz = keel_z(x)
            y = cy * fr; z = kz + (cz - kz) * fr * (1 + 0.08 * (1 - fr))
            pts.append((x, s_ * y, z))
        v, f = [], []
        rr = [[(p[0], p[1] + s_ * 0.0, p[2] + 0.004), (p[0], p[1] + s_ * 0.035, p[2] - 0.010), (p[0], p[1] + s_ * 0.045, p[2] + 0.004)] for p in pts]
        add_grid(v, f, rr, flip=(s_ < 0))
        S.obj('strake', v, f, 'antifoul', C, smooth=False)
# hull windows: two long tapering dark panes each side, flush on the anthracite topsides
def side_point(x, frac):
    """a point on the topsides between knuckle (0) and gunwale (1)"""
    sec = section(x); i0 = 13 + 2 + 8 + 1
    seg = sec[i0:]
    k = frac * (len(seg) - 1); a = int(k); b = min(a + 1, len(seg) - 1); t = k - a
    return (lerp(seg[a][0], seg[b][0], t), lerp(seg[a][1], seg[b][1], t))
for s in (1, -1):
    for (xa, xb, f0, f1) in ((0.9, 2.55, 0.30, 0.62), (-0.6, 0.62, 0.36, 0.60)):
        wv, wf = [], []
        rr = []
        for k in range(21):
            x = lerp(xa, xb, k / 20)
            taper = math.sin(math.pi * min(1.0, k / 20 * 1.0)) ** 0.25
            mid = (f0 + f1) / 2; hh = (f1 - f0) / 2 * taper
            row = []
            for q in range(4):
                fr = mid - hh + 2 * hh * q / 3
                y, z = side_point(x, fr)
                row.append((x, s * (y + 0.006), z))
            rr.append(row)
        add_grid(wv, wf, rr, flip=(s > 0))
        S.obj('hull_window', wv, wf, 'hullwin', C, smooth=True)
    # the Sessa badge on the topsides, aft
    y, z = side_point(-2.4, 0.5)
    bv = [(-2.75, s * (y + 0.008), z - 0.035), (-2.05, s * (y + 0.008), z - 0.035), (-2.05, s * (y + 0.008), z + 0.035), (-2.75, s * (y + 0.008), z + 0.035)]
    S.obj('badge', bv, [(0, 1, 2, 3) if s < 0 else (3, 2, 1, 0)], 'logo', C, smooth=False)

# ------------------------------------------------------------------ the moulded deck: gunwale tops, foredeck, cockpit
DV, DF = [], []
DM = []
def gw(x): return gunwale(x)
WALL = 0.16                 # gunwale top width beside the cockpit
FORE = 1.55                 # the foredeck starts here (forward of the console)
SOLE = 0.22
xd = [lerp(X0 + 0.02, X1 - 0.03, k / 140) for k in range(141)]
def deck_z(x, y):
    gy, gz = gw(x)
    return gz + 0.06 * (1 - min(1.0, abs(y) / max(gy, 1e-3)) ** 2) * sm(FORE - 0.3, FORE + 0.3, x)
# gunwale tops (both sides) and the foredeck across
for s in (1, -1):
    rr = []
    for x in xd:
        gy, gz = gw(x)
        inner = gy - WALL if x < FORE else 0.0
        rr.append([(x, s * gy, gz + 0.002), (x, s * (gy - 0.03), gz + 0.012), (x, s * max(inner, 0.0), deck_z(x, inner) + 0.012)])
    b = add_grid(DV, DF, rr, flip=(s < 0))
    DM.extend(['white'] * ((len(rr) - 1) * 2))
# cockpit liner: inner walls and the sole
for s in (1, -1):
    rr = []
    for x in xd:
        if x > FORE: continue
        gy, gz = gw(x)
        rr.append([(x, s * (gy - WALL), gz + 0.012), (x, s * (gy - WALL - 0.03), SOLE + 0.04), (x, s * (gy - WALL - 0.08), SOLE)])
    add_grid(DV, DF, rr, flip=(s > 0)); DM.extend(['white'] * ((len(rr) - 1) * 2))
rr = []
for x in xd:
    if x > FORE: continue
    gy, gz = gw(x); hw = gy - WALL - 0.08
    rr.append([(x, hw * (1 - 2 * k / 12), SOLE) for k in range(13)])
add_grid(DV, DF, rr, flip=True); DM.extend(['deck_ns'] * ((len(rr) - 1) * 12))
# the foredeck's aft face (a step down into the cockpit)
gyF, gzF = gw(FORE)
face = [(FORE, (gyF - WALL) * (1 - 2 * k / 12), deck_z(FORE, (gyF - WALL) * (1 - 2 * k / 12)) + 0.012) for k in range(13)]
add_grid(DV, DF, [face, [(FORE, p[1], SOLE) for p in face]]); DM.extend(['white'] * 12)
# transom top / aft bench back: the cockpit is closed aft by a moulded seat back
S.obj('deck', DV, DF, DM, C, sharp=35.0)

# swim platform with teak strips and the ladder, the two engine brackets
PX0, PX1 = X0 - 0.62, X0
pv, pf = [], []
add_grid(pv, pf, [[(PX0, 1.05, 0.22), (PX0, -1.05, 0.22)], [(PX1, 1.10, 0.22), (PX1, -1.10, 0.22)]])
add_grid(pv, pf, [[(PX0, 1.05, 0.14), (PX0, -1.05, 0.14)], [(PX0, 1.05, 0.22), (PX0, -1.05, 0.22)]])
add_grid(pv, pf, [[(PX1, 1.10, 0.14), (PX1, -1.10, 0.14)], [(PX0, 1.05, 0.14), (PX0, -1.05, 0.14)]])
S.obj('platform', pv, pf, 'white', C, smooth=False, bevel=0.012)
for k in range(15):
    y = -0.98 + k * 0.14
    S.obj('teak', [(PX0 + 0.03, y, 0.226), (PX1 - 0.02, y, 0.226), (PX1 - 0.02, y + 0.12, 0.226), (PX0 + 0.03, y + 0.12, 0.226)],
          [(0, 1, 2, 3)], 'teak', C, smooth=False, solidify=0.008)
for s in (1, -1):    # outboard brackets (the engines are fitted separately)
    y = s * 0.48
    bv = [(PX1, y - 0.18, 0.40), (PX1, y + 0.18, 0.40), (PX1 - 0.05, y + 0.18, 0.40), (PX1 - 0.05, y - 0.18, 0.40)]
    bv += [(p[0], p[1], 0.86) for p in bv]
    S.obj('ob_plate', bv, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], 'white', C, smooth=False, bevel=0.01)

def tube(pts, r, mt, segs=10, closed=False, name='tube'):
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
    add_grid(v, f, rings, closed=True)
    if not closed:
        c0 = len(v); v.append(pts[0]); c1 = len(v); v.append(pts[-1]); last = (len(rings) - 1) * segs
        for k in range(segs): f.append((c0, (k + 1) % segs, k)); f.append((c1, last + k, last + (k + 1) % segs))
    S.obj(name, v, f, mt, C, sharp=70.0)

def block(name, c, h, mt, bev=0.02, yaw=0.0):
    x, y, z = c; a, b, d = h; ca, sa = math.cos(yaw), math.sin(yaw)
    P = lambda dx, dy, dz: (x + dx * ca - dy * sa, y + dx * sa + dy * ca, z + dz)
    v = [P(-a, -b, -d), P(a, -b, -d), P(a, b, -d), P(-a, b, -d), P(-a, -b, d), P(a, -b, d), P(a, b, d), P(-a, b, d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

# ladder: stainless, folding down from the platform to port
for yy in (0.62, 0.88):
    tube([(PX0 + 0.05, yy, 0.23), (PX0 - 0.05, yy, 0.24), (PX0 - 0.10, yy, -0.45)], 0.012, 'steel', 8, name='ladder')
for k in range(3):
    tube([(PX0 - 0.07 - 0.015 * k, 0.62, 0.05 - 0.2 * k), (PX0 - 0.07 - 0.015 * k, 0.88, 0.05 - 0.2 * k)], 0.014, 'steel', 8, name='rung')

# ------------------------------------------------------------------ the helm console (starboard) and its screen
CX0, CX1, CY = 0.15, 1.15, -0.52
cv = []
def console_profile(x):
    """console height along its length: tall dash forward, sloping back"""
    t = (x - CX0) / (CX1 - CX0)
    return SOLE + 0.62 + 0.42 * math.sin(min(1.0, t * 1.2) * math.pi / 2)
cw = 0.48
rr = []
for k in range(21):
    x = lerp(CX0, CX1, k / 20); top = console_profile(x)
    rr.append([(x, CY + cw, SOLE), (x, CY + cw, top - 0.06), (x, CY + cw - 0.04, top), (x, CY - cw + 0.04, top), (x, CY - cw, top - 0.06), (x, CY - cw, SOLE)])
v, f = [], []
add_grid(v, f, rr, flip=True)
S.obj('console', v, f, 'white', C, sharp=30.0)
block('console_aft', (CX0 + 0.005, CY, (SOLE + console_profile(CX0)) / 2), (0.01, cw - 0.01, (console_profile(CX0) - SOLE) / 2), 'white', 0.008)
block('console_fwd', (CX1 - 0.005, CY, (SOLE + console_profile(CX1)) / 2), (0.01, cw - 0.01, (console_profile(CX1) - SOLE) / 2), 'white', 0.008)
# the dash: a black glass panel with two multifunction screens and the wheel
dz0 = console_profile(0.55)
block('dash', (0.62, CY, dz0 + 0.10), (0.18, cw - 0.06, 0.012), 'dash', 0.006, 0.0)
for yy in (CY + 0.18, CY - 0.12):
    block('mfd', (0.66, yy, dz0 + 0.115), (0.10, 0.12, 0.004), 'screen', 0.003)
whc = (0.34, CY - 0.05, SOLE + 0.95)
ring = [(whc[0] - 0.18 * math.sin(a) * 0.5, whc[1] + 0.18 * math.cos(a), whc[2] + 0.18 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 40 for i in range(40)]]
tube(ring, 0.017, 'rubber', 12, closed=True, name='wheel')
for k in range(2):
    a = k * math.pi
    tube([whc, (whc[0] - 0.17 * math.sin(a) * 0.5, whc[1] + 0.17 * math.cos(a), whc[2] + 0.17 * math.sin(a) * 0.86)], 0.012, 'steel', 8, name='spoke')
tube([whc, (whc[0] + 0.16, whc[1], whc[2] - 0.08)], 0.03, 'steel', 12, name='hub')
tube([(0.40, CY + 0.36, SOLE + 0.92), (0.30, CY + 0.36, SOLE + 1.05)], 0.010, 'steel', 8, name='throttle')
tube([(0.40, CY + 0.42, SOLE + 0.92), (0.30, CY + 0.42, SOLE + 1.05)], 0.010, 'steel', 8, name='throttle')
block('knob', (0.30, CY + 0.39, SOLE + 1.06), (0.025, 0.06, 0.02), 'rubber', 0.012)
# smoked wrap-around screen: from the console across the cockpit (with a walk-through gap to port)
ws = []
for q in range(2):
    h = q * 0.34
    row = []
    for k in range(25):
        u = k / 24
        y = lerp(CY - cw - 0.02, 0.16, u)
        x = CX1 + 0.05 - 0.45 * (1 - math.sin(math.pi / 2 * min(1, u * 1.6))) - h * 0.5 + 0.12 * math.sin(math.pi * u)
        row.append((x, y, console_profile(CX1) - 0.02 + h * (1 - 0.15 * u)))
    ws.append(row)
v, f = [], []
add_grid(v, f, ws)
S.obj('screen_glass', v, f, 'smoke', C, solidify=0.008)
tube(ws[1], 0.012, 'steel', 8, name='ws_rail')
# the helm seats: a double bucket with flip-up bolsters, on a moulded base, port of it the companion seat
for (yy, w) in ((CY, 0.42), (0.40, 0.36)):
    block('seat_base', (-0.55, yy, SOLE + 0.24), (0.24, w, 0.24), 'white', 0.03)
    block('seat', (-0.55, yy, SOLE + 0.54), (0.26, w - 0.01, 0.06), 'cushion', 0.045)
    block('seat_back', (-0.80, yy, SOLE + 0.82), (0.06, w - 0.02, 0.22), 'cushion', 0.05)
    block('seat_pipe', (-0.74, yy, SOLE + 0.82), (0.012, w - 0.04, 0.18), 'cushion_g', 0.008)
    tube([(-0.88, yy - w + 0.04, SOLE + 1.02), (-0.88, yy + w - 0.04, SOLE + 1.02)], 0.013, 'steel', 8, name='seat_grab')

# ------------------------------------------------------------------ aft U lounge, table, sun pad, arch
LX0 = X0 + 0.10
for s in (1, -1):        # side benches
    gy, gz = gw(-2.4)
    block('side_bench', (-2.35, s * (gy - WALL - 0.30), SOLE + 0.22), (0.85, 0.22, 0.22), 'white', 0.03)
    block('side_cush', (-2.35, s * (gy - WALL - 0.30), SOLE + 0.48), (0.84, 0.21, 0.05), 'cushion', 0.04)
gy0, gz0 = gw(LX0)
block('aft_bench', (LX0 + 0.30, 0, SOLE + 0.22), (0.30, gy0 - WALL - 0.08, 0.22), 'white', 0.03)
block('aft_cush', (LX0 + 0.30, 0, SOLE + 0.48), (0.29, gy0 - WALL - 0.09, 0.05), 'cushion', 0.04)
block('aft_back', (LX0 + 0.06, 0, SOLE + 0.72), (0.06, gy0 - WALL - 0.10, 0.18), 'cushion', 0.05)
for k in range(4):
    block('aft_roll', (LX0 + 0.30, -0.7 + k * 0.47, SOLE + 0.535), (0.27, 0.2, 0.012), 'cushion_g', 0.01)
tube([(-2.30, 0, SOLE), (-2.30, 0, SOLE + 0.66)], 0.04, 'steel', 12, name='table_leg')
block('table', (-2.30, 0, SOLE + 0.68), (0.42, 0.30, 0.02), 'teak', 0.015)
# stainless radar arch over the cockpit, raked aft
for s in (1, -1):
    gy, gz = gw(-1.25)
    foot = (-1.15, s * (gy - 0.06), gz + 0.02)
    pts = []
    for k in range(13):
        t = k / 12
        pts.append((foot[0] - 0.45 * t, s * (gy - 0.06 - 0.10 * t ** 2), foot[2] + 1.05 * math.sin(t * math.pi / 2)))
    tube(pts, 0.032, 'steel', 14, name='arch_leg')
    tube([pts[4], (pts[4][0] - 0.0, pts[4][1] - s * 0.0, pts[4][2]), (pts[9][0] + 0.25, pts[9][1], pts[9][2])], 0.018, 'steel', 10, name='arch_brace')
gy, gz = gw(-1.25)
top = [(-1.60, (gy - 0.16) * (1 - 2 * k / 20), gz + 1.07 + 0.04 * (1 - (1 - 2 * k / 20) ** 2)) for k in range(21)]
tube(top, 0.032, 'steel', 14, name='arch_top')
block('arch_light', (-1.60, 0, top[10][2] + 0.06), (0.04, 0.04, 0.04), 'lamp_w', 0.02)
block('radar', (-1.60, 0, top[10][2] + 0.14), (0.22, 0.22, 0.06), 'white', 0.05)
tube([(-1.60, 0.45, top[3][2]), (-1.60, 0.45, top[3][2] + 1.1)], 0.01, 'white', 8, name='antenna')

# bow sun pad on the foredeck, rails, cleats, navigation lights, anchor locker
for k, (x0, x1) in enumerate(((1.80, 2.70), (2.72, 3.25))):
    gy, gz = gw((x0 + x1) / 2)
    hw = gy - 0.28 - 0.12 * k
    block('bow_pad', ((x0 + x1) / 2, 0, deck_z((x0 + x1) / 2, 0) + 0.05), ((x1 - x0) / 2, hw, 0.05), 'cushion', 0.045)
for s in (1, -1):
    rail = []
    for k in range(15):
        x = lerp(1.8, X1 - 0.25, k / 14)
        gy, gz = gw(x)
        rail.append((x, s * (gy - 0.05), gz + 0.32))
    rail.append((X1 - 0.10, s * 0.10, gw(X1 - 0.1)[1] + 0.34))
    tube(rail, 0.0125, 'steel', 10, name='bow_rail')
    for x in (1.85, 2.6, 3.4):
        gy, gz = gw(x); tube([(x, s * (gy - 0.05), gz + 0.01), (x, s * (gy - 0.05), gz + 0.32)], 0.011, 'steel', 8, name='stanchion')
    for x in (3.6, -0.2, X0 + 0.25):
        gy, gz = gw(x)
        block('cleat', (x, s * (gy - 0.07), gz + 0.022), (0.08, 0.018, 0.01), 'steel', 0.008)
    gy, gz = side_point(3.4, 0.6)
    block('nav', (3.4, s * (gy + 0.01), gz), (0.06, 0.008, 0.02), 'lamp_g' if s < 0 else 'lamp_r', 0.006)
block('anchor_hatch', (3.55, 0, deck_z(3.55, 0) + 0.008), (0.25, 0.16, 0.008), 'white', 0.006)
tube([(X1 - 0.05, 0, gw(X1)[1] - 0.02), (X1 + 0.18, 0, gw(X1)[1] - 0.06)], 0.035, 'steel', 12, name='bow_roller')
# the deck teak in the cockpit sole: strips with black seams
for k in range(9):
    y = -0.80 + k * 0.20
    S.obj('sole_teak', [(-3.30, y, SOLE + 0.004), (-0.95, y, SOLE + 0.004), (-0.95, y + 0.18, SOLE + 0.004), (-3.30, y + 0.18, SOLE + 0.004)],
          [(0, 1, 2, 3)], 'teak', C, smooth=False, solidify=0.006)

S.export(C, os.path.join(OUT, 'keylargo27'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'keylargo27', L)
