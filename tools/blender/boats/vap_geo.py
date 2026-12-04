"""ACTV waterbuses (vaporetti), modelled on reference photos of the real fleet. Pure python: build_vap.py turns the
Parts into Blender objects (window pockets = exact booleans against each Part's .cutter), renders and exports.
  motobattello - lines 1/2, the classic vaporetto (Actv 43, 90, 5): round and heavy. High flared bow, strong sheer,
                 full round stern; cream bulwarks over a green band and a heavy black fender belt, black hull,
                 red-brown antifouling. Grey wheelhouse with big windows, open boarding gates amidships, cabin full
                 width with tall windows, open aft deck under the rounded roof overhang. Red rafts on the foredeck.
  motoscafo    - circular lines (275, VE 9021): low, fine and quick. White, red gunwale stripe over a dark green hull,
                 black rubber bumper round the nose, forward cabin sweeping down into a raked windscreen, wheelhouse
                 amidships, aft cabin under a flat roof with rafts.
  lancione     - lagoon Gran Turismo (203, VE 8001/207): long, low and sharp. Black hull, red stripe, low forward
                 cabin with a raked windscreen, raised wheelhouse, open standing deck, aft cabin with rafts on the roof.
  motonave     - big lagoon boat: full-width main cabin, open upper deck with railings and benches, wheelhouse on top.
Real size (export scales by 0.9). +X bow, +Y port, +Z up, waterline z = 0."""
import math
from taxi_geo import Part, tube, box, cyl, _cone, revolve, rounded_rect, lerp, clamp, smoothstep
from vap_hull import Text, hull_text, Hull, build_hull, build_deck, bump_stops
from shell import Shell, prism


# ---------------------------------------------------------------- fittings
def fender_belt(h, z_off, r, lod, name='fender'):
    """heavy rubbing strake following the sheer all round, closed round the stem and the stern"""
    p = Part(name, sharp=70.0)
    spec = ('d', z_off)
    xe = h.x_end(spec)
    n = 110 if lod == 'hi' else 26
    xs = [h.XT + 0.02 + (xe - 0.05 - h.XT - 0.02) * (0.6 * i / n + 0.4 * (0.5 - 0.5 * math.cos(math.pi * i / n))) for i in range(n + 1)]
    port = [(x, h.w_at(spec, x) + r * 0.55, h.zrow(spec, x)) for x in xs]
    tip = (xe + r * 0.5, 0.0, h.zrow(spec, xe))
    w0, z0 = port[0][1], port[0][2]
    stern = [(h.XT - r * 0.55, w0 * (1 - 2 * k / 8), z0) for k in range(1, 8)]
    path = [tip] + port[::-1] + stern + [(x, -y, z) for (x, y, z) in port]
    tube('', path, r, 'rubber', 12 if lod == 'hi' else 6, closed=True, part=p)
    return p

def wedge_stops(h, xs, lod, z_off=0.0, hgt=0.55, out=0.10, part=None):
    """black rubber bump stops on the bulwark: wedges, thick at the bottom"""
    p = part or Part('stops', smooth=False)
    for x in xs:
        for sg in (1, -1):
            z0 = h.zdeck(x) + z_off; w = h.w_at(('d', z_off), x); w1 = h.w_at(('d', z_off + hgt), x)
            A = [(x - 0.07, sg * w, z0), (x + 0.07, sg * w, z0), (x + 0.07, sg * (w + out), z0), (x - 0.07, sg * (w + out), z0)]
            B = [(x - 0.06, sg * w1, z0 + hgt), (x + 0.06, sg * w1, z0 + hgt), (x + 0.06, sg * (w1 + 0.02), z0 + hgt), (x - 0.06, sg * (w1 + 0.02), z0 + hgt)]
            ia = [p.add_v(q) for q in A]; ib = [p.add_v(q) for q in B]
            p.face(ia[::-1] if sg > 0 else ia, 'rubber'); p.face(ib if sg > 0 else ib[::-1], 'rubber')
            for k in range(4):
                q = (ia[k], ia[(k + 1) % 4], ib[(k + 1) % 4], ib[k])
                p.face(q if sg > 0 else q[::-1], 'rubber')
    return p

def raft(p, x, y, z, along, lod):
    """ACTV life-raft container: red, ribbed, white straps"""
    hx, hy = (0.45, 0.32) if along == 'x' else (0.32, 0.45)
    box('', (x, y, z + 0.28), (hx, hy, 0.28), 'raft_red', part=p)
    if lod == 'hi':
        for k in (-1, 0, 1):
            if along == 'x': box('', (x + k * 0.25, y, z + 0.28), (0.03, hy + 0.02, 0.29), 'raft_red', part=p)
            else: box('', (x, y + k * 0.25, z + 0.28), (hx + 0.02, 0.03, 0.29), 'raft_red', part=p)

def raft_straps(p, x, y, z, along, lod):
    if lod != 'hi': return
    hx, hy = (0.45, 0.32) if along == 'x' else (0.32, 0.45)
    for d in (-0.12, 0.12):
        if along == 'x': pts = [(x + d, y - hy - 0.03, z + 0.02), (x + d, y - hy - 0.03, z + 0.57), (x + d, y + hy + 0.03, z + 0.57), (x + d, y + hy + 0.03, z + 0.02)]
        else: pts = [(x - hx - 0.03, y + d, z + 0.02), (x - hx - 0.03, y + d, z + 0.57), (x + hx + 0.03, y + d, z + 0.57), (x + hx + 0.03, y + d, z + 0.02)]
        tube('', pts, 0.014, 'strap', 4, part=p)

def bitts(p, x, y, z, lod, along='x'):
    seg = 12 if lod == 'hi' else 6
    dx, dy = (0.16, 0) if along == 'x' else (0, 0.16)
    box('', (x, y, z + 0.02), (0.26 if along == 'x' else 0.1, 0.1 if along == 'x' else 0.26, 0.02), 'black_paint', part=p)
    for s in (-1, 1):
        cyl('', (x + s * dx, y + s * dy, z), (x + s * dx, y + s * dy, z + 0.28), 0.065, 'black_paint', seg, part=p)
        cyl('', (x + s * dx, y + s * dy, z + 0.28), (x + s * dx, y + s * dy, z + 0.31), 0.085, 'black_paint', seg, part=p)
    if lod == 'hi':
        for k in range(4):       # a turn of mooring rope round the bitts
            r = 0.21 - 0.012 * k
            pts = [(x + r * math.cos(2 * math.pi * j / 16) * (1.0 if along == 'x' else 0.55), y + r * math.sin(2 * math.pi * j / 16) * (0.55 if along == 'x' else 1.0), z + 0.05 + 0.04 * k) for j in range(16)]
            tube('', pts, 0.022, 'rope', 6, closed=True, part=p)

def coil(p, x, y, z, lod, r=0.22):
    if lod != 'hi': return
    for k in range(4):
        rr = r - 0.03 * k
        tube('', [(x + rr * math.cos(2 * math.pi * j / 16), y + rr * math.sin(2 * math.pi * j / 16), z + 0.025 + 0.012 * (k % 2)) for j in range(16)], 0.022, 'rope', 6, closed=True, part=p)

