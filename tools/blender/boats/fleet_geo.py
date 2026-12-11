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


# ====================================================================================================== mototopo
MT_L = 14.0; MT_XT = -7.0; MT_HB = 1.80
MT_FLOOR = 0.22            # the hold's floor
MT_XH0, MT_XH1 = -3.3, 4.6   # the hold: aft and forward bulkheads
MT_WALL = 0.075            # planking thickness (bulwark inside)


def mt_u(x): return (x - MT_XT) / MT_L

def mt_ys(x):
    """half breadth at the sheer"""
    u = mt_u(x)
    w = MT_HB
    if u < 0.12: w *= 0.86 + 0.14 * smoothstep(0.0, 0.12, u)
    if u > 0.58:
        t = clamp((u - 0.58) / 0.42, 0, 1)
        w *= max(0.0, 1 - t ** 2.1) ** 0.62
    return max(w, 0.045)

def mt_zs(x):
    """sheer height: a strong sweep up to the bow, a little rise aft"""
    u = mt_u(x)
    return 0.92 + 0.55 * smoothstep(0.62, 1.0, u) ** 1.7 + 0.10 * (1 - smoothstep(0.0, 0.25, u))

def mt_zb(x):
    """bottom (flat, with the forefoot rising into the stem)"""
    u = mt_u(x)
    return -0.52 + 0.06 * (1 - smoothstep(0.0, 0.08, u)) + 0.95 * smoothstep(0.74, 1.0, u) ** 1.5

def mt_section(x, n_side, n_chine, n_bot):
    """half section from the keel (y = 0) to the sheer, as (y, z) points"""
    ys = mt_ys(x); zs = mt_zs(x); zb = mt_zb(x)
    flare = min(0.16 * (zs - zb) / 1.45, 0.45 * ys)
    yc = ys - flare
    rc = min(0.22, 0.45 * yc, 0.4 * (zs - zb))
    pts = []
    for i in range(n_bot):                       # flat bottom, a hint of deadrise
        y = (yc - rc) * i / n_bot
        pts.append((y, zb + 0.025 * (y / max(yc, 1e-3))))
    zc = zb + 0.025 * ((yc - rc) / max(yc, 1e-3))
    for i in range(n_chine + 1):                 # the round bilge
        a = -math.pi / 2 + (math.pi / 2) * i / n_chine
        pts.append((yc - rc + rc * math.cos(a), zc + rc + rc * math.sin(a)))
    z0 = zc + rc
    for i in range(1, n_side + 1):               # topsides, flaring out to the sheer
        t = i / n_side
        pts.append((lerp(yc, ys, t ** 1.4), lerp(z0, zs, t)))
    return pts

def mt_band(z, x):
    zs = mt_zs(x)
    if z < 0.06: return 'antifouling'
    if z < 0.13: return 'boot'
    if z > zs - 0.16: return 'mt_band'
    return 'mt_topsides'

def mt_hull(lod):
    hi = lod == 'hi'
    nx = 70 if hi else 24
    ns, nc, nb = (8, 6, 5) if hi else (3, 2, 2)
    xs = [MT_XT + MT_L * (0.5 - 0.5 * math.cos(math.pi * i / nx)) for i in range(nx + 1)]
    xs[-1] = MT_XT + MT_L - 0.002
    p = Part('mt_hull', sharp=40.0)
    rows = []
    for x in xs:
        half = mt_section(x, ns, nc, nb)
        full = [(x, -y, z) for (y, z) in reversed(half)] + [(x, y, z) for (y, z) in half[1:]]
        rows.append(full)
    zs_rows = [[q[2] for q in r] for r in rows]
    p.grid(rows, lambda r, i: mt_band(0.5 * (zs_rows[r][i] + zs_rows[r][i + 1]), xs[r]), flip=False)
    # transom: a flat plate closing the stern section
    t = rows[0]
    c = (MT_XT, 0.0, sum(q[2] for q in t) / len(t))
    ci = p.add_v(c)
    idx = [p.add_v(q) for q in t]
    for k in range(len(idx) - 1):
        z = 0.5 * (t[k][2] + t[k + 1][2])
        p.face((ci, idx[k + 1], idx[k]), 'antifouling' if z < 0.06 else 'mt_transom')
    p.face((idx[-1], idx[0], ci), 'mt_transom')
    return p, xs

