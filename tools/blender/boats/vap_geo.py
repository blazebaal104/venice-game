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


# ---------------------------------------------------------------- motoscafo (circular lines)
def motoscafo(lod='hi', number='275'):
    L, B = 21.1, 3.75
    hi = lod == 'hi'
    h = Hull(L, B, d0=0.60, rise=0.34, bul=0.14, bow_bul=0.08, keel=-0.55, fore=2.4, stem_p=0.6, us=0.12, ub=0.52, r0=0.52, flare=0.05)
    h.bilge = 0.5
    if hi:
        rows = [('g',), ('d', -0.03), ('d', -0.10), ('z', 0.40), ('z', 0.20), ('z', 0.08), ('z', 0.0)]
        rows += [('t', t) for t in (0.15, 0.32, 0.5, 0.67, 0.82, 0.93, 1.0)]
    else:
        rows = [('g',), ('d', -0.03), ('z', 0.20), ('z', 0.0), ('t', 0.5), ('t', 1.0)]
    def band(r):
        a = rows[r]
        if a[0] == 'g': return 'red_band'
        if a[0] == 'd' or (a[0] == 'z' and a[1] > 0.2): return 'hull_green'
        return 'antifoul'
    parts = build_hull(h, rows, [band(r) for r in range(len(rows) - 1)], lod)
    parts += build_deck(h, lod, 'deck_grey', 'white_paint', 'red_band', th=0.05)
    parts.append(fender_belt(h, -0.06, 0.075, lod))
    parts.append(nose_bumper(h, lod, -0.02, 0.16))
    parts.append(wedge_stops(h, [-8.0, -5.0, -2.0, 1.0, 4.0], lod, z_off=-0.28, hgt=0.3, out=0.08))
    zd = h.zdeck(0.0)
    wd = lambda x: h.w_at(('d', 0.0), x)
    det = Part('details', sharp=45.0); txt = []
    # forward cabin sweeping down into a raked windscreen, rounded nose in plan
    fc = Shell('cabin_fwd', 2.3, 8.0, lambda x: wd(x) - 0.12, h.zdeck, zd + 1.70, 'white_paint', R=0.22, crown=0.08, tumble=0.10,
               aft=(0.05, 0.05), fore=(0.75, 0.55), rake=(6.55, h.zdeck(8.0) + 0.80), top_mat='roof', n=(64, 14))
    fwins = [(2.6, 3.45), (3.6, 4.45), (4.6, 5.45), (5.6, 6.05)]
    parts += with_windows(fc, lod, side=dict(ranges=fwins, zlo=zd + 0.82, zhi=zd + 1.40, rc=0.12),
                          slope=dict(panes=slope_panes(fc, 6.85, 7.5, 3), xa=6.85, xb=7.5))
    wipers(det, [((7.5, y, fc.roof_z(7.5, y) + 0.03), (7.15, y + 0.18, fc.roof_z(7.15, y + 0.18) + 0.03)) for y in (-0.6, 0.0, 0.6)], lod)
    # wheelhouse amidships, a little higher
    wh = Shell('wheelhouse', 0.3, 2.3, lambda x: wd(x) - 0.12, h.zdeck, zd + 1.98, 'white_paint', R=0.12, crown=0.06, tumble=0.10,
               aft=(0.05, 0.05), fore=(0.05, 0.05), top_mat='roof', n=(20, 6))
    parts += with_windows(wh, lod, side=dict(ranges=[(0.55, 2.05)], zlo=zd + 1.05, zhi=zd + 1.80, rc=0.08))
    # aft cabin and its roof
    ac = Shell('cabin_aft', -8.7, -0.9, lambda x: wd(x) - 0.12, h.zdeck, zd + 1.64, 'white_paint', R=0.06, crown=0.0, tumble=0.10,
               aft=(0.7, 0.55), fore=(0.05, 0.05), n=(56, 12))
    awins = [(-8.3 + k * 1.22, -8.3 + k * 1.22 + 1.02) for k in range(6)]
    parts += with_windows(ac, lod, side=dict(ranges=awins, zlo=zd + 0.82, zhi=zd + 1.42, rc=0.12),
                          ends=[dict(panes=[(-0.42, 0.42)], zlo=zd + 0.3, zhi=zd + 1.42, rc=0.08, front=False),
                                dict(panes=[(-0.42, 0.42)], zlo=zd + 0.3, zhi=zd + 1.42, rc=0.08, front=True)])
    roof = Shell('roof', -8.95, 0.38, lambda x: wd(x) + 0.02, zd + 1.64, zd + 1.74, 'fascia', R=0.05, crown=0.05, tumble=0.0,
                 aft=(0.9, 0.75), fore=(0.15, 0.15), top_mat='roof', n=(56, 12))
    parts.append(roof.part(lod))
    rt = lambda x, y=0.0: roof.roof_z(x, y)
    # boarding area between the cabins: posts, step, handrails
    for sg in (1, -1):
        y = sg * (wd(-0.3) - 0.1)
        for x in (-0.82, 0.25):
            cyl('', (x, y, zd), (x, y, zd + 1.64), 0.04, 'white_paint', 10 if hi else 5, part=det)
        hazard(det, -0.85, 0.28, sg * (wd(-0.3) - 0.06), sg * (wd(-0.3) - 0.42), zd + 0.012, lod)
        tube('', [(-0.78, y, zd + 0.95), (0.2, y, zd + 0.95)], 0.02, 'rail', 6, part=det)
    # rafts on the aft roof, one on the bow
    rafts = Part('rafts', smooth=False); rafts.bevel = 0.05
    for (x, y) in ((-6.9, 0.62), (-6.9, -0.62), (-5.3, 0.62), (-5.3, -0.62)):
        raft(rafts, x, y, rt(x, y), 'x', lod); raft_straps(det, x, y, rt(x, y), 'x', lod)
    raft(rafts, 8.75, 0.0, h.zdeck(8.75), 'y', lod); raft_straps(det, 8.75, 0.0, h.zdeck(8.75), 'y', lod)
    parts.append(rafts)
    if hi:          # grab rails along the aft roof edge
        for sg in (1, -1):
            xs = [-8.2 + k * 0.4 for k in range(20)]
            tube('', [(x, sg * (wd(x) - 0.25), rt(x, wd(x) - 0.25) + 0.12) for x in xs], 0.015, 'rail', 6, part=det)
            for x in xs[::4]:
                tube('', [(x, sg * (wd(x) - 0.25), rt(x, wd(x) - 0.25)), (x, sg * (wd(x) - 0.25), rt(x, wd(x) - 0.25) + 0.12)], 0.012, 'rail', 5, part=det)
    xb = h.x_end(('g',)) - 0.55
    searchlight(det, xb, 0, h.zgun(xb), lod)
    nav_mast(det, 1.6, wh.roof_z(1.6, 0), 0.75, lod)
    ex = (-6.5, 0.8, rt(-6.5, 0.8) + 0.45)
    cyl('', (-6.5, 0.8, rt(-6.5, 0.8)), ex, 0.09, 'black_paint', 12 if hi else 6, part=det)
    # small open aft deck with a rail and the flag
    for sg in (1, -1):
        railing(det, [(x, sg * y) for (x, y) in gun_path(h, -10.35, -8.75, 0.05, 5)], h.zgun, 0.75, lod, every=0.6)
        bitts(det, -9.95, sg * 0.95, h.zdeck(-9.95), lod); bitts(det, 9.55, sg * 0.32, h.zdeck(9.55), lod)
        life_ring(det, 1.3, sg * (wh.side_y(1.3, zd + 0.6) + 0.03), zd + 0.6, lod, 0.24)
        board(det, txt, 1.3, sg * (wh.side_y(1.3, zd + 1.9) + 0.02), zd + 1.9, sg, 'LINEA 5.1', w=0.45, lod=lod, size=0.1) if False else None
    staff(det, h.XT + 0.3, h.zgun(h.XT + 0.3) + 0.6, 1.1, lod)
    parts.append(nose_panel(h, 7.6, 9.55, -0.36, -0.03, 'white_paint', lod))
    for sg in (1, -1):
        logo(det, 0.75, sg * (wh.side_y(0.75, zd + 0.58) + 0.004), zd + 0.58, sg, 0.17, lod)
        if hi:
            txt.append(side_text(wh, 'Actv', 1.55, zd + 0.58, 0.2, 'logo_blue', sg))
            t = hull_text(h, number, 8.55, -0.20, sg, 0.26, 'text_black'); t.pos = (t.pos[0], t.pos[1] + sg * 0.008, t.pos[2]); txt.append(t)
            txt.append(hull_text(h, 'VE 9021', 4.6, -0.32, sg, 0.15, 'white_paint'))
    parts.append(det)
    return parts, txt, ex, (L, B)