def cleat(p, x, y, z, lod):
    if lod != 'hi': return
    tube('', [(x - 0.04, y, z), (x - 0.04, y, z + 0.04)], 0.015, 'rail', 6, part=p)
    tube('', [(x + 0.04, y, z), (x + 0.04, y, z + 0.04)], 0.015, 'rail', 6, part=p)
    tube('', [(x - 0.14, y, z + 0.045), (x - 0.06, y, z + 0.055), (x + 0.06, y, z + 0.055), (x + 0.14, y, z + 0.045)], 0.016, 'rail', 6, part=p)

def railing(p, path, z0, h, lod, cap='rail', every=1.1, mid=True, r_cap=None):
    seg = 8 if lod == 'hi' else 4
    zf = z0 if callable(z0) else (lambda x, z0=z0: z0)
    tube('', [(x, y, zf(x) + h) for (x, y) in path], r_cap or (0.032 if cap == 'rail_wood' else 0.022), cap, seg, part=p)
    if mid and lod == 'hi':
        tube('', [(x, y, zf(x) + h * 0.5) for (x, y) in path], 0.013, 'rail', 6, part=p)
    acc = 0.0; last = None
    for k, (x, y) in enumerate(path):
        if last is not None: acc += math.hypot(x - last[0], y - last[1])
        if k == 0 or k == len(path) - 1 or acc >= every:
            tube('', [(x, y, zf(x)), (x, y, zf(x) + h)], 0.018, 'rail', 6 if lod == 'hi' else 4, part=p); acc = 0.0
        last = (x, y)

def gun_path(h, x0, x1, inset=0.05, n=14, spec=('g',)):
    return [(x0 + (x1 - x0) * k / n, h.w_at(spec, x0 + (x1 - x0) * k / n) - inset) for k in range(n + 1)]

def life_ring(p, x, y, z, lod, r=0.30, normal='y'):
    n = 24 if lod == 'hi' else 8
    pts = []
    for k in range(n):
        a = 2 * math.pi * k / n
        pts.append((x + r * math.cos(a), y, z + r * math.sin(a)) if normal == 'y' else (x, y + r * math.cos(a), z + r * math.sin(a)))
    tube('', pts, 0.055, 'ring_orange', 10 if lod == 'hi' else 5, closed=True, part=p)
    if lod == 'hi':        # white reflective bands
        for k in range(4):
            a = 2 * math.pi * k / 4 + 0.4
            c = (x + r * math.cos(a), y, z + r * math.sin(a)) if normal == 'y' else (x, y + r * math.cos(a), z + r * math.sin(a))
            d = (-math.sin(a), 0, math.cos(a)) if normal == 'y' else (0, -math.sin(a), math.cos(a))
            tube('', [tuple(c[i] - 0.03 * d[i] for i in range(3)), tuple(c[i] + 0.03 * d[i] for i in range(3))], 0.058, 'strap', 10, part=p)

def hazard(p, x0, x1, y0, y1, z, lod):
    if lod != 'hi':
        p.poly([(x0, y0, z), (x1, y0, z), (x1, y1, z), (x0, y1, z)], 'hazard_yellow'); return
    n = 12
    for k in range(n):
        a = x0 + (x1 - x0) * k / n; b = x0 + (x1 - x0) * (k + 1) / n; sh = (x1 - x0) / n
        p.poly([(a, y0, z), (b, y0, z), (b + sh, y1, z), (a + sh, y1, z)], 'hazard_yellow' if k % 2 == 0 else 'black_paint')

def searchlight(p, x, y, z, lod):
    segs = 16 if lod == 'hi' else 6
    cyl('', (x, y, z), (x, y, z + 0.2), 0.04, 'rail', 8, part=p)
    revolve('', [(-0.13, 0.0), (-0.13, 0.06), (-0.09, 0.11), (0.09, 0.12), (0.12, 0.12), (0.12, 0.0)], (x, y, z + 0.32), 'rail', segs, part=p)
    _cone('', (x + 0.121, y, z + 0.32), (x + 0.123, y, z + 0.32), 0.11, 0.11, 'lamp', segs, p, True)

def nav_mast(p, x, z, h, lod, radar=True):
    seg = 10 if lod == 'hi' else 5
    cyl('', (x, 0, z), (x, 0, z + h), 0.04, 'rail', seg, part=p)
    _cone('', (x, 0, z + h), (x, 0, z + h + 0.1), 0.045, 0.04, 'lamp', seg, p, True)
    if lod == 'hi':
        tube('', [(x, -0.35, z + h * 0.7), (x, 0.35, z + h * 0.7)], 0.02, 'rail', 6, part=p)
        for sg, m in ((1, 'lamp_green'), (-1, 'lamp_red')):
            _cone('', (x, sg * 0.35, z + h * 0.7), (x, sg * 0.35, z + h * 0.7 + 0.08), 0.035, 0.03, m, 8, p, True)
        tube('', [(x - 0.1, 0.15, z + h * 0.45), (x - 0.1, 0.15, z + h + 0.55)], 0.008, 'black_paint', 4, part=p)   # whip antenna
        for sg in (1, -1):     # twin horns
            _cone('', (x + 0.05, sg * 0.1, z + h * 0.35), (x + 0.32, sg * 0.1, z + h * 0.35), 0.025, 0.07, 'rail', 10, p, True)
    if radar:
        revolve('', [(0.0, 0.0), (0.0, 0.17), (0.05, 0.19), (0.12, 0.17), (0.17, 0.09), (0.19, 0.0)], (x - 0.55, 0, z), 'white_paint', 18 if lod == 'hi' else 6, axis='z', part=p)

def ac_unit(p, x, y, z, lod, hx=0.45, hy=0.35):
    box('', (x, y, z + 0.17), (hx, hy, 0.17), 'vent_grey', part=p)
    if lod == 'hi':
        for k in range(6):
            box('', (x - hx + 0.12 + k * (2 * hx - 0.24) / 5, y, z + 0.345), (0.025, hy - 0.06, 0.006), 'gasket', part=p)
        _cone('', (x, y, z + 0.35), (x, y, z + 0.37), 0.2, 0.2, 'gasket', 16, p, True)

def grille(p, h, x, z_off, w=0.42, hh=0.10, lod='hi'):
    """louvred vent on the hull side"""
    for sg in (1, -1):
        y = sg * (h.w_at(('d', z_off), x) + 0.006); z = h.zdeck(x) + z_off
        p.poly([(x - w / 2, y, z - hh), (x + w / 2, y, z - hh), (x + w / 2, y, z + hh), (x - w / 2, y, z + hh)], 'vent_grey', flip=(sg < 0))
        if lod == 'hi':
            for k in range(4):
                zz = z - hh + 0.04 + k * (2 * hh - 0.08) / 3
                tube('', [(x - w / 2 + 0.03, y + sg * 0.008, zz), (x + w / 2 - 0.03, y + sg * 0.008, zz)], 0.01, 'gasket', 4, part=p)

def seat_row(p, x, y, z, n, lod, mat='seat_green', facing=1, pitch=0.5):
    """a row of plastic bus seats across y, on a frame"""
    for k in range(n):
        yy = y + (k - (n - 1) / 2) * pitch
        box('', (x, yy, z + 0.45), (0.21, 0.22, 0.035), mat, part=p)
        box('', (x - 0.2 * facing, yy, z + 0.72), (0.03, 0.22, 0.24), mat, part=p)
    if lod == 'hi':
        cyl('', (x, y - (n - 1) / 2 * pitch, z + 0.40), (x, y + (n - 1) / 2 * pitch, z + 0.40), 0.022, 'rail', 6, part=p)
        for k in (0, n - 1):
            yy = y + (k - (n - 1) / 2) * pitch
            cyl('', (x, yy, z), (x, yy, z + 0.40), 0.025, 'rail', 6, part=p)

