"""ACTV waterbuses (vaporetti): pure-python geometry for the Blender build (build_vap.py) and local previews.
Modelled on reference photos of the real fleet:
  motobattello - classic vaporetto (Actv 43, 90, 5): cream bulwarks and cabin over a green band and black hull,
                 red-brown antifouling; high bow bulwark, grey wheelhouse with big windows, open entry amidships,
                 long windowed cabin, open aft deck under the roof overhang, red life rafts.
  motoscafo    - low and slim for the low bridges (275, VE 9021): white upperworks, dark green/black hull with a red
                 stripe at the gunwale, black rubber bumper round the nose, forward + aft cabins, wheelhouse amidships.
  lancione     - Gran Turismo type (203, VE 8001/207): white, black hull with red stripe, low forward cabin with raked
                 windscreen, raised wheelhouse amidships, open standing deck, aft cabin with rafts on the roof.
  motonave     - big lagoon boat: main cabin, open upper deck with railings, wheelhouse on top, funnel.
Real size here (the game export scales by 0.9, see build_vap.py). +X bow, +Y port, +Z up, waterline z = 0."""
import math
from taxi_geo import Part, tube, box, cyl, _cone, revolve, rounded_rect, lerp, clamp, smoothstep


class Text:
    def __init__(self, body, pos, side, size, mat, axis='y', align='CENTER', extrude=0.004):
        self.body = body; self.pos = pos; self.side = side; self.size = size; self.mat = mat
        self.axis = axis; self.align = align; self.extrude = extrude; self.yaw = 0.0

def hull_text(h, body, x, z_off, side, size, mat, spec=None):
    """lettering lying on the hull side: on the surface and turned to follow it in plan"""
    spec = spec or ('d', z_off)
    w = h.w_at(spec, x); slope = (h.w_at(spec, x + 0.4) - h.w_at(spec, x - 0.4)) / 0.8
    t = Text(body, (x, side * (w + 0.006), h.zdeck(x) + z_off), side, size, mat, extrude=0.002)
    t.yaw = side * math.atan(slope)
    return t


# ---------------------------------------------------------------- hull
class Hull:
    def __init__(s, L, B, d0, rise, bul, opens=(), bow_bul=0.25, keel=-0.6, us=0.11, ub=0.62, r0=0.64,
                 fore=1.7, stem_p=0.40, flare=0.035, fender=0.10):
        s.L = L; s.XT = -L / 2; s.XB = L / 2; s.hb = B / 2 - fender
        s.d0 = d0; s.rise = rise; s.bul = bul; s.opens = opens; s.bow_bul = bow_bul; s.keel = keel
        s.us = us; s.ub = ub; s.r0 = r0; s.fore = fore; s.stem_p = stem_p; s.flare = flare

    def u_of(s, x): return clamp((x - s.XT) / s.L, 0, 1)

    def zdeck(s, x):
        u = s.u_of(x)
        return s.d0 + s.rise * max(0.0, (u - 0.5) / 0.5) ** 2

    def bul_h(s, x):
        u = s.u_of(x)
        h = s.bul + s.bow_bul * smoothstep(0.80, 0.97, u)
        for (x0, x1, hh) in s.opens:
            f = smoothstep(x0 - 0.10, x0, x) * (1 - smoothstep(x1, x1 + 0.10, x))
            h = lerp(h, hh, f)
        return h

    def zgun(s, x): return s.zdeck(x) + s.bul_h(x)

    def plan(s, u):
        if u < s.us:
            d = (s.us - u) / s.us
            return s.r0 + (1 - s.r0) * math.sqrt(max(0.0, 1 - d * d))
        if u > s.ub:
            t = (u - s.ub) / (1 - s.ub)
            return (1 - t ** 1.7) * (1 + 0.3 * t * (1 - t))
        return 1.0

    def x_stem(s, z):
        ztop = s.zgun(s.XB); t = clamp((z - s.keel) / (ztop - s.keel), 0, 1)
        return s.XB - s.fore + s.fore * t ** s.stem_p

    def zrow(s, spec, x):
        k = spec[0]
        if k == 'g': return s.zgun(x)
        if k == 'd': return s.zdeck(x) + spec[1]
        if k == 'z': return spec[1]
        return None

    def x_end(s, spec):
        if spec[0] == 't':
            return s.x_stem(lerp(s.zch, s.keel, math.sin(spec[1] * math.pi / 2)))
        return s.x_stem(s.zrow(spec, s.XB - 0.2))

    def wfac(s, z):
        return 1 - s.flare * clamp(1 - z / max(s.d0, 0.1), 0, 1)

    def point(s, spec, u):
        xe = s.x_end(spec); x = lerp(s.XT, xe, u)
        if spec[0] == 't':
            a = spec[1] * math.pi / 2
            z = lerp(s.zch, s.keel, math.sin(a)) * (1 - 0.3 * (1 - u) ** 6 * 0)
            # the bottom rises a little towards the stern (run)
            z = s.zch + (s.keel + 0.12 * max(0.0, (0.25 - u) / 0.25) - s.zch) * math.sin(a)
            w = s.hb * s.plan(u) * s.wfac(s.zch) * math.cos(a) ** 0.55
            return (x, w, z)
        z = s.zrow(spec, x)
        return (x, s.hb * s.plan(u) * s.wfac(z), z)

    def w_at(s, spec, x):
        xe = s.x_end(spec)
        if x >= xe: return 0.0
        return s.point(spec, (x - s.XT) / (xe - s.XT))[1]


def build_hull(h, rows, mats, lod, name='hull'):
    """rows: row specs top-down, mats: material for each band between consecutive rows"""
    h.zch = 0.02
    nu = 170 if lod == 'hi' else 36
    us = [0.6 * i / nu + 0.4 * (0.5 - 0.5 * math.cos(math.pi * i / nu)) for i in range(nu + 1)]
    pts = [[h.point(r, u) for u in us] for r in rows]
    p = Part(name, sharp=42.0)
    p.grid(pts, lambda r, i: mats[r])
    p.mirror_y()
    t = Part(name + '_transom', smooth=False)
    for r in range(len(pts) - 1):
        a, b = pts[r][0], pts[r + 1][0]
        t.poly([(a[0], -a[1], a[2]), (a[0], a[1], a[2]), (b[0], b[1], b[2]), (b[0], -b[1], b[2])], mats[r])
    return [p, t]