def mt_inner(xs, lod):
    """the inside of the bulwarks round the hold and the decks, the capping rail over the sheer"""
    p = Part('mt_inner', sharp=40.0)
    xin = [x for x in xs if x <= MT_XT + MT_L - 0.35]
    for sg in (1, -1):
        rows = []
        for x in xin:
            ys = mt_ys(x) - MT_WALL; zs = mt_zs(x)
            zf = mt_deck_z(x) if not (MT_XH0 < x < MT_XH1) else MT_FLOOR
            zb = max(zf - 0.02, mt_zb(x) + 0.2)
            fl = 0.16 * (zs - mt_zb(x)) / 1.45
            col = []
            for k in range(4):
                z = lerp(zb, zs, k / 3)
                y = ys - fl * (1 - k / 3) ** 1.4 * 0.9
                col.append((x, sg * max(y, 0.02), z))
            rows.append(col)
        p.grid(rows, lambda r, i: 'mt_inside', flip=(sg > 0))
    # capping rail along each sheer (varnished wood), joined round the stern
    path = [(x, mt_ys(x) - MT_WALL * 0.5, mt_zs(x) + 0.035) for x in xin]
    rail = Part('mt_rail', smooth=False)
    sweep_rect('rail', [(q[0], -q[1], q[2]) for q in reversed(path)] + [(MT_XT + 0.04, -y, mt_zs(MT_XT) + 0.035) for y in [mt_ys(MT_XT) * (1 - 2 * k / 10) for k in range(1, 10)]] + path,
               0.085, 0.035, 'cap_wood', part=rail, caps=True)
    # rubbing strake outside, a little under the sheer
    for sg in (1, -1):
        pth = [(x, sg * (mt_ys(x) + 0.03), mt_zs(x) - 0.12) for x in xs if x < MT_XT + MT_L - 0.25]
        sweep_rect('strake', pth, 0.035, 0.05, 'rubber', part=rail)
    return [p, rail]

def mt_deck_z(x):
    if x <= MT_XH0: return mt_zs(MT_XT) - 0.1 + 0.0 * x
    return mt_zs(x) - 0.1