def flag_it(p, x0, z_top, lod, size=0.9):
    cols = ['flag_green', 'flag_white', 'flag_red']
    nx = 6 if lod == 'hi' else 1; ny = 3 if lod == 'hi' else 1
    for c, col in enumerate(cols):
        rows = []
        for j in range(ny + 1):
            row = []
            for i in range(nx + 1):
                s = (c + i / nx) / 3
                row.append((x0 - size * s, 0.06 * s * math.sin(2.5 * math.pi * s + 0.7 * j), z_top - size * 0.66 * j / ny - 0.04 * s))
            rows.append(row)
        p.grid(rows, lambda a, b: col); p.grid(rows, lambda a, b: col, flip=True)

def staff(p, x, z0, hgt, lod):
    cyl('', (x, 0, z0), (x, 0, z0 + hgt), 0.022, 'rail', 8, part=p)
    revolve('', [(0.0, 0.0), (0.0, 0.03), (0.04, 0.03), (0.05, 0.0)], (x, 0, z0 + hgt), 'rail', 10, axis='z', part=p)
    flag_it(p, x - 0.02, z0 + hgt - 0.02, lod)

def logo(p, x, y, z, side, r=0.20, lod='hi'):
    """ACTV-style roundel: blue over green with a white wave"""
    n = 20 if lod == 'hi' else 8
    sg = side
    def P(a, rr): return (x - sg * rr * math.cos(a), y, z + rr * math.sin(a))
    p.poly([P(math.pi * k / n, r) for k in range(n + 1)], 'logo_blue', flip=(sg < 0))
    p.poly([P(math.pi + math.pi * k / n, r) for k in range(n + 1)], 'logo_green', flip=(sg < 0))
    if lod == 'hi':
        tube('', [(x - sg * (-r * 0.95 + 1.9 * r * k / 12), y + sg * 0.003, z + 0.05 * r / 0.2 * math.sin(2 * math.pi * k / 12)) for k in range(13)], 0.02 * r / 0.2, 'white_paint', 5, part=p)

def board(p, txt, x, y, z, side, body, w=0.42, lod='hi', size=0.11):
    """black LED line board with amber lettering"""
    box('', (x, y, z), (w, 0.025, 0.1), 'board_black', part=p)
    if lod == 'hi':
        txt.append(Text(body, (x, y + side * 0.027, z), side, size, 'led_amber', extrude=0.001))

def wipers(p, pts, lod):
    if lod != 'hi': return
    for (a, b) in pts:
        tube('', [a, b], 0.008, 'black_paint', 4, part=p)

def nose_panel(h, x0, x1, z_lo, z_hi, mat, lod, name='nose_panel'):
    """a painted panel on the hull side near the bow (number plate area)"""
    p = Part(name, smooth=False)
    n = 8 if lod == 'hi' else 2
    for sg in (1, -1):
        rows = []
        for zo in (z_lo, z_hi):
            rows.append([(x, sg * (h.w_at(('d', zo), x) + 0.006), h.zdeck(x) + zo) for x in (x0 + (x1 - x0) * k / n for k in range(n + 1))])
        p.grid(rows, lambda a, b: mat, flip=(sg > 0))
    return p

def side_text(sh, body, x, z, size, mat, side):
    t = Text(body, (x, side * (sh.side_y(x, z) + 0.004), z), side, size, mat, extrude=0.002)
    return t

def with_windows(sh, lod, side=None, ends=(), slope=None):
    """shell part + its glass, gaskets and the cutter for the pockets"""
    p = sh.part(lod); out = [p]; cuts = []
    if side:
        g, c, gk = sh.side_windows(*side, lod=lod) if isinstance(side, tuple) else sh.side_windows(**side, lod=lod)
        out += [g, gk]; cuts.append(c)
    for e in ends:
        g, c = sh.end_windows(lod=lod, **e); out.append(g); cuts.append(c)
    if slope:
        g, f = sh.slope_windows(lod=lod, **slope); out += [g, f]
    if cuts:
        cut = cuts[0]
        for c in cuts[1:]: cut.merge(c)
        p.cutter = cut
    return out

def slope_panes(sh, xa, xb, n, gap=0.07, margin=0.10):
    ycm = min(sh.yc(x) for x in (xa, (xa + xb) / 2, xb)) - margin
    wpane = (2 * ycm - gap * (n - 1)) / n
    return [(-ycm + k * (wpane + gap), -ycm + k * (wpane + gap) + wpane) for k in range(n)]


