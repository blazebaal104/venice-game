#!/usr/bin/env python3
"""The player's mototopo: 11.8 x 2.8 m, flat bottom with a hard chine, the high round bow, a long open hold with a boarded
floor, the crane behind the bow, and aft a steering place under an open shelter, so whoever drives is seen. Proportions:
docs/jobs-sources.md. Metres; x to the bow, y to port, z up, z 0 the light waterline. What moves or changes with the
upgrades is an object of its own. usage: cargo_boat.py OUTDIR [render] [export]"""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from cargo_lib import *
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)

# ---- paints and woods. The first three are repainted for the hull upgrades (three atlases)
PAINT = {'top': [(.035, .13, .10), (.05, .12, .24), (.62, .64, .63)], 'band': [(.66, .62, .52), (.74, .74, .72), (.05, .13, .30)], 'boot': [(.24, .055, .035), (.24, .055, .035), (.03, .05, .09)]}
AGE = [(.75, .8), (.45, .4), (.12, .1)]
mat('top', PAINT['top'][0], .5, grain=.16, gscale=7, wear=(.34, .27, .20), wscale=9, spots=((.17, .15, .12), .55), sscale=5, streak=((.20, .11, .06), .55))
mat('band', PAINT['band'][0], .5, grain=.10, gscale=9, wear=(.36, .29, .22), wscale=12, spots=((.46, .41, .33), .45), sscale=6, streak=((.30, .17, .08), .6))
mat('boot', PAINT['boot'][0], .7, grain=.25, gscale=8, spots=((.10, .12, .06), .7), sscale=6)
mat('varn', (.27, .115, .042), .35, grain=.42, gscale=6, stretch=(.2, 5, 5), wear=(.42, .30, .20), wscale=14, spots=((.15, .075, .04), .28), sscale=4)
mat('deck', (.33, .245, .165), .8, grain=.40, gscale=4, stretch=(.22, 9, 9), wear=(.43, .35, .26), wscale=11, spots=((.17, .125, .085), .38), sscale=2.2)
mat('grey', (.36, .38, .37), .6, grain=.12, gscale=8, wear=(.33, .27, .20), wscale=14, spots=((.25, .24, .21), .4), sscale=3, streak=((.25, .16, .09), .28))
mat('white', (.70, .70, .66), .45, grain=.06, gscale=9, wear=(.42, .36, .28), wscale=12, spots=((.45, .40, .31), .45), sscale=6, streak=((.33, .20, .10), .45))
mat('cream', (.58, .53, .42), .5, grain=.08, gscale=9, spots=((.34, .28, .2), .4), sscale=7)
mat('yellow', (.70, .40, .035), .45, grain=.10, gscale=12, wear=(.26, .20, .16), wscale=16, spots=((.33, .17, .05), .55), sscale=8, streak=((.22, .10, .04), .55))
mat('red', (.52, .045, .03), .4, grain=.08, gscale=12, wear=(.30, .26, .24), wscale=18, spots=((.34, .035, .025), .4), sscale=5)
mat('black', (.035, .036, .038), .6, grain=.25, gscale=20); mat('rubber', (.028, .028, .03), .9, grain=.4, gscale=30, spots=((.12, .12, .11), .5), sscale=9)
mat('seat', (.06, .055, .05), .6, grain=.3, gscale=60, wear=(.20, .16, .12), wscale=20); mat('tarp', (.075, .16, .12), .8, grain=.25, gscale=14, spots=((.14, .17, .13), .6), sscale=7)
mat('cord', (.50, .40, .24), .9, grain=.45, gscale=90); mat('mat', (.05, .052, .055), .95, grain=.35, gscale=120, spots=((.16, .15, .13), .5), sscale=5); mat('decal', (.88, .88, .84), .5, grain=.05)
mat('galv', (.40, .42, .43), .4, .8, grain=.2, spots=((.30, .17, .09), .5), sscale=9); mat('chrome', (.66, .68, .70), .15, 1); mat('inox', (.55, .57, .59), .25, 1); mat('bronze', (.45, .30, .12), .35, 1); mat('oil', (.62, .63, .65), .1, 1)
mat('glass_r', (.5, .02, .02), .1); mat('glass_g', (.02, .4, .1), .1); mat('glass_w', (.85, .86, .8), .1); mat('dial', (.80, .80, .74), .3)
METAL = {'chrome': (-1.92, .66, .68, .70), 'inox': (-1.80, .52, .54, .56), 'bronze': (-1.75, .45, .30, .12), 'oil': (-1.95, .62, .63, .65), 'glass_r': (-1.9, .5, .02, .02), 'glass_g': (-1.9, .02, .4, .1), 'glass_w': (-1.9, .85, .86, .8)}

# ---- the hull's lines
XA, XF = -5.9, 5.9; HOLD_A, HOLD_F = -2.6, 3.1; FLOOR = .02; AFT = .34; N = 46
sm = lambda a, b, x: (lambda t: t * t * (3 - 2 * t))(max(0, min(1, (x - a) / (b - a))))
def T(x): return (x - XA) / (XF - XA)
def half(t): return 1.40 * (.84 + .16 * sm(0, .34, t)) * (1 if t < .60 else max(0, 1 - ((t - .60) / .40) ** 2.5) ** .60)
def sheer(t): return .80 + .15 * max(0, 1 - t / .3) ** 2 + .80 * max(0, (t - .50) / .50) ** 2.1
def section(t):
    """the outside from the keel to the sheer: 10 points of the port side"""
    b = half(t); zs = sheer(t); q = max(0, (t - .55) / .45); c = b * (.87 - .52 * q ** 1.5); zk = -.42 + .30 * max(0, (t - .72) / .28) ** 2; zc = -.27 + .33 * q ** 1.6; zb = max(.075, zc + .05)
    xs = XA + (XF - XA) * t; xk = xs - 1.05 * q ** 2.2
    def p(y, z): k = (z - zk) / (zs - zk); return (xk + (xs - xk) * (k ** .8 if k > 0 else 0) + (.10 * (1 - k) if t < .02 else 0), y, z)
    side = lambda z: c + (b - c) * ((z - zc) / (zs - zc)) ** (.72 + .3 * q)
    zz = [zb, zb + (zs - .30 - zb) * .36, zb + (zs - .30 - zb) * .70, zs - .30, zs - .13, zs]
    return [p(0, zk), p(c * .5, zk + (zc - zk) * .35), p(c, zc)] + [p(side(z), z) for z in zz]