def build_deck(h, lod, deck_mat, bul_in_mat, cap_mat, th=0.07):
    """deck inside the bulwarks, the inner face of the bulwarks and their capping"""
    n = 150 if lod == 'hi' else 34
    xe = h.x_end(('d', 0.0)) - 0.12
    xs = [h.XT + 0.001 + (xe - h.XT - 0.001) * i / n for i in range(n + 1)]
    dk = Part('deck', smooth=False)
    rows = [[(x, -(h.w_at(('d', 0.0), x) - th), h.zdeck(x)) for x in xs], [(x, h.w_at(('d', 0.0), x) - th, h.zdeck(x)) for x in xs]]
    dk.grid(rows, lambda r, i: deck_mat)
    bi = Part('bulwark', sharp=40.0)
    xg = [h.XT + 0.001 + (h.x_end(('g',)) - 0.02 - h.XT) * i / n for i in range(n + 1)]
    for sg in (1, -1):
        top_out = [(x, sg * h.w_at(('g',), x), h.zgun(x)) for x in xg]
        top_in = [(x, sg * max(0.0, h.w_at(('g',), x) - th), h.zgun(x)) for x in xg]
        bot_in = [(x, sg * max(0.0, h.w_at(('d', 0.0), x) - th), h.zdeck(x)) for x in xg]
        bi.grid([top_out, top_in], lambda r, i: cap_mat, flip=(sg < 0))
        bi.grid([top_in, bot_in], lambda r, i: bul_in_mat, flip=(sg < 0))
    # across the transom
    x = h.XT + th; wg = h.w_at(('g',), h.XT + 0.001) - th; wd = h.w_at(('d', 0.0), h.XT + 0.001) - th
    bi.poly([(x, -wd, h.zdeck(x)), (x, wd, h.zdeck(x)), (x, wg, h.zgun(x)), (x, -wg, h.zgun(x))], bul_in_mat)
    bi.poly([(h.XT, -wg - th, h.zgun(h.XT)), (h.XT, wg + th, h.zgun(h.XT)), (x, wg, h.zgun(x)), (x, -wg, h.zgun(x))], cap_mat, flip=True)
    return [dk, bi]

def rub_strake(h, z_off, r, mat, lod, x_fwd=None, part=None):
    p = part or Part('strake', sharp=70.0)
    spec = ('d', z_off)
    xe = (x_fwd if x_fwd is not None else h.x_end(spec) - 0.35)
    n = 90 if lod == 'hi' else 24
    xs = [h.XT + 0.02 + (xe - h.XT - 0.02) * i / n for i in range(n + 1)]
    port = [(x, h.w_at(spec, x) + r * 0.6, h.zrow(spec, x)) for x in xs]
    stb = [(x, -y, z) for (x, y, z) in port]
    w0 = port[0][1]; z0 = port[0][2]
    stern = [(h.XT - r * 0.6, w0 * (1 - 2 * k / 6), z0) for k in range(1, 6)]
    tube('', port[::-1] + stern + stb, r, mat, 10 if lod == 'hi' else 5, part=p)
    return p

def bump_stops(h, xs, mat, lod, z0=-0.35, z1=0.22, part=None):
    p = part or Part('bumpstops', smooth=False)
    for x in xs:
        w = h.w_at(('d', 0.0), x)
        for sg in (1, -1):
            box('', (x, sg * (w + 0.07), h.zdeck(x) + (z0 + z1) / 2), (0.07, 0.07, (z1 - z0) / 2), mat, part=p)
    p.bevel = 0.025
    return p


# ---------------------------------------------------------------- superstructure
def house(name, x0, x1, w, z0, z1, body, lod, corner=0.35, rake=0.0, rake_aft=0.0, cap=True):
    """a deckhouse: rounded rectangle in plan, vertical sides; the front (and back) can be raked"""
    p = Part(name, sharp=35.0)
    seg = 5 if lod == 'hi' else 2
    out = rounded_rect((x0 + x1) / 2, 0.0, (x1 - x0) / 2, w, min(corner, w * 0.9, (x1 - x0) / 2 * 0.9), seg)
    xm = (x0 + x1) / 2
    bot = [(u, v, z0) for (u, v) in out]
    top = []
    for (u, v) in out:
        if u > xm: u2 = u - rake * clamp((u - xm) / ((x1 - x0) / 2), 0, 1) ** 4
        else: u2 = u + rake_aft * clamp((xm - u) / ((x1 - x0) / 2), 0, 1) ** 4
        top.append((u2, v, z1))
    rows = [bot, top]
    p.grid(rows, lambda r, i: body, closed_u=True)
    if cap: p.poly(top, body)
    return p

def side_x_at(x0, x1, rake, z0, z1, z):
    """front face x at height z for a raked house (front face of house())"""
    return x1 - rake * (z - z0) / (z1 - z0)

def windows_side(glass, frame, x_ranges, y, z0, z1, rc=0.09, lod='hi'):
    """window panes on the flat sides at |y|, with a black gasket frame"""
    seg = 4 if lod == 'hi' else 1
    for (a, b) in x_ranges:
        for sg in (1, -1):
            o = rounded_rect((a + b) / 2, (z0 + z1) / 2, (b - a) / 2, (z1 - z0) / 2, rc, seg)
            glass.poly([(u, sg * (y + 0.012), v) for (u, v) in o], 'glass', flip=(sg < 0))
            if frame is not None:
                o2 = rounded_rect((a + b) / 2, (z0 + z1) / 2, (b - a) / 2 + 0.035, (z1 - z0) / 2 + 0.035, rc + 0.03, seg)
                frame.poly([(u, sg * (y + 0.006), v) for (u, v) in o2], 'gasket', flip=(sg < 0))

def windows_front(glass, frame, x0, x1, rake, hz0, hz1, y_ranges, z0, z1, rc=0.08, lod='hi', back=False):
    """panes on a raked front (or back) face of a house"""
    seg = 4 if lod == 'hi' else 1
    for (a, b) in y_ranges:
        o = rounded_rect((a + b) / 2, (z0 + z1) / 2, (b - a) / 2, (z1 - z0) / 2, rc, seg)
        def P(u, v, d):
            x = (x1 - rake * (v - hz0) / (hz1 - hz0)) if not back else (x0 + rake * (v - hz0) / (hz1 - hz0))
            return (x + (d if not back else -d), u, v)
        glass.poly([P(u, v, 0.012) for (u, v) in o], 'glass', flip=back)
        if frame is not None:
            o2 = rounded_rect((a + b) / 2, (z0 + z1) / 2, (b - a) / 2 + 0.035, (z1 - z0) / 2 + 0.035, rc + 0.03, seg)
            frame.poly([P(u, v, 0.006) for (u, v) in o2], 'gasket', flip=back)