# ---------------------------------------------------------------- motobattello (lines 1 and 2)
def motobattello(lod='hi', number='43'):
    L, B = 23.9, 4.2
    hi = lod == 'hi'
    h = Hull(L, B, d0=0.70, rise=0.42, bul=0.98, bow_bul=0.42, opens=[(3.75, 5.45, 0.10)], keel=-0.66, fore=2.3,
             stem_p=0.55, us=0.16, ub=0.64, r0=0.50, flare=0.07)
    h.bilge = 0.42
    if hi:
        rows = [('g',), ('d', 0.62), ('d', 0.32), ('d', 0.12), ('d', -0.02), ('d', -0.14), ('z', 0.45), ('z', 0.25), ('z', 0.12), ('z', 0.0)]
        rows += [('t', t) for t in (0.15, 0.32, 0.5, 0.67, 0.82, 0.93, 1.0)]
    else:
        rows = [('g',), ('d', 0.12), ('d', -0.02), ('z', 0.25), ('z', 0.0), ('t', 0.5), ('t', 1.0)]
    def band(r):
        a = rows[r]
        if a[0] == 'g' or (a[0] == 'd' and a[1] > 0.10): return 'cream'
        if a == ('d', 0.12): return 'green_band'
        if a[0] == 'd' or (a[0] == 'z' and a[1] > 0.25): return 'hull_black'
        return 'antifoul'
    parts = build_hull(h, rows, [band(r) for r in range(len(rows) - 1)], lod)
    parts += build_deck(h, lod, 'deck_grey', 'cream', 'cream', th=0.08)
    parts.append(fender_belt(h, -0.08, 0.12, lod))
    parts.append(wedge_stops(h, [-9.6, -7.0, -4.4, -1.8, 0.8, 3.4, 5.8, 8.2], lod, z_off=0.02, hgt=0.6))
    zd = h.zdeck(0.0); RB = zd + 2.30
    det = Part('details', sharp=45.0); txt = []
    wd = lambda x: h.w_at(('d', 0.0), x)
    # cabin: full width, tall windows with an opening top light
    cab = Shell('cabin', -5.85, 3.75, lambda x: wd(x) - 0.03, h.zdeck, RB + 0.04, 'cream', R=0.05, crown=0.0, tumble=0.11,
                aft=(0.25, 0.2), fore=(0.2, 0.15), n=(60, 12))
    zw0, zw1 = zd + 1.12, RB - 0.24
    wins = [(-5.35 + k * 1.5, -5.35 + k * 1.5 + 1.28) for k in range(6)]
    parts += with_windows(cab, lod, side=dict(ranges=wins, zlo=zw0, zhi=zw1, rc=0.15, mullion=zw1 - 0.27),
                          ends=[dict(panes=[(-0.62, -0.04), (0.04, 0.62)], zlo=zd + 0.35, zhi=RB - 0.3, rc=0.08, front=False),
                                dict(panes=[(-1.45, -0.85), (-0.55, 0.55), (0.85, 1.45)], zlo=zd + 1.0, zhi=RB - 0.3, rc=0.08, front=True)])
    if hi:
        for x in (-5.0 + k * 1.5 for k in range(6)):
            grille(det, h, x + 0.25, 0.55, lod=lod)
    # wheelhouse: grey, big windows all round, at deck level ahead of the boarding gates
    wh = Shell('wheelhouse', 5.45, 7.95, lambda x: min(1.62, wd(x) - 0.22), h.zdeck, RB + 0.04, 'wheel_grey', R=0.05, crown=0.0,
               tumble=0.07, aft=(0.1, 0.1), fore=(0.3, 0.3), n=(30, 8))
    zh0 = h.zdeck(6.7) + 1.12
    parts += with_windows(wh, lod, side=dict(ranges=[(5.75, 6.6), (6.75, 7.6)], zlo=zh0, zhi=RB - 0.14, rc=0.08),
                          ends=[dict(panes=[(-1.05, -0.4), (-0.34, 0.34), (0.4, 1.05)], zlo=zh0, zhi=RB - 0.12, rc=0.06, front=True),
                                dict(panes=[(-0.45, 0.45)], zlo=h.zdeck(5.5) + 0.3, zhi=RB - 0.2, rc=0.06, front=False)])
    wipers(det, [((7.96, y, zh0 + 0.05), (7.96, y + 0.25, RB - 0.25)) for y in (-0.85, -0.15, 0.55)], lod)
    # the big roof: follows the hull in plan, rounded at the stern, overhanging all round
    roof = Shell('roof', -10.95, 8.30, lambda x: h.w_at(('g',), clamp(x, -11.9, 8.3)) + 0.13, RB, RB + 0.15, 'fascia', R=0.07,
                 crown=0.07, tumble=0.0, aft=(1.5, 1.1), fore=(0.8, 0.6), top_mat='roof', n=(70, 14))
    parts.append(roof.part(lod))
    rt = lambda x, y=0.0: roof.roof_z(x, y)
    # boarding gates: posts, a chrome bar across, ropes hanging, yellow/black step
    for sg in (1, -1):
        for x in (3.75, 5.45):
            y = sg * (h.w_at(('g',), x) - 0.07)
            box('', (x, y, (h.zdeck(x) + h.zgun(x) + 0.35) / 2), (0.08, 0.08, (h.zgun(x) + 0.35 - h.zdeck(x)) / 2), 'cream', part=det)
            if hi:
                pts = [(x + (0.12 if x < 4 else -0.12), y + sg * 0.03 * math.sin(k * 0.8), h.zgun(x) + 0.3 - 0.11 * k) for k in range(9)]
                tube('', pts, 0.028, 'rope', 6, part=det)
        y = sg * (h.w_at(('g',), 4.6) - 0.07)
        tube('', [(3.83, y, h.zdeck(4.6) + 0.95), (5.37, y, h.zdeck(4.6) + 0.95)], 0.02, 'rail', 6, part=det)
        hazard(det, 3.8, 5.4, sg * (wd(4.6) - 0.08), sg * (wd(4.6) - 0.45), h.zdeck(4.6) + 0.012, lod)
    # aft deck: roof posts, rail on the bulwark with a wooden cap, seats, flag, bitts with rope
    for (x, y) in ((-10.25, 1.45), (-8.1, 1.72)):
        for sg in (1, -1):
            cyl('', (x, sg * y, h.zdeck(x)), (x, sg * y, RB), 0.05, 'cream', 12 if hi else 5, part=det)
    for sg in (1, -1):
        railing(det, [(x, sg * y) for (x, y) in gun_path(h, -11.55, -6.0, 0.05)], h.zgun, 0.32, lod, cap='rail_wood', mid=False)
    wt = h.w_at(('g',), h.XT + 0.35) - 0.06
    railing(det, [(h.XT + 0.3, -wt), (h.XT + 0.1, -wt * 0.5), (h.XT + 0.05, 0.0), (h.XT + 0.1, wt * 0.5), (h.XT + 0.3, wt)], h.zgun, 0.32, lod, cap='rail_wood', mid=False)
    if hi:
        for x in (-9.9, -9.1, -8.3, -7.5, -6.7):
            for y in (-1.0, 1.0):
                seat_row(det, x, y, h.zdeck(x), 2, lod, facing=1)
    staff(det, h.XT + 0.35, h.zgun(h.XT + 0.35) + 0.32, 1.3, lod)
    for sg in (1, -1):
        bitts(det, -10.9, sg * 1.2, h.zdeck(-10.9), lod)
        life_ring(det, -7.0, sg * (h.w_at(('g',), -7.0) - 0.02), h.zgun(-7.0) - 0.15, lod, 0.28)
    # foredeck: six rafts, bitts with rope, a capstan, searchlight on the stem head, life rings inside the bulwark
    rafts = Part('rafts', smooth=False); rafts.bevel = 0.05
    for (x, y, k) in ((8.35, 0.42, 0), (8.35, -0.42, 0), (8.35, 0.42, 1), (8.35, -0.42, 1), (9.05, 0.0, 0)):
        z = h.zdeck(8.35) + 0.58 * k if k else h.zdeck(x)       # stacked two high, like on Actv 43
        raft(rafts, x, y, z, 'y', lod); raft_straps(det, x, y, z, 'y', lod)
    for (x, y) in ((-1.2, 0.8), (-1.2, -0.8), (1.2, 0.8)):
        raft(rafts, x, y, rt(x, y), 'x', lod); raft_straps(det, x, y, rt(x, y), 'x', lod)
    parts.append(rafts)
    for sg in (1, -1):
        bitts(det, 10.3, sg * 0.42, h.zdeck(10.3), lod)
    cyl('', (10.95, 0, h.zdeck(10.95)), (10.95, 0, h.zdeck(10.95) + 0.3), 0.14, 'black_paint', 14 if hi else 6, part=det)
    xb = h.x_end(('g',)) - 0.6
    searchlight(det, xb, 0, h.zgun(xb) - 0.04, lod)
    # roof: radar dome + nav mast + horns, air conditioning, exhaust
    nav_mast(det, 7.3, rt(7.3), 1.0, lod)
    ac_unit(det, -3.0, 0.0, rt(-3.0), lod); ac_unit(det, 2.6, 0.0, rt(2.6), lod, 0.35, 0.3)
    ex = (-5.2, 0.9, rt(-5.2, 0.9) + 0.5)
    cyl('', (-5.2, 0.9, rt(-5.2, 0.9)), ex, 0.1, 'black_paint', 12 if hi else 6, part=det)
    # line boards, lettering, logo
    for sg in (1, -1):
        board(det, txt, 6.65, sg * (min(1.62, wd(6.65) - 0.22) - 0.07 + 0.03), RB - 0.08, sg, '1  LIDO', lod=lod) if False else None
        board(det, txt, 3.0, sg * (h.w_at(('g',), 3.0) + 0.01), h.zgun(3.0) - 0.2, sg, 'LINEA 1', lod=lod)
        if hi:
            txt.append(hull_text(h, f'Actv {number}', 7.2, 0.52, sg, 0.36, 'text_black'))
            txt.append(hull_text(h, 'Actv', -0.25, 0.50, sg, 0.26, 'logo_blue'))
            logo(det, -0.95, sg * (h.w_at(('d', 0.5), -0.95) + 0.007), h.zdeck(-0.95) + 0.50, sg, 0.21, lod)
            life_ring(det, 6.0, sg * (min(1.62, wd(6.0) - 0.22) - 0.07 + 0.02), h.zdeck(6.0) + 0.75, lod, 0.28)
        else:
            logo(det, -0.95, sg * (h.w_at(('d', 0.5), -0.95) + 0.007), h.zdeck(-0.95) + 0.50, sg, 0.21, lod)
    board(det, txt, 7.99, 0.0, RB - 0.09, 1, '1', w=0.02, lod=lod) if False else None
    parts.append(det)
    return parts, txt, ex, (L, B)