def mt_decks(lod):
    p = Part('mt_decks', smooth=False)
    # the hold floor
    n = 30 if lod == 'hi' else 8
    rows = []
    for i in range(n + 1):
        x = lerp(MT_XH0, MT_XH1, i / n)
        w = mt_ys(x) - MT_WALL - 0.12
        rows.append([(x, -w, MT_FLOOR), (x, 0, MT_FLOOR), (x, w, MT_FLOOR)])
    p.grid(rows, lambda r, i: 'hold_floor', flip=True)
    # foredeck, cambered
    rows = []
    xs = [lerp(MT_XH1, MT_XT + MT_L - 0.32, i / n) for i in range(n + 1)]
    for x in xs:
        w = mt_ys(x) - MT_WALL; z = mt_deck_z(x)
        rows.append([(x, y, z + 0.06 * (1 - (y / max(w, 1e-3)) ** 2)) for y in [-w + 2 * w * k / 6 for k in range(7)]])
    p.grid(rows, lambda r, i: 'deck_planks', flip=True)
    # aft deck (flat, at the sheer of the stern)
    rows = []
    for i in range(n // 2 + 1):
        x = lerp(MT_XT + 0.06, MT_XH0, i / (n // 2))
        w = mt_ys(x) - MT_WALL; z = mt_deck_z(x)
        rows.append([(x, y, z) for y in [-w + 2 * w * k / 6 for k in range(7)]])
    p.grid(rows, lambda r, i: 'deck_planks', flip=True)
    # the bulkheads closing the hold fore and aft
    for x, zt, sg in ((MT_XH1, mt_deck_z(MT_XH1), -1), (MT_XH0, mt_deck_z(MT_XH0), 1)):
        w = mt_ys(x) - MT_WALL
        pts = [(x, -w, MT_FLOOR), (x, w, MT_FLOOR), (x, w, zt), (x, -w, zt)]
        p.poly(pts, 'mt_inside', flip=(sg > 0))
    return p

def mt_fittings(lod):
    hi = lod == 'hi'
    parts = []
    f = Part('mt_fit', smooth=True, sharp=40.0)
    zd = mt_deck_z(MT_XT)
    # engine hatch over the diesel: a varnished box with a raised lid, vents and handles
    box('', (-5.3, 0, zd + 0.17), (0.75, 0.72, 0.17), 'cap_wood', part=f)
    box('', (-5.3, 0, zd + 0.36), (0.8, 0.77, 0.03), 'cap_wood', part=f)
    if hi:
        for sg in (1, -1):
            for k in range(5):
                box('', (-5.85 + 0.12 * k, sg * 0.73, zd + 0.2), (0.035, 0.012, 0.08), 'black', part=f)
            cyl('', (-5.3 - 0.18, sg * 0.3, zd + 0.39), (-5.3 + 0.18, sg * 0.3, zd + 0.39), 0.014, 'chrome', segs=6, part=f)
    # the pilot's console (port side, facing forward): box, sloped top, wheel, throttle, compass, switches
    cx, cy = -3.75, 0.72
    box('', (cx, cy, zd + 0.5), (0.2, 0.32, 0.5), 'mt_console', part=f)
    f.poly([(cx + 0.2, cy - 0.32, zd + 1.0), (cx + 0.2, cy + 0.32, zd + 1.0), (cx - 0.1, cy + 0.32, zd + 1.12), (cx - 0.1, cy - 0.32, zd + 1.12)], 'dash')
    wc = (cx - 0.24, cy, zd + 1.05)
    ring = [(wc[0] - 0.05 * math.sin(a) * 0.3, wc[1] + 0.21 * math.cos(a), wc[2] + 0.21 * math.sin(a)) for a in [2 * math.pi * k / 24 for k in range(24)]]
    tube('', ring, 0.016, 'black', segs=6, closed=True, part=f)
    for k in range(3):
        a = 2 * math.pi * k / 3 + 0.3
        cyl('', wc, (wc[0], wc[1] + 0.2 * math.cos(a), wc[2] + 0.2 * math.sin(a)), 0.009, 'chrome', segs=5, part=f)
    cyl('', (cx - 0.12, cy, zd + 1.05), wc, 0.025, 'chrome', segs=8, part=f)
    # throttle lever and its box
    box('', (cx - 0.05, cy - 0.38, zd + 0.85), (0.1, 0.06, 0.08), 'black', part=f)
    cyl('', (cx - 0.05, cy - 0.38, zd + 0.92), (cx - 0.16, cy - 0.38, zd + 1.12), 0.012, 'chrome', segs=6, part=f)
    if hi:
        revolve('', [(0, 0), (0, 0.055), (0.05, 0.055), (0.07, 0.03), (0.075, 0)], (cx + 0.05, cy + 0.12, zd + 1.06), 'black', segs=14, axis='z', part=f)
        for k in range(4): box('', (cx - 0.02, cy - 0.2 + 0.07 * k, zd + 1.07 + 0.02), (0.015, 0.012, 0.012), 'lamp_red' if k == 0 else 'chrome', part=f)
    # side lights on the console (red port, green starboard - the console is on the port side, so both on boards)
    box('', (cx + 0.05, cy + 0.34, zd + 1.05), (0.07, 0.02, 0.04), 'lamp_red', part=f)
    box('', (cx + 0.05, -0.15, zd + 0.62), (0.07, 0.02, 0.04), 'lamp_green', part=f)
    cyl('', (cx + 0.05, -0.15, zd), (cx + 0.05, -0.15, zd + 0.6), 0.02, 'chrome', segs=6, part=f)
    # the stern light mast with the white all-round light and a little flag staff
    cyl('', (-6.55, 0, zd), (-6.55, 0, zd + 2.1), 0.035, 'chrome', segs=10, part=f)
    revolve('', [(0, 0), (0, 0.055), (0.12, 0.05), (0.13, 0)], (-6.55, 0, zd + 2.1), 'lamp', segs=12, axis='z', part=f)
    # bitts (bow and stern) and fairleads
    for (bx, by) in ((MT_XT + MT_L - 1.3, 0.0), (-6.6, 0.95), (-6.6, -0.95), (MT_XH1 + 0.4, 0.95), (MT_XH1 + 0.4, -0.95)):
        z0 = mt_deck_z(bx) + (0.06 if bx > 0 else 0)
        cyl('', (bx, by, z0), (bx, by, z0 + 0.32), 0.07, 'black', segs=12, part=f)
        cyl('', (bx, by - 0.14, z0 + 0.24), (bx, by + 0.14, z0 + 0.24), 0.025, 'black', segs=6, part=f)
    # exhaust out of the transom
    cyl('', (MT_XT + 0.4, -1.1, 0.45), (MT_XT - 0.08, -1.1, 0.45), 0.065, 'chrome', segs=12, part=f)
    parts.append(f)

    # the hydraulic crane: pedestal on the aft bulkhead's starboard side, column, boom folded forward over the hold
    cr = Part('mt_crane', smooth=True, sharp=40.0)
    bx, by = MT_XH0 + 0.35, -1.18
    z0 = MT_FLOOR
    box('', (bx, by, z0 + 0.45), (0.28, 0.28, 0.45), 'crane', part=cr)
    cyl('', (bx, by, z0 + 0.9), (bx, by, z0 + 2.15), 0.13, 'crane', segs=14, part=cr)
    box('', (bx, by, z0 + 2.2), (0.2, 0.16, 0.12), 'crane', part=cr)
    tip = (bx + 5.2, by + 0.55, z0 + 2.05)
    sweep_rect('', [(bx + 0.1, by, z0 + 2.25), (bx + 2.6, by + 0.28, z0 + 2.2), tip], 0.09, 0.11, 'crane', part=cr)
    sweep_rect('', [tip, (tip[0] + 0.35, tip[1] + 0.04, tip[2] - 0.15)], 0.07, 0.08, 'crane', part=cr)
    # the lift cylinder (chrome rod out of a yellow barrel)
    cyl('', (bx + 0.15, by, z0 + 1.3), (bx + 1.0, by + 0.1, z0 + 1.95), 0.06, 'crane', segs=10, part=cr)
    cyl('', (bx + 1.0, by + 0.1, z0 + 1.95), (bx + 1.45, by + 0.15, z0 + 2.2), 0.032, 'chrome', segs=8, part=cr)
    # the hook on its cable, resting in a crutch amidships
    hx, hy = tip[0] + 0.35, tip[1] + 0.04
    cyl('', (hx, hy, tip[2] - 0.15), (hx, hy, z0 + 1.35), 0.006, 'black', segs=4, part=cr)
    box('', (hx, hy, z0 + 1.28), (0.06, 0.04, 0.08), 'crane_dark', part=cr)
    tube('', [(hx, hy, z0 + 1.2), (hx + 0.06, hy, z0 + 1.12), (hx + 0.03, hy, z0 + 1.04), (hx - 0.03, hy, z0 + 1.08)], 0.014, 'crane_dark', segs=6, part=cr)
    cyl('', (tip[0] - 0.4, tip[1], z0), (tip[0] - 0.4, tip[1], z0 + 1.95), 0.04, 'crane_dark', segs=8, part=cr)
    box('', (tip[0] - 0.4, tip[1], z0 + 1.96), (0.06, 0.16, 0.03), 'crane_dark', part=cr)
    parts.append(cr)

    # tyres hung along both sides on short ropes
    ty = Part('mt_tyres', sharp=70.0)
    for sg in (1, -1):
        for x in ([-5.6, -3.4, -1.2, 1.0, 3.2, 5.0] if hi else [-4.4, -0.6, 3.0]):
            y = sg * (mt_ys(x) + 0.12); z = mt_zs(x) - 0.42
            torus_y('', (x, y, z), 0.25, 0.09, 'rubber', segs=(16, 6) if hi else (8, 4), part=ty)
            cyl('', (x, sg * (mt_ys(x) + 0.05), z + 0.33), (x, sg * (mt_ys(x) - 0.02), mt_zs(x) + 0.06), 0.012, 'rope', segs=4, part=ty)
    parts.append(ty)

    # running gear: skeg, shaft, propeller and the rudder
    rg = Part('mt_gear', sharp=40.0)
    box('', (-5.6, 0, mt_zb(-5.6) - 0.1), (1.3, 0.04, 0.12), 'antifouling', part=rg)
    cyl('', (-5.0, 0, -0.42), (-6.55, 0, -0.35), 0.04, 'prop_steel', segs=8, part=rg)
    revolve('', [(0, 0), (0, 0.08), (0.18, 0.07), (0.26, 0)], (-6.7, 0, -0.35), 'prop_steel', segs=12, axis='x', part=rg)
    for k in range(4):
        a = 2 * math.pi * k / 4 + 0.4
        c = (-6.6, 0, -0.35); d = (math.cos(a), math.sin(a))
        bl = [(c[0] + 0.06 * s, c[1] + d[0] * r - d[1] * 0.05 * s, c[2] + d[1] * r + d[0] * 0.05 * s) for (r, s) in ((0.07, -1), (0.36, -0.6), (0.36, 0.7), (0.07, 1))]
        rg.poly(bl, 'prop_steel'); rg.poly(bl, 'prop_steel', flip=True)
    rg.poly([(-6.82, 0, -0.62), (-7.22, 0, -0.62), (-7.22, 0, 0.02), (-6.82, 0, 0.02)], 'antifouling')
    rg.poly([(-6.82, 0, -0.62), (-7.22, 0, -0.62), (-7.22, 0, 0.02), (-6.82, 0, 0.02)], 'antifouling', flip=True)
    cyl('', (-6.82, 0, 0.02), (-6.82, 0, mt_zs(MT_XT) + 0.1), 0.035, 'prop_steel', segs=8, part=rg)
    parts.append(rg)

    if hi:
        parts.append(mt_cargo())
    return parts

def mt_cargo():
    """a day's deliveries: two pallets of crates, shrink-wrapped water, gas bottles, a sack trolley"""
    c = Part('mt_cargo', smooth=False)
    def pallet(x, y):
        for k in range(3): box('', (x, y - 0.45 + 0.45 * k, MT_FLOOR + 0.05), (0.6, 0.05, 0.05), 'pallet', part=c)
        box('', (x, y, MT_FLOOR + 0.115), (0.6, 0.5, 0.015), 'pallet', part=c)
        return MT_FLOOR + 0.13
    z = pallet(-1.6, 0.45)
    cols = ['crate_red', 'crate_blue', 'crate_green', 'crate_red']
    for lvl in range(3):
        for i in range(2):
            for j in range(2):
                box('', (-1.6 - 0.29 + 0.58 * i, 0.45 - 0.24 + 0.48 * j, z + 0.14 + 0.29 * lvl), (0.28, 0.23, 0.14), cols[(i + j + lvl) % 4], part=c)
    z = pallet(0.2, -0.4)
    for lvl in range(2):
        for i in range(3):
            for j in range(2):
                box('', (0.2 - 0.4 + 0.4 * i, -0.4 - 0.22 + 0.44 * j, z + 0.17 + 0.34 * lvl), (0.19, 0.21, 0.16), 'shrink', part=c)
    for k in range(4):
        x = 2.0 + 0.3 * k; y = 0.8
        cyl('', (x, y, MT_FLOOR), (x, y, MT_FLOOR + 0.62), 0.13, 'gas', segs=12, part=c)
        cyl('', (x, y, MT_FLOOR + 0.62), (x, y, MT_FLOOR + 0.72), 0.05, 'chrome', segs=8, part=c)
    for k in range(3):
        box('', (2.6, -0.7 + 0.42 * k, MT_FLOOR + 0.2), (0.32, 0.2, 0.2), 'carton', part=c)
    box('', (2.6, -0.5, MT_FLOOR + 0.55), (0.32, 0.2, 0.15), 'carton', part=c)
    return c

def mototopo(lod='hi'):
    hull, xs = mt_hull(lod)
    parts = [hull] + mt_inner(xs, lod) + [mt_decks(lod)] + mt_fittings(lod)
    return parts

MT_REG = dict(x=MT_XT + MT_L - 2.1, z=mt_zs(MT_XT + MT_L - 2.1) - 0.36)   # registration on the bow


# ====================================================================================================== outboard
def ob_cowl_section(t, lod):
    """the top cowl as a rounded loft: t 0 (front, at the clamp) .. 1 (back); returns half width, z0, z1"""
    w = 0.21 + 0.035 * math.sin(math.pi * clamp(t * 1.1, 0, 1))
    w *= 1 - 0.28 * smoothstep(0.75, 1.0, t)
    z0 = 0.30
    z1 = 0.30 + 0.50 * (1 - 0.35 * smoothstep(0.55, 1.0, t) ** 1.5) * (0.82 + 0.18 * smoothstep(0.0, 0.25, t))
    return w, z0, z1

def outboard(lod='hi', hp=115):
    """x: 0 at the transom face, aft = -x; z: 0 at the transom top. The leg reaches down to ~-0.75 (shaft 20")."""
    hi = lod == 'hi'
    parts = []
    c = Part('ob_cowl', sharp=50.0)
    nt, nr = (22, 20) if hi else (8, 8)
    rows = []
    for i in range(nt + 1):
        t = i / nt
        x = -0.12 - 0.72 * t
        w, z0, z1 = ob_cowl_section(t, lod)
        r = min(0.12, 0.45 * w, 0.3 * (z1 - z0))
        row = []
        # a rounded rectangle section (z0 .. z1, -w .. w), corners of radius r on top, sharper at the bottom
        for k in range(nr):
            a = 2 * math.pi * k / nr
            ca, sa = math.cos(a), math.sin(a)
            # superellipse: squarer sides, round top
            e = 0.35 if sa > 0 else 0.18
            y = w * math.copysign(abs(ca) ** e, ca)
            zc = (z0 + z1) / 2; hz = (z1 - z0) / 2
            z = zc + hz * math.copysign(abs(sa) ** (0.55 if sa > 0 else 0.2), sa)
            row.append((x, y, z))
        rows.append(row)
    def cm(r, i):
        zz = rows[r][i][2]
        return 'ob_stripe' if abs(zz - 0.44) < 0.022 else ('ob_cowl' if zz > 0.44 else 'ob_lower')
    c.grid(rows, cm, closed_u=True, flip=True)
    # end caps (front against the bracket, back) as fans
    for r_i, fl in ((0, False), (nt, True)):
        rw = rows[r_i]; cx = sum(q[0] for q in rw) / nr; cz = sum(q[2] for q in rw) / nr
        ci = c.add_v((cx, 0, cz)); ids = [c.add_v(q) for q in rw]
        for k in range(nr):
            f = (ci, ids[k], ids[(k + 1) % nr])
            c.face(f[::-1] if fl else f, 'ob_cowl')
    parts.append(c)

    m = Part('ob_leg', sharp=45.0)
    # midsection / exhaust housing: a streamlined strut from under the cowl to the plate
    def strut(zt, zb, x0, chord_t, chord_b, th, mat, n=10):
        rows = []
        for j in range(2):
            z = zt if j == 0 else zb; ch = chord_t if j == 0 else chord_b
            row = []
            for k in range(n):
                a = 2 * math.pi * k / n
                xx = x0 - ch / 2 + (ch / 2) * math.cos(a)
                yy = th * (1 - abs(math.cos(a)) ** 1.8) ** 0.5 * math.copysign(1, math.sin(a)) * (0.6 if math.cos(a) < 0 else 1.0)
                row.append((xx, yy, z))
            rows.append(row)
        m.grid(rows, lambda a, b: mat, closed_u=True)
    strut(0.32, 0.0, -0.32, 0.46, 0.36, 0.085, 'ob_lower', 14 if hi else 8)
    strut(0.0, -0.52, -0.3, 0.36, 0.3, 0.06, 'ob_cowl', 14 if hi else 8)
    # anti-ventilation (cavitation) plate
    m.poly([(-0.08, -0.15, -0.52), (-0.08, 0.15, -0.52), (-0.62, 0.16, -0.52), (-0.66, 0.0, -0.52), (-0.62, -0.16, -0.52)], 'ob_cowl', flip=True)
    m.poly([(-0.08, -0.15, -0.535), (-0.08, 0.15, -0.535), (-0.62, 0.16, -0.535), (-0.66, 0.0, -0.535), (-0.62, -0.16, -0.535)], 'ob_cowl')
    # gearcase torpedo, the skeg under it, the prop hub and three blades
    revolve('', [(0, 0), (0, 0.045), (0.06, 0.07), (0.28, 0.075), (0.42, 0.06), (0.5, 0.0)], (-0.48, 0, -0.66), 'ob_cowl', segs=14 if hi else 6, axis='x', part=m)
    strut(-0.52, -0.66, -0.3, 0.3, 0.32, 0.04, 'ob_cowl', 10 if hi else 6)
    m.poly([(-0.25, 0, -0.72), (-0.42, 0, -0.72), (-0.36, 0, -0.86), (-0.3, 0, -0.86)], 'ob_cowl')
    m.poly([(-0.25, 0, -0.72), (-0.42, 0, -0.72), (-0.36, 0, -0.86), (-0.3, 0, -0.86)], 'ob_cowl', flip=True)
    revolve('', [(0, 0.0), (0, 0.05), (-0.16, 0.045), (-0.2, 0.0)], (-0.5, 0, -0.66), 'prop_black', segs=12 if hi else 6, axis='x', part=m)
    for k in range(3):
        a = 2 * math.pi * k / 3
        bl = []
        for (r, s) in ((0.045, -1.0), (0.17, -0.85), (0.21, -0.1), (0.19, 0.6), (0.045, 1.0)):
            ang = a + 0.35 * s
            bl.append((-0.58 + 0.045 * s, r * math.cos(ang), -0.66 + r * math.sin(ang)))
        m.poly(bl, 'prop_black'); m.poly(bl, 'prop_black', flip=True)
    # transom bracket, tilt tube, steering arm, the hoses in
    box('', (0.04, 0, -0.05), (0.06, 0.16, 0.2), 'ob_bracket', part=m)
    cyl('', (-0.05, -0.18, 0.12), (-0.05, 0.18, 0.12), 0.035, 'ob_bracket', segs=10, part=m)
    box('', (-0.1, 0, 0.18), (0.06, 0.1, 0.13), 'ob_bracket', part=m)
    cyl('', (-0.1, 0, 0.33), (0.25, 0, 0.38), 0.02, 'chrome', segs=6, part=m)
    if hi:
        tube('', [(-0.18, 0.12, 0.34), (-0.08, 0.16, 0.26), (0.06, 0.2, 0.2)], 0.018, 'black', segs=6, part=m)
        tube('', [(-0.18, 0.06, 0.34), (-0.06, 0.1, 0.24), (0.06, 0.14, 0.18)], 0.014, 'black', segs=6, part=m)
        # cooling water tell-tale and the lower cowl latch
        cyl('', (-0.5, -0.24, 0.38), (-0.5, -0.255, 0.38), 0.012, 'chrome', segs=8, part=m)
        box('', (-0.82, 0, 0.36), (0.015, 0.06, 0.02), 'chrome', part=m)
    parts.append(m)
    return parts

# where the hp decals go: (x, z) centre and size on the cowl's sides and back
OB_DECALS = dict(side=(-0.47, 0.58, 0.11), back=(-0.84, 0.56, 0.085))