def roof(name, x0, x1, w, z, th, lod, corner=0.5, top='roof', edge='fascia'):
    p = Part(name, sharp=40.0)
    seg = 6 if lod == 'hi' else 2
    out = rounded_rect((x0 + x1) / 2, 0.0, (x1 - x0) / 2, w, corner, seg)
    bot = [(u, v, z) for (u, v) in out]
    topr = [(u, v, z + th) for (u, v) in out]
    p.grid([bot, topr], lambda r, i: edge, closed_u=True)
    # top with a gentle crown, as a grid
    nx, ny = (24, 8) if lod == 'hi' else (4, 2)
    p.poly(topr, top)
    p.poly(bot[::-1], 'underside')
    return p

def raft(p, x, y, z, along='x'):
    """red life-raft canister: ribbed red box with white straps"""
    if along == 'x': hx, hy = 0.42, 0.30
    else: hx, hy = 0.30, 0.42
    box('', (x, y, z + 0.27), (hx, hy, 0.27), 'raft_red', part=p)
    return p

def raft_straps(p, x, y, z, along='x', lod='hi'):
    if lod != 'hi': return
    if along == 'x':
        for dx in (-0.22, 0.22):
            tube('', [(x + dx, -0.31 + y, z + 0.02), (x + dx, -0.31 + y, z + 0.55), (x + dx, 0.31 + y, z + 0.55), (x + dx, 0.31 + y, z + 0.02)], 0.012, 'strap', 4, part=p)
    else:
        for dy in (-0.22, 0.22):
            tube('', [(x - 0.31, y + dy, z + 0.02), (x - 0.31, y + dy, z + 0.55), (x + 0.31, y + dy, z + 0.55), (x + 0.31, y + dy, z + 0.02)], 0.012, 'strap', 4, part=p)

def railing(p, path, z0, h, lod, cap='rail_wood', post='rail', every=1.1, mid=True):
    """path: list of (x, y) along the bulwark top; posts every ~1.1 m, top rail (wooden cap), mid rail"""
    seg = 8 if lod == 'hi' else 4
    top = [(x, y, z0 + h) for (x, y) in path]
    tube('', top, 0.03 if cap == 'rail_wood' else 0.022, cap, seg, part=p)
    if mid and lod == 'hi':
        tube('', [(x, y, z0 + h * 0.5) for (x, y) in path], 0.013, post, 6, part=p)
    # posts
    acc = 0.0; last = None
    for k, (x, y) in enumerate(path):
        if last is not None: acc += math.hypot(x - last[0], y - last[1])
        if k == 0 or k == len(path) - 1 or acc >= every:
            tube('', [(x, y, z0), (x, y, z0 + h)], 0.018, post, 6 if lod == 'hi' else 4, part=p); acc = 0.0
        last = (x, y)

def bulwark_path(h, x0, x1, inset=0.04, n=12):
    return [(x0 + (x1 - x0) * k / n, h.w_at(('g',), x0 + (x1 - x0) * k / n) - inset) for k in range(n + 1)]

def life_ring(p, x, y, z, normal='y', r=0.30, lod='hi'):
    n = 20 if lod == 'hi' else 8
    pts = []
    for k in range(n):
        a = 2 * math.pi * k / n
        if normal == 'y': pts.append((x + r * math.cos(a), y, z + r * math.sin(a)))
        else: pts.append((x, y + r * math.cos(a), z + r * math.sin(a)))
    tube('', pts, 0.055, 'ring_orange', 10 if lod == 'hi' else 5, closed=True, part=p)

def rope_coil(p, x, y, z, lod):
    if lod != 'hi': return
    for k in range(3):
        r = 0.16 - 0.025 * k
        pts = [(x + r * math.cos(2 * math.pi * j / 14), y + r * math.sin(2 * math.pi * j / 14), z + 0.025 + 0.03 * k) for j in range(14)]
        tube('', pts, 0.02, 'rope', 6, closed=True, part=p)

def bollard(p, x, y, z, lod):
    cyl('', (x, y, z), (x, y, z + 0.22), 0.07, 'black_paint', 12 if lod == 'hi' else 6, part=p)
    cyl('', (x, y, z + 0.22), (x, y, z + 0.25), 0.09, 'black_paint', 12 if lod == 'hi' else 6, part=p)

def hazard(p, x0, x1, y0, y1, z, lod):
    """yellow/black stripes on the boarding step"""
    n = 10 if lod == 'hi' else 1
    if lod != 'hi':
        p.poly([(x0, y0, z), (x1, y0, z), (x1, y1, z), (x0, y1, z)], 'hazard_yellow'); return
    for k in range(n):
        a = x0 + (x1 - x0) * k / n; b = x0 + (x1 - x0) * (k + 1) / n
        p.poly([(a, y0, z), (b, y0, z), (b + 0.0, y1, z), (a, y1, z)], 'hazard_yellow' if k % 2 == 0 else 'black_paint')

def exhaust_stack(p, x, y, z, h, lod):
    cyl('', (x, y, z), (x, y, z + h), 0.10, 'black_paint', 12 if lod == 'hi' else 6, part=p)
    return (x, y, z + h)

def searchlight(p, x, y, z, lod):
    segs = 14 if lod == 'hi' else 6
    cyl('', (x, y, z), (x, y, z + 0.18), 0.035, 'rail', 8, part=p)
    revolve('', [(-0.11, 0.0), (-0.11, 0.05), (-0.07, 0.09), (0.08, 0.1), (0.10, 0.1), (0.10, 0.0)], (x, y, z + 0.28), 'rail', segs, part=p)
    _cone('', (x + 0.101, y, z + 0.28), (x + 0.103, y, z + 0.28), 0.09, 0.09, 'lamp', segs, p, True)

def mast(p, x, z, h, lod):
    cyl('', (x, 0, z), (x, 0, z + h), 0.03, 'rail', 8, part=p)
    _cone('', (x, 0, z + h), (x, 0, z + h + 0.09), 0.04, 0.035, 'lamp', 10, p, True)
    if lod == 'hi':
        _cone('', (x, 0, z + h * 0.6), (x, 0, z + h * 0.6 + 0.08), 0.035, 0.03, 'lamp', 10, p, True)

def logo(p, x, y_side, z, r=0.20, lod='hi'):
    """ACTV-style roundel: blue top, green bottom with a white wave between"""
    n = 18 if lod == 'hi' else 8
    for sg in (1, -1):
        y = sg * y_side
        def P(a, rr, dz=0.0): return (x + rr * math.cos(a) * (-sg), y, z + rr * math.sin(a) + dz)
        top = [P(math.pi * k / n, r) for k in range(n + 1)]
        bot = [P(math.pi + math.pi * k / n, r) for k in range(n + 1)]
        p.poly(top, 'logo_blue', flip=(sg < 0)); p.poly(bot, 'logo_green', flip=(sg < 0))
        if lod == 'hi':
            wave = [(x - sg * (-r + 2 * r * k / 12), y + sg * 0.002, z + 0.05 * math.sin(2 * math.pi * k / 12)) for k in range(13)]
            tube('', wave, 0.022, 'white_paint', 5, part=p)

