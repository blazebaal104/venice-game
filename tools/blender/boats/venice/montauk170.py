"""Boston Whaler Montauk 170 - the unsinkable centre-console (5.18 m x 2.11 m) that half the lagoon fishermen and
weekend kids own. Built from scratch here as a subdivision-surface model: a coarse control cage of the hull (a dozen
stations of a dozen points, with the Whaler's famous tri-hull "cathedral" bottom - a centre V between two sponsons that
show at the bow as the Whaler smile) smoothed by Catmull-Clark; the flat, wide deck with its moulded gunwale; the
centre console with the stainless frame and screen; the reversible stern bench; the bow rail; the rub rail.
  python3 montauk170.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.18

S.reset()
M = S.mat
M('white', (0.95, 0.95, 0.93), rough=0.18, coat=0.8)
M('bottom', (0.93, 0.93, 0.91), rough=0.35)
M('blue', (0.10, 0.24, 0.42), rough=0.25, coat=0.6)
M('nonskid', (0.84, 0.85, 0.84), rough=0.85)
M('rubrail', (0.12, 0.13, 0.14), rough=0.5)
M('steel', (0.88, 0.89, 0.91), rough=0.07, metal=1.0, gloss=0.95)
M('cushion', (0.30, 0.33, 0.36), rough=0.5, coat=0.15)
M('glass', (0.6, 0.68, 0.7), rough=0.02, alpha=0.3, gloss=0.95, glass=True)
M('dash', (0.06, 0.06, 0.065), rough=0.5)
M('gauge', (0.92, 0.92, 0.88), rough=0.2, coat=0.9)
M('screen', (0.02, 0.05, 0.08), rough=0.05, coat=1.0, emit=0.2)
M('black', (0.03, 0.03, 0.03), rough=0.4)
M('logo', (0.10, 0.24, 0.42), rough=0.3)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('montauk170')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

# ---------------------------------------------------------------- the cage: station x, then half-section control points
# Each half section (y, z) from the keel to the deck edge: centre V (keel, mid), the tunnel up between hull and sponson,
# the sponson's own keel and outer face, the chine, the topsides, the gunwale.
def cage_section(x):
    u = (x + 2.55) / 5.18                     # 0 transom .. 1 bow
    b = 1.055 * (1 - max(0, u - 0.45) ** 2.2 / 0.55 ** 2.2 * 0.96) if u > 0.45 else 1.055 * (0.93 + 0.07 * u / 0.45)
    b = max(b, 0.03)
    sheer = 0.70 + 0.16 * max(0, u - 0.35) ** 1.8 / 0.65 ** 1.8
    rise = max(0.0, u - 0.55) / 0.45           # the bottom lifts at the bow
    kz = -0.20 + 0.55 * rise ** 1.6
    sp_y = 0.62 * b; sp_z = -0.12 + 0.45 * rise ** 1.4   # sponson keel
    tun_z = kz + 0.10 + 0.04 * rise                          # top of the tunnel between centre hull and sponson
    pts = [(0.0, kz), (0.18 * b, kz + 0.05), (0.36 * b, tun_z), (0.48 * b, sp_z + 0.04), (sp_y, sp_z),
           (0.80 * b, sp_z + 0.06), (0.95 * b, sp_z + 0.16), (1.0 * b, sp_z + 0.30),
           (1.02 * b, (sp_z + 0.30 + sheer) / 2), (1.0 * b, sheer - 0.05), (0.97 * b, sheer)]
    return pts, sheer, b
STATIONS = [-2.55, -2.50, -2.0, -1.2, -0.4, 0.4, 1.1, 1.6, 2.0, 2.3, 2.52, 2.63]
rows = []
for x in STATIONS:
    pts, sh, b = cage_section(x)
    row = [(x, -y, z) for (y, z) in reversed(pts)] + [(x, y, z) for (y, z) in pts[1:]]
    rows.append(row)
# close the bow into a point-ish rounded stem: the last row pulls in
last = rows[-1]; rows[-1] = [(p[0] + 0.02, p[1] * 0.15, p[2]) for p in last]
hv, hf = [], []
quads(hv, hf, rows, flip=False)
n = len(rows[0])
# the transom as a cap (cage face fan)
c0 = len(hv); hv.append((STATIONS[0] - 0.01, 0.0, 0.28))
for i in range(n - 1): hf.append((c0, i + 1, i))
hf.append((c0, 0, n - 1))
hm = []
for r in range(len(rows) - 1):
    for i in range(n - 1):
        z = (rows[r][i][2] + rows[r + 1][i + 1][2]) / 2
        hm.append('bottom' if z < 0.0 else ('blue' if z < 0.11 else 'white'))
hm += ['white'] * n
ob = S.obj('hull', hv, hf, hm, C, sharp=80.0, subdiv=3)

# ---------------------------------------------------------------- deck: inner gunwale moulding, the flat cockpit sole
DECK = 0.30
dv, df, dm = [], [], []
drows = []
for k in range(41):
    x = -2.50 + 5.0 * k / 40
    pts, sh, b = cage_section(x)
    edge = 0.97 * b
    gw = 0.14
    inner = max(edge - gw, 0.02)
    drows.append([(x, edge, sh + 0.005), (x, inner + 0.03, sh + 0.02), (x, inner, sh - 0.05), (x, inner - 0.04, DECK + 0.02), (x, inner - 0.07, DECK),
                  (x, -(inner - 0.07), DECK), (x, -(inner - 0.04), DECK + 0.02), (x, -inner, sh - 0.05), (x, -(inner + 0.03), sh + 0.02), (x, -edge, sh + 0.005)])
quads(dv, df, drows, flip=True)
for r in range(40):
    for i in range(9): dm.append('nonskid' if i == 4 else 'white')
S.obj('deck', dv, df, dm, C, sharp=50.0, subdiv=1)
# the foredeck raised over the anchor locker, aft quarter seats moulded in
fv, ff = [], []
fr = []
for k in range(15):
    x = 1.75 + 0.85 * k / 14
    pts, sh, b = cage_section(x)
    hw = max(0.97 * b - 0.14, 0.02)
    fr.append([(x, hw * (1 - 2 * j / 10), sh + 0.01 + 0.03 * (1 - (1 - 2 * j / 10) ** 2)) for j in range(11)])
quads(fv, ff, fr, flip=True)
pts, sh0, b0 = cage_section(1.75); hw0 = 0.97 * b0 - 0.14
quads(fv, ff, [fr[0], [(1.75, p[1], DECK) for p in fr[0]]])
S.obj('foredeck', fv, ff, 'white', C, sharp=40.0)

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

def block(name, c, h, mt, bev=0.02, sub=0):
    x, y, z = c; a, b, d = h
    v = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev, subdiv=sub)

# rub rail: a black vinyl D-section with a stainless insert, all round the sheer
rail = []
for k in range(80):
    x = -2.52 + 5.12 * k / 79
    pts, sh, b = cage_section(x)
    rail.append((x, 0.975 * b + 0.025, sh - 0.01))
rail_s = [(p[0], -p[1], p[2]) for p in reversed(rail)]
rod(rail + [(2.66, 0.0, cage_section(2.6)[1] - 0.01)] + rail_s, 0.026, 'rubrail', 10, name='rubrail')
rod([(p[0], p[1] + 0.02, p[2]) for p in rail[::2]] , 0.008, 'steel', 6, name='rub_insert')
rod([(p[0], p[1] - 0.02, p[2]) for p in rail_s[::2]], 0.008, 'steel', 6, name='rub_insert')

# the centre console: a moulded box with a raked top, the stainless frame and a tinted screen, a grab rail
CX = 0.15
cv, cf = [], []
prof = [(-0.30, 0.0), (-0.30, 0.86), (-0.22, 0.92), (0.20, 0.98), (0.30, 0.80), (0.34, 0.0)]
rr = []
for k in range(7):
    y = 0.34 * (1 - 2 * k / 6)
    rr.append([(CX + px * (1 - 0.06 * abs(y) / 0.34), y, DECK + pz) for (px, pz) in prof])
quads(cv, cf, rr)
for end, fl in ((rr[0], False), (rr[-1], True)):
    c0 = len(cv); cv.append((CX, end[0][1], DECK + 0.45))
    idx = [cv.index(p) for p in end]
    for a, b in zip(idx[:-1], idx[1:]): cf.append((c0, b, a) if not fl else (c0, a, b))
S.obj('console', cv, cf, 'white', C, sharp=35.0, bevel=0.02)
block('dash', (CX - 0.02, 0, DECK + 0.96), (0.20, 0.30, 0.006), 'dash', 0.004)
block('mfd', (CX + 0.02, 0.10, DECK + 0.97), (0.09, 0.11, 0.004), 'screen', 0.003)
for yy in (-0.10, -0.22):
    rod([(CX - 0.06, yy, DECK + 0.965), (CX - 0.06, yy, DECK + 0.975)], 0.035, 'gauge', 14, name='gauge')
wc = (CX - 0.40, -0.05, DECK + 0.95)
rod([(wc[0] - 0.17 * math.sin(a) * 0.5, wc[1] + 0.17 * math.cos(a), wc[2] + 0.17 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.015, 'black', 10, True, 'wheel')
rod([wc, (CX - 0.30, -0.05, DECK + 0.90)], 0.026, 'steel', 12, name='hub')
rod([(CX - 0.30, 0.26, DECK + 0.80), (CX - 0.42, 0.26, DECK + 0.95)], 0.010, 'steel', 8, name='throttle')
ws = []
for q in range(2):
    ws.append([(CX + 0.22 - q * 0.10, 0.36 * (1 - 2 * k / 10), DECK + 0.98 + q * 0.30 - 0.03 * abs(1 - 2 * k / 10)) for k in range(11)])
gv, gf = [], []; quads(gv, gf, ws); S.obj('screen', gv, gf, 'glass', C, solidify=0.006)
frame = [(CX - 0.32, 0.40, DECK + 0.40), (CX - 0.30, 0.40, DECK + 1.05), (CX + 0.12, 0.40, DECK + 1.30), (CX + 0.12, -0.40, DECK + 1.30), (CX - 0.30, -0.40, DECK + 1.05), (CX - 0.32, -0.40, DECK + 0.40)]
rod(frame, 0.014, 'steel', 8, name='console_frame')
# the reversible stern bench, the backrest swinging on its stainless frame; cushions
block('bench', (-0.80, 0, DECK + 0.22), (0.24, 0.70, 0.22), 'white', 0.03)
block('bench_cush', (-0.80, 0, DECK + 0.48), (0.24, 0.68, 0.045), 'cushion', 0.04)
block('back_cush', (-0.98, 0, DECK + 0.74), (0.04, 0.66, 0.14), 'cushion', 0.035)
for yy in (-0.66, 0.66):
    rod([(-0.80, yy, DECK + 0.46), (-0.95, yy, DECK + 0.70), (-1.00, yy, DECK + 0.88)], 0.012, 'steel', 8, name='back_arm')
# bow rail (bow pulpit) on stanchions, cleats, the bow eye and lights, the stern well
for s in (1, -1):
    pts_ = []
    for k in range(13):
        x = 1.20 + 1.20 * k / 12
        p, sh, b = cage_section(x)
        pts_.append((x, s * (0.97 * b - 0.07), sh + 0.38))
    pts_.append((2.50, 0.0, cage_section(2.5)[1] + 0.38))
    rod(pts_, 0.013, 'steel', 10, name='bow_rail')
    for x in (1.25, 1.85, 2.35):
        p, sh, b = cage_section(x)
        rod([(x, s * (0.97 * b - 0.07), sh + 0.01), (x, s * (0.97 * b - 0.07), sh + 0.38)], 0.012, 'steel', 8, name='stanchion')
    for x in (2.25, -2.30):
        p, sh, b = cage_section(x)
        block('cleat', (x, s * (0.97 * b - 0.09), sh + 0.03), (0.06, 0.013, 0.01), 'steel', 0.006)
    p, sh, b = cage_section(2.15)
    block('nav', (2.15, s * (0.97 * b - 0.02), sh + 0.03), (0.04, 0.02, 0.018), 'lamp_r' if s > 0 else 'lamp_g', 0.006)
block('anchor_hatch', (2.05, 0, cage_section(2.05)[1] + 0.05), (0.22, 0.20, 0.008), 'white', 0.006)
rod([(-2.35, 0.55, cage_section(-2.35)[1]), (-2.35, 0.55, cage_section(-2.35)[1] + 0.9)], 0.01, 'steel', 8, name='stern_pole')
block('stern_lamp', (-2.35, 0.55, cage_section(-2.35)[1] + 0.93), (0.022, 0.022, 0.032), 'lamp_w', 0.014)
block('splashwell', (-2.33, 0, DECK + 0.20), (0.16, 0.55, 0.20), 'white', 0.03)
block('ob_pad', (-2.58, 0, 0.55), (0.03, 0.20, 0.14), 'white', 0.01)
# the Whaler logo panel on both bows (a blue plate)
for s in (1, -1):
    p, sh, b = cage_section(1.6)
    block('logo', (1.6, s * (1.0 * b + 0.003), sh - 0.20), (0.22, 0.002, 0.04), 'logo', 0.0)

S.export(C, os.path.join(OUT, 'montauk170'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'montauk170', L)
