"""Cofano Brube Spazio 520 - the Venetian "car": the beamy fibreglass outboard boat built at San Giuliano, 5.20 m x 2.0 m.
Modelled from scratch with its own method: every section is a superellipse whose half-width, depth and exponent are
functions along the boat - a boxy, soft-chined section amidships turning into a round, full bow (the cofano's bow is
plump, not knifey) - swept along the length and closed by a raked transom with the outboard notch. A wide navy
sheer band, the bow "cofano" (the hood-like moulded foredeck with its locker lid), the low centre console with a
screen, the bench behind it, the aft bench with the fuel locker, teak-capped gunwales, a grey rubbing strake.
  python3 cofano520.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.20
XT, XB = -2.55, 2.65

def ss(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)
def lp(a, b, t): return a + (b - a) * t

def half_w(x):            # half beam at the sheer: full aft, a fine straight-tapering entry to a sharp stem
    t = max(0.0, (x + 0.5) / (XB + 0.5))
    return 1.0 * (1 - t ** 1.7) * (0.94 + 0.06 * ss(XT, -0.8, x)) + 0.01
def sheer_z(x): return 0.66 + 0.16 * ss(0.3, XB, x) ** 1.8          # an almost straight sheer, a gentle lift forward
def keel_z(x): return -0.22 + (sheer_z(XB) - 0.05 + 0.22) * max(0.0, (x - 0.9) / (XB - 0.9)) ** 1.12   # flat keel, then a straight ramp up to the stem head
def expo(x): return lp(3.2, 1.6, ss(0.0, XB, x))         # forward the sections turn into a V         # superellipse exponent: boxy aft, round forward
def vee(x): return 0.10 + 0.10 * ss(0.0, XB, x)          # a shallow V pressed into the bottom

NA = 40
def section(x):
    """port half from the keel (a = 0) round to the sheer (a = pi/2): y = w |sin a|^(2/n), z = depth curve"""
    w = half_w(x); zt = sheer_z(x); zb = keel_z(x); n = expo(x); h = zt - zb
    pts = []
    for k in range(NA + 1):
        a = (math.pi / 2) * k / NA
        y = w * math.sin(a) ** (2 / n)
        z = zt - h * math.cos(a) ** (2 / n)
        z += vee(x) * (y / max(w, 1e-3)) * (1 - math.sin(a) ** 6) * 0.5     # the V: bottom rises outward
        pts.append((y, z))
    # a little flare at the top: the last points move out
    pts = [(y + 0.05 * (z - zb) / max(h, 0.01) ** 1 * (k / NA) ** 4, z) for k, (y, z) in enumerate(pts)]
    return pts

S.reset()
M = S.mat
M('white', (0.95, 0.95, 0.93), rough=0.18, coat=0.8)
M('navy', (0.05, 0.13, 0.34), rough=0.2, coat=0.8)
M('bottom', (0.92, 0.92, 0.90), rough=0.35)
M('antifoul', (0.10, 0.17, 0.38), rough=0.6)
M('grey', (0.80, 0.82, 0.82), rough=0.8)
M('teak', (0.55, 0.38, 0.20), rough=0.55, grain=((0.42, 0.27, 0.13), (0.66, 0.48, 0.28), (0.3, 45, 45)))
M('rub', (0.45, 0.47, 0.49), rough=0.6)
M('steel', (0.88, 0.89, 0.91), rough=0.07, metal=1.0, gloss=0.95)
M('glass', (0.60, 0.68, 0.70), rough=0.02, alpha=0.3, gloss=0.95, glass=True)
M('dash', (0.05, 0.05, 0.055), rough=0.5)
M('gauge', (0.92, 0.92, 0.88), rough=0.2, coat=0.9)
M('cush', (0.92, 0.90, 0.84), rough=0.5, coat=0.15)
M('black', (0.03, 0.03, 0.03), rough=0.4)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('cofano520')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

NX = 140
XS = [XT + (XB - XT) * (0.5 - 0.5 * math.cos(math.pi * j / NX)) for j in range(NX + 1)]
rows = []
for x in XS:
    sec = section(x)
    rk = 0.18 * (1 - ss(XT, XT + 0.05, x))          # the transom rakes aft at the top
    zb = keel_z(x)
    rows.append([(x - rk * (z - zb) / 0.9, -y, z) for (y, z) in reversed(sec)] + [(x - rk * (z - zb) / 0.9, y, z) for (y, z) in sec[1:]])
V, F, FM = [], [], []
quads(V, F, rows)
n = len(rows[0])
for r in range(len(rows) - 1):
    for i in range(n - 1):
        z = (rows[r][i][2] + rows[r + 1][i + 1][2] + rows[r][i + 1][2] + rows[r + 1][i][2]) / 4
        k = (NA - 1 - i) if i < NA else (i - NA)          # face index round the half section, 0 at the keel
        FM.append('antifoul' if z < 0.0 else ('navy' if k >= NA - 7 else 'white'))
# the transom, with the outboard notch cut low in the middle (the motor sits in it)
tr = rows[0]
ci = len(V); V.append((XT - 0.05, 0, 0.2))
for i in range(n - 1): F.append((ci, i + 1, i)); FM.append('white' if tr[i][2] > 0.0 else 'antifoul')
F.append((ci, 0, n - 1)); FM.append('white')
S.obj('hull', V, F, FM, C, sharp=60.0, subdiv=1)

# inner liner: the same section shrunk in, down to the sole; a light grey moulding
SOLE = 0.12
iv, ifc, im = [], [], []
irows = []
for x in XS[3:-18]:
    sec = section(x)
    w = half_w(x)
    row = []
    for (y, z) in sec:
        yy = max(0.0, y - 0.05); zz = max(SOLE, z + 0.03)
        row.append((yy, zz))
    irows.append([(x, -y, z) for (y, z) in reversed(row)] + [(x, y, z) for (y, z) in row[1:]])
quads(iv, ifc, irows, flip=True)
for r in range(len(irows) - 1):
    for i in range(len(irows[0]) - 1):
        z = max(irows[r][i][2], irows[r + 1][i + 1][2])
        im.append('grey' if z <= SOLE + 1e-4 else 'white')
S.obj('liner', iv, ifc, im, C, sharp=40.0)
# gunwale tops: a moulded flat with a teak cap, joining the hull to the liner
for side in (1, -1):
    rr = []
    for x in XS[3:-18]:
        sec = section(x); y, z = sec[-1]
        rr.append([(x, side * (y + 0.005), z + 0.004), (x, side * (y - 0.055), z + 0.004)])
    v, f = [], []; quads(v, f, rr, flip=(side < 0)); S.obj('gunwale', v, f, 'white', C, smooth=False)
    rr = [[(p[0][0], p[0][1] - side * 0.012, p[0][2] + 0.016), (p[1][0], p[1][1] + side * 0.005, p[1][2] + 0.016)] for p in rr]
    v, f = [], []; quads(v, f, rr, flip=(side < 0)); S.obj('teak_cap', v, f, 'teak', C, smooth=False, solidify=0.012)

def rod(pts, r, mt, segs=10, closed=False, name='rod', flat=1.0):
    vs = [Vector(p) for p in pts]; nP = len(vs); prev = None; rings = []
    for i in range(nP):
        a = vs[(i - 1) % nP] if closed else vs[max(i - 1, 0)]; b = vs[(i + 1) % nP] if closed else vs[min(i + 1, nP - 1)]
        t = (b - a).normalized()
        if prev is None:
            ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0)); prev = t.cross(ref).cross(t).normalized()
        nrm = (prev - t * prev.dot(t)).normalized(); prev = nrm; bi = t.cross(nrm)
        rings.append([tuple(vs[i] + r * (math.cos(2 * math.pi * k / segs) * nrm + flat * math.sin(2 * math.pi * k / segs) * bi)) for k in range(segs)])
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

def inner_w(x, z):
    best = 0.0
    for (y, zz) in section(x):
        if zz <= z: best = max(best, y)
    return best - 0.07

# the rubbing strake all round, the bow "cofano": a domed foredeck over the bow locker with its lid and the cleat
rub = []
for x in XS[1:-2]:
    y, z = section(x)[-1]; rub.append((x, y + 0.02, z - 0.03))
rod(rub + [(XB + 0.01, 0, sheer_z(XB) - 0.03)] + [(p[0], -p[1], p[2]) for p in reversed(rub)], 0.026, 'rub', 10, name='rubstrake', flat=0.7)
FD = 1.30
fd = []
for x in XS:
    if x < FD: continue
    y, z = section(x)[-1]
    fd.append([(x, y * (1 - 2 * j / 14), z + 0.01 + 0.07 * (1 - (1 - 2 * j / 14) ** 2) * min(1, y / 0.5)) for j in range(15)])
fv, ff = [], []; quads(fv, ff, fd, flip=True)
bk = fd[0]
quads(fv, ff, [bk, [(FD, max(-1.0, min(1.0, p[1] / max(abs(bk[0][1]), 1e-3))) * inner_w(FD, SOLE + 0.02), SOLE) for p in bk]])
S.obj('cofano_deck', fv, ff, 'white', C, sharp=45.0, subdiv=1)
lid = [(1.75 + 0.28 * math.cos(a), 0.30 * math.sin(a), sheer_z(1.75) + 0.085) for a in [2 * math.pi * k / 32 for k in range(32)]]
rod(lid, 0.012, 'grey', 8, True, 'lid_seam')
block('lid_handle', (1.75, 0, sheer_z(1.75) + 0.095), (0.06, 0.015, 0.008), 'steel', 0.005)
block('bow_cleat', (2.35, 0, sheer_z(2.35) + 0.06), (0.07, 0.014, 0.012), 'steel', 0.006)
block('bow_light', (2.15, 0, sheer_z(2.15) + 0.085), (0.05, 0.05, 0.02), 'steel', 0.012)
block('bow_r', (2.18, 0.03, sheer_z(2.15) + 0.095), (0.03, 0.012, 0.012), 'lamp_r', 0.004)
block('bow_g', (2.18, -0.03, sheer_z(2.15) + 0.095), (0.03, 0.012, 0.012), 'lamp_g', 0.004)
# the low centre console with a screen and the wheel, the bench seat behind it (with a cooler under)
CX = 0.35
block('console', (CX, 0, SOLE + 0.36), (0.26, 0.30, 0.36), 'white', 0.05)
block('console_dash', (CX - 0.08, 0, SOLE + 0.74), (0.18, 0.28, 0.03), 'dash', 0.02)
for yy in (0.14, 0.02):
    rod([(CX - 0.16, yy, SOLE + 0.765), (CX - 0.16, yy, SOLE + 0.775)], 0.035, 'gauge', 14, name='gauge')
wc = (CX - 0.38, -0.12, SOLE + 0.80)
rod([(wc[0] - 0.16 * math.sin(a) * 0.5, wc[1] + 0.16 * math.cos(a), wc[2] + 0.16 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.015, 'black', 10, True, 'wheel')
rod([wc, (CX - 0.25, -0.12, SOLE + 0.74)], 0.024, 'steel', 12, name='hub')
rod([(CX - 0.18, 0.26, SOLE + 0.70), (CX - 0.30, 0.30, SOLE + 0.84)], 0.010, 'steel', 8, name='throttle')
ws = []
for q in range(2):
    ws.append([(CX + 0.18 - q * 0.12 - 0.05 * (1 - (1 - 2 * k / 10) ** 2) * 0, 0.33 * (1 - 2 * k / 10), SOLE + 0.78 + q * 0.30) for k in range(11)])
gv, gf = [], []; quads(gv, gf, ws); S.obj('screen', gv, gf, 'glass', C, solidify=0.006)
rod(ws[1], 0.010, 'steel', 8, name='screen_top')
rod([(CX - 0.27, 0.34, SOLE + 0.35), (CX - 0.27, 0.34, SOLE + 0.62), (CX + 0.25, 0.34, SOLE + 0.62)], 0.012, 'steel', 8, name='grab')
rod([(CX - 0.27, -0.34, SOLE + 0.35), (CX - 0.27, -0.34, SOLE + 0.62), (CX + 0.25, -0.34, SOLE + 0.62)], 0.012, 'steel', 8, name='grab')
block('helm_bench', (CX - 0.75, 0, SOLE + 0.22), (0.20, 0.42, 0.22), 'white', 0.03)
block('helm_cush', (CX - 0.75, 0, SOLE + 0.48), (0.21, 0.44, 0.05), 'cush', 0.04)
# aft bench across the stern over the fuel locker, with teak top and cushion; the outboard well behind it
xa = XT + 0.45
block('aft_bench', (xa, 0, SOLE + 0.22), (0.22, inner_w(xa, SOLE + 0.05) - 0.02, 0.22), 'white', 0.03)
block('aft_top', (xa, 0, SOLE + 0.455), (0.23, inner_w(xa, 0.45) - 0.04, 0.015), 'teak', 0.006)
block('aft_cush', (xa + 0.02, 0, SOLE + 0.50), (0.20, inner_w(xa, 0.45) - 0.12, 0.035), 'cush', 0.03)
block('well', (XT + 0.12, 0, SOLE + 0.20), (0.10, 0.36, 0.20), 'grey', 0.02)
block('ob_pad', (XT - 0.10, 0, sheer_z(XT) - 0.14), (0.035, 0.20, 0.14), 'white', 0.01)
# side lockers / shelves along the cockpit, cleats, the stern light, a rail aft
for side in (1, -1):
    block('shelf', (-0.6, side * (inner_w(-0.6, 0.4) - 0.06), 0.40), (0.85, 0.06, 0.012), 'teak', 0.004)
    for x in (-2.25, 1.1):
        y, z = section(x)[-1]
        block('cleat', (x, side * (y - 0.03), z + 0.04), (0.06, 0.012, 0.01), 'steel', 0.006)
    y, z = section(-2.0)[-1]
    rod([(-2.35, side * (y - 0.03), z + 0.02), (-2.30, side * (y - 0.03), z + 0.26), (-1.70, side * (y - 0.03), z + 0.26), (-1.65, side * (y - 0.03), z + 0.02)], 0.012, 'steel', 8, name='aft_rail')
rod([(-2.40, -0.5, sheer_z(-2.4) + 0.02), (-2.40, -0.5, sheer_z(-2.4) + 0.85)], 0.01, 'steel', 8, name='stern_pole')
block('stern_lamp', (-2.40, -0.5, sheer_z(-2.4) + 0.88), (0.022, 0.022, 0.032), 'lamp_w', 0.014)
# the Brube-style stripe decal: a thin white line in the navy band
for side in (1, -1):
    pts = []
    for x in XS[6:-12:2]:
        sec = section(x); zs = sheer_z(x)
        y = max(yy for (yy, zz) in sec if zz <= zs - 0.08)
        pts.append((x, side * (y + 0.004), zs - 0.08))
    rod(pts, 0.008, 'white', 6, name='pinstripe', flat=0.3)

S.export(C, os.path.join(OUT, 'cofano520'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'cofano520', L)