# ---------------------------------------------------------------- motoscafo (and lancione): the low, sunken type
def phouse(name, half_b, half_t, mat, top_mat='roof', crown=0.03):
    """faceted deckhouse: port-half outlines from the aft centre to the front centre, bottom and top ring (x, y, z).
    Returns (part, segs) where segs[i] = (b0, b1, t1, t0, outward normal) for the faces of the port half."""
    p = Part(name, smooth=True, sharp=32.0); p.bevel = 0.045
    def loop(h): return h + [(x, -y, z) for (x, y, z) in reversed(h[1:-1])]
    B = loop(half_b); T = loop(half_t); n = len(B)
    cx = sum(q[0] for q in B) / n
    ib = [p.add_v(q) for q in B]; it = [p.add_v(q) for q in T]
    segs = []
    for i in range(n):
        j = (i + 1) % n
        b0, b1, t1, t0 = B[i], B[j], T[j], T[i]
        e1 = [b1[k] - b0[k] for k in range(3)]; e2 = [t0[k] - b0[k] for k in range(3)]
        nn = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]]
        mid = [(b0[k] + b1[k]) / 2 for k in range(3)]
        out = [mid[0] - cx, mid[1], 0.0]
        q = (ib[i], ib[j], it[j], it[i])
        if nn[0] * out[0] + nn[1] * out[1] < 0: q = q[::-1]; nn = [-v for v in nn]
        l = math.sqrt(sum(v * v for v in nn)) or 1.0
        p.face(q, mat)
        if i < len(half_b) - 1: segs.append((b0, b1, t1, t0, [v / l for v in nn]))
    # crowned top: fan from a raised centre
    ztop = sum(q[2] for q in T) / n
    c = p.add_v((cx, 0.0, ztop + crown))
    for i in range(n):
        j = (i + 1) % n
        f = (c, it[i], it[j])
        A, Bq, C = p.v[c], p.v[it[i]], p.v[it[j]]
        nz = (Bq[0] - A[0]) * (C[1] - A[1]) - (Bq[1] - A[1]) * (C[0] - A[0])
        p.face(f if nz > 0 else f[::-1], top_mat)
    return p, segs

def pane(glass, frame, seg, s0, s1, h0, h1, lod, rc=0.07, side=1, mirror=True):
    """window on a face: s along the bottom edge (metres from b0), h up the face (metres from the bottom)"""
    b0, b1, t1, t0, nrm = seg
    W = math.dist(b0[:2], b1[:2]) or 1.0; Hh = math.dist(b0, t0) or 1.0
    def P(s, h, off):
        u = s / W; v = h / Hh
        bot = [b0[k] + (b1[k] - b0[k]) * u for k in range(3)]; top = [t0[k] + (t1[k] - t0[k]) * u for k in range(3)]
        return tuple(bot[k] + (top[k] - bot[k]) * v + nrm[k] * off for k in range(3))
    out = rounded_rect((s0 + s1) / 2, (h0 + h1) / 2, (s1 - s0) / 2, (h1 - h0) / 2, min(rc, (s1 - s0) / 2.2, (h1 - h0) / 2.2), 4 if lod == 'hi' else 1)
    for sg in ((1, -1) if mirror else (1,)):
        pts = [P(s, h, 0.012) for (s, h) in out]
        if sg < 0: pts = [(x, -y, z) for (x, y, z) in pts]
        # orient towards the outside
        a, b, c = pts[0], pts[len(pts) // 3], pts[2 * len(pts) // 3]
        nn = [(b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1]), (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2]),
              (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])]
        want = (nrm[0], sg * nrm[1], nrm[2])
        glass.poly(pts if sum(nn[k] * want[k] for k in range(3)) > 0 else pts[::-1], 'glass')
        if lod == 'hi':
            ring = [P(s, h, 0.008) for (s, h) in out]
            if sg < 0: ring = [(x, -y, z) for (x, y, z) in ring]
            tube('', ring, 0.02, 'gasket', 5, closed=True, part=frame)