def nose_bumper(h, lod, z_off=0.0, r=0.16):
    spec = ('d', z_off)
    xe = h.x_end(spec); x0 = xe - 3.2
    n = 34 if lod == 'hi' else 8
    pts = [(x0 + (xe - 0.03 - x0) * k / n, 0, 0) for k in range(n + 1)]
    pts = [(x, h.w_at(spec, x) + r * 0.5, h.zrow(spec, x)) for (x, _, _) in pts]
    tip = (xe + r * 0.5, 0.0, h.zrow(spec, xe))
    return tube('bumper', pts + [tip] + [(x, -y, z) for (x, y, z) in reversed(pts)], r, 'rubber', 14 if lod == 'hi' else 6)


# ---------------------------------------------------------------- lancione (lagoon Gran Turismo)
def lancione(lod='hi', number='203'):
    L, B = 19.6, 4.3
    hi = lod == 'hi'
    h = Hull(L, B, d0=0.70, rise=0.40, bul=0.16, bow_bul=0.08, keel=-0.55, fore=2.6, stem_p=0.62, us=0.12, ub=0.50, r0=0.55, flare=0.06)
    h.bilge = 0.5
    if hi:
        rows = [('g',), ('d', 0.0), ('d', -0.10), ('z', 0.42), ('z', 0.15), ('z', 0.06), ('z', 0.0)]
        rows += [('t', t) for t in (0.15, 0.32, 0.5, 0.67, 0.82, 0.93, 1.0)]
    else:
        rows = [('g',), ('d', 0.0), ('d', -0.10), ('z', 0.15), ('z', 0.0), ('t', 0.5), ('t', 1.0)]
    def band(r):
        a = rows[r]
        if a[0] == 'g': return 'white_paint'
        if a == ('d', 0.0): return 'red_band'
        if a[0] == 'd' or (a[0] == 'z' and a[1] > 0.15): return 'hull_black'
        return 'antifoul_red'
    parts = build_hull(h, rows, [band(r) for r in range(len(rows) - 1)], lod)
    parts += build_deck(h, lod, 'deck_grey', 'white_paint', 'white_paint', th=0.05)
    parts.append(fender_belt(h, -0.12, 0.075, lod))
    parts.append(nose_bumper(h, lod, 0.02, 0.17))
    parts.append(wedge_stops(h, [-7.5, -4.5, -1.5, 1.5, 4.5], lod, z_off=-0.3, hgt=0.32, out=0.08))
    zd = h.zdeck(0.0)
    wd = lambda x: h.w_at(('d', 0.0), x)
    det = Part('details', sharp=45.0); txt = []
    fc = Shell('cabin_fwd', 1.7, 7.5, lambda x: wd(x) - 0.12, h.zdeck, zd + 1.50, 'white_paint', R=0.26, crown=0.10, tumble=0.11,
               aft=(0.05, 0.05), fore=(0.85, 0.62), rake=(5.8, h.zdeck(7.5) + 0.68), n=(64, 14))
    parts += with_windows(fc, lod, side=dict(ranges=[(2.0, 2.75), (2.9, 3.65), (3.8, 4.55), (4.7, 5.25)], zlo=zd + 0.78, zhi=zd + 1.22, rc=0.12),
                          slope=dict(panes=slope_panes(fc, 6.05, 6.85, 2), xa=6.05, xb=6.85))
    wipers(det, [((6.86, y, fc.roof_z(6.86, y) + 0.03), (6.5, y + 0.2, fc.roof_z(6.5, y + 0.2) + 0.03)) for y in (-0.5, 0.4)], lod)
    if hi:          # rail on the forward cabin roof
        for sg in (1, -1):
            xs = [2.0 + k * 0.3 for k in range(12)]
            tube('', [(x, sg * (fc.yc(x) - 0.05), fc.roof_z(x, fc.yc(x) - 0.05) + 0.25) for x in xs], 0.016, 'rail', 6, part=det)
            for x in xs[::3] + [xs[-1]]:
                yy = sg * (fc.yc(x) - 0.05)
                tube('', [(x, yy, fc.roof_z(x, yy)), (x, yy, fc.roof_z(x, yy) + 0.25)], 0.013, 'rail', 5, part=det)
    wh = Shell('wheelhouse', -0.9, 1.7, 1.38, h.zdeck, zd + 2.42, 'white_paint', R=0.14, crown=0.06, tumble=0.08,
               aft=(0.15, 0.15), fore=(0.25, 0.25), rake=(0.9, zd + 2.0), top_mat='roof', n=(28, 8))
    parts += with_windows(wh, lod, side=dict(ranges=[(-0.6, 0.65)], zlo=zd + 1.62, zhi=zd + 2.18, rc=0.07),
                          slope=dict(panes=slope_panes(wh, 1.05, 1.5, 2, margin=0.08), xa=1.05, xb=1.5))
    ac = Shell('cabin_aft', -9.0, -4.8, lambda x: wd(x) - 0.12, h.zdeck, zd + 1.78, 'white_paint', R=0.06, crown=0.0, tumble=0.10,
               aft=(0.85, 0.7), fore=(0.05, 0.05), n=(40, 10))
    parts += with_windows(ac, lod, side=dict(ranges=[(-8.45, -7.55), (-7.4, -6.5), (-6.35, -5.45)], zlo=zd + 0.85, zhi=zd + 1.52, rc=0.12),
                          ends=[dict(panes=[(-0.42, 0.42)], zlo=zd + 0.3, zhi=zd + 1.55, rc=0.08, front=True)])
    roof = Shell('roof', -9.2, -0.75, lambda x: wd(x) + 0.02, zd + 1.78, zd + 1.88, 'fascia', R=0.05, crown=0.05, tumble=0.0,
                 aft=(1.0, 0.8), fore=(0.2, 0.2), top_mat='roof', n=(50, 12))
    parts.append(roof.part(lod))
    rt = lambda x, y=0.0: roof.roof_z(x, y)
    # open standing deck: posts, white rails, a few seats, boarding step
    for sg in (1, -1):
        for x in (-4.65, -2.8, -0.95):
            y = sg * (wd(x) - 0.1)
            cyl('', (x, y, h.zdeck(x)), (x, y, zd + 1.78), 0.04, 'white_paint', 10 if hi else 5, part=det)
        railing(det, [(x, sg * y) for (x, y) in gun_path(h, -4.65, -0.95, 0.1, 8, spec=('d', 0.0))], h.zgun, 0.78, lod, every=0.93)
        hazard(det, -2.6, -1.1, sg * (wd(-1.9) - 0.05), sg * (wd(-1.9) - 0.4), h.zdeck(-1.9) + 0.012, lod)
        life_ring(det, -4.95, sg * (ac.side_y(-4.95, zd + 1.0) + 0.0), zd + 1.0, lod, 0.24, normal='x') if False else None
    if hi:
        for x in (-4.2, -3.5):
            seat_row(det, x, 0.0, h.zdeck(x), 4, lod, facing=1)
    rafts = Part('rafts', smooth=False); rafts.bevel = 0.05
    for (x, y) in ((-8.1, 0.68), (-8.1, -0.68), (-6.6, 0.68), (-6.6, -0.68)):
        raft(rafts, x, y, rt(x, y), 'x', lod); raft_straps(det, x, y, rt(x, y), 'x', lod)
    parts.append(rafts)
    xb = h.x_end(('g',)) - 0.5
    searchlight(det, xb, 0, h.zgun(xb), lod)
    nav_mast(det, 0.1, wh.roof_z(0.1, 0), 0.7, lod)
    ex = (-2.4, -0.9, rt(-2.4, -0.9) + 0.4)
    cyl('', (-2.4, -0.9, rt(-2.4, -0.9)), ex, 0.09, 'black_paint', 12 if hi else 6, part=det)
    ac_unit(det, -4.3, 0.0, rt(-4.3), lod, 0.35, 0.3)
    for sg in (1, -1):
        bitts(det, 8.5, sg * 0.35, h.zdeck(8.5), lod); bitts(det, -9.25, sg * 1.0, h.zdeck(-9.25), lod)
        cleat(det, 0.5, sg * (wd(0.5) - 0.06), h.zgun(0.5), lod); cleat(det, -6.0, sg * (wd(-6.0) - 0.06), h.zgun(-6.0), lod)
        railing(det, [(x, sg * y) for (x, y) in gun_path(h, -9.75, -9.05, 0.05, 3)], h.zgun, 0.75, lod, every=0.5)
        life_ring(det, -0.2, sg * (wh.side_y(-0.2, zd + 0.9) + 0.03), zd + 0.9, lod, 0.24)
    staff(det, h.XT + 0.3, h.zgun(h.XT + 0.3) + 0.6, 1.1, lod)
    parts.append(nose_panel(h, 7.3, 9.3, -0.40, 0.16, 'white_paint', lod))
    for sg in (1, -1):
        logo(det, 0.9 if False else -0.45, sg * (wh.side_y(-0.45, zd + 1.0) + 0.004), zd + 1.0, sg, 0.17, lod)
        if hi:
            t = hull_text(h, number, 8.3, -0.12, sg, 0.28, 'text_black'); t.pos = (t.pos[0], t.pos[1] + sg * 0.008, t.pos[2]); txt.append(t)
            txt.append(hull_text(h, 'VE 2747', 5.6, -0.36, sg, 0.15, 'white_paint'))
            txt.append(side_text(wh, 'Actv', 0.4, zd + 1.0, 0.2, 'logo_blue', sg))
    parts.append(det)
    return parts, txt, ex, (L, B)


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