TS = [k / 28 * .6 for k in range(28)] + [.6 + .4 * (1 - (1 - k / (N - 28)) ** 1.6) for k in range(N - 27)]
mir = lambda p: (p[0], -p[1], p[2])
def inner(x, z, inset=.085):
    """the bulwark's inside at (x, z): half breadth"""
    s = section(T(x)); y = 0
    for a, b in zip(s, s[1:]):
        if a[2] <= z <= b[2]: k = (z - a[2]) / max(1e-6, b[2] - a[2]); y = a[1] + (b[1] - a[1]) * k
    return max(.02, (y if z < s[-1][2] else s[-1][1]) - inset)
def rail(z_off, dx=0): return [(section(t)[-1][0] + dx, half(t), sheer(t) + z_off) for t in TS]

def hull():
    o = Obj('hull'); rows = [section(t) for t in TS]
    skin = lambda i, k: 'boot' if k < 3 else ('band' if k == 6 else 'top')
    loft(o, rows, skin); loft(o, [[mir(p) for p in r] for r in rows], skin)
    a = rows[0]; o.add([(p[0], p[1], p[2]) for p in a] + [mir(p) for p in a[::-1]], [tuple(range(2 * len(a)))], 'top')
    # the stem: an oak post with its iron band
    st = [(p[0] + .015, 0, p[2]) for p in rows[-1]]; st[-1] = (st[-1][0] + .01, 0, st[-1][2] + .10)
    for p, q in zip(st, st[1:]): beam(o, p, q, .10, .09, 'varn', (1, 0, 0))
    tube(o, [(p[0] + .052, 0, p[2]) for p in st[2:]], .012, 'inox', 8)
    # rubbing strakes: the heavy one under the sheer, a lighter one below; the gunwale's cap
    for s in (1, -1):
        for off, w, h, m in ((-.13, .085, .085, 'varn'), (-.30, .05, .05, 'varn')):
            pts = []
            for t in TS[:-1]:
                q = section(t); i = 7 if off == -.13 else 6; pts.append((q[i][0], s * (q[i][1] + w * .28), q[i][2]))
            sweep(o, pts, w, h, m)
        cap = [Vector((p[0], s * p[1], p[2])) for p in rail(.0)]
        ring = []
        for i, p in enumerate(cap):
            d = (cap[min(i + 1, len(cap) - 1)] - cap[max(i - 1, 0)]).normalized(); n = d.cross(Vector((0, 0, 1))).normalized() * -s
            ring.append([p - n * .125 + Vector((0, 0, -.022)), p + n * .055 + Vector((0, 0, -.022)), p + n * .070 + Vector((0, 0, .010)), p + n * .050 + Vector((0, 0, .034)), p - n * .110 + Vector((0, 0, .034)), p - n * .130 + Vector((0, 0, .012))])
        for r in ring:
            for v in r:
                if v.y * s < 0: v.y = 0
        loft(o, ring, 'varn', closed=True)
    tr = section(0)[-1]; beam(o, (tr[0] + .02, -tr[1], tr[2] + .006), (tr[0] + .02, tr[1], tr[2] + .006), .15, .056, 'varn')
    # inside: the lining, the frames, the stringers
    xs = [-5.80 + 8.9 * k / 34 for k in range(35)]
    for s in (1, -1):
        def col(x):
            z0 = AFT if x < HOLD_A - .01 else FLOOR; zt = sheer(T(x)) - .02; return [(x, s * inner(x, z), z) for z in (z0 - .03, z0 + (zt - z0) * .33, z0 + (zt - z0) * .66, zt)]
        loft(o, [col(x) for x in xs if x < HOLD_A] + [col(HOLD_A - .011)], 'grey'); loft(o, [col(HOLD_A)] + [col(x) for x in xs if x > HOLD_A] + [col(HOLD_F)], 'grey')
        x = HOLD_A + .22
        while x < HOLD_F - .1:
            c = [Vector(p) for p in col(x)]
            for p, q in zip(c, c[1:]): beam(o, p - Vector((0, s * .022, 0)), q - Vector((0, s * .022, 0)), .055, .05, 'grey', (0, 1, 0))
            x += .56
        for z in (.34, .60): pts = [(x, s * (inner(x, z) - .055), z) for x in [HOLD_A + .05 + (HOLD_F - HOLD_A - .1) * k / 12 for k in range(13)]]; sweep(o, pts, .024, .085, 'deck')
    # the hold's floor: boards along the boat, their butts staggered, two bearers showing at the ends
    w = .148; k = 0; y = -1.18
    while y < 1.19:
        cut = HOLD_A + 1.3 + 1.9 * ((k * 7) % 5) / 4; lim = min(inner(HOLD_F - .02, FLOOR), inner(HOLD_A, FLOOR)) + .06
        xe = HOLD_F - .015
        while abs(y) + w / 2 > inner(xe, FLOOR) + .03 and xe > 0: xe -= .05
        beam(o, (HOLD_A + .015, y, FLOOR - .02), (cut - .003, y, FLOOR - .02), w - .007, .04, 'deck'); beam(o, (cut + .003, y, FLOOR - .02), (xe, y, FLOOR - .02), w - .007, .04, 'deck'); y += w; k += 1
    o.add([(HOLD_A, -1.3, FLOOR - .045), (HOLD_F, -1.3, FLOOR - .045), (HOLD_F, 1.3, FLOOR - .045), (HOLD_A, 1.3, FLOOR - .045)], [(0, 1, 2, 3)], 'black')
    # the bulkheads: tongue and groove, a coaming on top
    for x, z1, d in ((HOLD_A, AFT + .03, -1), (HOLD_F, sheer(T(HOLD_F)) - .10, 1)):
        y = -1.24
        while y < 1.24:
            ww = min(.118, 1.25 - y); e = max(abs(y), abs(y + ww)); lo = FLOOR - .03
            while lo < z1 and inner(x, lo, .03) < e: lo += .02
            if lo < z1 - .03: beam(o, (x + d * .012, y + ww / 2, lo), (x + d * .012, y + ww / 2, z1), ww - .006, .03, 'grey', (1, 0, 0))
            y += .118
        zz = [FLOOR - .03 + (z1 - FLOOR + .03) * k / 7 for k in range(8)]; o.add([(x + d * .024, inner(x, z, .055), z) for z in zz] + [(x + d * .024, -inner(x, z, .055), z) for z in zz[::-1]], [tuple(range(16))], 'grey')
        yb = inner(x, z1) + .02; beam(o, (x, -yb, z1 + .015), (x, yb, z1 + .015), .075, .045, 'varn')
    # the foredeck, cambered and boarded; the aft deck
    def deckboards(x0, x1, zf, n, ww):
        e = lambda x: inner(x, zf(x) + .01, .035); cam = lambda x, y: zf(x) + .035 * (1 - (y / 1.3) ** 2); xs = [x0 + (x1 - x0) * q / 24 for q in range(25)]
        loft(o, [[(x, e(x) * (k / 5 - 1), cam(x, e(x) * (k / 5 - 1)) + .006) for k in range(11)] for x in xs], 'black')
        for k in range(n):
            y = (k - (n - 1) / 2) * ww; pts = [(x, y, cam(x, y)) for x in [x0 + (x1 - x0) * q / 60 for q in range(61)] if abs(y) + ww * .3 < e(x)]
            if len(pts) > 2: sweep(o, [pts[0]] + pts[6:-3:9] + [pts[-1]], ww - .006, .03, 'deck')
        for s in (1, -1): sweep(o, [(x, s * (e(x) - .045), cam(x, e(x)) + .014) for x in xs[:-1]], .12, .035, 'varn')
    fz = lambda x: sheer(T(x)) - .135; deckboards(HOLD_F + .03, 5.72, fz, 21, .128); deckboards(-5.78, HOLD_A - .03, lambda x: AFT - .035, 19, .132)
    # bitts, fairleads and cleats, the anchor in its chocks, a coil of rope
    for x, y in ((4.95, .20), (4.95, -.20), (-5.35, .84), (-5.35, -.84)):
        z = fz(x) + .03 if x > 0 else sheer(T(x)) + .03
        lathe(o, [(0, .062), (.012, .062), (.016, .036), (.15, .034), (.155, .050), (.175, .052), (.185, .040), (.188, 0)], 'galv', (x, y, z), (0, 0, 1), 18)
        if x < 0: tube(o, [(x, y - .085, z + .11), (x, y + .085, z + .11)], .012, 'galv', 8)
    tube(o, [(4.95, -.29, fz(4.95) + .14), (4.95, .29, fz(4.95) + .14)], .014, 'galv', 8)
    for x in (1.4, -1.5):
        for s in (1, -1):
            z = sheer(T(x)) + .034; y = s * (half(T(x)) - .03); tube(o, [(x - .11, y, z + .052), (x - .05, y, z + .045), (x + .05, y, z + .045), (x + .11, y, z + .052)], .012, 'inox', 8); [lathe(o, [(0, .02), (.045, .012)], 'inox', (x + d, y, z), (0, 0, 1), 10) for d in (-.04, .04)]
    def coil(cx, cy, cz, r0, turns, r):
        n = 28 * turns; tube(o, [(cx + (r0 - .010 * (k % 28 == 0)) * math.cos(tau * k / 28) * (1 + .02 * math.sin(k)), cy + r0 * math.sin(tau * k / 28), cz + r * 1.75 * k / 28 * .82) for k in range(n)], r, 'cord', 7)
    coil(5.12, -.02, fz(5.1) + .06, .17, 4, .012); coil(-5.35, .0, AFT + .02, .20, 5, .013)
    # the shaft's tube, the propeller, the rudder on its post
    lathe(o, [(0, .035), (.95, .035)], 'boot', (-5.75, 0, -.42), (1, 0, .10), 12); lathe(o, [(-.07, 0), (-.05, .03), (.05, .045), (.06, .03)], 'bronze', (-5.80, 0, -.425), (1, 0, .1), 16)
    for b in range(3):
        a = tau * b / 3; c, s = math.cos(a), math.sin(a); f = lambda r, q, x: (-5.80 + x, r * c - q * s, -.425 + r * s + q * c)
        plate(o, [f(.03, -.02, .02), f(.12, -.075, .04), f(.20, -.055, .03), f(.215, .02, -.01), f(.16, .075, -.035), f(.03, .03, -.02)], .010, 'bronze', (1, 0, 0))
    plate(o, [(-5.98, 0, .02), (-6.28, 0, .0), (-6.30, 0, -.60), (-5.96, 0, -.66)], .035, 'boot'); lathe(o, [(-.62, .024), (.30, .024)], 'galv', (-5.99, 0, .0), (0, 0, 1), 12)
    for z in (.08, .26): rbox(o, (-5.95, 0, z), (.10, .09, .05), 'galv', .01)
    # tyres along the topsides on short ropes, as every working boat has
    for s in (1, -1):
        for x in (-4.3, -1.0, 2.1):
            y = half(T(x)) + .125; z = .33; tube(o, circle((x, s * y, z), .215, 26, (0, 1, 0)), .082, 'rubber', 12, True); tube(o, circle((x, s * y, z), .148, 24, (0, 1, 0)), .055, 'rubber', 8, True)
            tube(o, [(x, s * (y - .02), z + .285), (x, s * (y - .01), sheer(T(x)) + .02), (x, s * (y - .20), sheer(T(x)) + .045), (x, s * (y - .28), sheer(T(x)) - .12)], .011, 'cord', 7); tube(o, circle((x, s * y, z + .215), .092, 14, (1, 0, 0)), .012, 'cord', 6, True)
    # the licence number either side of the bow, the name across the transom
    for s in (1, -1):
        x0, x1 = 3.35, 4.45; z = 1.02 - .30; g = lambda x: Vector((x, s * (inner(x, z, 0) + .012), z + .10 * (x - 3.9))); a, b = g(x0), g(x1); hi = Vector((3.9, s * (inner(3.9, z + .1, 0) + .012), z + .1)) - Vector((3.9, s * (inner(3.9, z - .1, 0) + .012), z - .1)); words(o, 'LV 41275', .21, 'decal', (a + b) / 2 + Vector((0, s * .022, 0)), (b - a) * -s, hi, .014)
    words(o, 'SIORA NINA', .15, 'decal', (-5.915, 0, .60), (0, -1, 0), (-.10, 0, 1), .004); words(o, 'VENEZIA', .075, 'decal', (-5.895, 0, .44), (0, -1, 0), (-.1, 0, 1), .004)
    # gangway step inside, against the lining both sides; a fire bucket and a boathook in its brackets
    pts = [(x, -(inner(x, .70) - .10), .715) for x in (-1.9, 1.3)]; tube(o, pts, .017, 'varn', 10); tube(o, [pts[1], (1.40, pts[1][1], .715), (1.44, pts[1][1] + .02, .715)], .010, 'galv', 8); tube(o, [(1.36, pts[1][1], .715), (1.33, pts[1][1] + .06, .715), (1.27, pts[1][1] + .07, .715)], .008, 'galv', 8)
    return o.build(.004, seg=1)

