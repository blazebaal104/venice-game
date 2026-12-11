"""The working boats of Venice and the outboard engines, as pure-python geometry for build_fleet.py (Blender).
Same conventions as taxi_geo: +X bow, +Y port, +Z up, waterline z = 0, metres; Parts with per-face material names.

  mototopo(lod)   the big delivery boat: 14 m x 3.6 m, deep open hold, the pilot standing aft at a little console,
                  hydraulic crane, engine hatch over a big diesel, tyres hung along the sides, cargo on pallets
  outboard(lod)   a 115 hp four-stroke outboard (transom bracket at x = 0, z = 0, the leg hanging aft and down):
                  rounded cowl, lower cowl, midsection, anti-ventilation plate, gearcase with skeg, 3-blade prop"""
import math
from taxi_geo import Part, tube, box, cyl, revolve, lerp, clamp, smoothstep


def _sub(a, b): return (a[0] - b[0], a[1] - b[1], a[2] - b[2])
def _norm(a):
    l = math.sqrt(a[0] ** 2 + a[1] ** 2 + a[2] ** 2) or 1.0
    return (a[0] / l, a[1] / l, a[2] / l)
def _cross(a, b): return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def sweep_rect(name, path, hw, hh, mat, part=None, up=(0, 0, 1), caps=True):
    """a rectangular section (half width hw across, half height hh along 'up') swept along a path"""
    p = part or Part(name, smooth=False)
    rows = []
    n = len(path)
    for i in range(n):
        a, b = path[max(i - 1, 0)], path[min(i + 1, n - 1)]
        t = _norm(_sub(b, a)); s = _norm(_cross(up, t)); u = _cross(t, s)
        c = path[i]
        rows.append([tuple(c[k] + sx * hw * s[k] + sy * hh * u[k] for k in range(3)) for sx, sy in ((1, -1), (1, 1), (-1, 1), (-1, -1))])
    base = p.grid(rows, lambda r, i: mat, closed_u=True)
    if caps:
        p.face([base + j for j in range(4)][::-1], mat)
        p.face([base + (n - 1) * 4 + j for j in range(4)], mat)
    return p


def torus_y(name, c, R, r, mat, segs=(14, 6), part=None):
    """a tyre: ring of radius R (tube radius r) in the x-z plane, axis along y"""
    p = part or Part(name, sharp=70.0)
    rows = []
    for i in range(segs[0] + 1):
        a = 2 * math.pi * i / segs[0]
        ca, sa = math.cos(a), math.sin(a)
        rows.append([(c[0] + (R + r * math.cos(2 * math.pi * j / segs[1])) * ca, c[1] + r * math.sin(2 * math.pi * j / segs[1]),
                      c[2] + (R + r * math.cos(2 * math.pi * j / segs[1])) * sa) for j in range(segs[1])])
    p.grid(rows, lambda a, b: mat, closed_u=True)
    return p


def slab(name, pts, y0, y1, mat, part=None, axis='y'):
    """a flat plate: the outline pts (in x-z for axis 'y', x-y for axis 'z') extruded between y0 and y1"""
    p = part or Part(name, smooth=False)
    def P(a, b, c):
        return (a, c, b) if axis == 'y' else (a, b, c)
    n = len(pts)
    A = [p.add_v(P(u, v, y0)) for (u, v) in pts]
    B = [p.add_v(P(u, v, y1)) for (u, v) in pts]
    flip = axis == 'z'
    f0 = A[::-1] if not flip else A
    f1 = B if not flip else B[::-1]
    p.face(f0, mat); p.face(f1, mat)
    for i in range(n):
        j = (i + 1) % n
        q = (A[i], A[j], B[j], B[i])
        p.face(q if not flip else q[::-1], mat)
    return p


def torus_z(name, c, R, r, mat, segs=(14, 5), part=None):
    """a coil of rope lying flat on deck"""
    p = part or Part(name, sharp=70.0)
    rows = []
    for i in range(segs[0] + 1):
        a = 2 * math.pi * i / segs[0]
        rows.append([(c[0] + (R + r * math.cos(2 * math.pi * j / segs[1])) * math.cos(a),
                      c[1] + (R + r * math.cos(2 * math.pi * j / segs[1])) * math.sin(a),
                      c[2] + r * math.sin(2 * math.pi * j / segs[1])) for j in range(segs[1])])
    p.grid(rows, lambda a, b: mat, closed_u=True, flip=True)
    return p


# ====================================================================================================== mototopo
MT_L = 14.0; MT_XT = -7.0; MT_HB = 1.80
MT_FLOOR = 0.12            # the hold's floor (laden: the hull sits low, the hold is deep)
MT_XH0, MT_XH1 = -3.3, 4.6   # the hold: aft and forward bulkheads
MT_WALL = 0.075            # planking thickness (bulwark inside)
MT_RAKE = 0.55             # how far the bottom of the transom sits forward of its top


def mt_u(x): return (x - MT_XT) / MT_L

def mt_ys(x):
    """half breadth at the sheer: full amidships, a fine bow, the stern drawn in towards a narrower transom"""
    u = mt_u(x)
    w = MT_HB
    if u < 0.16: w *= 0.80 + 0.20 * math.sin(0.5 * math.pi * smoothstep(0.0, 0.16, u))
    if u > 0.58:
        t = clamp((u - 0.58) / 0.42, 0, 1)
        w *= max(0.0, 1 - t ** 2.1) ** 0.62
    return max(w, 0.045)

def mt_zs(x):
    """sheer height: low and laden amidships, a strong sweep up to the bow, a little rise aft"""
    u = mt_u(x)
    return 0.74 + 0.52 * smoothstep(0.62, 1.0, u) ** 1.7 + 0.09 * (1 - smoothstep(0.0, 0.25, u))

def mt_zb(x):
    """bottom (flat, with the forefoot rising into the stem and a little lift under the stern)"""
    u = mt_u(x)
    return -0.58 + 0.12 * (1 - smoothstep(0.0, 0.12, u)) + 0.98 * smoothstep(0.74, 1.0, u) ** 1.5

def mt_section(x, n_side, n_chine, n_bot):
    """half section from the keel (y = 0) to the sheer, as (y, z) points: a near-flat bottom, a soft round bilge,
    flared topsides"""
    ys = mt_ys(x); zs = mt_zs(x); zb = mt_zb(x)
    flare = min(0.24 * (zs - zb) / 1.4, 0.4 * ys)
    yc = ys - flare
    rc = min(0.42, 0.5 * yc, 0.55 * (zs - zb))
    pts = []
    for i in range(n_bot):
        y = (yc - rc) * i / n_bot
        pts.append((y, zb + 0.03 * (y / max(yc, 1e-3))))
    zc = zb + 0.03 * ((yc - rc) / max(yc, 1e-3))
    for i in range(n_chine + 1):
        a = -math.pi / 2 + (math.pi / 2) * (i / n_chine) ** 0.9
        pts.append((yc - rc + rc * math.cos(a), zc + rc + rc * math.sin(a)))
    z0 = zc + rc
    for i in range(1, n_side + 1):
        t = i / n_side
        pts.append((lerp(yc, ys, t ** 1.3), lerp(z0, zs, t)))
    return pts