def benches(p, x0, x1, y, z, n, lod, mat='seat_green', facing=1):
    for k in range(n):
        x = x0 + (x1 - x0) * (k + 0.5) / n
        box('', (x, y, z + 0.44), (0.22, 0.24, 0.04), mat, part=p)
        box('', (x - 0.2 * facing, y, z + 0.70), (0.03, 0.24, 0.22), mat, part=p)
        if lod == 'hi':
            cyl('', (x, y, z), (x, y, z + 0.42), 0.025, 'rail', 6, part=p)


# ---------------------------------------------------------------- the four types
def motobattello(lod='hi', number='43'):
    L, B = 23.9, 4.2
    h = Hull(L, B, d0=0.72, rise=0.30, bul=0.95, bow_bul=0.30, opens=[(3.55, 5.25, 0.10), (-11.0, -6.3, 0.45)],
             keel=-0.62, fore=1.9, stem_p=0.42, us=0.11, ub=0.66, r0=0.62)
    rows = [('g',), ('d', 0.06), ('d', -0.10), ('d', -0.16), ('z', 0.22), ('z', 0.0)]
    if lod == 'hi': rows = [('g',), ('d', 0.45), ('d', 0.06), ('d', -0.10), ('d', -0.16), ('z', 0.40), ('z', 0.22), ('z', 0.10), ('z', 0.0)]
    tb = [('t', t) for t in ((0.2, 0.45, 0.7, 0.88, 1.0) if lod == 'hi' else (0.5, 1.0))]
    rows += tb
    def band(r):
        a, b = rows[r], rows[r + 1]
        if a[0] == 'g' or (a[0] == 'd' and a[1] > 0.0): return 'cream'
        if a == ('d', 0.06): return 'green_band'
        if a[0] == 'd': return 'hull_black'
        if a[0] == 'z' and a[1] > 0.22: return 'hull_black'
        return 'antifoul'
    mats = [band(r) for r in range(len(rows) - 1)]
    parts = build_hull(h, rows, mats, lod)
    parts += build_deck(h, lod, 'deck_grey', 'cream', 'rail_wood')
    st = rub_strake(h, -0.13, 0.085, 'rubber', lod)
    parts.append(st)
    parts.append(bump_stops(h, [-9.5, -6.8, -3.2, 0.0, 3.3, 5.6, 8.0], 'rubber', lod, z0=-0.35, z1=0.35))
    zd = h.zdeck(0.0)
    W = 1.78                                  # cabin half width
    roof_z = zd + 2.30
    sup = []
    cab = house('cabin', -5.7, 3.5, W, zd, roof_z, 'cream', lod, corner=0.25); sup.append(cab)
    wh = house('wheelhouse', 5.25, 7.55, 1.55, h.zdeck(6.4), roof_z, 'wheel_grey', lod, corner=0.35, rake=0.18); sup.append(wh)
    glass = Part('glass', smooth=False); frame = Part('gaskets', smooth=False)
    wins = [(-5.25 + k * 1.42, -5.25 + k * 1.42 + 1.22) for k in range(6)]
    windows_side(glass, frame, wins, W, zd + 1.12, zd + 2.02, 0.10, lod)
    windows_side(glass, frame, [(5.45, 6.35), (6.5, 7.25)], 1.55, h.zdeck(6.4) + 1.05, roof_z - 0.25, 0.06, lod)
    windows_front(glass, frame, 5.25, 7.55, 0.18, h.zdeck(6.4), roof_z, [(-1.35, -0.48), (-0.42, 0.42), (0.48, 1.35)], h.zdeck(6.4) + 1.05, roof_z - 0.2, 0.06, lod)
    # cabin ends: doors with glass (aft) and towards the entry (front)
    windows_front(glass, frame, -5.7, 3.5, 0.0, zd, roof_z, [(-0.55, 0.55)], zd + 0.25, zd + 2.0, 0.08, lod, back=True)
    windows_front(glass, frame, -5.7, 3.5, 0.0, zd, roof_z, [(-1.4, -0.75), (-0.5, 0.5), (0.75, 1.4)], zd + 1.0, zd + 2.0, 0.08, lod)
    parts += [glass, frame]
    rf = roof('roof', -10.9, 7.95, 1.95, roof_z, 0.14, lod, corner=0.55); sup.append(rf)
    det = Part('details', sharp=45.0)
    # roof posts over the aft deck and at the entry
    for (x, y) in ((-10.6, 1.75), (-10.6, -1.75), (-8.2, 1.85), (-8.2, -1.85), (4.4, 1.7), (4.4, -1.7)):
        cyl('', (x, y, h.zdeck(x) + 0.02), (x, y, roof_z), 0.045, 'cream', 10 if lod == 'hi' else 5, part=det)
    # railings: aft deck (wooden cap), foredeck
    railing(det, bulwark_path(h, -11.6, -6.0), 0, 0, lod) if False else None
    for sg in (1, -1):
        path = [(x, sg * y) for (x, y) in bulwark_path(h, -11.4, -6.1, 0.05)]
        railing(det, [(x, y) for (x, y) in path], h.zgun(-8.0), 0.55, lod)
    # stern rail across the transom
    wt = h.w_at(('g',), h.XT + 0.3) - 0.05
    railing(det, [(h.XT + 0.25, -wt), (h.XT + 0.12, 0.0), (h.XT + 0.25, wt)], h.zgun(h.XT + 0.2), 0.55, lod)
    # foredeck: rafts, bollards, searchlight on the stem, capstan
    rafts_p = Part('rafts', smooth=False); rafts_p.bevel = 0.05
    for (x, y) in ((8.15, 0.70), (8.15, 0.0), (8.15, -0.70), (8.95, 0.35), (8.95, -0.35)):
        raft(rafts_p, x, y, h.zdeck(x), along='y'); raft_straps(det, x, y, h.zdeck(x), 'y', lod)
    for (x, y) in ((-1.5, 0.75), (1.5, 0.75)):
        raft(rafts_p, x, y, roof_z + 0.14, 'x'); raft_straps(det, x, y, roof_z + 0.14, 'x', lod)
    parts.append(rafts_p)
    xb = h.x_end(('g',)) - 0.55
    searchlight(det, xb, 0, h.zgun(xb) - 0.05, lod)
    for x in (10.3, 3.4, -11.2):
        for sg in (1, -1):
            bollard(det, x, sg * (h.w_at(('d', 0.0), x) - 0.35), h.zdeck(x), lod)
            rope_coil(det, x, sg * (h.w_at(('d', 0.0), x) - 0.35) - sg * 0.35 * 0, h.zdeck(x), lod) if False else None
    # ropes hanging at the entry gates, yellow/black boarding steps
    for sg in (1, -1):
        hazard(det, 3.6, 5.2, sg * (h.w_at(('d', 0.0), 4.4) - 0.07), sg * (h.w_at(('d', 0.0), 4.4) - 0.45), h.zdeck(4.4) + 0.012, lod)
        if lod == 'hi':
            for x in (3.62, 5.18):
                y = sg * (h.w_at(('g',), x) - 0.05)
                pts = [(x, y + sg * 0.02 * math.sin(k), h.zgun(x) + 0.55 - 0.08 * k) for k in range(8)]
                tube('', pts, 0.03, 'rope', 6, part=det)
            cyl('', (3.55, sg * (h.w_at(('g',), 3.55) - 0.05), h.zdeck(3.55)), (3.55, sg * (h.w_at(('g',), 3.55) - 0.05), h.zgun(3.55) + 0.6), 0.04, 'cream', 8, part=det)
            cyl('', (5.25, sg * (h.w_at(('g',), 5.25) - 0.05), h.zdeck(5.25)), (5.25, sg * (h.w_at(('g',), 5.25) - 0.05), h.zgun(5.25) + 0.6), 0.04, 'cream', 8, part=det)
    # life rings on the wheelhouse, mast + horn on the roof, exhaust aft
    life_ring(det, 6.0, 1.56, h.zdeck(6.4) + 0.75, 'y', 0.28, lod); life_ring(det, 6.0, -1.56, h.zdeck(6.4) + 0.75, 'y', 0.28, lod)
    mast(det, 6.9, roof_z + 0.14, 0.9, lod)
    ex = exhaust_stack(det, -5.2, 0.9, roof_z + 0.14, 0.45, lod)
    # aft deck seats
    if lod == 'hi':
        for sg in (1, -1):
            benches(det, -10.2, -6.4, sg * 1.35, h.zdeck(-8.0), 5, lod, facing=1)
    # flag staff at the stern
    xs_ = h.XT + 0.3
    cyl('', (xs_, 0, h.zgun(xs_) + 0.55), (xs_, 0, h.zgun(xs_) + 1.6), 0.02, 'rail', 6, part=det)
    flag_it(det, xs_, h.zgun(xs_) + 1.58, lod)
    # line board on the wheelhouse side, vents under the cabin windows
    for sg in (1, -1):
        box('', (4.0 if False else 3.3, sg * (h.w_at(('g',), 3.3) + 0.03), h.zgun(3.3) - 0.22), (0.4, 0.02, 0.12), 'board_black', part=det)
        if lod == 'hi':
            for k in range(5):
                x = -4.6 + k * 1.42 + 0.25
                box('', (x, sg * (W + 0.01), zd + 0.65), (0.20, 0.008, 0.07), 'vent_grey', part=det)
    parts += sup + [det]
    txt = []
    if lod == 'hi':
        for sg in (1, -1):
            xn = 7.0
            txt.append(hull_text(h, f'Actv {number}', xn, 0.50, sg, 0.34, 'text_black'))
            txt.append(Text('Actv', (-2.6 if False else 2.2, sg * (W + 0.012), zd + 0.62), sg, 0.26, 'logo_blue', align='LEFT'))
            txt.append(Text('LINEA 1', (3.3, sg * (h.w_at(('g',), 3.3) + 0.055), h.zgun(3.3) - 0.22), sg, 0.12, 'led_amber'))
        logo(det, 1.85, W + 0.01, zd + 0.70, 0.2, lod)
    else:
        logo(det, 1.85, W + 0.01, zd + 0.70, 0.2, lod)
    return parts, txt, ex, (L, B)