def low_boat(lod, L, B, livery, number, reg):
    """ACTV motoscafo as it really is: the saloons are sunk into the hull (seats almost at the waterline, you go down
    a few steps from the boarding deck), so the houses above the gunwale are low; only the skipper's turret in the
    middle rises. Forward: flat nose deck, then a straight 60-degree raked front with windows, chamfered corners
    with a pane and a pillar each, low sides. Boarding deck amidships at pontoon height, steps down fore and aft."""
    hi = lod == 'hi'
    k = L / 21.1
    h = Hull(L, B, d0=0.62, rise=0.30, bul=0.10, bow_bul=0.06, keel=-0.62, fore=2.3 * k, stem_p=0.6, us=0.12, ub=0.52, r0=0.52, flare=0.05)
    h.bilge = 0.42
    if hi:
        rows = [('g',), ('d', -0.03), ('d', -0.10), ('z', 0.38), ('z', 0.18), ('z', 0.07), ('z', 0.0)]
        rows += [('t', t) for t in (0.15, 0.32, 0.5, 0.67, 0.82, 0.93, 1.0)]
    else:
        rows = [('g',), ('d', -0.03), ('z', 0.18), ('z', 0.0), ('t', 0.5), ('t', 1.0)]
    top_col, hull_col, foul = livery
    def band(r):
        a = rows[r]
        if a[0] == 'g': return top_col
        if a[0] == 'd' or (a[0] == 'z' and a[1] > 0.18): return hull_col
        return foul
    parts = build_hull(h, rows, [band(r) for r in range(len(rows) - 1)], lod)
    parts += build_deck(h, lod, 'deck_grey', 'white_paint', top_col, th=0.05)
    parts.append(fender_belt(h, -0.07, 0.07, lod))
    parts.append(nose_bumper(h, lod, -0.02, 0.15))
    parts.append(wedge_stops(h, [x * k for x in (-8.0, -5.5, -3.0, 1.0, 3.5, 5.5)], lod, z_off=-0.3, hgt=0.3, out=0.07))
    zd = h.zdeck(0.0)
    wd = lambda x: h.w_at(('d', 0.0), x)
    ws = lambda x: wd(x) - 0.10                 # houses stand almost at the hull side: a narrow ledge only
    det = Part('details', sharp=45.0); txt = []
    glass = Part('glass', smooth=False); frame = Part('gaskets', sharp=70.0)
    HL = 0.95                                   # low houses: ~0.95 m above the deck
    TAN60 = math.tan(math.radians(60))
    # ---- forward saloon
    xa, xf = 1.9 * k, 6.8 * k; xc = xf - 0.85 * k          # chamfer starts at xc
    zf = h.zdeck(xf); ztop = zd + HL + 0.06
    run = (ztop - zf) / TAN60                              # 60-degree rake of the front
    wf = 0.62 * wd(xf)                                     # half width of the flat front
    xs_side = [xa + (xc - xa) * i / 3 for i in range(4)]
    hb_ = [(xa, 0.0, h.zdeck(xa) - 0.02)] + [(x, ws(x), h.zdeck(x) - 0.02) for x in xs_side] + [(xf, wf, zf - 0.02), (xf, 0.0, zf - 0.02)]
    # sides vertical (4 cm tumblehome); the chamfer and the front are flat planes raked back. The front top corner is
    # put exactly on the chamfer's plane so that no face is twisted (a twisted face shades dark and swallows its pane)
    B0 = (xc, ws(xc), h.zdeck(xc) - 0.02); B1 = (xf, wf, zf - 0.02); T0 = (xc, ws(xc) - 0.04, ztop)
    e1 = [B1[i] - B0[i] for i in range(3)]; e2 = [T0[i] - B0[i] for i in range(3)]
    nrm = (e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0])
    xt = xf - run
    y1 = B0[1] - (nrm[0] * (xt - B0[0]) + nrm[2] * (ztop - B0[2])) / nrm[1]
    ht_ = [(xa, 0.0, ztop)] + [(x, ws(x) - 0.04, ztop) for x in xs_side] + [(xt, y1, ztop), (xt, 0.0, ztop)]
    fwd, fsegs = phouse('saloon_fwd', hb_, ht_, 'white_paint', 'roof', 0.035)
    parts.append(fwd)
    # side windows (low: the seats are down in the hull), chamfer panes, two front panes with a centre pillar
    for si in range(1, 4):
        seg = fsegs[si]; W = math.dist(seg[0][:2], seg[1][:2]); Hh = math.dist(seg[0], seg[3])
        n = 2 if W > 1.6 else 1
        for j in range(n):
            s0 = 0.12 + j * (W - 0.12) / n; s1 = s0 + (W - 0.12) / n - 0.14
            pane(glass, frame, seg, s0, s1, 0.16, Hh - 0.16, lod, 0.09)
    seg = fsegs[4]; W = math.dist(seg[0][:2], seg[1][:2]); Hh = math.dist(seg[0], seg[3])
    pane(glass, frame, seg, 0.16, W - 0.16, 0.24, Hh - 0.22, lod, 0.08)              # small rounded window on each chamfer
    seg = fsegs[5]; W = math.dist(seg[0][:2], seg[1][:2]); Hh = math.dist(seg[0], seg[3])
    pane(glass, frame, seg, 0.14, 2 * W - 0.14, 0.18, Hh - 0.16, lod, 0.10, mirror=False)   # one wide front pane across the centre
    # ---- the skipper's turret, centred, rising above the saloon roofs
    xt0, xt1 = 0.2 * k, 2.55 * k; wt = 0.78; zt = zd + 1.95
    trun = (zt - zd) / math.tan(math.radians(72))
    tb = [(xt0, 0.0, zd - 0.02), (xt0, wt, zd - 0.02), (xt1 - 0.35, wt, zd - 0.02), (xt1, wt - 0.35, zd - 0.02), (xt1, 0.0, zd - 0.02)]
    B0 = (xt1 - 0.35, wt, zd - 0.02); B1 = (xt1, wt - 0.35, zd - 0.02); T0 = (xt1 - 0.35, wt - 0.05, zt)
    e1 = [B1[i] - B0[i] for i in range(3)]; e2 = [T0[i] - B0[i] for i in range(3)]
    nrm = (e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0])
    xtt = xt1 - trun
    yt1 = B0[1] - (nrm[0] * (xtt - B0[0]) + nrm[2] * (zt - B0[2])) / nrm[1]      # keeps the chamfer flat
    tt = [(xt0, 0.0, zt), (xt0, wt - 0.05, zt), (xt1 - 0.35, wt - 0.05, zt), (xtt, yt1, zt), (xtt, 0.0, zt)]
    tur, tsegs = phouse('turret', tb, tt, 'white_paint', 'roof', 0.04)
    parts.append(tur)
    zcut = ztop + 0.10 - zd                                 # windows only above the saloon roof
    seg = tsegs[1]; W = math.dist(seg[0][:2], seg[1][:2]); Hh = math.dist(seg[0], seg[3])
    pane(glass, frame, seg, 0.25, W - 0.2, zcut + 0.08, Hh - 0.14, lod, 0.06)
    seg = tsegs[2]; W = math.dist(seg[0][:2], seg[1][:2]); Hh = math.dist(seg[0], seg[3])
    pane(glass, frame, seg, 0.09, W - 0.09, zcut + 0.12, Hh - 0.16, lod, 0.06)
    seg = tsegs[3]; W = math.dist(seg[0][:2], seg[1][:2]); Hh = math.dist(seg[0], seg[3])
    pane(glass, frame, seg, 0.10, 2 * W - 0.10, zcut + 0.06, Hh - 0.12, lod, 0.07, mirror=False)
    # ---- aft saloon, low, round stern end
    xb0, xb1 = -8.7 * k, -0.9 * k
    arc = [(xb0 + 0.9 * (1 - math.cos(a)), ws(xb0 + 0.9) * math.sin(a)) for a in (math.radians(d) for d in ((12, 24, 36, 48, 60, 72, 84) if hi else (30, 60)))]
    na = len(arc)
    xs2 = [xb0 + 0.9 + (xb1 - xb0 - 0.9) * i / 3 for i in range(4)]
    hb2 = [(xb0, 0.0)] + arc + [(x, ws(x)) for x in xs2] + [(xb1, 0.0)]
    zta = zd + HL
    hb2b = [(x, y, h.zdeck(x) - 0.02) for (x, y) in hb2]
    hb2t = [(x, y, zta) for (x, y) in hb2]          # vertical walls: every face stays flat
    aft, asegs = phouse('saloon_aft', hb2b, hb2t, 'white_paint', 'roof', 0.03)
    parts.append(aft)
    for si in range(na + 1, na + 4):
        seg = asegs[si]; W = math.dist(seg[0][:2], seg[1][:2]); Hh = math.dist(seg[0], seg[3])
        for j in range(2):
            s0 = 0.12 + j * (W - 0.12) / 2; s1 = s0 + (W - 0.12) / 2 - 0.14
            pane(glass, frame, seg, s0, s1, 0.16, Hh - 0.16, lod, 0.09)
    # ---- boarding deck: doors down into both saloons (dark, with steps), posts, gate rail, step markings
    for xd, sgn in ((xb1 + 0.012, 1), (xa - 0.012, -1)):
        zb = h.zdeck(xd)
        d = [(xd, -0.45, zb + 0.01), (xd, 0.45, zb + 0.01), (xd, 0.45, zb + HL - 0.12), (xd, -0.45, zb + HL - 0.12)]
        det.poly(d if sgn > 0 else d[::-1], 'interior')
        if hi:
            for st in range(3):     # the first steps going down, catching the light inside the doorway
                zz = zb + 0.02 - 0.0 * st
                box('', (xd - sgn * (0.12 + 0.22 * st), 0, zb - 0.18 * (st + 1) + 0.15), (0.11, 0.42, 0.015), 'deck_grey', part=det)
            tube('', [(xd + sgn * 0.01, -0.45, zb), (xd + sgn * 0.01, -0.45, zb + HL - 0.12), (xd + sgn * 0.01, 0.45, zb + HL - 0.12), (xd + sgn * 0.01, 0.45, zb)], 0.016, 'rail', 6, part=det)
        hazard(det, xd + sgn * 0.02 if False else min(xd, xd + sgn * 0.3), max(xd, xd + sgn * 0.3), -0.45, 0.45, zb + 0.012, lod)
    for sg in (1, -1):
        y = sg * (wd(xb1) - 0.08)
        for x in (xb1 + 0.05, xt0 - 0.05):
            cyl('', (x, y, h.zdeck(x)), (x, y, h.zdeck(x) + 1.05), 0.035, 'rail', 10 if hi else 5, part=det)
        tube('', [(xb1 + 0.05, y, zd + 1.0), (xt0 - 0.05, y, zd + 1.0)], 0.02, 'rail', 6, part=det)
        if hi:
            tube('', [(xb1 + 0.05, y, zd + 0.55), (xt0 - 0.05, y, zd + 0.55)], 0.012, 'rail', 6, part=det)
        hazard(det, xb1 + 0.1, xt0 - 0.1, sg * (wd(xb1) - 0.05), sg * (wd(xb1) - 0.35), zd + 0.012, lod)
        zl = zd + 1.05; f = (zl - zd) / (zt - zd); yl = wt - 0.05 * f       # turret side leans in by 5 cm
        logo(det, xt0 + 0.75, sg * (yl + 0.006), zl, sg, 0.15, lod)
        if hi:
            txt.append(Text('Actv', (xt0 + 1.05, sg * (yl + 0.005), zl), sg, 0.17, 'logo_blue', align='LEFT', extrude=0.002))
            life_ring(det, xt0 + 0.45, sg * (wt + 0.03), zd + 0.75, lod, 0.22)
    # ---- roofs: rafts on the aft saloon, grab rails, mast on the turret, exhaust
    rafts = Part('rafts', smooth=False); rafts.bevel = 0.04
    for (x, y) in ((-6.6 * k, 0.6), (-6.6 * k, -0.6), (-5.2 * k, 0.6), (-5.2 * k, -0.6)):
        raft(rafts, x, y, zta + 0.03, 'x', lod); raft_straps(det, x, y, zta + 0.03, 'x', lod)
    raft(rafts, -3.9 * k, 0.6, zta + 0.03, 'x', lod); raft_straps(det, -3.9 * k, 0.6, zta + 0.03, 'x', lod)
    parts.append(rafts)
    if hi:
        for sg in (1, -1):
            xs = [xb0 + 1.0 + i * (xb1 - xb0 - 1.4) / 16 for i in range(17)]
            tube('', [(x, sg * (ws(x) - 0.3), zta + 0.16) for x in xs], 0.015, 'rail', 6, part=det)
            for x in xs[::4]: tube('', [(x, sg * (ws(x) - 0.3), zta + 0.02), (x, sg * (ws(x) - 0.3), zta + 0.16)], 0.012, 'rail', 5, part=det)
    nav_mast(det, (xt0 + xt1) / 2 - 0.2, zt + 0.04, 0.7, lod)
    ex = (-6.0 * k, 0.75, zta + 0.5)
    cyl('', (-6.0 * k, 0.75, zta), ex, 0.09, 'black_paint', 12 if hi else 6, part=det)
    xb = h.x_end(('g',)) - 0.5
    searchlight(det, xb, 0, h.zgun(xb), lod)
    for sg in (1, -1):
        bitts(det, xf + 2.0 * k, sg * 0.22, h.zdeck(xf + 2.0 * k), lod)          # out on the nose, clear of the windows
        bitts(det, xb0 - 0.65, sg * 0.85, h.zdeck(xb0 - 0.65), lod)
        railing(det, [(x, sg * y) for (x, y) in gun_path(h, h.XT + 0.25, xb0 - 0.05, 0.05, 5)], h.zgun, 0.75, lod, every=0.6)
    staff(det, h.XT + 0.3, h.zgun(h.XT + 0.3) + 0.6, 1.0, lod)
    parts.append(nose_panel(h, xf + 0.7 * k, xf + 2.6 * k, -0.44, -0.17, 'white_paint', lod))
    if hi:
        for sg in (1, -1):
            t = hull_text(h, number, xf + 1.65 * k, -0.305, sg, 0.21, 'text_black'); t.pos = (t.pos[0], t.pos[1] + sg * 0.008, t.pos[2]); txt.append(t)
            txt.append(hull_text(h, reg, -3.0 * k, -0.30, sg, 0.15, 'white_paint'))
    parts += [glass, frame, det]
    return parts, txt, ex, (L, B)