def mt_rake(x, z):
    """the raked transom: the stern sections lean, bottom forward of the top"""
    w = max(0.0, 1 - (x - MT_XT) / 1.4)
    tz = clamp((z - mt_zb(x)) / max(mt_zs(x) - mt_zb(x), 1e-3), 0, 1)
    return MT_RAKE * (1 - tz) ** 1.3 * w

def mt_band(z, x):
    zs = mt_zs(x)
    if x > MT_XT + MT_L - 1.7:
        return 'antifouling' if z < 0.06 else ('boot' if z < 0.13 else 'mt_topsides')
    if z < 0.06: return 'antifouling'
    if z < 0.13: return 'boot'
    if z > zs - 0.15: return 'mt_band'
    return 'mt_topsides'

def mt_hull(lod):
    hi = lod == 'hi'
    nx = 72 if hi else 24
    ns, nc, nb = (8, 8, 5) if hi else (3, 3, 2)
    xs = [MT_XT + MT_L * (0.5 - 0.5 * math.cos(math.pi * i / nx)) for i in range(nx + 1)]
    xs[-1] = MT_XT + MT_L - 0.002
    p = Part('mt_hull', sharp=40.0)
    rows = []
    for x in xs:
        half = mt_section(x, ns, nc, nb)
        full = [(x + mt_rake(x, z), -y, z) for (y, z) in reversed(half)] + [(x + mt_rake(x, z), y, z) for (y, z) in half[1:]]
        rows.append(full)
    zs_rows = [[q[2] for q in r] for r in rows]
    p.grid(rows, lambda r, i: mt_band(0.5 * (zs_rows[r][i] + zs_rows[r][i + 1]), xs[r]), flip=False)
    t = rows[0]
    c = (sum(q[0] for q in t) / len(t), 0.0, sum(q[2] for q in t) / len(t))
    ci = p.add_v(c)
    idx = [p.add_v(q) for q in t]
    for k in range(len(idx) - 1):
        z = 0.5 * (t[k][2] + t[k + 1][2])
        p.face((ci, idx[k + 1], idx[k]), 'antifouling' if z < 0.06 else 'mt_transom')
    p.face((idx[-1], idx[0], ci), 'mt_transom')
    return p, xs

def mt_inner_y(x, z):
    """the inside face of the bulwark at height z"""
    zs = mt_zs(x); fl = 0.24 * (zs - mt_zb(x)) / 1.4
    k = clamp((z - MT_FLOOR) / max(zs - MT_FLOOR, 1e-3), 0, 1)
    return max(mt_ys(x) - MT_WALL - fl * 0.9 * (1 - k) ** 1.3, 0.02)

def mt_inner(xs, lod):
    """the inside of the bulwarks round the hold and the decks, the capping rail over the sheer, the strakes"""
    p = Part('mt_inner', sharp=40.0)
    xin = [x for x in xs if x <= MT_XT + MT_L - 0.35]
    for sg in (1, -1):
        rows = []
        for x in xin:
            zs = mt_zs(x)
            zf = mt_deck_z(x) if not (MT_XH0 < x < MT_XH1) else MT_FLOOR
            rows.append([(x, sg * mt_inner_y(x, lerp(zf - 0.02, zs, k / 3)), lerp(zf - 0.02, zs, k / 3)) for k in range(4)])
        p.grid(rows, lambda r, i: 'mt_inside', flip=(sg > 0))
    rail = Part('mt_rail', smooth=False)
    path = [(x, mt_ys(x) - MT_WALL * 0.5, mt_zs(x) + 0.035) for x in xin]
    sweep_rect('rail', [(q[0], -q[1], q[2]) for q in reversed(path)] + [(MT_XT + 0.04, -y, mt_zs(MT_XT) + 0.035) for y in [mt_ys(MT_XT) * (1 - 2 * k / 10) for k in range(1, 10)]] + path,
               0.085, 0.035, 'cap_wood', part=rail, caps=True)
    # two rubbing strakes outside: a pale hardwood one under the sheer (keeps the silhouette readable on dark
    # water) and a rubber one lower down where the boat leans on the quays
    for sg in (1, -1):
        pth = [(x, sg * (mt_ys(x) + 0.03), mt_zs(x) - 0.1) for x in xs if MT_XT + 0.2 < x < MT_XT + MT_L - 0.25]
        sweep_rect('strake', pth, 0.035, 0.055, 'strake_wood', part=rail)
        pth = [(x, sg * (mt_ys(x) - 0.02), mt_zs(x) - 0.42) for x in xs if MT_XT + 0.6 < x < MT_XT + MT_L - 1.6]
        sweep_rect('strake2', pth, 0.03, 0.035, 'rubber', part=rail)
    return [p, rail]

def mt_deck_z(x):
    if x <= MT_XH0: return mt_zs(MT_XT) - 0.1
    return mt_zs(x) - 0.1