def flag_it(p, x0, z_top, lod):
    n = 3
    cols = ['flag_green', 'flag_white', 'flag_red']
    nx = 6 if lod == 'hi' else 1
    for c, col in enumerate(cols):
        rows = []
        for j in range(3 if lod == 'hi' else 1):
            row = []
            for i in range(nx + 1):
                s = (c + i / nx) / n
                row.append((x0 - 0.9 * s, 0.05 * s * math.sin(2.5 * math.pi * s + j), z_top - 0.6 * j / (2 if lod == 'hi' else 1) * (1 if lod == 'hi' else 1) - 0.03 * s))
            rows.append(row)
        if lod != 'hi':
            rows.append([(q[0], q[1], q[2] - 0.6) for q in rows[0]])
        p.grid(rows, lambda a, b: col); p.grid(rows, lambda a, b: col, flip=True)

def nose_bumper(h, lod, z_off=0.0, r=0.16, start=None):
    """the heavy black rubber bumper round the nose (motoscafo, lancione)"""
    spec = ('d', z_off)
    xe = h.x_end(spec)
    x0 = start if start is not None else xe - 3.0
    n = 30 if lod == 'hi' else 8
    pts = []
    for k in range(n + 1):
        x = x0 + (xe - 0.02 - x0) * k / n
        pts.append((x, h.w_at(spec, x) + r * 0.5, h.zrow(spec, x)))
    tip = (xe + r * 0.5, 0.0, h.zrow(spec, xe))
    path = pts + [tip] + [(x, -y, z) for (x, y, z) in reversed(pts)]
    return tube('bumper', path, r, 'rubber', 12 if lod == 'hi' else 6)

