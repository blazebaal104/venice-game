"""Selemar 570 Open - the honest Italian 5.70 m x 2.25 m open boat of the Venetian mainland marinas: deep cockpit, a raised
foredeck you can stand on, a centre console under a folding bimini.
Modelled from scratch with Coons patches: each half of the hull is one bilinearly blended Coons surface spanned by its
four boundary curves - the keel line, the sheer line, the transom edge and the stem - with the chine pressed in as a
crease by a second patch between keel and chine; the bottom is a separate patch between keel and chine. A pale sand
sheer band, a moulded rubbing strake, the console, the bimini on its folding stainless bows with the canvas, the bench.
  python3 selemar570.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.70
XT, XB = -2.75, 2.95

def ss(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)
def V3(a): return Vector(a)

# boundary curves of the port half, each a function of u (0 aft .. 1 fwd) or of v (0 low .. 1 high)
ZTIP = 1.00
def keel(u):                  # flat keel, then a straight ramp up to the stem head
    x = XT + (XB - 0.06 - XT) * u
    return V3((x, 0.0, -0.30 + (ZTIP - 0.05 + 0.30) * max(0.0, (u - 0.62) / 0.38) ** 1.12))
def chine(u):
    x = XT + (XB - 0.05 - XT) * u
    t = max(0.0, (u - 0.38) / 0.62)
    y = 0.95 * (1 - t ** 1.5) + 0.004
    return V3((x, y, 0.0 + (ZTIP - 0.04) * max(0.0, (u - 0.58) / 0.42) ** 1.12))
def sheer(u):                 # an almost straight sheer with a gentle lift forward
    x = XT + (XB - XT) * u
    t = max(0.0, (u - 0.35) / 0.65)
    y = 1.12 * (1 - t ** 1.7) + 0.005
    return V3((x, y, 0.70 + (ZTIP - 0.70) * ss(0.3, 1.0, u) ** 1.9))
def stem(v, lo, hi):          # straight raked stem from (lo) to (hi)
    return lo.lerp(hi, v)
def transom(v, lo, hi):
    return lo.lerp(hi, v) + V3((-0.12 * v, 0, 0)) * 0 + V3((0, 0.03 * math.sin(math.pi * v), 0))

def coons(c0, c1, d0, d1, u, v):
    """c0(u) bottom edge, c1(u) top edge, d0(v) aft edge, d1(v) fwd edge"""
    P00, P10, P01, P11 = c0(0), c0(1), c1(0), c1(1)
    return ((1 - v) * c0(u) + v * c1(u) + (1 - u) * d0(v) + u * d1(v)
            - ((1 - u) * (1 - v) * P00 + u * (1 - v) * P10 + (1 - u) * v * P01 + u * v * P11))

S.reset()
M = S.mat
M('white', (0.95, 0.95, 0.94), rough=0.16, coat=0.9)
M('sand', (0.86, 0.80, 0.66), rough=0.18, coat=0.9)
M('bottom', (0.20, 0.22, 0.26), rough=0.6)
M('nonskid', (0.86, 0.85, 0.80), rough=0.85)
M('rub', (0.20, 0.21, 0.22), rough=0.5)
M('steel', (0.88, 0.89, 0.91), rough=0.07, metal=1.0, gloss=0.95)
M('canvas', (0.86, 0.80, 0.66), rough=0.85, gloss=0.08)
M('cush', (0.86, 0.80, 0.66), rough=0.5, coat=0.15)
M('glass', (0.6, 0.68, 0.70), rough=0.02, alpha=0.3, gloss=0.95, glass=True)
M('dash', (0.05, 0.05, 0.055), rough=0.5)
M('gauge', (0.92, 0.92, 0.88), rough=0.2, coat=0.9)
M('black', (0.03, 0.03, 0.03), rough=0.4)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('selemar570')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

NU, NVB, NVS = 140, 14, 20
UU = [0.5 - 0.5 * math.cos(math.pi * j / NU) for j in range(NU + 1)]
V, F, FM = [], [], []
for side in (1, -1):
    m = lambda p: (p.x, side * p.y, p.z)
    # bottom patch: keel -> chine, closed aft by the transom bottom, fwd by the forefoot (degenerate to the stem foot)
    rows = []
    for u in UU:
        rows.append([m(coons(keel, chine, lambda v: keel(0).lerp(chine(0), v), lambda v: keel(1).lerp(chine(1), v), u, v)) for v in [k / NVB for k in range(NVB + 1)]])
    b0 = len(F); quads(V, F, rows, flip=(side > 0))
    for r in range(NU):
        for k in range(NVB): FM.append('bottom' if rows[r][k][2] < 0.03 else 'white')
    # topsides patch: chine -> sheer, aft edge the transom, fwd edge the raked stem
    rows = []
    for u in UU:
        row = []
        for v in [k / NVS for k in range(NVS + 1)]:
            p = coons(chine, sheer, lambda vv: transom(vv, chine(0), sheer(0)), lambda vv: stem(vv, chine(1), sheer(1)), u, v)
            p.y += 0.035 * math.sin(math.pi * v) * (1 - ss(0.8, 1.0, u))         # full, slightly flared topsides
            row.append(m(p))
        rows.append(row)
    quads(V, F, rows, flip=(side > 0))
    for r in range(NU):
        for k in range(NVS): FM.append('sand' if k >= NVS - 5 else 'white')
# transom face
tr = []
for k in range(NVB + 1): tr.append(keel(0).lerp(chine(0), k / NVB))
for k in range(1, NVS + 1): tr.append(transom(k / NVS, chine(0), sheer(0)))
ring = [(p.x, p.y, p.z) for p in tr] + [(p.x, -p.y, p.z) for p in reversed(tr[1:])]
ci = len(V); V.append((XT - 0.01, 0, 0.3)); base = len(V); V.extend(ring)
for i in range(len(ring) - 1): F.append((ci, base + i, base + i + 1)); FM.append('white')
S.obj('hull', V, F, FM, C, sharp=30.0, subdiv=1)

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

def gun(x):
    u = (x - XT) / (XB - XT); p = sheer(max(0, min(1, u))); return p.y, p.z
def chine_at(x):
    u = (x - XT) / (XB - 0.05 - XT); p = chine(max(0, min(1, u))); return p.y, p.z
# deck moulding: gunwale tops and the cockpit liner with a sole, the raised foredeck forward
SOLE = 0.26; FD = 1.45
dv, df, dm = [], [], []
rr = []
for k in range(101):
    x = XT + 0.03 + (FD - XT - 0.03) * k / 100
    y, z = gun(x); cy, cz = chine_at(x)
    yi = y - 0.15; yb = min(yi - 0.03, cy + (y - cy) * max(0.0, (SOLE - cz) / max(z - cz, 0.01)) - 0.06)
    rr.append([(x, y, z), (x, y - 0.02, z + 0.015), (x, yi, z + 0.015), (x, yi - 0.01, z - 0.04), (x, yb, SOLE), (x, 0, SOLE),
               (x, -yb, SOLE), (x, -(yi - 0.01), z - 0.04), (x, -yi, z + 0.015), (x, -(y - 0.02), z + 0.015), (x, -y, z)])
quads(dv, df, rr, flip=True)
for r in range(100):
    for i in range(10): dm.append('nonskid' if i in (4, 5) else 'white')
S.obj('deck', dv, df, dm, C, sharp=40.0)
fd = []
for k in range(41):
    x = FD + (XB - 0.02 - FD) * k / 40
    y, z = gun(x)
    fd.append([(x, y * (1 - 2 * j / 12), z + 0.01 + 0.03 * (1 - (1 - 2 * j / 12) ** 2)) for j in range(13)])
fv, ff = [], []; quads(fv, ff, fd, flip=True)
yF, zF = gun(FD); cyF, czF = chine_at(FD)
ybF = min(yF - 0.18, cyF + (yF - cyF) * max(0.0, (SOLE - czF) / max(zF - czF, 0.01)) - 0.06)
quads(fv, ff, [fd[0], [(FD, ybF * p[1] / max(abs(fd[0][0][1]), 1e-3), SOLE) for p in fd[0]]])
S.obj('foredeck', fv, ff, 'nonskid', C, sharp=40.0)
# rub strake, bow roller and anchor locker hatch, bow rail
pts = [(x, gun(x)[0] + 0.022, gun(x)[1] - 0.02) for x in [XT + 0.02 + (XB - 0.04 - XT) * k / 70 for k in range(71)]]
rod(pts + [(XB + 0.01, 0, gun(XB)[1] - 0.01)] + [(p[0], -p[1], p[2]) for p in reversed(pts)], 0.024, 'rub', 10, name='rubstrake')
block('hatch', (2.15, 0, gun(2.15)[1] + 0.045), (0.28, 0.26, 0.01), 'white', 0.008)
rod([(XB - 0.30, 0, gun(XB - 0.3)[1] + 0.05), (XB - 0.02, 0, gun(XB)[1] + 0.04)], 0.022, 'steel', 12, name='bow_roller')
for s in (1, -1):
    rail = [(x, s * (gun(x)[0] - 0.06), gun(x)[1] + 0.35) for x in [1.5 + 1.25 * k / 10 for k in range(11)]]
    rod(rail + [(XB - 0.12, 0, gun(XB - 0.12)[1] + 0.37)], 0.013, 'steel', 10, name='bow_rail')
    for x in (1.55, 2.1, 2.6):
        rod([(x, s * (gun(x)[0] - 0.06), gun(x)[1]), (x, s * (gun(x)[0] - 0.06), gun(x)[1] + 0.35)], 0.011, 'steel', 8, name='stanchion')
    for x in (2.5, XT + 0.25, -0.4):
        block('cleat', (x, s * (gun(x)[0] - 0.06), gun(x)[1] + 0.025), (0.06, 0.014, 0.01), 'steel', 0.006)
    y, z = gun(2.2); block('nav', (2.2, s * (y + 0.01), z - 0.06), (0.05, 0.006, 0.018), 'lamp_r' if s > 0 else 'lamp_g', 0.004)
# console with a screen, gauges, wheel; the bench seat behind it; the aft bench with a backrest
CX = 0.40
block('console', (CX, 0, SOLE + 0.42), (0.28, 0.32, 0.42), 'white', 0.05)
block('dash', (CX - 0.10, 0, SOLE + 0.86), (0.18, 0.30, 0.025), 'dash', 0.015)
for yy in (0.16, 0.04, -0.08):
    rod([(CX - 0.18, yy, SOLE + 0.89), (CX - 0.18, yy, SOLE + 0.90)], 0.032, 'gauge', 14, name='gauge')
wc = (CX - 0.44, -0.16, SOLE + 0.90)
rod([(wc[0] - 0.16 * math.sin(a) * 0.5, wc[1] + 0.16 * math.cos(a), wc[2] + 0.16 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.015, 'black', 10, True, 'wheel')
rod([wc, (CX - 0.30, -0.16, SOLE + 0.84)], 0.024, 'steel', 12, name='hub')
ws = [[(CX + 0.22 - q * 0.10, 0.34 * (1 - 2 * k / 8), SOLE + 0.88 + q * 0.30) for k in range(9)] for q in range(2)]
gv, gf = [], []; quads(gv, gf, ws); S.obj('screen', gv, gf, 'glass', C, solidify=0.006)
rod(ws[1], 0.009, 'steel', 8, name='screen_top')
block('helm_bench', (CX - 0.85, 0, SOLE + 0.22), (0.22, 0.50, 0.22), 'white', 0.03)
block('helm_cush', (CX - 0.85, 0, SOLE + 0.48), (0.23, 0.50, 0.05), 'cush', 0.04)
xa = XT + 0.45
block('aft_bench', (xa, 0, SOLE + 0.21), (0.25, gun(xa)[0] - 0.25, 0.21), 'white', 0.03)
block('aft_cush', (xa + 0.02, 0, SOLE + 0.46), (0.24, gun(xa)[0] - 0.27, 0.05), 'cush', 0.04)
block('aft_back', (XT + 0.18, 0, SOLE + 0.66), (0.04, gun(XT + 0.18)[0] - 0.28, 0.15), 'cush', 0.035)
# the bimini: three folding stainless bows over the console and the helm bench, the sand canvas stretched over them
BX = [CX - 1.20, CX - 0.55, CX + 0.15]
bows = []
for i, bx in enumerate(BX):
    y, z = gun(bx)
    hb = y - 0.05
    arc = [(bx + 0.06 * math.sin(math.pi * k / 16) * (i - 1), hb * math.cos(math.pi * k / 16), z + 0.02 + 1.20 * math.sin(math.pi * k / 16) ** 0.25 + 0.06 * (i - 1)) for k in range(17)]
    rod(arc, 0.012, 'steel', 8, name='bimini_bow')
    bows.append(arc)
cv, cf = [], []
rr = []
for k in range(17):
    rr.append([(bows[0][k][0] + (bows[2][k][0] - bows[0][k][0]) * t, bows[0][k][1] + (bows[2][k][1] - bows[0][k][1]) * t,
               bows[0][k][2] + (bows[2][k][2] - bows[0][k][2]) * t + 0.01 - 0.025 * math.sin(math.pi * t * 2) ** 2) for t in [q / 12 for q in range(13)]])
quads(cv, cf, rr[2:15])
S.obj('bimini', cv, cf, 'canvas', C, solidify=0.008, subdiv=1)
for k in (2, 14):
    for b, ang in ((bows[0], -1), (bows[2], 1)):
        p = b[k]; rod([p, (p[0] + 0.45 * ang, p[1] * 1.02, gun(p[0])[1] + 0.02)], 0.005, 'steel', 6, name='strap')
# transom: outboard pad, a ladder, a stern light
block('ob_pad', (XT - 0.04, 0, 0.52), (0.035, 0.22, 0.15), 'white', 0.01)
for yy in (0.55, 0.75):
    rod([(XT + 0.05, yy, gun(XT)[1]), (XT - 0.12, yy, gun(XT)[1] + 0.02), (XT - 0.16, yy, -0.25)], 0.011, 'steel', 8, name='ladder')
for k in range(3):
    rod([(XT - 0.14, 0.55, 0.25 - 0.2 * k), (XT - 0.14, 0.75, 0.25 - 0.2 * k)], 0.013, 'steel', 8, name='rung')
rod([(XT + 0.25, -0.8, gun(XT + 0.25)[1]), (XT + 0.25, -0.8, gun(XT + 0.25)[1] + 0.85)], 0.01, 'steel', 8, name='stern_pole')
block('stern_lamp', (XT + 0.25, -0.8, gun(XT + 0.25)[1] + 0.88), (0.022, 0.022, 0.032), 'lamp_w', 0.014)

S.export(C, os.path.join(OUT, 'selemar570'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'selemar570', L)