def mt_decks(lod):
    p = Part('mt_decks', smooth=False)
    n = 30 if lod == 'hi' else 8
    rows = []
    for i in range(n + 1):
        x = lerp(MT_XH0, MT_XH1, i / n)
        w = mt_inner_y(x, MT_FLOOR) + 0.01
        rows.append([(x, -w, MT_FLOOR), (x, 0, MT_FLOOR), (x, w, MT_FLOOR)])
    p.grid(rows, lambda r, i: 'hold_floor', flip=True)
    rows = []
    xs = [lerp(MT_XH1, MT_XT + MT_L - 0.32, i / n) for i in range(n + 1)]
    for x in xs:
        w = mt_inner_y(x, mt_deck_z(x)) + 0.01; z = mt_deck_z(x)
        rows.append([(x, y, z + 0.06 * (1 - (y / max(w, 1e-3)) ** 2)) for y in [-w + 2 * w * k / 6 for k in range(7)]])
    p.grid(rows, lambda r, i: 'deck_paint', flip=True)
    rows = []
    for i in range(n // 2 + 1):
        x = lerp(MT_XT + 0.06, MT_XH0, i / (n // 2))
        z = mt_deck_z(x); w = mt_inner_y(x, z) + 0.01
        rows.append([(x, y, z) for y in [-w + 2 * w * k / 6 for k in range(7)]])
    p.grid(rows, lambda r, i: 'deck_paint', flip=True)
    for x, zt, sg in ((MT_XH1, mt_deck_z(MT_XH1), -1), (MT_XH0, mt_deck_z(MT_XH0), 1)):
        pts = [(x, -mt_inner_y(x, MT_FLOOR), MT_FLOOR), (x, mt_inner_y(x, MT_FLOOR), MT_FLOOR), (x, mt_inner_y(x, zt), zt), (x, -mt_inner_y(x, zt), zt)]
        p.poly(pts, 'mt_inside', flip=(sg > 0))
    if lod == 'hi':
        zd = mt_deck_z(MT_XT)
        for sg in (1, -1):
            for (xa, xb) in ((MT_XT + 0.3, MT_XH0 - 0.05), (MT_XH1 + 0.05, MT_XT + MT_L - 1.2)):
                n2 = 10; pts = [lerp(xa, xb, k / n2) for k in range(n2 + 1)]
                for x0, x1 in zip(pts, pts[1:]):
                    z0 = mt_deck_z(x0) + (0.004 if x0 < 0 else 0.004 + 0.06 * (1 - ((mt_inner_y(x0, mt_deck_z(x0)) - 0.12) / max(mt_inner_y(x0, mt_deck_z(x0)), 1e-3)) ** 2))
                    z1 = mt_deck_z(x1) + (0.004 if x1 < 0 else 0.004 + 0.06 * (1 - ((mt_inner_y(x1, mt_deck_z(x1)) - 0.12) / max(mt_inner_y(x1, mt_deck_z(x1)), 1e-3)) ** 2))
                    ya0 = mt_inner_y(x0, mt_deck_z(x0)); ya1 = mt_inner_y(x1, mt_deck_z(x1))
                    q = [(x0, sg * ya0, z0), (x1, sg * ya1, z1), (x1, sg * (ya1 - 0.12), z1), (x0, sg * (ya0 - 0.12), z0)]
                    p.poly(q, 'grime', flip=(sg < 0))
        p.poly([(-4.45, -0.35, zd + 0.004), (-4.45, 0.25, zd + 0.004), (-4.75, 0.3, zd + 0.004), (-4.8, -0.3, zd + 0.004)], 'oil')
        p.poly([(-3.6, 0.2, zd + 0.003), (-3.6, 1.0, zd + 0.003), (-4.35, 1.0, zd + 0.003), (-4.35, 0.2, zd + 0.003)], 'worn')
    # wear: darker scuffed strips on the hold floor where the trolleys run, and the drain channel
    if lod == 'hi':
        for yy in (-0.55, 0.55):
            box('', ((MT_XH0 + MT_XH1) / 2, yy, MT_FLOOR + 0.002), ((MT_XH1 - MT_XH0) / 2 - 0.1, 0.18, 0.002), 'grime', part=p)
    return p

def mt_fittings(lod):
    hi = lod == 'hi'
    parts = []
    f = Part('mt_fit', smooth=True, sharp=40.0)
    zd = mt_deck_z(MT_XT)
    # engine hatch over the diesel: painted steel, raised lid with a lip, louvres and handles
    box('', (-5.3, 0, zd + 0.16), (0.75, 0.72, 0.16), 'hatch', part=f)
    box('', (-5.3, 0, zd + 0.34), (0.8, 0.77, 0.025), 'hatch', part=f)
    if hi:
        for sg in (1, -1):
            for k in range(6):
                box('', (-5.85 + 0.11 * k, sg * 0.725, zd + 0.18), (0.03, 0.01, 0.075), 'black', part=f)
            cyl('', (-5.3 - 0.18, sg * 0.3, zd + 0.375), (-5.3 + 0.18, sg * 0.3, zd + 0.375), 0.014, 'chrome', segs=6, part=f)
    # the helm: a steel pedestal with a sloped instrument panel, a small windscreen, a canopy on four posts
    cx, cy = -3.8, 0.7
    box('', (cx, cy, zd + 0.42), (0.16, 0.24, 0.42), 'helm_steel', part=f)
    box('', (cx + 0.02, cy, zd + 0.06), (0.2, 0.28, 0.06), 'helm_steel', part=f)     # foot
    if hi:
        box('', (cx + 0.161, cy, zd + 0.45), (0.003, 0.16, 0.22), 'black', part=f)   # locker door
        box('', (cx + 0.166, cy + 0.11, zd + 0.48), (0.006, 0.012, 0.04), 'chrome', part=f)
    f.poly([(cx + 0.16, cy - 0.27, zd + 0.84), (cx + 0.16, cy + 0.27, zd + 0.84), (cx - 0.2, cy + 0.27, zd + 1.02), (cx - 0.2, cy - 0.27, zd + 1.02)], 'dash')
    f.poly([(cx + 0.16, cy - 0.27, zd + 0.84), (cx + 0.16, cy - 0.27, zd + 0.8), (cx - 0.2, cy - 0.27, zd + 0.8), (cx - 0.2, cy - 0.27, zd + 1.02)], 'helm_steel', flip=True)
    f.poly([(cx + 0.16, cy + 0.27, zd + 0.84), (cx + 0.16, cy + 0.27, zd + 0.8), (cx - 0.2, cy + 0.27, zd + 0.8), (cx - 0.2, cy + 0.27, zd + 1.02)], 'helm_steel')
    f.poly([(cx - 0.2, cy - 0.27, zd + 0.8), (cx - 0.2, cy + 0.27, zd + 0.8), (cx - 0.2, cy + 0.27, zd + 1.02), (cx - 0.2, cy - 0.27, zd + 1.02)], 'helm_steel', flip=True)
    box('', (cx, cy, zd + 0.81), (0.17, 0.25, 0.02), 'helm_steel', part=f)
    f.poly([(cx + 0.17, cy - 0.27, zd + 1.0), (cx + 0.17, cy + 0.27, zd + 1.0), (cx + 0.12, cy + 0.27, zd + 1.32), (cx + 0.12, cy - 0.27, zd + 1.32)], 'screen')
    f.poly([(cx + 0.17, cy - 0.27, zd + 1.0), (cx + 0.17, cy + 0.27, zd + 1.0), (cx + 0.12, cy + 0.27, zd + 1.32), (cx + 0.12, cy - 0.27, zd + 1.32)], 'screen', flip=True)
    wc = (cx - 0.3, cy, zd + 1.02)
    ring = [(wc[0] - 0.06 * math.sin(a) * 0.35, wc[1] + 0.2 * math.cos(a), wc[2] + 0.2 * math.sin(a)) for a in [2 * math.pi * k / 24 for k in range(24)]]
    tube('', ring, 0.016, 'black', segs=6, closed=True, part=f)
    for k in range(3):
        a = 2 * math.pi * k / 3 + 0.3
        cyl('', wc, (wc[0], wc[1] + 0.19 * math.cos(a), wc[2] + 0.19 * math.sin(a)), 0.009, 'chrome', segs=5, part=f)
    cyl('', (cx - 0.18, cy, zd + 0.97), wc, 0.025, 'chrome', segs=8, part=f)
    box('', (cx - 0.06, cy - 0.3, zd + 0.86), (0.09, 0.06, 0.07), 'black', part=f)
    cyl('', (cx - 0.06, cy - 0.31, zd + 0.92), (cx - 0.18, cy - 0.31, zd + 1.1), 0.012, 'chrome', segs=6, part=f)
    revolve('', [(0, 0), (0, 0.04), (0.012, 0.012)], (cx - 0.18, cy - 0.31, zd + 1.1), 'lamp_red', segs=8, axis='z', part=f)
    if hi:
        revolve('', [(0, 0), (0, 0.05), (0.045, 0.05), (0.06, 0.028), (0.065, 0)], (cx + 0.02, cy + 0.12, zd + 0.93), 'black', segs=14, axis='z', part=f)
        box('', (cx - 0.04, cy - 0.04, zd + 1.0), (0.05, 0.19, 0.075), 'dash', part=f)          # instrument binnacle
        for k in range(3):
            gx, gy = cx - 0.095, cy - 0.17 + 0.12 * k
            cyl('', (gx + 0.006, gy, zd + 1.0), (gx - 0.004, gy, zd + 1.0), 0.042, 'gauge', segs=14, part=f)
        for k in range(4): box('', (cx - 0.15, cy - 0.18 + 0.07 * k, zd + 1.0), (0.014, 0.012, 0.012), 'lamp_red' if k == 0 else 'chrome', part=f)
    # canopy: four posts, a light frame and the canvas roof; the side lights on its forward posts
    for (px, py) in ((cx + 0.3, cy + 0.42), (cx + 0.3, cy - 0.5), (cx - 0.75, cy + 0.42), (cx - 0.75, cy - 0.5)):
        cyl('', (px, py, zd), (px, py, zd + 2.0), 0.028, 'post_paint', segs=8, part=f)
    box('', (cx - 0.22, cy - 0.04, zd + 2.05), (0.6, 0.53, 0.008), 'canvas', part=f)
    for (ex0, ey0, ex1, ey1) in ((cx + 0.32, cy - 0.59, cx + 0.32, cy + 0.51), (cx - 0.77, cy - 0.59, cx - 0.77, cy + 0.51),
                                 (cx - 0.77, cy + 0.49, cx + 0.32, cy + 0.49), (cx - 0.77, cy - 0.57, cx + 0.32, cy - 0.57)):
        cyl('', (ex0, ey0, zd + 2.02), (ex1, ey1, zd + 2.02), 0.03, 'post_paint', segs=6, part=f)
    box('', (cx + 0.3, cy + 0.45, zd + 1.75), (0.06, 0.012, 0.05), 'lamp_red', part=f)
    box('', (cx + 0.3, cy - 0.53, zd + 1.75), (0.06, 0.012, 0.05), 'lamp_green', part=f)
    # the stern light mast (white all-round light) and the bow light
    cyl('', (-6.55, 0, zd), (-6.55, 0, zd + 2.1), 0.035, 'chrome', segs=10, part=f)
    revolve('', [(0, 0), (0, 0.055), (0.12, 0.05), (0.13, 0)], (-6.55, 0, zd + 2.1), 'lamp', segs=12, axis='z', part=f)
    # bitts (bow and stern), each with a coil of mooring line beside it
    for (bx, by) in ((MT_XT + MT_L - 1.3, 0.0), (-6.6, 0.95), (-6.6, -0.95), (MT_XH1 + 0.4, 0.95), (MT_XH1 + 0.4, -0.95)):
        z0 = mt_deck_z(bx) + (0.06 if bx > 0 else 0)
        cyl('', (bx, by, z0), (bx, by, z0 + 0.32), 0.07, 'black', segs=12, part=f)
        cyl('', (bx, by - 0.14, z0 + 0.24), (bx, by + 0.14, z0 + 0.24), 0.025, 'black', segs=6, part=f)
    if hi:
        for (rx, ry, rz) in ((MT_XT + MT_L - 1.75, 0.35, mt_deck_z(MT_XT + MT_L - 1.75) + 0.08), (-6.2, -0.55, zd)):
            for k in range(3): torus_z('', (rx, ry, rz + 0.03 + 0.045 * k), 0.24 - 0.03 * k, 0.022, 'rope', part=f)
        # a line from the bow bitt over the rail, made up along the deck
        tube('', [(MT_XT + MT_L - 1.3, 0.05, mt_deck_z(MT_XT + MT_L - 1.3) + 0.3), (MT_XT + MT_L - 1.6, 0.25, mt_deck_z(MT_XT + MT_L - 1.6) + 0.12),
                  (MT_XT + MT_L - 1.75, 0.35, mt_deck_z(MT_XT + MT_L - 1.75) + 0.15)], 0.02, 'rope', segs=6, part=f)
    # exhaust through the transom, with a soot stain
    ex = (MT_XT + 0.2, -1.05, 0.42)
    cyl('', (ex[0] + 0.4, ex[1], ex[2]), (ex[0] - 0.12, ex[1], ex[2]), 0.075, 'chrome', segs=12, part=f)
    cyl('', (ex[0] - 0.08, ex[1], ex[2]), (ex[0] - 0.13, ex[1], ex[2]), 0.06, 'black', segs=12, part=f)
    parts.append(f)

    # the crane: a compact knuckle-boom on a slewing base at the aft bulkhead, folded and stowed over the hold
    cr = Part('mt_crane', smooth=True, sharp=40.0)
    bx, by = MT_XH0 + 0.35, -1.12
    z0 = MT_FLOOR
    cyl('', (bx, by, z0), (bx, by, z0 + 0.12), 0.34, 'crane_dark', segs=20, part=cr)
    cyl('', (bx, by, z0 + 0.12), (bx, by, z0 + 0.9), 0.2, 'crane', segs=18, part=cr)
    cyl('', (bx, by, z0 + 0.9), (bx, by, z0 + 1.0), 0.25, 'crane_dark', segs=20, part=cr)
    cyl('', (bx, by, z0 + 1.0), (bx, by, z0 + 1.85), 0.12, 'crane', segs=14, part=cr)
    box('', (bx, by, z0 + 1.9), (0.16, 0.15, 0.1), 'crane', part=cr)
    k1 = (bx + 1.9, by + 0.25, z0 + 2.3)           # the knuckle
    tip = (bx + 2.9, by + 0.45, z0 + 1.55)           # the outer boom folded down forward
    sweep_rect('', [(bx, by, z0 + 1.95), (bx + 1.0, by + 0.12, z0 + 2.2), k1], 0.075, 0.09, 'crane', part=cr)
    sweep_rect('', [k1, ((k1[0] + tip[0]) / 2, (k1[1] + tip[1]) / 2, (k1[2] + tip[2]) / 2 + 0.05), tip], 0.06, 0.075, 'crane', part=cr)
    cyl('', (k1[0], k1[1] - 0.1, k1[2]), (k1[0], k1[1] + 0.1, k1[2]), 0.07, 'crane_dark', segs=10, part=cr)
    # lift ram (column -> main boom) and the knuckle ram (main boom -> outer boom): yellow barrels, chrome rods
    cyl('', (bx + 0.1, by, z0 + 1.15), (bx + 0.55, by + 0.06, z0 + 1.75), 0.055, 'crane', segs=10, part=cr)
    cyl('', (bx + 0.55, by + 0.06, z0 + 1.75), (bx + 0.85, by + 0.1, z0 + 2.12), 0.03, 'chrome', segs=8, part=cr)
    cyl('', (bx + 1.0, by + 0.12, z0 + 2.32), (bx + 1.55, by + 0.2, z0 + 2.42), 0.045, 'crane', segs=10, part=cr)
    cyl('', (bx + 1.55, by + 0.2, z0 + 2.42), (k1[0] + 0.25, k1[1] + 0.05, k1[2] + 0.02), 0.025, 'chrome', segs=8, part=cr)
    if hi:
        for t in (0.25, 0.55):      # hoses along the boom
            tube('', [(bx + 0.2, by - 0.09, z0 + 1.9), (bx + 1.0 * t + 0.3, by + 0.05, z0 + 2.15 + 0.1 * t), (k1[0] - 0.2, k1[1] - 0.08, k1[2] - 0.08)], 0.012, 'black', segs=5, part=cr)
    # hook block on a short cable from the tip
    cyl('', (tip[0], tip[1], tip[2] - 0.05), (tip[0], tip[1], z0 + 1.05), 0.006, 'black', segs=4, part=cr)
    box('', (tip[0], tip[1], z0 + 0.98), (0.07, 0.04, 0.08), 'crane_dark', part=cr)
    tube('', [(tip[0], tip[1], z0 + 0.9), (tip[0] + 0.06, tip[1], z0 + 0.82), (tip[0] + 0.03, tip[1], z0 + 0.74), (tip[0] - 0.03, tip[1], z0 + 0.78)], 0.014, 'crane_dark', segs=6, part=cr)
    parts.append(cr)

    ty = Part('mt_tyres', sharp=70.0)
    for sg in (1, -1):
        for j, x in enumerate(([-5.7, -3.6, -1.0, 0.6, 3.3, 4.9] if sg > 0 else [-5.4, -3.1, -1.5, 1.2, 2.9, 5.1]) if hi else [-4.4, -0.6, 3.0]):
            x += 0.12 * math.sin(j * 2.3 + sg)
            y = sg * (mt_ys(x) + 0.12); z = mt_zs(x) - 0.38 - 0.07 * math.sin(j * 1.7 + 0.5 * sg) - 0.04 * (j % 2)
            torus_y('', (x, y, z), 0.24, 0.09, 'rubber', segs=(16, 6) if hi else (8, 4), part=ty)
            cyl('', (x, sg * (mt_ys(x) + 0.05), z + 0.32), (x, sg * (mt_ys(x) - 0.02), mt_zs(x) + 0.06), 0.012, 'rope', segs=4, part=ty)
    parts.append(ty)

    # running gear: a tapering skeg into the deadwood, shaft, 4-blade propeller, a balanced rudder on its stock
    rg = Part('mt_gear', sharp=40.0)
    zk = mt_zb(-3.0)
    slab('', [(-2.4, zk + 0.02), (-6.2, mt_zb(-6.2) - 0.24), (-6.45, mt_zb(-6.2) - 0.24), (-6.45, mt_zb(-6.45) + 0.02)], -0.05, 0.05, 'antifouling', part=rg)
    cyl('', (-6.0, 0, -0.42), (-6.75, 0, -0.42), 0.04, 'prop_steel', segs=8, part=rg)
    revolve('', [(0, 0), (0, 0.09), (0.16, 0.075), (0.24, 0)], (-6.78, 0, -0.42), 'prop_steel', segs=12, axis='x', part=rg)
    for k in range(4):
        a = 2 * math.pi * k / 4 + 0.4
        c = (-6.68, 0, -0.42); d = (math.cos(a), math.sin(a))
        bl = [(c[0] + 0.07 * s, c[1] + d[0] * r - d[1] * w * s, c[2] + d[1] * r + d[0] * w * s) for (r, s, w) in ((0.07, -1, 0.06), (0.25, -0.9, 0.11), (0.34, -0.2, 0.1), (0.33, 0.5, 0.07), (0.07, 1, 0.06))]
        rg.poly(bl, 'prop_steel'); rg.poly(bl, 'prop_steel', flip=True)
    rud = [(-6.95, -0.6), (-7.24, -0.62), (-7.34, -0.55), (-7.36, -0.12), (-7.28, -0.04), (-6.98, -0.04)]
    slab('', rud, -0.018, 0.018, 'antifouling', part=rg)
    slab('', [(-6.45, mt_zb(-6.45) - 0.24), (-7.0, -0.66), (-7.0, -0.62), (-6.45, mt_zb(-6.45) - 0.18)], -0.03, 0.03, 'prop_steel', part=rg)   # skeg shoe
    for zp in (-0.5, -0.15):     # pintles: the rudder hangs on the raked transom (no stock outside the hull)
        cyl('', (-6.95, 0, zp), (-6.95 + mt_rake(MT_XT, zp) + 0.05, 0, zp), 0.025, 'prop_steel', segs=6, part=rg)
    parts.append(rg)

    if hi:
        parts.append(mt_cargo())
    return parts

def mt_cargo():
    """a day's deliveries: strapped pallets, beverage crates, shrink-wrapped water, gas bottles, a tarp"""
    c = Part('mt_cargo', smooth=False)
    def pallet(x, y):
        for k in range(3): box('', (x, y - 0.45 + 0.45 * k, MT_FLOOR + 0.05), (0.6, 0.05, 0.05), 'pallet', part=c)
        box('', (x, y, MT_FLOOR + 0.115), (0.6, 0.5, 0.015), 'pallet', part=c)
        return MT_FLOOR + 0.13
    # beverage crates (red / yellow, the bottle tops showing), strapped
    z = pallet(-1.6, 0.45)
    for lvl in range(3):
        for i in range(2):
            for j in range(2):
                x0 = -1.6 - 0.29 + 0.58 * i; y0 = 0.45 - 0.24 + 0.48 * j; zz = z + 0.14 + 0.29 * lvl
                box('', (x0, y0, zz), (0.28, 0.23, 0.14), 'crate_red' if i == 0 else 'crate_yellow', part=c)
    box('', (-1.6, 0.45, z + 0.885), (0.585, 0.485, 0.012), 'shrink', part=c)      # wrapped on top
    for sx in (-1.75, -1.45):
        box('', (sx, 0.45, z + 0.88), (0.025, 0.5, 0.005), 'strap', part=c)
        for sy in (-0.055, 0.955):
            box('', (sx, sy, z + 0.44), (0.025, 0.005, 0.44), 'strap', part=c)
    # shrink-wrapped mineral water
    z = pallet(0.2, -0.4)
    for lvl in range(2):
        for i in range(3):
            for j in range(2):
                box('', (0.2 - 0.4 + 0.4 * i, -0.4 - 0.22 + 0.44 * j, z + 0.17 + 0.34 * lvl), (0.19, 0.21, 0.16), 'shrink', part=c)
    box('', (0.2, -0.4, z + 0.69), (0.61, 0.45, 0.012), 'shrink', part=c)
    # gas bottles
    for k in range(4):
        x = 2.0 + 0.3 * k; y = 0.8
        cyl('', (x, y, MT_FLOOR), (x, y, MT_FLOOR + 0.62), 0.13, 'gas', segs=12, part=c)
        cyl('', (x, y, MT_FLOOR + 0.62), (x, y, MT_FLOOR + 0.72), 0.05, 'chrome', segs=8, part=c)
    # a load under a green tarp, roped down
    tz = MT_FLOOR + 0.5
    box('', (2.6, -0.45, MT_FLOOR + 0.25), (0.5, 0.42, 0.25), 'tarp', part=c)
    c.poly([(2.1, -0.87, tz), (3.1, -0.87, tz), (3.0, -0.45, tz + 0.08), (2.2, -0.45, tz + 0.08)], 'tarp')
    c.poly([(2.2, -0.45, tz + 0.08), (3.0, -0.45, tz + 0.08), (3.1, -0.03, tz), (2.1, -0.03, tz)], 'tarp')
    for sx in (2.35, 2.85):
        tube('', [(sx, -0.9, MT_FLOOR + 0.05), (sx, -0.88, tz + 0.02), (sx, -0.45, tz + 0.1), (sx, -0.02, tz + 0.02), (sx, 0.0, MT_FLOOR + 0.05)], 0.012, 'rope', segs=4, part=c)
    for k in range(2):
        box('', (-0.6 + 0.45 * k, 0.9, MT_FLOOR + 0.18), (0.2, 0.15, 0.18), 'carton', part=c)
    return c

def mt_side_y(x, z):
    pts = mt_section(x, 8, 8, 5)
    for (y0, z0), (y1, z1) in zip(pts, pts[1:]):
        if z0 <= z <= z1 and z1 > z0:
            return y0 + (y1 - y0) * (z - z0) / (z1 - z0)
    return pts[-1][0]

def mt_skin(lod):
    """what a working hull's side tells: plating seams, scuppers with rust run below, rust under the bitts' chocks,
    scuffs where the tyres rub - thin quads laid 6 mm off the side"""
    p = Part('mt_skin', smooth=False)
    def quad(x0, x1, z0, z1, sg, mat, off=0.006):
        pts = [(x0, z0), (x1, z0), (x1, z1), (x0, z1)]
        q = [(x, sg * (mt_side_y(x, z) + off), z) for (x, z) in pts]
        p.poly(q, mat, flip=(sg < 0))
    for sg in (1, -1):
        for k, x in enumerate([-5.4, -4.2, -3.0, -1.8, -0.6, 0.6, 1.8, 3.0, 4.2]):     # plate seams
            quad(x - 0.012, x + 0.012, 0.15, mt_zs(x) - 0.17, sg, 'seam')
        quad(-6.2, 5.0, 0.33, 0.35, sg, 'seam')                                       # a longitudinal seam
        for x in (-4.6, -2.0, 0.4, 2.8):                                              # scuppers + rust run
            z = mt_zs(x) - 0.2
            quad(x - 0.09, x + 0.09, z - 0.05, z + 0.02, sg, 'black', 0.008)
            quad(x - 0.05, x + 0.04, 0.16, z - 0.05, sg, 'rust', 0.007)
            quad(x - 0.02, x + 0.07, 0.3, z - 0.07, sg, 'rust_light', 0.0075)
        for x in ([-5.7, -3.6, -1.0, 0.6, 3.3, 4.9] if sg > 0 else [-5.4, -3.1, -1.5, 1.2, 2.9, 5.1]):    # tyre rubs
            z = mt_zs(x) - 0.42
            quad(x - 0.32, x + 0.32, z - 0.24, z + 0.24, sg, 'scuff', 0.0065)
        for x in (-6.55, 4.95):                                                       # rust under the chocks
            z = mt_zs(x) - 0.17
            quad(x - 0.03, x + 0.05, 0.3, z, sg, 'rust', 0.007)
    return p

def mototopo(lod='hi'):
    hull, xs = mt_hull(lod)
    parts = [hull] + mt_inner(xs, lod) + [mt_decks(lod)] + mt_fittings(lod)
    if lod == 'hi':
        parts.append(mt_skin(lod))
    return parts

MT_REG = dict(x=MT_XT + MT_L - 2.3, z=mt_zs(MT_XT + MT_L - 2.3) - 0.3)   # registration on the bow


# ====================================================================================================== outboard
# The Yamaha F115 (F115B, 1.8 L four-cylinder four-stroke) on a 20" shaft, at its real size: 825 mm long, ~500 mm wide,
# 1609 mm tall. Yamaha grey. No logos (the game shows its power: 115). x: 0 at the transom face, aft = -x; z: 0 at the transom top.
OB_Z_SPLIT = 0.40      # the split line between the top cowl and the lower cowl (apron)
OB_Z_APRON = 0.24      # bottom of the apron
OB_Z_TOP = 0.80         # Yamaha F115 (L): 1609 mm overall, 516 mm of it under the transom top
OB_CL = 0.62            # top cowl length (overall 825 mm with the bracket)
OB_Z_PLATE = -0.51     # anti-ventilation plate: 20" under the transom top
OB_Z_GEAR = -0.66      # gearcase (prop shaft) centre line

def ob_cowl_section(t, lod):
    """half width, bottom, top of the top cowl at t 0 (front) .. 1 (back)"""
    w = 0.215 + 0.03 * math.sin(math.pi * clamp(t * 1.05, 0, 1))
    w *= 1 - 0.22 * smoothstep(0.7, 1.0, t)
    zt = OB_Z_TOP - 0.05 * (1 - smoothstep(0.0, 0.45, t)) ** 2 - 0.13 * smoothstep(0.4, 1.0, t) ** 1.3
    return w, OB_Z_SPLIT, zt

def _rounded_loft(p, xs_fn, sec_fn, nt, nr, mat_fn, close_front=True, close_back=True, back_round=0, caps=None):
    """loft of superellipse sections; sec_fn(t) -> (x, half width, z bottom, z top, e_top, e_bottom)"""
    rows = []
    ts = [i / nt for i in range(nt + 1)]
    for t in ts:
        x, w, z0, z1, et, eb = sec_fn(t)
        row = []
        for k in range(nr):
            a = 2 * math.pi * k / nr
            ca, sa = math.cos(a), math.sin(a)
            e = et if sa > 0 else eb
            y = w * math.copysign(abs(ca) ** e, ca)
            zc = (z0 + z1) / 2; hz = (z1 - z0) / 2
            z = zc + hz * math.copysign(abs(sa) ** e, sa)
            row.append((x, y, z))
        rows.append(row)
    # a rounded back: a few rows shrinking towards the centre, stepping back
    if back_round:
        last = rows[-1]; cx = last[0][0]; cy = 0.0; cz = sum(q[2] for q in last) / nr
        steps = [(0.92, 0.02), (0.8, 0.035), (0.62, 0.045)][-back_round:] if back_round < 3 else [(0.95, 0.015), (0.86, 0.03), (0.72, 0.042), (0.56, 0.05)]
        for s, dx in steps:
            rows.append([(cx - dx, cy + (q[1] - cy) * s, cz + (q[2] - cz) * s) for q in last])
    p.grid(rows, mat_fn(rows), closed_u=True, flip=True)
    for r_i, fl, on in ((0, False, close_front), (len(rows) - 1, True, close_back)):
        if not on: continue
        q_ = caps if caps is not None else p          # flat-shaded caps (a smooth fan pinches into an X)
        rw = rows[r_i]
        ids = [q_.add_v(q) for q in rw]
        q_.face(ids[::-1] if fl else ids, mat_fn(rows)(r_i if r_i < len(rows) - 1 else r_i - 1, 0))
    return rows

def outboard(lod='hi', hp=115):
    hi = lod == 'hi'
    parts = []
    nt, nr = (26, 32) if hi else (8, 10)
    caps = Part('ob_caps', smooth=False)
    # ---- top cowl: gloss, tall, rounded, the top sloping down to the back, a rounded tail
    c = Part('ob_cowl', sharp=70.0)
    def top_sec(t):
        w, z0, z1 = ob_cowl_section(t, lod)
        return (-0.08 - OB_CL * t, w, z0, z1, 0.3, 0.45)
    _rounded_loft(c, None, top_sec, nt, nr, lambda rows: (lambda r, i: 'ob_cowl'), back_round=3 if hi else 1, caps=caps)
    parts.append(c)
    # ---- lower cowl (apron): satin grey, a touch narrower, its own panel line
    a = Part('ob_apron', sharp=70.0)
    def apron_sec(t):
        w, _, _ = ob_cowl_section(t, lod)
        return (-0.08 - OB_CL * t, w, OB_Z_APRON, OB_Z_SPLIT, 0.45, 0.35)
    _rounded_loft(a, None, apron_sec, nt, nr, lambda rows: (lambda r, i: 'ob_lower'), back_round=3 if hi else 1, caps=caps)
    parts.append(a); parts.append(caps)
    # the split line: a thin silver band
    s = Part('ob_band', sharp=55.0)
    def band_sec(t):
        w, _, _ = ob_cowl_section(t, lod)
        return (-0.08 - OB_CL * t, w + 0.0002, OB_Z_SPLIT - 0.0015, OB_Z_SPLIT + 0.0015, 0.08, 0.08)
    _rounded_loft(s, None, band_sec, nt, nr, lambda rows: (lambda r, i: 'ob_seam'), close_front=False, close_back=False)
    parts.append(s)

    m = Part('ob_leg', sharp=75.0)
    def foil(z, xc, chord, th):
        """a streamlined section at height z (rounded nose forward = +x, fine tail aft)"""
        n = 28 if hi else 8
        pts = []
        for k in range(n):
            u = 2 * math.pi * k / n
            xx = xc + (chord / 2) * math.cos(u)
            f = (xx - (xc - chord / 2)) / chord           # 0 tail .. 1 nose
            half = th * (1.4 * math.sqrt(max(f, 0)) * (1 - f) + 0.15) / 0.75
            pts.append((xx, half * math.sin(u) / max(0.35, abs(math.sin(u))) * min(1.0, abs(math.sin(u)) * 2.0) if abs(math.sin(u)) > 1e-6 else 0.0, z))
        return pts
    # exhaust housing: one smooth loft from under the apron down to the plate, narrowing
    rows = []
    for zz, xc, ch, th in ((OB_Z_APRON + 0.01, -0.34, 0.52, 0.19), (0.1, -0.335, 0.48, 0.17), (-0.06, -0.345, 0.46, 0.155), (-0.3, -0.335, 0.42, 0.15), (OB_Z_PLATE + 0.01, -0.33, 0.42, 0.16)):
        rows.append(foil(zz, xc, ch, th))
    m.grid(rows, lambda r, i: 'ob_leg', closed_u=True)
    # anti-ventilation plate (attached, rounded tail) and the trim tab / anode under it
    pl = [(-0.12, -0.2), (-0.56, -0.21), (-0.66, -0.13), (-0.69, 0.0), (-0.66, 0.13), (-0.56, 0.21), (-0.12, 0.2)]
    slab('', pl, OB_Z_PLATE - 0.016, OB_Z_PLATE + 0.012, 'ob_leg', part=m, axis='z')
    slab('', [(-0.5, -0.03), (-0.62, -0.03), (-0.62, 0.03), (-0.5, 0.03)], OB_Z_PLATE - 0.05, OB_Z_PLATE - 0.008, 'anode', part=m, axis='z')
    # gearcase strut and torpedo, skeg
    rows = [foil(OB_Z_PLATE, -0.32, 0.34, 0.06), foil(OB_Z_GEAR, -0.3, 0.36, 0.045)]
    m.grid(rows, lambda r, i: 'ob_leg', closed_u=True)
    revolve('', [(0, 0), (0, 0.05), (0.06, 0.085), (0.28, 0.092), (0.44, 0.075), (0.52, 0.0)], (-0.49, 0, OB_Z_GEAR), 'ob_leg', segs=16 if hi else 6, axis='x', part=m)
    slab('', [(-0.2, OB_Z_GEAR - 0.05), (-0.44, OB_Z_GEAR - 0.05), (-0.38, OB_Z_GEAR - 0.18), (-0.3, OB_Z_GEAR - 0.18)], -0.012, 0.012, 'ob_leg', part=m)
    if hi:   # water intake slots on both sides of the strut
        for sg in (1, -1):
            for k in range(4):
                box('', (-0.22 - 0.035 * k, sg * 0.047, OB_Z_GEAR + 0.08), (0.008, 0.004, 0.04), 'black', part=m)
        # cooling tell-tale, rear air-intake louvres on the cowl's tail
        cyl('', (-0.5, -0.235, OB_Z_APRON + 0.12), (-0.5, -0.248, OB_Z_APRON + 0.12), 0.01, 'chrome', segs=8, part=m)
        for k in range(3):
            box('', (-0.715 + 0.004 * k, 0, OB_Z_SPLIT + 0.035 + 0.025 * k), (0.012, 0.1 - 0.012 * k, 0.006), 'black', part=m)   # rear intake slots under the lip
        box('', (-0.67, 0.12, OB_Z_SPLIT - 0.01), (0.01, 0.025, 0.02), 'chrome', part=m)        # cowl latch
        for k in range(5):
            box('', (-0.56 - 0.022 * k, 0, OB_Z_TOP - 0.1 - 0.027 * k), (0.008, 0.12 - 0.008 * k, 0.006), 'black', part=m)
    parts.append(m)

    # ---- propeller: hub cone and three cupped blades of ~14" (0.36 m) diameter
    pr = Part('ob_prop', sharp=50.0)
    revolve('', [(0, 0.0), (0, 0.05), (-0.13, 0.046), (-0.2, 0.02), (-0.22, 0.0)], (-0.5, 0, OB_Z_GEAR), 'prop_black', segs=14 if hi else 6, axis='x', part=pr)
    for k in range(3):
        a0 = 2 * math.pi * k / 3
        bl = []
        for (r, s) in ((0.045, -1.0), (0.12, -1.0), (0.16, -0.8), (0.178, -0.55), (0.186, -0.25), (0.186, 0.05), (0.18, 0.35), (0.165, 0.62), (0.14, 0.85), (0.1, 0.98), (0.045, 1.0)):
            ang = a0 + 0.85 * s
            bl.append((-0.58 + 0.1 * s - 0.035 * (r / 0.185), r * math.cos(ang), OB_Z_GEAR + r * math.sin(ang)))
        # a blade with thickness: two faces 14 mm apart along the shaft, and the edge between them
        b2 = [(q[0] - 0.014, q[1], q[2]) for q in bl]
        pr.poly(bl, 'prop_black'); pr.poly(b2, 'prop_black', flip=True)
        for i in range(len(bl) - 1): pr.poly([bl[i], bl[i + 1], b2[i + 1], b2[i]], 'prop_black'); pr.poly([bl[i], bl[i + 1], b2[i + 1], b2[i]], 'prop_black', flip=True)
    cyl('', (-0.7, 0, OB_Z_GEAR), (-0.76, 0, OB_Z_GEAR), 0.035, 'chrome', segs=10, part=pr)          # prop nut
    cyl('', (-0.48, 0, OB_Z_GEAR), (-0.5, 0, OB_Z_GEAR), 0.06, 'black', segs=12, part=pr)          # thrust washer
    parts.append(pr)

    # ---- the transom bracket: two clamp plates over the transom, the swivel bracket, tilt tube, two trim rams
    b = Part('ob_bracket', smooth=False)
    for sg in (1, -1):
        # the cast clamp brackets: tall, narrow, curved at the back
        slab('', [(0.04, 0.08), (-0.12, 0.1), (-0.2, 0.04), (-0.24, -0.08), (-0.22, -0.3), (-0.14, -0.4), (-0.04, -0.4), (-0.01, -0.2)], sg * 0.15 - 0.018, sg * 0.15 + 0.018, 'ob_bracket', part=b)
        slab('', [(0.04, 0.08), (0.1, 0.08), (0.1, -0.12), (0.04, -0.12)], sg * 0.15 - 0.018, sg * 0.15 + 0.018, 'ob_bracket', part=b)
        cyl('', (0.11, sg * 0.15, -0.06), (0.11, sg * 0.15, -0.02), 0.025, 'black', segs=8, part=b)                 # transom bolt heads
    # the power trim and tilt unit between them: the body, two trim rams and the tilt cylinder, chrome rods
    box('', (-0.1, 0, -0.27), (0.06, 0.1, 0.11), 'ob_bracket', part=b)
    for yy in (-0.07, 0.07):
        cyl('', (-0.1, yy, -0.2), (-0.15, yy, -0.06), 0.03, 'ob_bracket', segs=10, part=b)
        cyl('', (-0.15, yy, -0.06), (-0.18, yy, 0.0), 0.014, 'chrome', segs=8, part=b)
    cyl('', (-0.08, 0, -0.32), (-0.13, 0, -0.02), 0.04, 'ob_bracket', segs=12, part=b)
    cyl('', (-0.13, 0, -0.02), (-0.17, 0, 0.1), 0.018, 'chrome', segs=8, part=b)
    cyl('', (-0.06, -0.2, 0.06), (-0.06, 0.2, 0.06), 0.035, 'ob_bracket', segs=12, part=b)                    # tilt tube
    box('', (-0.21, 0, 0.12), (0.06, 0.12, 0.2), 'ob_bracket', part=b)                                         # swivel bracket
    box('', (-0.12, 0, -0.33), (0.05, 0.17, 0.03), 'ob_bracket', part=b)                                       # cross member
    # remote steering: a short link at the tilt tube, low, to the cable ram on the transom
    cyl('', (-0.16, 0.05, 0.08), (0.04, 0.12, 0.08), 0.013, 'chrome', segs=6, part=b)
    if hi:
        tube('', [(-0.16, 0.1, OB_Z_APRON + 0.05), (-0.04, 0.14, 0.18), (0.1, 0.16, 0.12)], 0.018, 'black', segs=6, part=b)
        tube('', [(-0.16, 0.05, OB_Z_APRON + 0.04), (-0.02, 0.09, 0.16), (0.1, 0.11, 0.1)], 0.014, 'black', segs=6, part=b)
    parts.append(b)
    return parts

# where the hp decals go: (x, z) centre and size on the cowl's sides and back
OB_DECALS = dict(side=(-0.38, 0.6, 0.12), back=(-0.7397, 0.53, 0.075))