def motoscafo(lod='hi', number='275'):
    L, B = 21.1, 3.75
    h = Hull(L, B, d0=0.62, rise=0.22, bul=0.16, bow_bul=0.10, opens=[], keel=-0.55, fore=1.4, stem_p=0.40, us=0.10, ub=0.62, r0=0.60)
    rows = [('g',), ('d', 0.0), ('d', -0.08), ('z', 0.15), ('z', 0.0)]
    if lod == 'hi': rows = [('g',), ('d', 0.0), ('d', -0.08), ('z', 0.36), ('z', 0.15), ('z', 0.07), ('z', 0.0)]
    rows += [('t', t) for t in ((0.2, 0.45, 0.7, 0.88, 1.0) if lod == 'hi' else (0.5, 1.0))]
    def band(r):
        a = rows[r]
        if a[0] == 'g': return 'red_band'
        if a[0] == 'd': return 'hull_green'
        if a[0] == 'z' and a[1] > 0.15: return 'hull_green'
        return 'antifoul'
    mats = [band(r) for r in range(len(rows) - 1)]
    parts = build_hull(h, rows, mats, lod)
    parts += build_deck(h, lod, 'deck_white', 'white_paint', 'red_band', th=0.05)
    parts.append(rub_strake(h, -0.05, 0.07, 'rubber', lod, x_fwd=h.x_end(('d', 0.0)) - 3.2))
    parts.append(nose_bumper(h, lod, -0.02, 0.15))
    parts.append(bump_stops(h, [-7.5, -4.0, -0.5, 3.0, 6.0], 'rubber', lod, z0=-0.30, z1=0.14))
    zd = h.zdeck(0.0); W = 1.62; rz = zd + 1.72
    sup = []
    sup.append(house('cabin_fwd', 2.25, 8.1, W, zd, rz, 'white_paint', lod, corner=0.45, rake=0.75))
    sup.append(house('wheelhouse', 0.55, 2.25, W, zd, rz + 0.12, 'white_paint', lod, corner=0.1))
    sup.append(house('cabin_aft', -8.6, -0.85, W, zd, rz, 'white_paint', lod, corner=0.35))
    glass = Part('glass', smooth=False); frame = Part('gaskets', smooth=False)
    windows_side(glass, frame, [(2.55 + k * 1.1, 2.55 + k * 1.1 + 0.9) for k in range(4)] + [(6.95, 7.45)], W, zd + 0.85, zd + 1.5, 0.09, lod)
    windows_side(glass, frame, [(0.75, 2.05)], W, zd + 0.85, rz - 0.12, 0.05, lod)
    windows_side(glass, frame, [(-8.3 + k * 1.2, -8.3 + k * 1.2 + 1.0) for k in range(6)], W, zd + 0.85, zd + 1.5, 0.09, lod)
    windows_front(glass, frame, 2.25, 8.1, 0.75, zd, rz, [(-1.3, -0.1), (0.1, 1.3)], zd + 1.0, rz - 0.12, 0.08, lod)
    windows_front(glass, frame, -8.6, -0.85, 0.0, zd, rz, [(-0.5, 0.5)], zd + 0.2, rz - 0.15, 0.08, lod, back=True)
    parts += [glass, frame]
    sup.append(roof('roof', -8.85, 8.0, 1.80, rz, 0.10, lod, corner=0.6))
    sup.append(roof('roof_wh', 0.45, 2.35, 1.70, rz + 0.12, 0.08, lod, corner=0.15))
    det = Part('details', sharp=45.0)
    for (x, y) in ((-0.7, 1.68), (-0.7, -1.68), (0.4, 1.68), (0.4, -1.68)):
        cyl('', (x, y, zd), (x, y, rz), 0.04, 'white_paint', 8 if lod == 'hi' else 4, part=det)
    for sg in (1, -1):
        hazard(det, -0.8, 0.5, sg * (h.w_at(('d', 0.0), 0.0) - 0.05), sg * (h.w_at(('d', 0.0), 0.0) - 0.4), zd + 0.01, lod)
    rafts_p = Part('rafts', smooth=False); rafts_p.bevel = 0.05
    for (x, y) in ((-6.8, 0.6), (-6.8, -0.6), (-4.4, 0.0)):
        raft(rafts_p, x, y, rz + 0.10, 'x'); raft_straps(det, x, y, rz + 0.10, 'x', lod)
    raft(rafts_p, 8.9, 0.0, h.zdeck(8.9), 'y'); raft_straps(det, 8.9, 0.0, h.zdeck(8.9), 'y', lod)
    parts.append(rafts_p)
    xb = h.x_end(('g',)) - 0.45
    searchlight(det, xb, 0, h.zgun(xb), lod)
    mast(det, 1.4, rz + 0.2, 0.55, lod)
    ex = exhaust_stack(det, -6.5, 0.8, rz + 0.1, 0.45, lod)
    for sg in (1, -1):
        railing(det, [(x, sg * y) for (x, y) in bulwark_path(h, -10.2, -8.75, 0.05, 4)], h.zgun(-9.5), 0.75, lod, cap='rail', every=0.7)
        life_ring(det, 1.4, sg * (W + 0.03), zd + 0.55, 'y', 0.25, lod)
        box('', (2.0, sg * (W + 0.02), rz - 0.08), (0.35, 0.02, 0.09), 'board_black', part=det)
    for x in (9.6, -10.0):
        for sg in (1, -1): bollard(det, x, sg * (h.w_at(('d', 0.0), x) - 0.3), h.zdeck(x), lod)
    xs_ = h.XT + 0.3
    cyl('', (xs_, 0, h.zgun(xs_) + 0.6), (xs_, 0, h.zgun(xs_) + 1.6), 0.02, 'rail', 6, part=det)
    flag_it(det, xs_, h.zgun(xs_) + 1.58, lod)
    parts += sup + [det]
    txt = []
    logo(det, -0.2 if False else 0.0, 0.0, 0.0, 0.0, lod) if False else None
    # number on the white panel at the nose (275 style) and the logo on the wheelhouse
    nose = Part('nose_panel', smooth=False)
    xn0, xn1 = 7.9, 9.4
    for sg in (1, -1):
        rows_ = []
        for zz in (h.zdeck(8.6) - 0.06, h.zgun(8.6) + 0.0):
            rows_.append([(x, sg * (h.w_at(('d', 0.0), x) + 0.012), zz) for x in (xn0 + (xn1 - xn0) * k / 6 for k in range(7))])
        nose.grid(rows_, lambda a, b: 'white_paint', flip=(sg < 0))
        if lod == 'hi':
            txt.append(hull_text(h, number, 8.65, -0.02, sg, 0.30, 'text_black', spec=('d', 0.0)))
            txt[-1].pos = (txt[-1].pos[0], txt[-1].pos[1] + sg * 0.014, txt[-1].pos[2])
            txt.append(Text('Actv', (1.25, sg * (W + 0.012), zd + 1.15), sg, 0.20, 'logo_blue', align='LEFT'))
    logo(det, 1.05, W + 0.01, zd + 1.22, 0.15, lod)
    parts.append(nose)
    return parts, txt, ex, (L, B)