def motoscafo(lod='hi', number='275'):
    return low_boat(lod, 21.1, 3.75, ('red_band', 'hull_green', 'antifoul'), number, 'VE 9021')

def lancione(lod='hi', number='203'):
    return low_boat(lod, 21.1, 3.75, ('red_band', 'hull_black', 'antifoul_red'), number, 'VE 2747')


def nose_bumper(h, lod, z_off=0.0, r=0.16):
    spec = ('d', z_off)
    xe = h.x_end(spec); x0 = xe - 3.2
    n = 34 if lod == 'hi' else 8
    pts = [(x0 + (xe - 0.03 - x0) * k / n, 0, 0) for k in range(n + 1)]
    pts = [(x, h.w_at(spec, x) + r * 0.5, h.zrow(spec, x)) for (x, _, _) in pts]
    tip = (xe + r * 0.5, 0.0, h.zrow(spec, xe))
    return tube('bumper', pts + [tip] + [(x, -y, z) for (x, y, z) in reversed(pts)], r, 'rubber', 14 if lod == 'hi' else 6)


# ---------------------------------------------------------------- motonave (big lagoon boat)
def motonave(lod='hi', number=''):
    L, B = 31.0, 5.5
    hi = lod == 'hi'
    h = Hull(L, B, d0=0.95, rise=0.45, bul=1.0, bow_bul=0.35, opens=[(5.2, 7.0, 0.12)], keel=-0.9, fore=2.8, stem_p=0.55,
             us=0.13, ub=0.62, r0=0.55, flare=0.06)
    h.bilge = 0.48
    if hi:
        rows = [('g',), ('d', 0.6), ('d', 0.12), ('d', -0.02), ('d', -0.16), ('z', 0.5), ('z', 0.28), ('z', 0.12), ('z', 0.0)]
        rows += [('t', t) for t in (0.15, 0.32, 0.5, 0.67, 0.82, 0.93, 1.0)]
    else:
        rows = [('g',), ('d', 0.12), ('d', -0.02), ('z', 0.28), ('z', 0.0), ('t', 0.5), ('t', 1.0)]
    def band(r):
        a = rows[r]
        if a[0] == 'g' or (a[0] == 'd' and a[1] > 0.10): return 'white_paint'
        if a == ('d', 0.12): return 'green_band'
        if a[0] == 'd' or (a[0] == 'z' and a[1] > 0.28): return 'hull_black'
        return 'antifoul'
    parts = build_hull(h, rows, [band(r) for r in range(len(rows) - 1)], lod)
    parts += build_deck(h, lod, 'deck_grey', 'white_paint', 'white_paint', th=0.08)
    parts.append(fender_belt(h, -0.09, 0.13, lod))
    parts.append(wedge_stops(h, [-12, -9, -6, -3, 0, 3, 8.5, 11], lod, z_off=0.02, hgt=0.6))
    zd = h.zdeck(0.0); Z2 = zd + 2.45
    wd = lambda x: h.w_at(('d', 0.0), x)
    det = Part('details', sharp=45.0); txt = []
    mc = Shell('cabin', -10.2, 5.2, lambda x: wd(x) - 0.03, h.zdeck, Z2 + 0.03, 'white_paint', R=0.05, crown=0.0, tumble=0.12,
               aft=(0.5, 0.4), fore=(0.2, 0.15), n=(70, 14))
    zw0 = h.zgun(0) + 0.12
    parts += with_windows(mc, lod, side=dict(ranges=[(-9.75 + k * 1.42, -9.75 + k * 1.42 + 1.2) for k in range(10)], zlo=zw0, zhi=Z2 - 0.22, rc=0.14, mullion=Z2 - 0.48),
                          ends=[dict(panes=[(-0.6, -0.03), (0.03, 0.6)], zlo=zd + 0.35, zhi=Z2 - 0.25, rc=0.08, front=False)])
    fc = Shell('cabin_fwd', 7.0, 10.6, lambda x: wd(x) - 0.25, h.zdeck, Z2 + 0.03, 'white_paint', R=0.25, crown=0.06, tumble=0.12,
               aft=(0.05, 0.05), fore=(0.9, 0.7), rake=(9.2, h.zdeck(10.6) + 1.2), n=(40, 10))
    parts += with_windows(fc, lod, side=dict(ranges=[(7.3, 8.75)], zlo=h.zgun(8) + 0.12, zhi=Z2 - 0.25, rc=0.12),
                          slope=dict(panes=slope_panes(fc, 9.45, 10.15, 3), xa=9.45, xb=10.15))
    up = Shell('upper_deck', -10.9, 10.4, lambda x: h.w_at(('g',), clamp(x, -15.4, 10.4)) + 0.05, Z2, Z2 + 0.16, 'fascia', R=0.06,
               crown=0.03, tumble=0.0, aft=(1.6, 1.2), fore=(1.4, 1.0), top_mat='deck_grey', n=(70, 14))
    parts.append(up.part(lod))
    zt = lambda x, y=0.0: up.roof_z(x, y)
    # rail all round the upper deck, benches, funnel, wheelhouse
    path = []
    xs = [up.x0 + 0.15 + (up.x1 - up.x0 - 0.3) * k / 40 for k in range(41)]
    path = [(x, up.wc(x) - 0.12) for x in xs] + [(x, -(up.wc(x) - 0.12)) for x in reversed(xs)]
    path.append(path[0])
    railing(det, path, lambda x: zt(x), 1.0, lod, every=1.4)
    if hi:
        for x in (-8.5, -7.0, -4.0, -2.5, -1.0, 0.5, 2.0, 3.5):
            for y in (-1.2, 1.2):
                seat_row(det, x, y, zt(x, y), 3, lod, mat='rail_wood', facing=1, pitch=0.48)
    fun = Shell('funnel', -7.4, -6.2, 0.38, lambda x: zt(-6.8) - 0.02, zt(-6.8) + 1.3, 'black_paint', R=0.1, crown=0.0, tumble=0.04,
                aft=(0.35, 0.3), fore=(0.35, 0.3), n=(12, 6))
    parts.append(fun.part(lod))
    ex = (-6.8, 0.0, zt(-6.8) + 1.3)
    wh = Shell('wheelhouse', 6.0, 8.7, 1.45, lambda x: zt(x) - 0.02, zt(7.4) + 1.6, 'white_paint', R=0.14, crown=0.06, tumble=0.08,
               aft=(0.2, 0.2), fore=(0.3, 0.3), rake=(8.0, zt(8.7) + 1.15), top_mat='roof', n=(28, 8))
    parts += with_windows(wh, lod, side=dict(ranges=[(6.3, 7.8)], zlo=zt(7) + 0.85, zhi=zt(7) + 1.4, rc=0.07),
                          slope=dict(panes=slope_panes(wh, 8.15, 8.55, 3, margin=0.08), xa=8.15, xb=8.55))
    nav_mast(det, 7.0, wh.roof_z(7.0, 0), 1.1, lod)
    rafts = Part('rafts', smooth=False); rafts.bevel = 0.05
    for (x, y) in ((-9.6, 1.5), (-9.6, -1.5), (4.6, 1.8), (4.6, -1.8)):
        raft(rafts, x, y, zt(x, y), 'x', lod); raft_straps(det, x, y, zt(x, y), 'x', lod)
    for (x, y) in ((11.3, 0.8), (11.3, -0.8), (12.2, 0.0)):
        raft(rafts, x, y, h.zdeck(x), 'y', lod); raft_straps(det, x, y, h.zdeck(x), 'y', lod)
    parts.append(rafts)
    for sg in (1, -1):
        railing(det, [(x, sg * y) for (x, y) in gun_path(h, -15.1, -10.4, 0.05)], h.zgun, 0.32, lod, cap='rail_wood', mid=False)
        bitts(det, -14.6, sg * 1.5, h.zdeck(-14.6), lod); bitts(det, 13.6, sg * 0.5, h.zdeck(13.6), lod)
        hazard(det, 5.25, 6.95, sg * (wd(6.1) - 0.08), sg * (wd(6.1) - 0.45), h.zdeck(6.1) + 0.012, lod)
        for x in (5.2, 7.0):
            y = sg * (h.w_at(('g',), x) - 0.07)
            box('', (x, y, (h.zdeck(x) + h.zgun(x) + 0.35) / 2), (0.08, 0.08, (h.zgun(x) + 0.35 - h.zdeck(x)) / 2), 'white_paint', part=det)
        life_ring(det, 4.0, sg * (mc.side_y(4.0, zd + 1.6) + 0.03), zd + 1.6, lod, 0.3) if False else None
        life_ring(det, -12.0, sg * (h.w_at(('g',), -12.0) - 0.02), h.zgun(-12.0) - 0.2, lod, 0.3)
        if hi:
            txt.append(hull_text(h, 'Actv', 9.2, 0.55, sg, 0.45, 'text_black'))
            for x in (-9.0 + k * 1.42 for k in range(10)):
                grille(det, h, x + 0.25, 0.55, lod=lod) if sg > 0 else None
        logo(det, -1.0, sg * (h.w_at(('d', 0.55), -1.0) + 0.007), zd + 0.55, sg, 0.26, lod)
    xb = h.x_end(('g',)) - 0.7
    searchlight(det, xb, 0, h.zgun(xb) - 0.04, lod)
    staff(det, h.XT + 0.4, h.zgun(h.XT + 0.4) + 0.32, 1.5, lod)
    parts.append(det)
    return parts, txt, ex, (L, B)


TYPES = {'motobattello': motobattello, 'motoscafo': motoscafo, 'lancione': lancione, 'motonave': motonave}