def shelter():
    """the steering place: console behind the engine box, seat, the shelter open at the sides and behind"""
    o = Obj('shelter'); x0, x1 = -3.32, -4.86; W = .88
    n = 13; ww = 2 * W / n
    for k in range(n): y = -W + ww * (k + .5); beam(o, (x0, y, AFT), (x0 + .012, y, 1.215), ww - .005, .028, 'varn', (1, 0, 0))
    beam(o, (x0, -W - .03, 1.235), (x0, W + .03, 1.235), .085, .045, 'varn')
    for s in (1, -1):
        for a, b in (((x0, s * W, AFT), (x0 - .06, s * W, 2.23)), ((x1 + .12, s * W, AFT), (x1 + .16, s * W, 2.23))): beam(o, a, b, .062, .062, 'varn', (1, 0, 0))
        for k in range(6): x = x0 - .065 - .118 * k; beam(o, (x, s * W, AFT), (x, s * W, .985), .113, .026, 'varn', (0, 1, 0))
        beam(o, (x0, s * W, 1.0), (x0 - .73, s * W, 1.0), .07, .04, 'varn'); tube(o, [(x0 - .72, s * W, 1.0), (x0 - .72, s * W, AFT)], .022, 'varn', 10)
        tube(o, [(x0 - .10, s * (W + .05), 1.55), (x0 - .10, s * (W + .055), 1.85)], .012, 'inox', 8)
    # the windscreen's bars and its frame (open: the glass is let down for the job)
    for y in (-.29, .29): beam(o, (x0 - .003, y, 1.25), (x0 - .055, y, 2.22), .04, .045, 'varn', (1, 0, 0))
    for z in (1.275, 2.20): beam(o, (x0 - .003 - .05 * (z - 1.25), -W, z), (x0 - .003 - .05 * (z - 1.25), W, z), .045, .045, 'varn')
    # the roof: cambered, canvas over boards, with an overhang and a moulded edge
    rows = []
    for i in range(9):
        x = x0 + .20 + (x1 - .14 - x0 - .20) * i / 8; rows.append([(x, y, 2.245 + .085 * (1 - (y / 1.02) ** 2)) for y in [-1.02 + 2.04 * k / 14 for k in range(15)]])
    low = [[(p[0], p[1] * .99, p[2] - .035) for p in r] for r in rows]; loft(o, rows, 'white'); loft(o, low, 'cream')
    edge = lambda r: [r[0][k] for k in range(15)] + [r[i][14] for i in range(1, 9)] + [r[8][k] for k in range(13, -1, -1)] + [r[i][0] for i in range(7, 0, -1)]
    loft(o, [edge(rows), edge(low)], 'varn', closed=True); e = edge(rows); tube(o, [(p[0], p[1], p[2] - .017) for p in e], .024, 'varn', 8, True)
    for x in (x0 - .05, -4.05, x1 + .15): beam(o, (x, -.95, 2.225), (x, .95, 2.225), .05, .05, 'varn')
    # the console top: compass, two dials, switches, the throttle lever on its quadrant, the key
    rbox(o, (x0 - .14, 0, 1.155), (.28, 1.30, .045), 'varn', .02); plate(o, [(x0 - .02, 0, 1.18), (x0 - .20, 0, 1.18), (x0 - .06, 0, 1.33), (x0 - .02, 0, 1.33)], .84, 'black')
    fd = Vector((-.15, 0, .14)).normalized(); up = Vector((.14, 0, .15)).normalized(); c0 = Vector((x0 - .13, 0, 1.255))
    for y, r in ((.24, .062), (.0, .062), (-.24, .045), (.36, .035)): lathe(o, [(0, r), (.012, r), (.014, r * .9)], 'inox', c0 + Vector((0, y, 0)), fd, 24); lathe(o, [(.011, r * .9), (.0115, 0)], 'dial', c0 + Vector((0, y, 0)), fd, 24); a = .7 + y * 5; tube(o, [c0 + Vector((0, y, 0)) + fd * .014, c0 + Vector((0, y, 0)) + fd * .014 + up * r * .7 * math.cos(a) + Vector((0, 1, 0)) * r * .7 * math.sin(a)], .0022, 'red', 5)
    for k in range(5): lathe(o, [(0, .010), (.010, .009), (.018, .005), (.026, .006), (.028, 0)], 'inox', c0 + Vector((-.045, -.36 + .035 * k, -.062)), fd, 10)
    lathe(o, [(0, .070), (.03, .070), (.05, .058)], 'black', (x0 - .05, .0, 1.33), (0, 0, 1), 24); lathe(o, [(.05, .056), (.075, .045), (.092, .022), (.096, 0)], 'glass_w', (x0 - .05, 0, 1.33), (0, 0, 1), 20)
    lathe(o, [(0, .055), (.05, .05), (.052, 0)], 'black', (x0 - .20, -.42, 1.175), (0, 0, 1), 18); tube(o, [(x0 - .20, -.42, 1.20), (x0 - .17, -.42, 1.34)], .010, 'inox', 8); lathe(o, [(-.02, .008), (-.012, .020), (.012, .022), (.022, .010), (.024, 0)], 'black', (x0 - .167, -.42, 1.352), (.2, 0, 1), 14)
    # the wheel's shaft out of the panel
    lathe(o, [(0, .045), (.02, .045), (.025, .022), (.16, .020)], 'inox', (x0 - .27, 0, 1.17), (-.864, 0, .50), 16)
    # seat on its box, the footrest
    rbox(o, (-4.33, 0, .67), (.40, .52, .64), 'varn', .03); rbox(o, (-4.31, 0, 1.045), (.44, .56, .10), 'seat', .06); rbox(o, (-4.545, 0, 1.24), (.07, .52, .30), 'seat', .03); [tube(o, [(-4.53, y, .95), (-4.56, y, 1.14)], .013, 'inox', 8) for y in (-.18, .18)]
    beam(o, (-3.70, -.33, .575), (-3.70, .33, .575), .16, .035, 'deck'); [beam(o, (-3.66, y, AFT), (-3.68, y, .56), .04, .10, 'varn', (1, 0, 0)) for y in (-.28, .28)]
    # lights, horn, a lifebuoy on the roof's side, the extinguisher
    for s, m in ((1, 'glass_r'), (-1, 'glass_g')): rbox(o, (x0 + .10, s * .93, 2.305), (.12, .06, .08), 'black', .01); lathe(o, [(0, .026), (.03, .028), (.055, .020), (.062, 0)], m, (x0 + .14, s * .945, 2.305), (.8, s * .6, 0), 14)
    lathe(o, [(0, .020), (.13, .016), (.13, .030), (.17, .032), (.19, .022), (.195, 0)], 'white', (-4.6, 0, 2.31), (0, 0, 1), 16)
    for d in (0, .075): lathe(o, [(0, .016), (.10, .018), (.17, .030), (.20, .055), (.205, .058), (.20, .050), (.10, .010)], 'chrome', (x0 - .22, .45 + d, 2.37), (1, 0, 0), 18)
    c = Vector((-4.10, -W - .045, .72)); ring = circle(c, .235, 32, (0, 1, 0)); tube(o, ring, .050, 'white', 12, True)
    for a in range(4): t = tau * (a + .5) / 4; p = [c + Vector((.235 * math.cos(t + d), 0, .235 * math.sin(t + d))) for d in (-.13, -.065, 0, .065, .13)]; tube(o, p, .0525, 'red', 12)
    lathe(o, [(0, .052), (.30, .052), (.35, .030), (.37, .018), (.40, .018), (.40, 0)], 'red', (-3.42, .74, AFT), (0, 0, 1), 18)
    return o.build(.004, seg=1)