def lancione(lod='hi', number='203'):
    L, B = 19.6, 4.3
    h = Hull(L, B, d0=0.70, rise=0.25, bul=0.18, bow_bul=0.10, opens=[], keel=-0.55, fore=1.5, stem_p=0.40, us=0.10, ub=0.60, r0=0.62)
    rows = [('g',), ('d', -0.02), ('d', -0.12), ('z', 0.12), ('z', 0.0)]
    if lod == 'hi': rows = [('g',), ('d', -0.02), ('d', -0.12), ('z', 0.40), ('z', 0.12), ('z', 0.0)]
    rows += [('t', t) for t in ((0.2, 0.45, 0.7, 0.88, 1.0) if lod == 'hi' else (0.5, 1.0))]
    def band(r):
        a = rows[r]
        if a[0] == 'g': return 'white_paint'
        if a == ('d', -0.02): return 'red_band'
        if a[0] == 'd' or (a[0] == 'z' and a[1] > 0.12): return 'hull_black'
        return 'antifoul_red'
    mats = [band(r) for r in range(len(rows) - 1)]
    parts = build_hull(h, rows, mats, lod)
    parts += build_deck(h, lod, 'deck_grey', 'white_paint', 'white_paint', th=0.05)
    parts.append(rub_strake(h, -0.10, 0.07, 'rubber', lod, x_fwd=h.x_end(('d', 0.0)) - 3.0))
    parts.append(nose_bumper(h, lod, 0.02, 0.15))
    parts.append(bump_stops(h, [-7.0, -3.5, 0.0, 3.5, 6.0], 'rubber', lod, z0=-0.3, z1=0.16))
    zd = h.zdeck(0.0); W = 1.85; rz = zd + 1.55
    sup = []
    sup.append(house('cabin_fwd', 1.9, 7.4, W, zd, rz, 'white_paint', lod, corner=0.5, rake=0.85))
    sup.append(house('wheelhouse', -0.6, 1.9, 1.25, rz - 0.3, rz + 0.95, 'white_paint', lod, corner=0.25, rake=0.25))
    sup.append(house('cabin_aft', -9.0, -4.6, W, zd, rz + 0.25, 'white_paint', lod, corner=0.5))
    glass = Part('glass', smooth=False); frame = Part('gaskets', smooth=False)
    windows_side(glass, frame, [(2.25 + k * 1.15, 2.25 + k * 1.15 + 0.95) for k in range(4)], W, zd + 0.75, zd + 1.32, 0.09, lod)
    windows_front(glass, frame, 1.9, 7.4, 0.85, zd, rz, [(-1.5, -0.1), (0.1, 1.5)], zd + 0.85, rz - 0.1, 0.1, lod)
    windows_side(glass, frame, [(-0.4, 0.7), (0.85, 1.55)], 1.25, rz + 0.25, rz + 0.8, 0.06, lod)
    windows_front(glass, frame, -0.6, 1.9, 0.25, rz - 0.3, rz + 0.95, [(-1.1, -0.05), (0.05, 1.1)], rz + 0.25, rz + 0.82, 0.06, lod)
    windows_side(glass, frame, [(-8.6 + k * 1.05, -8.6 + k * 1.05 + 0.85) for k in range(4)], W, zd + 0.85, rz + 0.05, 0.08, lod)
    parts += [glass, frame]
    sup.append(roof('roof_fwd', 1.8, 7.3, W + 0.05, rz, 0.08, lod, corner=0.55))
    sup.append(roof('roof_wh', -0.75, 1.95, 1.40, rz + 0.95, 0.08, lod, corner=0.3))
    sup.append(roof('roof_aft', -9.15, -0.5, W + 0.12, rz + 0.25, 0.10, lod, corner=0.5))
    det = Part('details', sharp=45.0)
    for (x, y) in ((-4.4, 1.85), (-4.4, -1.85), (-0.7, 1.85), (-0.7, -1.85), (-2.6, 1.85), (-2.6, -1.85)):
        cyl('', (x, y, h.zdeck(x)), (x, y, rz + 0.25), 0.04, 'white_paint', 8 if lod == 'hi' else 4, part=det)
    for sg in (1, -1):
        railing(det, [(x, sg * y) for (x, y) in bulwark_path(h, -4.5, -0.7, 0.05, 6)], h.zgun(-2.6), 0.85, lod, cap='rail', every=0.95)
        railing(det, [(x, sg * y) for (x, y) in bulwark_path(h, -9.7, -9.0, 0.05, 2)], h.zgun(-9.4), 0.75, lod, cap='rail', every=0.7)
        hazard(det, -4.4, -0.8, sg * (h.w_at(('d', 0.0), -2.6) - 0.05), sg * (h.w_at(('d', 0.0), -2.6) - 0.35), zd + 0.01, lod)
        life_ring(det, -4.65, sg * (W + 0.04), zd + 0.95, 'y', 0.25, lod)
    if lod == 'hi':
        for sg in (1, -1): benches(det, -4.2, -1.0, sg * 1.3, zd, 3, lod, mat='seat_green')
    rafts_p = Part('rafts', smooth=False); rafts_p.bevel = 0.05
    for (x, y) in ((-8.0, 0.7), (-8.0, -0.7), (-6.6, 0.7), (-6.6, -0.7)):
        raft(rafts_p, x, y, rz + 0.35, 'x'); raft_straps(det, x, y, rz + 0.35, 'x', lod)
    parts.append(rafts_p)
    xb = h.x_end(('g',)) - 0.45
    searchlight(det, xb, 0, h.zgun(xb), lod)
    mast(det, 0.6, rz + 1.03, 0.6, lod)
    ex = exhaust_stack(det, -2.4, -0.9, rz + 0.35, 0.4, lod)
    xs_ = h.XT + 0.3
    cyl('', (xs_, 0, h.zgun(xs_)), (xs_, 0, h.zgun(xs_) + 1.6), 0.02, 'rail', 6, part=det)
    flag_it(det, xs_, h.zgun(xs_) + 1.58, lod)
    for x in (8.6, -9.4):
        for sg in (1, -1): bollard(det, x, sg * (h.w_at(('d', 0.0), x) - 0.3), h.zdeck(x), lod)
    nose = Part('nose_panel', smooth=False)
    txt = []
    xn0, xn1 = 7.4, 8.9
    for sg in (1, -1):
        rows_ = []
        for zz in (h.zdeck(8.2) - 0.14, h.zgun(8.2)):
            rows_.append([(x, sg * (h.w_at(('d', 0.0), x) + 0.012), zz) for x in (xn0 + (xn1 - xn0) * k / 6 for k in range(7))])
        nose.grid(rows_, lambda a, b: 'white_paint', flip=(sg < 0))
        if lod == 'hi':
            txt.append(hull_text(h, number, 8.2, -0.05, sg, 0.28, 'text_black', spec=('d', 0.0)))
            txt[-1].pos = (txt[-1].pos[0], txt[-1].pos[1] + sg * 0.014, txt[-1].pos[2])
            txt.append(hull_text(h, 'VE 2747', 6.2, -0.30, sg, 0.16, 'white_paint', spec=('d', -0.30)))
    parts += sup + [det, nose]
    return parts, txt, ex, (L, B)