def wheel():
    """origin at the hub, turns about its own x (the shaft); the game tilts it"""
    o = Obj('wheel'); tube(o, circle((0, 0, 0), .20, 40, (1, 0, 0)), .0155, 'varn', 10, True); lathe(o, [(-.03, .03), (.0, .042), (.022, .040), (.03, .022), (.032, 0)], 'bronze', axis=(1, 0, 0), seg=20)
    for k in range(6): a = tau * k / 6; d = Vector((0, math.cos(a), math.sin(a))); lathe(o, [(.03, .010), (.08, .013), (.13, .009), (.19, .011)], 'varn', axis=d, seg=10)
    return o.build()

# ---- the engine's box: stock, tuned, the big diesel
def engine(kind):
    o = Obj('engine_' + 'abc'[kind]); x0, x1 = -2.68, -3.27; top = (.80, .84, .90)[kind]; m = ('grey', 'grey', 'white')[kind]; w = .62
    rbox(o, ((x0 + x1) / 2, 0, (AFT + top) / 2), (x0 - x1, 2 * w, top - AFT), m, .02); rbox(o, ((x0 + x1) / 2, 0, top + .018), (x0 - x1 + .05, 2 * w + .05, .036), 'varn' if kind == 0 else m, .03)
    for y in (-.36, .36): tube(o, [(x0 - .10, y - .06, top + .04), (x0 - .10, y - .06, top + .075), (x0 - .10, y + .06, top + .075), (x0 - .10, y + .06, top + .04)], .008, 'inox', 8); beam(o, (x1 + .04, y - .07, top + .042), (x1 + .04, y + .07, top + .042), .05, .012, 'galv')
    for s in (1, -1):      # the louvres each side
        rbox(o, ((x0 + x1) / 2, s * (w + .004), (AFT + top) / 2 + .02), (.42, .012, .26), 'black', .01)
        for k in range(5 + kind): z = AFT + .14 + (top - AFT - .24) * k / (4 + kind); beam(o, ((x0 + x1) / 2 - .20, s * (w + .018), z), ((x0 + x1) / 2 + .20, s * (w + .018), z), .030, .010, m if kind < 2 else 'inox', (0, s * .6, .8))
    if kind == 0: tube(o, [(-3.02, .72, AFT), (-3.02, .72, .95), (-3.05, .74, 1.02), (-3.13, .82, 1.06)], .030, 'galv', 12)
    else:
        for s in ((1,) if kind == 1 else (1, -1)):   # a dry stack with its heat guard and rain flap
            x, y = -3.08, s * .76; h = 1.72; lathe(o, [(0, .070), (.02, .070), (.022, .045), (h - AFT, .045), (h - AFT, .038), (h - AFT - .05, .037)], 'chrome' if kind == 2 else 'inox', (x, y, AFT), (0, 0, 1), 20)
            for k in range(9): a = tau * k / 9; beam(o, (x + .068 * math.cos(a), y + .068 * math.sin(a), .70), (x + .068 * math.cos(a), y + .068 * math.sin(a), 1.42), .022, .006, 'black' if kind == 1 else 'inox', (math.cos(a), math.sin(a), 0))
            for z in (.72, 1.06, 1.40): tube(o, circle((x, y, z), .066, 24), .006, 'inox', 6, True)
            plate(o, [(x + .045, y - .045, h + .012), (x + .045, y + .045, h + .012), (x - .02, y + .045, h + .055), (x - .02, y - .045, h + .055)], .006, 'inox', (.3, 0, .95))
    if kind == 2:       # the turbo's air intake: a mushroom each side of the hatch
        for y in (-.18, .18): lathe(o, [(0, .06), (.07, .055), (.075, .11), (.09, .118), (.125, .10), (.145, .05), (.15, 0)], 'chrome', (-2.95, y, top + .03), (0, 0, 1), 24)
        words(o, '280', .12, 'red', (x0 + .012, 0, .66), (0, 1, 0), (0, 0, 1), .004)
    return o.build(.005, seg=2)

# ---- the crane: [k] 0 the old yellow one, 1 the hydraulic one. The column stands on the foredeck at (3.62, 0); the boom
# turns about the shoulder .86 over the deck, the jib about the boom's end 2.1 m out, two beams slide out of the jib
SH, L1, L2 = .86, 2.10, 1.95
def crane(k):
    m = ('yellow', 'red')[k]; n = 'ab'[k]; w = (.105, .125)[k]; out = []
    o = Obj(f'crane{n}_base'); rbox(o, (0, 0, .02), (.52, .62, .04), 'galv', .03); lathe(o, [(.04, .19), (.12, .19), (.14, .165), (.20, .165)], m, axis=(0, 0, 1), seg=28)
    for a in range(8): t = tau * (a + .5) / 8; lathe(o, [(0, .016), (.018, .016), (.018, 0)], 'inox', (.215 * math.cos(t), .235 * math.sin(t), .04), (0, 0, 1), 6)
    rbox(o, (-.10, -.36, .34), (.16, .12, .60), 'grey', .015)            # the valve block with its row of levers, starboard
    for q in range(4 + k): x = -.165 + .038 * q; tube(o, [(x, -.36, .64), (x, -.40, .74)], .006, 'inox', 7); lathe(o, [(-.012, .005), (-.006, .012), (.008, .012), (.013, 0)], ('red', 'black')[q % 2], (x, -.403, .748), (0, -.35, .94), 12)
    if k:                                                               # two legs down to the deck's beam
        for s in (1, -1): beam(o, (.0, s * .15, .10), (.0, s * .62, .10), .10, .10, m); lathe(o, [(-.02, .075), (.0, .075), (.01, .03), (.20, .03), (.20, .045), (.36, .045), (.37, 0)], 'galv', (0, s * .64, -.0), (0, 0, 1), 16)
    out.append(o.build(.006))
    o = Obj(f'crane{n}_col'); lathe(o, [(.20, .15), (.24, .15), (.27, .115), (.62, .105)], m, axis=(0, 0, 1), seg=26)
    for s in (1, -1): plate(o, [(-.13, s * .135, .55), (.17, s * .135, .55), (.20, s * .135, .62), (.10, s * .135, .93), (-.07, s * .135, .95), (-.14, s * .135, .80)], .028, m)
    beam(o, (0, -.14, .60), (0, .14, .60), .26, .09, m, (0, 0, 1)); tube(o, [(0, -.165, SH), (0, .165, SH)], .034, 'inox', 14); plate(o, [(.10, -.07, .30), (.30, -.07, .30), (.30, -.07, .40), (.10, -.07, .52)], .025, m); plate(o, [(.10, .07, .30), (.30, .07, .30), (.30, .07, .40), (.10, .07, .52)], .025, m); tube(o, [(.25, -.09, .35), (.25, .09, .35)], .022, 'inox', 12)
    for s in (-.05, .05): tube(o, [(-.13, s, .30), (-.19, s, .55), (-.18, s, .86), (-.06, s, 1.02), (.12, s * .7, 1.0)], .013, 'rubber', 7)
    out.append(o.build(.006))
    # the boom: a tapering box beam to port of the middle (y -.10), with its web plates
    o = Obj(f'crane{n}_boom'); y = -.0
    def boxbeam(o, xs, hs, w, y, m, z=0): rows = [[(x, y - w / 2, z - h[0]), (x, y + w / 2, z - h[0]), (x, y + w / 2, z + h[1]), (x, y - w / 2, z + h[1])] for x, h in zip(xs, hs)]; loft(o, rows, m, closed=True); o.add(rows[0], [(3, 2, 1, 0)], m); o.add(rows[-1], [(0, 1, 2, 3)], m)
    boxbeam(o, (-.10, .10, .75, 1.55, L1 + .08), ((.06, .06), (.09, .09), (.13, .10), (.09, .09), (.055, .06)), w, 0, m); tube(o, [(0, -.12, 0), (0, .12, 0)], .055, m, 16); tube(o, [(L1, -.11, 0), (L1, .245, 0)], .045, 'inox', 16)
    plate(o, [(.66, 0, -.10), (.94, 0, -.10), (.84, 0, -.20), (.76, 0, -.20)], w + .03, m); tube(o, [(.80, -.09, -.165), (.80, .09, -.165)], .022, 'inox', 12); plate(o, [(1.05, 0, .08), (1.35, 0, .08), (1.24, 0, .19), (1.16, 0, .19)], w + .03, m); tube(o, [(1.20, -.09, .155), (1.20, .09, .155)], .020, 'inox', 12)
    for s in (-.02, .02): tube(o, [(.10, s, .105), (.60, s, .118), (1.0, s, .115), (1.7, s, .10), (2.02, s + .06, .10)], .010, 'rubber', 6)
    if k: words(o, 'PORTATA 1000 kg', .075, 'decal', (1.45, -w / 2 - .001, .0), (1, 0, 0), (0, 0, 1), .001); words(o, 'PORTATA 1000 kg', .075, 'decal', (1.45, w / 2 + .001, .0), (-1, 0, 0), (0, 0, 1), .001)
    else: words(o, 'kg 500', .085, 'black', (1.5, -w / 2 - .001, .0), (1, 0, 0), (0, 0, 1), .001); words(o, 'kg 500', .085, 'black', (1.5, w / 2 + .001, .0), (-1, 0, 0), (0, 0, 1), .001)
    out.append(o.build(.006))
    # the jib hangs beside the boom (its own middle at y +.185), so that the two lie side by side folded
    o = Obj(f'crane{n}_jib'); yj = .185; boxbeam(o, (-.24, -.10, .12, .5, L2 - .02), ((.045, .06), (.06, .08), (.085, .085), (.075, .075), (.070, .070)), w * .92, yj, m); lathe(o, [(-.075, .072), (.075, .072)], m, (0, yj, 0), (0, 1, 0), 18)
    plate(o, [(-.25, .06, -.02), (-.10, .06, -.05), (-.10, .06, .09), (-.25, .06, .10)], .03, m); tube(o, [(-.20, -.06, .045), (-.20, .14, .045)], .020, 'inox', 12); lathe(o, [(0, .075), (.03, .09), (.09, .09), (.12, .075)], m, (.30, yj - .06, .15), (0, 1, 0), 22)       # the winch's drum
    rbox(o, (L2 - .05, yj, 0), (.07, w + .015, .165), 'galv', .01); out.append(o.build(.005))
    for i, (ww, L) in enumerate(((.070, 1.80), (.052, 1.65))):     # the sliding beams; the last carries the sheave
        o = Obj(f'crane{n}_ext{i + 1}'); boxbeam(o, (0, L), ((ww * .72, ww * .72),) * 2, ww * (1.25 + .1 * k), yj, 'galv' if i else m)
        if i: plate(o, [(L - .02, yj, -.045), (L + .12, yj, -.045), (L + .14, yj, .02), (L + .06, yj, .06), (L - .02, yj, .045)], .05, m); lathe(o, [(-.014, .055), (-.006, .046), (.006, .046), (.014, .055)], 'galv', (L + .08, yj, -.03), (0, 1, 0), 20)
        else: rbox(o, (L - .03, yj, 0), (.05, ww * 1.55, ww * 1.75), 'galv', .006)
        out.append(o.build(.004))
    # the hook block: its origin where the rope goes in
    o = Obj(f'crane{n}_hook'); lathe(o, [(0, .010), (-.02, .035), (-.10, .045), (-.14, .040), (-.15, .018), (-.19, .016)], ('yellow', 'red')[k], axis=(0, 0, 1), seg=18)
    hk = [(0, 0, -.18), (0, 0, -.21), (.028, 0, -.235), (.046, 0, -.27), (.036, 0, -.312), (0, 0, -.328), (-.034, 0, -.312), (-.046, 0, -.278)]; tube(o, hk, lambda t: .0155 - .008 * t ** 3, 'galv', 12); tube(o, [(.016, 0, -.215), (-.040, 0, -.272)], .004, 'inox', 6); out.append(o.build())
    # the rams: body and rod, each along +x from its pin
    if k == 0:
        o = Obj('ram_body'); lathe(o, [(-.035, .030), (.03, .034), (.04, .046), (.50, .046), (.51, .052), (.54, .052), (.545, .025)], 'black', axis=(1, 0, 0), seg=18); out.append(o.build()); o = Obj('ram_rod'); lathe(o, [(-.62, .024), (-.03, .024), (-.028, .036), (.035, .036), (.036, 0)], 'oil', axis=(1, 0, 0), seg=16); out.append(o.build())
    return out