def motonave(lod='hi', number='MN'):
    L, B = 31.0, 5.5
    h = Hull(L, B, d0=0.95, rise=0.35, bul=1.0, bow_bul=0.3, opens=[(5.0, 7.0, 0.12)], keel=-0.85, fore=2.4, stem_p=0.42, us=0.10, ub=0.64, r0=0.64)
    rows = [('g',), ('d', 0.08), ('d', -0.12), ('d', -0.20), ('z', 0.25), ('z', 0.0)]
    if lod == 'hi': rows = [('g',), ('d', 0.5), ('d', 0.08), ('d', -0.12), ('d', -0.20), ('z', 0.45), ('z', 0.25), ('z', 0.0)]
    rows += [('t', t) for t in ((0.2, 0.45, 0.7, 0.88, 1.0) if lod == 'hi' else (0.5, 1.0))]
    def band(r):
        a = rows[r]
        if a[0] == 'g' or (a[0] == 'd' and a[1] > 0.0): return 'white_paint'
        if a == ('d', 0.08): return 'green_band'
        if a[0] == 'd' or (a[0] == 'z' and a[1] > 0.25): return 'hull_black'
        return 'antifoul'
    mats = [band(r) for r in range(len(rows) - 1)]
    parts = build_hull(h, rows, mats, lod)
    parts += build_deck(h, lod, 'deck_grey', 'white_paint', 'rail_wood')
    parts.append(rub_strake(h, -0.16, 0.10, 'rubber', lod))
    parts.append(bump_stops(h, [-12, -8, -4, 0, 4, 8, 11], 'rubber', lod, z0=-0.4, z1=0.4))
    zd = h.zdeck(0.0); W = 2.35; z2 = zd + 2.45
    sup = []
    sup.append(house('cabin', -9.5, 4.9, W, zd, z2, 'white_paint', lod, corner=0.4))
    sup.append(house('cabin_f', 7.1, 9.2, W - 0.2, h.zdeck(8.0), z2, 'white_paint', lod, corner=0.6, rake=0.3))
    glass = Part('glass', smooth=False); frame = Part('gaskets', smooth=False)
    windows_side(glass, frame, [(-9.0 + k * 1.45, -9.0 + k * 1.45 + 1.2) for k in range(10)], W, zd + 1.1, zd + 2.1, 0.1, lod)
    windows_side(glass, frame, [(7.4, 8.8)], W - 0.2, zd + 1.1, zd + 2.1, 0.1, lod)
    windows_front(glass, frame, 7.1, 9.2, 0.3, h.zdeck(8.0), z2, [(-1.6, -0.1), (0.1, 1.6)], h.zdeck(8.0) + 1.1, z2 - 0.3, 0.1, lod)
    sup.append(roof('deck2', -10.2, 9.5, 2.55, z2, 0.12, lod, corner=0.7, top='deck_grey'))
    zt = z2 + 0.12
    sup.append(house('wheelhouse', 5.2, 7.6, 1.4, zt, zt + 1.55, 'white_paint', lod, corner=0.4, rake=0.25))
    windows_side(glass, frame, [(5.45, 7.25)], 1.4, zt + 0.75, zt + 1.35, 0.06, lod)
    windows_front(glass, frame, 5.2, 7.6, 0.25, zt, zt + 1.55, [(-1.2, -0.05), (0.05, 1.2)], zt + 0.75, zt + 1.38, 0.06, lod)
    sup.append(roof('roof_wh', 5.05, 7.75, 1.55, zt + 1.55, 0.08, lod, corner=0.4))
    parts += [glass, frame]
    det = Part('details', sharp=45.0)
    # upper deck railing all round, benches, funnel
    path = []
    for (u, v) in rounded_rect(-0.35, 0.0, 9.6, 2.45, 0.6, 4 if lod == 'hi' else 1): path.append((u, v))
    path.append(path[0])
    railing(det, path, zt, 1.0, lod, cap='rail', every=1.3)
    if lod == 'hi':
        for k in range(5):
            benches(det, -8.5 + k * 2.4, -8.5 + k * 2.4 + 1.6, 0.0, zt, 3, lod, mat='rail_wood')
    box('', (-6.8, 0, zt + 0.7), (0.38, 0.38, 0.7), 'black_paint', part=det)
    ex = (-6.8, 0.0, zt + 1.4)
    rafts_p = Part('rafts', smooth=False); rafts_p.bevel = 0.05
    for (x, y) in ((-9.2, 1.6), (-9.2, -1.6), (2.5, 1.9), (2.5, -1.9)):
        raft(rafts_p, x, y, zt, 'x'); raft_straps(det, x, y, zt, 'x', lod)
    for (x, y) in ((11.5, 0.9), (11.5, -0.9), (12.4, 0.0)):
        raft(rafts_p, x, y, h.zdeck(x), 'y'); raft_straps(det, x, y, h.zdeck(x), 'y', lod)
    parts.append(rafts_p)
    for sg in (1, -1):
        path = [(x, sg * y) for (x, y) in bulwark_path(h, -15.0, -10.0, 0.05, 8)]
        railing(det, path, h.zgun(-12.5), 0.4, lod)
        hazard(det, 5.1, 6.9, sg * (h.w_at(('d', 0.0), 6.0) - 0.07), sg * (h.w_at(('d', 0.0), 6.0) - 0.45), h.zdeck(6.0) + 0.012, lod)
        life_ring(det, 3.5, sg * (W + 0.03), zd + 1.6, 'y', 0.3, lod)
    xb = h.x_end(('g',)) - 0.6
    searchlight(det, xb, 0, h.zgun(xb) - 0.05, lod)
    mast(det, 6.6, zt + 1.63, 1.2, lod)
    for x in (13.5, -14.6):
        for sg in (1, -1): bollard(det, x, sg * (h.w_at(('d', 0.0), x) - 0.4), h.zdeck(x), lod)
    xs_ = h.XT + 0.35
    cyl('', (xs_, 0, h.zgun(xs_)), (xs_, 0, h.zgun(xs_) + 1.9), 0.025, 'rail', 6, part=det)
    flag_it(det, xs_, h.zgun(xs_) + 1.88, lod)
    parts += sup + [det]
    txt = []
    if lod == 'hi':
        for sg in (1, -1):
            txt.append(hull_text(h, 'Actv', 10.0, 0.50, sg, 0.42, 'text_black'))
    logo(det, -1.0, W + 0.01, zd + 0.65, 0.24, lod)
    return parts, txt, ex, (L, B)

TYPES = {'motobattello': motobattello, 'motoscafo': motoscafo, 'lancione': lancione, 'motonave': motonave}