# ---- the load ladder: stakes with their boards, the folded tarpaulin, the ribbed rubber floor
def stakes():
    o = Obj('stakes')
    for s in (1, -1):
        for x in (-1.45, -.20, 1.05, 2.30): z = sheer(T(x)); y = s * (half(T(x)) - .055); beam(o, (x, y, z - .28), (x, y, z + .44), .05, .07, 'galv', (0, 1, 0))
        for q in range(3):
            z = .895 + .135 * q; pts = [(x, s * (half(T(x)) - .10), z + (sheer(T(x)) - .80)) for x in [-1.55 + 3.95 * i / 8 for i in range(9)]]; sweep(o, pts, .026, .115, 'deck')
    return o.build(.004, seg=1)
def tarp():
    """rolled on the port gunwale abaft the crane, tied in four places"""
    o = Obj('tarp'); xs = [-1.5 + 3.9 * i / 40 for i in range(41)]; tie = (-1.25, -.05, 1.15, 2.15)
    rows = []
    for x in xs:
        p = min(abs(x - t) for t in tie); r = .105 * (1 - .22 * math.exp(-(p / .05) ** 2)) * (1 if -1.45 < x < 2.35 else .82); y = half(T(x)) - .12; z = sheer(T(x)) + .035 + .46 + .09
        rows.append([(x, y + (r + .008 * math.sin(5 * a + 7 * x)) * math.cos(a) * 1.05, z + (r + .008 * math.sin(4 * a - 5 * x)) * math.sin(a)) for a in [tau * k / 18 for k in range(18)]])
    loft(o, rows, 'tarp', closed=True); [o.add(r, [tuple(range(18))], 'tarp') for r in (rows[0][::-1], rows[-1])]
    for t in tie: y = half(T(t)) - .12; z = sheer(T(t)) + .035 + .46 + .09; tube(o, [(t, y + .092 * math.cos(a), z + .090 * math.sin(a)) for a in [tau * k / 20 for k in range(20)]], .010, 'cord', 6, True)
    return o.build()
def rubber_floor():
    o = Obj('floor_mat')
    for k in range(3): x = -1.55 + 1.52 * k; rbox(o, (x + .76, 0, FLOOR + .006), (1.50, 2.10, .012), 'mat', .02); [beam(o, (x + .04, -1.0 + .125 * q, FLOOR + .014), (x + 1.48, -1.0 + .125 * q, FLOOR + .014), .05, .008, 'mat') for q in range(17)]
    for s in (1, -1): beam(o, (-1.6, s * 1.09, FLOOR + .012), (3.0, s * 1.02, FLOOR + .012), .035, .03, 'yellow')
    return o.build()
# ---- the hull ladder: round fenders, then steel on the strake
def fenders():
    o = Obj('fenders')
    for s in (1, -1):
        for x in (-2.7, .55, 3.35):
            y = half(T(x)) + .115; z = .38 + (sheer(T(x)) - .8) * .6
            lathe(o, [(-.30, .0), (-.30, .028), (-.27, .034), (-.25, .070), (-.20, .092), (.20, .092), (.25, .070), (.27, .034), (.30, .028), (.30, 0)], 'white', (x, s * y, z), (0, 0, 1), 18)
            lathe(o, [(-.235, .080), (-.20, .0935), (-.15, .0935)], 'top', (x, s * y, z), (0, 0, 1), 18); tube(o, [(x, s * y, z + .30), (x, s * (y - .02), sheer(T(x)) + .03), (x, s * (y - .16), sheer(T(x)) + .045), (x, s * (y - .24), sheer(T(x)) - .06)], .009, 'cord', 7)
    return o.build()
def steel_belt():
    o = Obj('steel_belt')
    for s in (1, -1):
        pts = []
        for t in TS[:-1]: q = section(t)[7]; pts.append((q[0], s * (q[1] + .070), q[2]))
        sweep(o, pts, .014, .070, 'inox')
        for p in pts[1::2]: lathe(o, [(0, .012), (.006, .009), (.008, 0)], 'galv', (p[0], p[1] + s * .006, p[2]), (0, s, 0), 8)
    q = section(1)
    return o.build()

HULL = [hull(), shelter()]; PARTS = [wheel()] + [engine(k) for k in range(3)] + crane(0) + crane(1) + [stakes(), tarp(), rubber_floor(), fenders(), steel_belt()]; ALL = HULL + PARTS; D = {o.name: o for o in ALL}
for o in ALL: print(o.name, sum(len(p.vertices) - 2 for p in o.data.polygons), [round(v, 2) for v in o.dimensions], flush=True)

CX, CZ = 3.62, sheer(T(3.62)) - .135 + .03
print('crane foot', CX, round(CZ, 3), 'shoulder', round(CZ + SH, 3), 'gunwale mid', round(sheer(.5), 3), 'inner half', round(inner(0, .3), 3), round(inner(2.9, .1), 3), round(inner(-1.6, .1), 3))
if 'render' in sys.argv:
    studio(samples=26); plane(-.02, (.035, .075, .075), .12)
    M = Matrix; W = M.Translation((-3.72, 0, 1.30)) @ M.Rotation(math.radians(-30), 4, 'Y'); D['wheel'].matrix_world = W
    def pose(n, slew, a1, a2, e):
        C = M.Translation((CX, 0, CZ)); K = C @ M.Rotation(slew, 4, 'Z'); B = K @ M.Translation((0, 0, SH)) @ M.Rotation(-a1, 4, 'Y'); J = B @ M.Translation((L1, 0, 0)) @ M.Rotation(-a2, 4, 'Y')
        for p, m in (('base', C), ('col', K), ('boom', B), ('jib', J), ('ext1', J @ M.Translation((.10 + e / 2, 0, 0))), ('ext2', J @ M.Translation((.20 + e, 0, 0)))): D[f'crane{n}_{p}'].matrix_world = m
        tip = J @ Vector((.20 + e + 1.73, .185, -.03)); D[f'crane{n}_hook'].matrix_world = M.Translation(tip - Vector((0, 0, .25)))
        for a, b, i in ((K @ Vector((.25, 0, .35)), B @ Vector((.80, 0, -.165)), 0),):
            d = (b - a).normalized(); R3 = d.to_track_quat('X', 'Z').to_matrix().to_4x4(); D['ram_body'].matrix_world = M.Translation(a) @ R3; D['ram_rod'].matrix_world = M.Translation(b) @ R3
    def show(names):
        for o in PARTS: o.hide_render = o.name not in names and not any(o.name.startswith(q) for q in names)
    A = ['wheel', 'engine_a', 'cranea', 'ram']; show(A); pose('a', 0, .0, -math.pi, 0)
    want = [a for a in sys.argv if a.startswith('v')]
    def go(n, *a):
        if not want or n in want: shot(f'{OUT}/{n}.png', *a)
    go('v_side', (0, -17, 2.2), (0, 0, .75), 50); go('v_bow', (10.5, -6.5, 3.6), (1.0, 0, .5), 42); go('v_stern', (-10.5, 5.5, 4.2), (-.6, 0, .5), 42); go('v_top', (-1.5, -4.5, 9.5), (.0, 0, .1), 32); go('v_helm', (-6.6, 2.2, 2.6), (-3.6, 0, 1.15), 34)
    show(['wheel', 'engine_c', 'craneb', 'ram', 'stakes', 'tarp', 'floor_mat', 'fenders', 'steel']); pose('b', 2.0, 1.0, -.9, 1.2); go('v_full', (8.5, 8.5, 5.0), (.3, .6, 1.2), 34); go('v_crane', (7.2, -3.0, 3.6), (3.2, .4, 2.0), 36)
if 'export' in sys.argv:
    for o in ALL: o.matrix_world = Matrix.Identity(4); o.hide_render = False
    PX = 2048; unwrap(ALL, METAL); grp = [('hull', 'shelter', 'engine_a')]; D['engine_a'].hide_render = False
    ao = bake(ALL, 'AO', PX, 20, grp); emissive()
    from PIL import Image
    for i in range(3):
        for n in PAINT:
            nt = MATS[n].node_tree; mx = [q for q in nt.nodes if q.type == 'MIX']; g = .12; c = PAINT[n][i]; mx[0].inputs[6].default_value = (*[v * (1 - g) for v in c], 1); mx[0].inputs[7].default_value = (*[min(1, v * (1 + g * .7)) for v in c], 1)
            for q in [q for q in nt.nodes if q.type == 'MAP_RANGE' and abs(q.inputs[2].default_value - .72) < .01 or q.type == 'MAP_RANGE' and abs(q.inputs[2].default_value - .76) < .01]: q.inputs[4].default_value = AGE[i][0] * .8
        atlas(f'{OUT}/boat_{i}.webp', bake(ALL, 'EMIT', PX), ao, PX)
    n0 = n3 = 0
    for o in ALL: r = export(o, OUT, METAL, (1, .45, .16, .05), {'hull': 26000, 'shelter': 9000}.get(o.name, 3000)); n0 += r[0]
    print('all parts', n0)
