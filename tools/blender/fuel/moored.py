#!/usr/bin/env python3
"""The boats tied up at the fuel stations, each modelled from scratch: an old wooden topetta with its fisherman's things (Gasparini, Murano),
a 5.6 m open boat with a console and rods (Marina del Lido) and a grey inflatable with a roll bar (the same finger pier). Every one has its
own hull, inside and outside, its outboard tilted out of the water, its lines and fenders on the side of the pier it lies at.
Metres; x to the bow, y to port, z up, z 0 the water. One baked atlas for the three, LOD0-3 (tools/blender/jobs/cargo_lib.py).
usage: moored.py OUTDIR [render [names]] [export]"""
import sys, os; sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'jobs'))
from cargo_lib import *
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)

# ---- woods, paints, cloth
mat('green', (.040, .135, .098), .5, grain=.22, gscale=7, stretch=(.35, 3, 3), wear=(.33, .28, .21), wscale=26, spots=((.105, .175, .135), .45), sscale=11, streak=((.13, .115, .080), .45))
mat('greenf', (.040, .135, .098), .5, grain=.22, gscale=7, stretch=(3, .35, 3), spots=((.075, .15, .115), .35), sscale=7, streak=((.12, .11, .08), .45)); mat('cream', (.60, .55, .42), .5, grain=.10, gscale=9, wear=(.36, .29, .21), wscale=12, spots=((.36, .30, .21), .5), sscale=7, streak=((.30, .19, .10), .5))
mat('boot', (.23, .055, .038), .75, grain=.28, gscale=9, spots=((.09, .12, .05), .75), sscale=5)
mat('weed', (.085, .115, .045), .95, grain=.5, gscale=40, spots=((.05, .06, .03), .7), sscale=16)
mat('inside', (.235, .165, .105), .8, grain=.42, gscale=5, stretch=(.22, 7, 7), spots=((.11, .080, .055), .5), sscale=4)
mat('board', (.34, .265, .185), .85, grain=.42, gscale=5, stretch=(.20, 9, 9), spots=((.17, .125, .085), .45), sscale=3)
mat('varn', (.215, .108, .048), .4, grain=.38, gscale=6, stretch=(.18, 8, 8), spots=((.30, .20, .115), .35), sscale=5, streak=((.12, .066, .034), .35))
mat('gel', (.80, .80, .76), .3, grain=.03, gscale=6, spots=((.66, .63, .54), .25), sscale=5, streak=((.58, .51, .38), .35))
mat('gelin', (.70, .71, .69), .45, grain=.05, gscale=12, spots=((.56, .54, .47), .3), sscale=6)
mat('navy', (.022, .045, .13), .35, grain=.08, gscale=9, spots=((.06, .08, .14), .4), sscale=7)
mat('eva', (.36, .29, .215), .95, grain=.12, gscale=90, spots=((.24, .19, .14), .45), sscale=5); mat('seam', (.030, .030, .032), .9)
mat('vinyl', (.72, .71, .66), .55, grain=.06, gscale=40, spots=((.50, .46, .37), .5), sscale=8); mat('pipe', (.03, .06, .16), .6); mat('vinylk', (.045, .047, .052), .6, grain=.2, gscale=60, wear=(.15, .15, .15), wscale=20)
mat('hyp', (.265, .28, .295), .75, grain=.07, gscale=30, spots=((.19, .19, .185), .55), sscale=5, streak=((.18, .175, .16), .4)); mat('hypd', (.060, .066, .078), .8, grain=.15, gscale=40, spots=((.14, .14, .14), .4), sscale=9)
mat('orange', (.72, .17, .025), .6, grain=.12, gscale=30, spots=((.45, .15, .05), .5), sscale=8); mat('red', (.50, .040, .028), .45, grain=.10, gscale=14, spots=((.32, .035, .025), .5), sscale=7)
mat('blue', (.030, .115, .30), .55, grain=.10, gscale=16, spots=((.055, .13, .27), .4), sscale=5, streak=((.10, .15, .24), .25)); mat('white', (.72, .72, .68), .5, grain=.07, gscale=12, spots=((.45, .41, .33), .5), sscale=7, streak=((.33, .24, .14), .35))
mat('black', (.030, .031, .034), .6, grain=.25, gscale=22, spots=((.10, .10, .095), .35), sscale=8); mat('rubber', (.030, .030, .032), .9, grain=.4, gscale=30, spots=((.13, .13, .12), .5), sscale=9)
mat('cowl', (.028, .030, .034), .3, grain=.10, gscale=14, spots=((.07, .07, .07), .4), sscale=6); mat('cowlg', (.20, .215, .225), .35, grain=.08, gscale=14, wear=(.40, .40, .40), wscale=22, spots=((.30, .30, .28), .3), sscale=6)
mat('leg', (.075, .080, .088), .45, grain=.12, gscale=14, spots=((.115, .12, .115), .4), sscale=6, streak=((.17, .18, .17), .35)); mat('salt', (.50, .52, .50), .8, grain=.3, gscale=20)
mat('rope', (.52, .45, .32), .95, grain=.45, gscale=130, spots=((.25, .24, .17), .5), sscale=20); mat('ropeb', (.05, .09, .22), .95, grain=.5, gscale=130); mat('ropew', (.62, .60, .53), .95, grain=.35, gscale=140, spots=((.34, .33, .25), .5), sscale=20)
mat('tarp', (.055, .135, .095), .85, grain=.25, gscale=16, spots=((.13, .16, .12), .6), sscale=7, wear=(.16, .22, .18), wscale=16); mat('canvas', (.024, .044, .115), .9, grain=.18, gscale=60, spots=((.075, .095, .15), .5), sscale=7)
mat('net', (.085, .17, .15), .95, grain=.5, gscale=80); mat('cork', (.42, .27, .14), .9, grain=.35, gscale=60); mat('towel', (.62, .28, .16), .98, grain=.3, gscale=120); mat('decal', (.86, .86, .82), .5, grain=.04); mat('decalr', (.62, .05, .04), .5); mat('decalk', (.03, .035, .05), .5)
mat('galv', (.38, .40, .41), .45, .7, grain=.25, gscale=20, spots=((.30, .17, .09), .6), sscale=9); mat('rust', (.24, .11, .05), .9, grain=.45, gscale=22, spots=((.36, .19, .08), .7), sscale=10); mat('dial', (.80, .80, .74), .4); mat('yellow', (.70, .47, .03), .5, grain=.08)
for n, c, r in (('steel', (.60, .62, .64), .18), ('alu', (.46, .48, .50), .4), ('bronze', (.42, .29, .12), .35)): mat(n, c, r, 1)
mat('stripe', (.020, .042, .125), .2, coat=.5); mat('stripew', (.72, .72, .68), .25); mat('smoke', (.10, .13, .145), .06); mat('glass_w', (.85, .86, .8), .1); mat('glass_r', (.45, .02, .02), .1); mat('glass_g', (.02, .35, .1), .1); mat('screen', (.01, .016, .022), .08)
METAL = {'stripe': (-1.86, .020, .042, .125), 'stripew': (-1.80, .72, .72, .68), 'steel': (-1.90, .60, .62, .64), 'alu': (-1.68, .46, .48, .50), 'bronze': (-1.75, .42, .29, .12), 'smoke': (-1.96, .10, .13, .145), 'glass_w': (-1.9, .80, .81, .76), 'glass_r': (-1.9, .45, .02, .02), 'glass_g': (-1.9, .02, .35, .1), 'screen': (-1.95, .010, .016, .022)}

# ------------------------------------------------------------------ tools
def spline(xs, v):
    def f(x):
        n = len(xs); i = max(0, min(n - 2, next((k for k in range(n - 1) if x <= xs[k + 1]), n - 2))); h = xs[i + 1] - xs[i]; t = (x - xs[i]) / h; p1, p2 = v[i], v[i + 1]
        d1 = (v[i + 1] - v[i - 1]) / (xs[i + 1] - xs[i - 1]) if i > 0 else (p2 - p1) / h; d2 = (v[i + 2] - v[i]) / (xs[i + 2] - xs[i]) if i < n - 2 else (p2 - p1) / h
        t2 = t * t; t3 = t2 * t; return (2 * t3 - 3 * t2 + 1) * p1 + (t3 - 2 * t2 + t) * h * d1 + (3 * t2 - 2 * t3) * p2 + (t3 - t2) * h * d2
    return f
def lin(a, b, n): return [a + (b - a) * k / (n - 1) for k in range(n)]
def mix(a, b, t): return a + (b - a) * t
def smooth(p, n=6):
    p = [Vector(q) for q in p]; out = []
    for i in range(len(p) - 1):
        a = p[max(0, i - 1)]; b, c = p[i], p[i + 1]; d = p[min(len(p) - 1, i + 2)]
        for k in range(n): t = k / n; out.append(.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3))
    return out + [p[-1]]
def put(o, q, M):
    """[q], drawn in its own frame, set into [o]"""
    b = len(o.v); o.v += [tuple(M @ Vector(p)) for p in q.v]; o.f += [[i + b for i in f] for f in q.f]; o.m += q.m
def at(x, y, z, rz=0, ry=0, rx=0): return Matrix.Translation((x, y, z)) @ Euler((rx, ry, rz), 'XYZ').to_matrix().to_4x4()
from mathutils import Euler
def rope(o, pts, r, m, n=6, seg=7, lay=True):
    """a laid rope: three strands twisted round each other when it is seen close, else one"""
    p = smooth(pts, n)
    if not lay: tube(o, p, r, m, seg); return
    L = [0]
    for a, b in zip(p, p[1:]): L.append(L[-1] + (b - a).length)
    k = max(2, int(L[-1] / (r * 2.2))); q = []; j = 0
    for i in range(k + 1):
        s = L[-1] * i / k
        while j < len(p) - 2 and L[j + 1] < s: j += 1
        t = (s - L[j]) / max(1e-6, L[j + 1] - L[j]); q.append(p[j].lerp(p[j + 1], min(1, max(0, t))))
    d0 = None
    for h in range(3):
        w = []; a = None
        for i, c in enumerate(q):
            d = (q[min(i + 1, k)] - q[max(i - 1, 0)]).normalized()
            if a is None: a, _ = frame(d)
            a = (a - d * a.dot(d)).normalized(); b = d.cross(a); t = tau * (h / 3) + i * .62; w.append(c + (a * math.cos(t) + b * math.sin(t)) * r * .48)
        tube(o, w, r * .60, m, 5)
def coil(o, c, r, rr, m, turns=5, z=0, squash=1.0):
    pts = []
    for k in range(turns * 14): t = tau * k / 14; q = r + rr * 1.1 * math.sin(k * 1.9) * .4 + (k // 14 % 3 - 1) * rr * 1.7; pts.append((c[0] + q * math.cos(t), c[1] + q * math.sin(t) * squash, c[2] + rr + (k / 14) * rr * .85))
    tube(o, pts, rr, m, 7)
def cleat(o, x, y, z, a=0, k=1.0, m='steel'):
    q = Obj('q'); lathe(q, [(0, .017), (.004, .020), (.030, .010)], m, (-.030, 0, 0), (0, 0, 1), 12); lathe(q, [(0, .017), (.004, .020), (.030, .010)], m, (.030, 0, 0), (0, 0, 1), 12); tube(q, [(-.095, 0, .044), (-.060, 0, .036), (.060, 0, .036), (.095, 0, .044)], lambda t: .0065 + .004 * math.sin(math.pi * t), m, 9); put(o, q, at(x, y, z, a) @ Matrix.Scale(k, 4))
def fender(o, x, y, z, s, m='white', l=.46, r=.085, up=None):
    """hanging on its line from the gunwale at [up]"""
    lathe(o, [(-l / 2 - .030, .016), (-l / 2, .020), (-l / 2 + .012, .050), (-l / 2 + .05, r * .93), (-l / 2 + .10, r)] + [(-l / 2 + .10 + (l - .20) * k / 9, r * (1 - .035 * (k % 2))) for k in range(1, 9)] + [(l / 2 - .10, r), (l / 2 - .05, r * .93), (l / 2 - .012, .050), (l / 2, .020), (l / 2 + .035, .016)], m, (x, y, z), (0, 0, 1), 20)
    lathe(o, [(0, .0165), (.045, .0165)], 'canvas', (x, y, z + l / 2 - .010), (0, 0, 1), 12)
    if up: rope(o, [(x, y, z + l / 2 + .02), (x, y - s * .004, mix(z + l / 2, up[2], .6)), up], .0055, 'ropew', 4, lay=False)
def screw(o, p, d, r=.006, m='steel'): lathe(o, [(0, r), (r * .4, r * .8), (r * .5, 0)], m, p, d, 8)

def outboard(big, name, hp, base='cowl', stripe='decal'):
    """an outboard hanging on the origin (the top of the transom, x aft negative): the clamp, the leg, the cowl, the propeller. [big]: 0 a 9.9, 1 a hundred"""
    o = Obj('ob'); k = mix(.60, 1.0, big)
    # the cowl: rounded sections one over the other, fuller aft, its lid's seam and the air's mouth
    def sec(z, a, b, xc, e=2.7, n=36): return [(xc + a * abs(math.cos(t)) ** (2 / e) * math.copysign(1, math.cos(t)), b * abs(math.sin(t)) ** (2 / e) * math.copysign(1, math.sin(t)), z) for t in [tau * j / n for j in range(n)]]
    prof = [(.10, .17, .100, -.30), (.13, .235, .130, -.315), (.20, .285, .158, -.33), (.205, .278, .153, -.33), (.215, .278, .153, -.33), (.22, .288, .161, -.33), (.32, .300, .170, -.335), (.42, .298, .171, -.34), (.50, .282, .164, -.35), (.56, .250, .148, -.36), (.605, .200, .120, -.37), (.630, .130, .078, -.375), (.638, .045, .028, -.378)]
    rows = [[(x * k, y * k, z * k) for x, y, z in sec(z, a, b, c)] for z, a, b, c in prof]
    loft(o, rows, lambda i, j: base if i > 4 else ('seam' if i in (3,) else 'leg'), closed=True); o.add(rows[0], [tuple(range(36))[::-1]], 'leg'); o.add(rows[-1], [tuple(range(36))], base)
    for s in (1, -1):
        # the maker's stripe and figures
        for zz, h, m in ((.345, .016, stripe), (.322, .006, 'decalr')): sweep(o, [((-.335 + .29 * u) * k, s * (.1735 - .036 * abs(u) ** 5) * k, (zz + .018 * u) * k) for u in lin(-.80, .72, 14)], .004 * k, h * k, m)
        words(o, name, .072 * k, stripe, (-.35 * k, s * .1755 * k, .432 * k), x=(s * -1, 0, .06), up=(0, 0, 1)); words(o, hp, .060 * k, stripe, (-.50 * k, s * .172 * k, .275 * k), x=(-s, 0, .06), up=(0, 0, 1))
        for j in range(4): rbox(o, ((-.560 + .012 * j) * k, s * (.086 + .012 * j) * k, (.505 - .022 * j) * k), (.070 * k, .050 * k, .010 * k), 'black', .004)
    tube(o, [(-.60 * k, -.05 * k, .53 * k), (-.645 * k, -.03 * k, .555 * k), (-.645 * k, .03 * k, .555 * k), (-.60 * k, .05 * k, .53 * k)], .012 * k, 'black', 8)          # the hand grip aft
    # the leg: aerofoil sections down to the gear case
    def foil(z, l, w, xc, n=20): return [((xc + l * (.5 - .5 * math.cos(tau * j / n)) - l * .45) * k, math.sin(tau * j / n) * w * (1.15 - .5 * (.5 - .5 * math.cos(tau * j / n))) * k, z * k) for j in range(n)]
    L = mix(-.52, -.58, big); leg = [foil(z, l, w, x) for z, l, w, x in ((.12, .33, .085, -.31), (.02, .27, .070, -.31), (-.12, .235, .058, -.315), (-.30, .23, .050, -.32), (L, .25, .046, -.325), (L - .10, .22, .032, -.33), (L - .19, .20, .030, -.335))]
    loft(o, leg, 'leg', closed=True); o.add(leg[-1], [tuple(range(20))], 'leg')
    pl = [(-.60, -.055), (-.52, -.105), (-.36, -.115), (-.22, -.075), (-.16, 0), (-.22, .075), (-.36, .115), (-.52, .105), (-.60, .055)]
    for z, e, t in ((L + .01, 1.0, .012), (L + .08, .72, .010)): plate(o, [((x + .02 * (1 - e)) * k, y * e * k, z * k) for x, y in pl], t * k, 'leg', (0, 0, 1))
    zg = L - .235; lathe(o, [(-.215, .010), (-.205, .040), (-.15, .052), (-.02, .058), (.08, .052), (.14, .034), (.175, .010), (.178, 0)] if True else [], 'leg', (-.33 * k, 0, zg * k), (1, 0, 0), 22) if k == 1 else lathe(o, [(x * k, r * k) for x, r in [(-.215, .010), (-.205, .040), (-.15, .052), (-.02, .058), (.08, .052), (.14, .034), (.175, .010), (.178, 0)]], 'leg', (-.33 * k, 0, zg * k), (1, 0, 0), 20)
    plate(o, [(x * k, 0, z * k) for x, z in ((-.22, zg - .04), (-.42, zg - .04), (-.47, zg - .10), (-.445, zg - .17), (-.36, zg - .165))], .010 * k, 'leg')          # the skeg
    plate(o, [(x * k, 0, z * k) for x, z in ((-.47, L - .005), (-.55, L - .005), (-.545, L - .055), (-.48, L - .06))], .014 * k, 'galv')          # the zinc
    px = -.555 * k; lathe(o, [(-.035 * k, 0), (-.030 * k, .018 * k), (.02 * k, .036 * k), (.075 * k, .043 * k)], 'steel' if big else 'alu', (px, 0, zg * k), (1, 0, 0), 18)
    for b in range(3):      # three blades, raked and twisted
        rr = []; t0 = tau * b / 3 + .3
        for r in lin(.038, .165, 8):
            u = (r - .038) / .127; ch = .5 * (.075 + .085 * math.sin(math.pi * min(1, u * .82 + .16))) * (1 if u < .86 else 1 - ((u - .86) / .16) ** 2 * .8); pitch = mix(1.05, .42, u); row = []
            for q in lin(-1, 1, 7): a = t0 + q * ch / r * math.cos(pitch) * .95 + .35 * u; row.append(((px / k + .022 - .030 * u + q * ch * math.sin(pitch) * .62 + .008 * (1 - q * q)) * k, r * math.cos(a) * k, zg * k + r * math.sin(a) * k))
            rr.append(row)
        loft(o, rr, 'steel' if big else 'alu'); loft(o, [[(x - .006 * k, y, z) for x, y, z in r] for r in rr][::-1], 'steel' if big else 'alu')
        e = [r[0] for r in rr] + rr[-1] + [r[-1] for r in rr[::-1]]; tube(o, e, .0035 * k, 'steel' if big else 'alu', 5)
    # the bracket on the transom, the pivot and the ram or the screws
    for s in (1, -1):
        plate(o, [(x * k, s * .115 * k, z * k) for x, z in ((.055, .035), (.055, -.05), (.035, -.05), (.035, .012), (-.012, .012), (-.012, -.30), (-.060, -.30), (-.115, -.12), (-.115, .025), (-.06, .06), (.02, .06))], .022 * k, 'leg', (0, 1, 0))
        for zz in (-.06, -.20): screw(o, (-.012 * k, s * .115 * k, zz * k), (0, s, 0), .014 * k)
        if not big: tube(o, [(.035 * k, s * .115 * k, -.035 * k), (.125 * k, s * .115 * k, -.035 * k)], .010, 'steel', 8); tube(o, [(.125 * k, s * .115 * k - .035, -.035 * k), (.125 * k, s * .115 * k + .035, -.035 * k)], .0065, 'steel', 8)
    tube(o, [(-.055 * k, -.135 * k, .025 * k), (-.055 * k, .135 * k, .025 * k)], .021 * k, 'steel', 14)
    lathe(o, [(-.16, .038), (.10, .038), (.12, .050), (.14, .050)] if big else [(-.10, .024), (.06, .024), (.075, .032), (.09, .032)], 'leg', (-.135 * k, 0, -.04 * k), (0, 0, 1), 16)
    rbox(o, (-.155 * k, 0, -.055 * k), (.13 * k, .10 * k, .24 * k), 'leg', .03 * k)
    if big:
        tube(o, [(-.03, .05, -.27), (-.13, .05, -.08)], .022, 'black', 12); tube(o, [(-.13, .05, -.08), (-.17, .05, -.01)], .011, 'steel', 10)
        for y, r, m in ((.05, .016, 'black'), (.0, .011, 'black'), (-.045, .013, 'black')): tube(o, smooth([(-.16, y * .6, .135), (-.06, y, .20), (.06, y * 1.2, .20), (.17, y * 1.6, .10), (.24, y * 2, -.05)], 7), r, m, 9)
    else:
        tube(o, smooth([(-.10, .02, .135), (.03, .02, .150), (.16, .02, .165), (.27, .02, .170)], 4), .0125, 'black', 10); lathe(o, [(0, .017)] + [(.02 + .012 * j, .0185 - .002 * (j % 2)) for j in range(9)] + [(.135, .015), (.138, 0)], 'rubber', (.27, .02, .170), (1, 0, .02), 14)
        tube(o, [(-.13 * k, .172 * k, .30 * k), (-.13 * k, .215 * k, .30 * k)], .009, 'black', 8); lathe(o, [(-.02, .010), (-.01, .018), (.02, .018), (.03, .010)], 'black', (-.13 * k, .225 * k, .30 * k), (1, 0, 0), 10)          # the starter's handle
    # the tide of salt on what is usually under water
    return o

# ================================================================== 1. the topetta: planked sides, ribs, boards, an old man's things
def wood():
    o = Obj('topetta'); XA, XB = -2.45, 2.45; SX = [-2.45, -1.6, -.7, .2, 1.0, 1.7, 2.2, 2.45]
    cy = spline(SX, [.50, .555, .580, .570, .485, .315, .125, .012]); sy = spline(SX, [.640, .705, .740, .738, .660, .475, .215, .024]); sz = spline(SX, [.445, .425, .425, .445, .490, .565, .640, .690]); bz = spline(SX, [-.050, -.105, -.125, -.125, -.115, -.070, .040, .130])
    rake = lambda x, u: x + .16 * max(0, (x - 1.2) / 1.25) ** 2 * u - .05 * (u if x < -2.4 else 0)
    def P(x, u, off=0.0):
        """the side: u 0 at the chine, 1 at the sheer; [off] out from it"""
        y = mix(cy(x), sy(x), u) + .012 * math.sin(math.pi * u); return Vector((rake(x, u), y + off, mix(bz(x), sz(x), u) - off * .25))
    X = lin(XA, XB, 54); US = [0, .27, .51, .75, 1.0]; T = .020
    for s in (1, -1):
        f = lambda v: (v[0], s * max(.003, v[1]), v[2])
        # the planks overlap: each stands out over the one below it at its lower edge
        for i in range(4):
            a, b = US[i], US[i + 1]; loft(o, [[f(P(x, a - (.012 if i else 0), .013)), f(P(x, mix(a, b, .33), .011)), f(P(x, mix(a, b, .66), .008)), f(P(x, b, .006))] for x in X], 'green' if i < 3 else 'cream')
            if i: loft(o, [[f(P(x, a - .012, .013)), f(P(x, a - .010, -.004))] for x in X], 'seam')
        for j in range(3): sweep(o, [f(P(x, .985 - .0 * j, .017)) for x in X], .018, .034, 'varn') if j == 0 else None
        # weed and slime at the water
        loft(o, [[f(P(x, max(.0, (-.085 + .012 * math.sin(x * 9) - bz(x)) / (sz(x) - bz(x))), .0145)), f(P(x, max(.005, (-.022 + .016 * math.sin(x * 23) + .010 * math.sin(x * 61) - bz(x)) / (sz(x) - bz(x))), .0148))] for x in lin(XA, 2.05, 90)], 'weed')
        # rows of nail heads on every frame
        for x in lin(-2.2, 2.0, 12):
            for u in (.12, .20, .36, .44, .60, .68, .86): p = P(x, u, .0125); screw(o, f(p), (0, s, -.1), .0055, 'rust')
        # inside: the planks' back, the ribs, the stringer
        loft(o, [[f(P(x, u, -T)) for u in lin(.0, 1, 6)] for x in X], 'inside')
        for x in lin(-2.2, 1.95, 12):
            w = [f(P(x, u, -T - .013)) for u in lin(0, .97, 7)]; sweep(o, w, .030, .028, 'inside', up=(1, 0, 0)); y = cy(x) - .03
            if s > 0: beam(o, (x, -y, bz(x) + .040), (x, y, bz(x) + .040), .034, .045, 'inside')
        sweep(o, [f(P(x, .70, -T - .036)) for x in lin(-2.40, 1.9, 34)], .020, .050, 'inside')
        # the cap over the planks' ends, worn bare where hands and ropes pass
        sweep(o, [(f(P(x, 1, -.008))[0], f(P(x, 1, -.008))[1], sz(x) + .010) for x in X], .070, .022, 'varn')
        # the rubbing band in rope and rubber
        tube(o, [f(P(x, .90, .024)) for x in X], .013, 'rubber', 8)
        # the number, painted by hand
        words(o, 'VE 4127', .095, 'cream', f(P(1.42, .625, .0135)), x=(-s, .27 * 1, .10) if s > 0 else (1, .27, .10), up=(0, s * .1, 1), depth=.0015)
    loft(o, [[(x, y * (cy(x) + .013), bz(x)) for y in lin(-1, 1, 7)] for x in X], 'boot')
    bl = lambda x: mix(cy(x), sy(x), max(0, min(1, (.004 - bz(x)) / (sz(x) - bz(x))))) - T * .6; loft(o, [[(x, y * bl(x), max(.004, bz(x) + .020)) for y in lin(-1, 1, 7)] for x in X][::-1], 'inside')
    # stem and transom
    sweep(o, smooth([(2.26, 0, .015), (2.40, 0, .085), (2.475, 0, .20), (2.535, 0, .42), (2.592, 0, .66), (2.612, 0, .80)], 6), .058, .085, 'varn', up=(1, 0, -.2)); plate(o, [(2.545, 0, .30), (2.562, 0, .30), (2.668, 0, .78), (2.650, 0, .78)], .022, 'galv')
    tr = [P(XA, u) for u in lin(0, 1, 6)]; ring = [(p[0], p[1], p[2]) for p in tr] + [(p[0], -p[1], p[2]) for p in tr[::-1]]
    plate(o, [(p[0] - .012, p[1] * 1.012, p[2]) for p in ring], .032, 'greenf', (1, 0, 0)); beam(o, (XA - .062, -sy(XA) - .02, sz(XA) + .012), (XA - .062, sy(XA) + .02, sz(XA) + .012), .060, .026, 'varn'); rbox(o, (XA - .060, 0, .30), (.045, .34, .36), 'varn', .02); rbox(o, (XA + .0, 0, .33), (.040, .30, .28), 'varn', .02)
    words(o, 'BEPPA', .092, 'cream', (XA - .070, .40, .27), x=(0, -1, 0), up=(-.06, 0, 1), depth=.002); words(o, 'MURANO', .040, 'cream', (XA - .068, .40, .185), x=(0, -1, 0), up=(-.06, 0, 1), depth=.0015)
    # the boards one walks on, never quite the same length, a gap between them
    for i in range(6):
        y = (i - 2.5) * .165; x = -2.32
        for l in ((1.55, 1.30, 1.20) if i % 2 else (1.05, 1.75, 1.25)):
            e = min(x + l, 1.55 - abs(i - 2.5) * .16); 
            if e - x > .3: rbox(o, ((x + e) / 2, y + R.uniform(-.004, .004), .020 + R.uniform(-.002, .003)), (e - x - .012, .150, .022), 'board', .004, seg=2); [screw(o, (q, y + d, .031), (0, 0, 1), .005, 'rust') for q in (x + .05, e - .06) for d in (-.045, .045)]
            x = e
    # thwarts with their knees; the little bench aft
    for x, z, w in ((-1.30, .270, .22), (.55, .300, .20)):
        y = mix(cy(x), sy(x), .78) - .03; rbox(o, (x, 0, z), (w, 2 * y, .028), 'board', .008, seg=2)
        for s in (1, -1): plate(o, [(x, s * (y - .015), z - .014), (x, s * (y - .13), z - .014), (x, s * (y - .025), z - .13)], .022, 'inside', (1, 0, 0))
        beam(o, (x, 0, .03), (x, 0, z - .012), .045, .06, 'inside')
    # the foredeck: planks from the middle out, its beam, a rail to stop the spray
    for i in range(-6, 7):
        y0 = (i - .5) * .098 + .002; y1 = (i + .5) * .098 - .002; xs = [x for x in lin(1.34, 2.60, 60) if sy(min(x, 2.44)) - .014 > min(abs(y0), abs(y1))]
        if len(xs) < 3: continue
        clip = lambda x, y: math.copysign(min(abs(y), max(.004, sy(min(x, 2.44)) - .014)), y); zz = lambda x, y: sz(min(x, 2.45)) + .018 + .035 * (1 - (y / max(.1, sy(min(x, 2.44)))) ** 2)
        loft(o, [[(x, clip(x, y0), zz(x, clip(x, y0)) - .022), (x, clip(x, y0), zz(x, clip(x, y0))), (x, clip(x, y1), zz(x, clip(x, y1))), (x, clip(x, y1), zz(x, clip(x, y1)) - .022)] for x in xs], 'varn', closed=True); o.add([(xs[0], clip(xs[0], y0), zz(xs[0], y0) - .022), (xs[0], clip(xs[0], y0), zz(xs[0], y0)), (xs[0], clip(xs[0], y1), zz(xs[0], y1)), (xs[0], clip(xs[0], y1), zz(xs[0], y1) - .022)], [(0, 1, 2, 3)], 'varn')
    sweep(o, [(1.325 - .03 * (1 - (y / .56) ** 2), y, sz(1.33) + .038 + .035 * (1 - (y / .56) ** 2)) for y in lin(-.555, .555, 13)], .026, .085, 'varn')
    # iron: the ring at the bow, bitts, rowlock blocks and the forcola
    lathe(o, [(0, .040), (.008, .040), (.010, .014), (.030, .012)], 'galv', (2.20, 0, .725), (0, 0, 1), 16); tube(o, circle((2.20, 0, .775), .040, 18, (0, 1, 0)), .0075, 'galv', 8, closed=True)
    for s in (1, -1): beam(o, (1.72, s * .20, .57), (1.72, s * .20, .745), .050, .050, 'varn'); cleat(o, -2.18, s * .660, .472, .0, 1.05, 'galv')
    q = [(-.045, 0), (.05, 0), (.055, .10), (.030, .19), (.075, .27), (.060, .32), (.015, .27), (-.005, .33), (-.045, .35), (-.055, .28), (-.025, .19), (-.055, .10)]; plate(o, [(-.55 + x, -.765, .38 + z) for x, z in q], .042, 'varn'); rbox(o, (-.55, -.735, .40), (.20, .060, .085), 'varn', .01)
    # the oar and the boathook along the port side on the thwarts
    for y, z, l, m in ((.40, .330, 1.0, 'varn'), (.46, .334, .0, 'board')):
        tube(o, [(-1.95, y, z), (1.05, y - .02, z + .045)], .0205 if l else .015, m, 12)
        if l: rows = [[(x, y - .02 + w * q, z + .045 + .02 * (x - 1.05) + (.010 if abs(q) < .5 else .003) * e) for q, e in ((-1, 0), (-.4, 1), (.4, 1), (1, 0), (.4, -1), (-.4, -1))] for x, w in ((1.0, .022), (1.15, .050), (1.35, .070), (1.75, .078), (1.80, .070))]; loft(o, rows, m, closed=True); o.add(rows[-1], [tuple(range(6))], m)
        else: tube(o, [(1.05, y - .02, z + .045), (1.18, y - .02, z + .05), (1.21, y - .02, z + .02), (1.18, y - .02, z - .005)], .007, 'galv', 8); lathe(o, [(0, .017), (.09, .014)], 'galv', (.99, y - .019, z + .044), (1, 0, .015), 10)
    # ---- the things: the tank and its hose, a crate of net, a bucket, the bailer, the anchor and its line, boots of rope
    rbox(o, (-2.02, -.30, .135), (.30, .40, .20), 'red', .045, seg=6); rbox(o, (-2.02, -.30, .240), (.22, .30, .020), 'red', .04); lathe(o, [(0, .034), (.022, .034), (.026, .028), (.026, 0)], 'black', (-2.08, -.24, .247), (0, 0, 1), 16); tube(o, smooth([(-1.98, -.42, .25), (-1.98, -.40, .315), (-1.98, -.24, .315), (-1.98, -.20, .25)], 5), .009, 'black', 8)
    tube(o, smooth([(-2.10, -.36, .25), (-2.17, -.34, .29), (-2.25, -.20, .12), (-2.18, -.04, .055), (-2.05, .06, .055), (-2.16, .15, .10), (-2.36, .06, .42), (-2.52, .03, .56)], 9), .0078, 'black', 8); lathe(o, [(-.05, .008), (-.035, .021), (.035, .021), (.05, .008)], 'black', (-2.115, .035, .058), (1, .7, 0), 12)
    cr = (-.62, -.24, .150)
    for z in (-.10, -.035, .03, .095):
        for a, b in (((-.28, -.18), (.28, -.18)), ((-.28, .18), (.28, .18)), ((-.28, -.18), (-.28, .18)), ((.28, -.18), (.28, .18))): beam(o, (cr[0] + a[0], cr[1] + a[1], cr[2] + z), (cr[0] + b[0], cr[1] + b[1], cr[2] + z), .010, .045, 'blue')
    for x in (-.28, .28):
        for y in (-.18, .18): beam(o, (cr[0] + x, cr[1] + y, cr[2] - .125), (cr[0] + x, cr[1] + y, cr[2] + .12), .022, .022, 'blue')
    rbox(o, (cr[0], cr[1], cr[2] - .115), (.54, .35, .010), 'blue', .005)
    for k in range(34):      # the net, heaped: loops of its line, its corks
        a = R.uniform(0, tau); r = R.uniform(0, 1) ** .6; c = Vector((cr[0] + .20 * r * math.cos(a), cr[1] + .12 * r * math.sin(a), cr[2] + .02 + .10 * (1 - r) + R.uniform(-.06, .02))); w = R.uniform(.05, .11); d = Vector((R.uniform(-.5, .5), R.uniform(-.5, .5), 1)); tube(o, circle(c, w, 12, d), .0062 if k % 3 else .0095, 'net' if k % 5 else 'rope', 5, closed=True)
    for k in range(9): a = k * 2.4; r = .05 + .015 * k; lathe(o, [(-.024, .010), (-.022, .024), (.022, .024), (.024, .010)], 'cork', (cr[0] + r * math.cos(a) * 1.3, cr[1] + r * math.sin(a), cr[2] + .150 - .003 * k), (math.cos(a * 1.7), math.sin(a * 1.7), .3), 12)
    bp = (-.02, .20, .034); lathe(o, [(0, 0), (0, .092), (.005, .098), (.205, .128), (.215, .134), (.222, .128), (.205, .120), (.012, .090), (.012, 0)], 'white', bp, (0, 0, 1), 26); tube(o, smooth([(bp[0], .20 - .126, .235), (bp[0] + .10, .20 - .09, .190), (bp[0] + .155, .20, .165), (bp[0] + .10, .20 + .09, .190), (bp[0], .20 + .126, .235)], 6), .0035, 'steel', 6); rbox(o, (bp[0] - .03, .20, .16), (.10, .07, .045), 'yellow', .02)          # a sponge in it
    q = Obj('q'); rows = [[(x, w * math.sin(t), h * -math.cos(t) + .05) for t in lin(-1.5, 1.5, 9)] for x, w, h in ((0, .058, .046), (.10, .056, .046), (.19, .046, .036), (.215, .036, .012))]; loft(q, rows, 'varn'); loft(q, [[(x, y * .86, z + .006) for x, y, z in r] for r in rows][::-1], 'inside'); tube(q, [(-.005, 0, .055), (-.115, 0, .085)], .013, 'varn', 10); plate(q, [(0, .058 * math.sin(t), .05 - .046 * math.cos(t)) for t in lin(-1.5, 1.5, 9)], .010, 'varn', (1, 0, 0)); put(o, q, at(.30, -.32, .036, .8))
    c = (1.02, .06, .034); coil(o, (.98, -.05, .036), .150, .0098, 'rope', 6)
    tube(o, [(1.00, .30, .060), (1.42, .22, .115)], .012, 'galv', 10); [tube(o, smooth([(1.02, .295, .063), (1.05, .295 + s * .08, .075 + .02 * j), (1.13, .29 + s * .125, .10 + .03 * j)], 5), .0095, 'galv', 8) for s in (1, -1) for j in (0, 1)]; tube(o, circle((1.44, .215, .118), .024, 14, (.2, 1, 0)), .006, 'galv', 7, closed=True)          # the grapnel
    tube(o, smooth([(1.44, .215, .10), (1.36, .10, .055), (1.20, .02, .075), (1.08, .0, .085)], 7), .0090, 'rope', 7)
    # a tarpaulin rolled back and tied on the foredeck's edge, its creases
    rows = []
    for i, y in enumerate(lin(-.50, .50, 46)):
        r = .072 + .0035 * math.sin(i * .9); g = .82 if abs(y) in () else 1 - .32 * max(0, 1 - abs(abs(y) - .27) / .035); rows.append([(1.16 + r * g * (1.12 + .050 * math.sin(5 * t + i * .55) + .022 * math.sin(9 * t - i * .8)) * math.cos(t), y + .008 * math.sin(2 * t), .575 + r * g * (.90 + .050 * math.sin(5 * t + i * .55) + .022 * math.sin(9 * t - i * .8)) * math.sin(t)) for t in [tau * k / 30 for k in range(30)]])
    loft(o, rows, 'tarp', closed=True); [o.add(r, [tuple(range(30))], 'tarp') for r in (rows[0], rows[-1])]; [tube(o, circle((1.16, y, .575), .062, 18, (0, 1, 0)), .0055, 'ropew', 6, closed=True) for y in (-.27, .27)]
    for y in (-.36, .36): beam(o, (1.16, y, .30), (1.16, y, .515), .026, .03, 'inside')
    beam(o, (1.16, -.60, .310), (1.16, .60, .310), .05, .03, 'inside')
    # the 9.9 tilted up; old tyres on the pier's side; the lines to the pier (port)
    put(o, outboard(0, 'LAGUNA', '9.9', 'cowlg', 'decalk'), at(XA - .062, 0, .515, 0, math.radians(62) * 1))
    for x in (-1.30, 1.05):
        y = sy(x) + .115; z = .175; c = Vector((x, y, z)); prof = [(.150 + .062 * math.cos(t) * (1 if math.cos(t) > 0 else .55), .072 * math.sin(t)) for t in [tau * k / 14 for k in range(14)]]
        rows = [[(x + r * math.cos(a), y + w, z + r * math.sin(a)) for r, w in prof] for a in [tau * k / 30 for k in range(31)]]; loft(o, rows, 'rubber', closed=True)
        for k in range(30): a = tau * k / 30; beam(o, (x + .214 * math.cos(a), y - .045, z + .214 * math.sin(a)), (x + .214 * math.cos(a + .06), y + .045, z + .214 * math.sin(a + .06)), .012, .008, 'rubber', up=(math.cos(a), 0, math.sin(a)))
        rope(o, [(x, y, z + .17), (x + .01, y - .02, z + .26), (x, sy(x) - .02, sz(x) + .03)], .008, 'rope', 5)
    return o, dict(stern=((-2.18, .66, .50), ), bow=((1.72, .20, .70), ))

# ================================================================== 2. the open boat with a console
def console():
    o = Obj('console'); XA, XB = -2.70, 2.80; SX = [-2.70, -1.9, -1.0, 0, .9, 1.7, 2.35, 2.80]
    sy = spline(SX, [.98, 1.045, 1.08, 1.085, 1.03, .835, .490, .045]); sz = spline(SX, [.640, .640, .655, .690, .740, .805, .870, .915]); cy = spline(SX, [.90, .935, .945, .910, .785, .530, .235, .015]); cz = spline(SX, [-.02, -.015, -.005, .025, .085, .200, .370, .560]); kz = spline(SX, [-.36, -.375, -.38, -.375, -.35, -.27, -.05, .36])
    X = [XA + (XB - XA) * (1 - (1 - k / 63) ** 1.3) for k in range(64)]; IN = .165
    def side(x, u): f = (x - XA) / (XB - XA); y = mix(cy(x) + .022 * min(1, cy(x) * 6), sy(x), u); return max(.006, y + (.030 * (1 - f) - .10 * f * f) * math.sin(math.pi * u) * min(1, sy(x) * 2.5)), mix(cz(x) + .028, sz(x), u)
    def skin(x, z):
        """half the beam inside the planking at a height"""
        if z <= cz(x): return cy(x) * max(0, min(1, (z - kz(x)) / max(.02, cz(x) - kz(x)))) ** .8
        return side(x, min(1, max(0, (z - cz(x) - .028) / (sz(x) - cz(x) - .028))))[0]
    fl = lambda x, z: x + .13 * max(0, (x - 1.7) / 1.1) ** 2 * max(0, z - .35)
    for s in (1, -1):
        U = [0, .06, .14, .24, .36, .50, .56, .60, .74, .80, .90, 1]
        loft(o, [[(fl(x, side(x, u)[1]), s * side(x, u)[0], side(x, u)[1]) for u in U] for x in X], lambda i, j: 'stripe' if j in (5, 7, 8) else ('stripew' if j == 6 else 'gel'))
        bot = []
        for x in X:
            zt = lambda t: kz(x) + (cz(x) - kz(x)) * (t - .12 * math.sin(math.pi * t) * min(1, cy(x))); tw = next((q / 200 for q in range(201) if zt(q / 200) >= .045), 1.0)          # the bottom paint ends level, a hand over the water
            bot.append([(x, s * max(.0, cy(x)) * t, zt(t)) for t in [tw * k / 6 for k in range(7)] + [tw + (1 - tw) * k / 5 for k in range(1, 6)]] + [(x, s * side(x, 0)[0], side(x, 0)[1])])
        loft(o, bot, lambda i, j: 'black' if j < 6 else 'gel')
        for f in (.45, .74): loft(o, [[(x, s * cy(x) * (f + d / max(.2, cy(x))), kz(x) + (cz(x) - kz(x)) * (f - .12 * math.sin(math.pi * f)) - h) for d, h in ((-.022, 0), (.012, .022), (.020, 0))] for x in lin(XA + .05, 1.0, 24)], 'gel')
        # the rubbing strake: black rubber, a steel bead in it
        sweep(o, [(fl(x, sz(x)), s * (side(x, .955)[0] + .017), side(x, .955)[1]) for x in X[:-1]], .034, .052, 'rubber'); tube(o, [(fl(x, sz(x)), s * (side(x, .955)[0] + .036), side(x, .955)[1]) for x in X[:-1]], .0055, 'steel', 6)
        # the side deck, its rounded inner edge, the liner down to the sole, the shelf with its rods
        inn = lambda x: max(.02, sy(x) - IN)
        xs = [x for x in X if x <= 1.72]
        loft(o, [[(x, s * sy(x), sz(x)), (x, s * (sy(x) - .012), sz(x) + .016), (x, s * (sy(x) - .06), sz(x) + .024), (x, s * (inn(x) + .02), sz(x) + .022), (x, s * inn(x), sz(x) + .008), (x, s * (inn(x) - .006), sz(x) - .030), (x, s * min(inn(x) + .050, skin(x, sz(x) - .06) - .03), sz(x) - .060), (x, s * min(inn(x) + .055, skin(x, .50) - .03), .50), (x, s * min(inn(x) - .045, skin(x, .20) - .035), .20), (x, s * min(inn(x) - .085, skin(x, .17) - .06), .170)] for x in xs], 'gelin')
        for z in (.36, .44): tube(o, smooth([(-2.0, s * (inn(-2.0) + .015), z), (-1.0, s * (inn(-1.0) + .015), z), (.2, s * (inn(.2) + .015), z), (1.1, s * (inn(1.1) + .01), z + .02)], 6), .0095, 'steel', 7)
        # rail at the bow
        rl = [(x, s * (sy(x) - .075), sz(x) + h) for x, h in ((.75, .02), (.80, .16), (1.0, .235), (1.5, .25), (2.0, .25), (2.35, .25))] + [(2.66, s * .20, 1.165), (2.76, s * .07, 1.17), (2.775, 0, 1.17)]; tube(o, smooth(rl, 6), .0125, 'steel', 10)
        for x in (1.35, 2.05): lathe(o, [(0, .028), (.006, .028), (.012, .014)], 'steel', (x, s * (sy(x) - .075), sz(x) + .022), (0, 0, 1), 14); tube(o, [(x, s * (sy(x) - .075), sz(x) + .02), (x, s * (sy(x) - .075), sz(x) + .25)], .0105, 'steel', 9)
        for x in (-2.35, .25, 2.30): cleat(o, x, s * (sy(x) - .085), sz(x) + .024, -s * (.10 if x < 1 else .55), 1.35)
        for x in (-1.75, -.95): lathe(o, [(0, .033), (.006, .033), (.009, .025), (-.06, .021), (-.06, 0)], 'steel', (x, s * (sy(x) - .085), sz(x) + .022), (0, 0, 1), 18)          # rod holders let into the deck
        words(o, '5VE-0318-D', .115, 'decalk', (1.55, s * (side(1.55, .92)[0] + .001), side(1.55, .30)[1]), x=(-1, -.42 * -1, .06) if s > 0 else (1, .42 * 1, .06), up=(0, s * .35, 1), depth=.002) if False else None
        words(o, 'Marietta', .150, 'decal', (-1.55, s * (side(-1.55, .73)[0] + .005), side(-1.55, .70)[1]), x=(-s, 0, 0), up=(0, s * .10, 1), depth=.003)
        rbox(o, (2.38, s * (sy(2.38) - .10), sz(2.38) + .045), (.095, .034, .040), 'black', .010); rbox(o, (2.392, s * (sy(2.38) - .084), sz(2.38) + .045), (.066, .012, .028), 'glass_r' if s > 0 else 'glass_g', .008)
    # the stem's plate and the eye
    tube(o, [(fl(2.80, z), 0, z) for z in lin(.52, .93, 6)], .020, 'gel', 10); lathe(o, [(0, .026), (.005, .026), (.007, .012)], 'steel', (2.80, 0, .62), (1, 0, -.35), 14); tube(o, circle((2.835, 0, .600), .030, 16, (0, 1, 0)), .0070, 'steel', 8, closed=True)
    # transom with the engine's well
    r = [(XA, s * y, z) for s in (1,) for y, z in [(0, kz(XA)), (cy(XA) * .5, mix(kz(XA), cz(XA), .45)), (cy(XA), cz(XA))] + [side(XA, u) for u in lin(0, 1, 8)]]
    for a, b in zip(r, r[1:]): o.add([a, (a[0], -a[1], a[2]), (b[0], -b[1], b[2]), b], [(0, 1, 2, 3)], 'black' if b[2] < .06 else 'gel')
    rbox(o, (-2.50, 0, .560), (.36, 1.90, .19), 'gelin', .03); rbox(o, (-2.60, 0, .672), (.22, .62, .030), 'seam', .02); rbox(o, (-2.725, 0, .50), (.05, .46, .36), 'gel', .03)
    for s in (1, -1): rbox(o, (-2.30, s * .60, .690), (.44, .60, .080), 'vinyl', .05, seg=6); tube(o, [(p[0], p[1], .730) for p in circle((-2.30, s * .60, .73), .0, 4)] if False else [(-2.50, s * .60 + d, .731) for d in (-.27, .27)], .006, 'pipe', 6)
    rbox(o, (-2.30, 0, .40), (.05, 1.76, .52), 'gelin', .02)
    for s in (1, -1): rbox(o, (-2.272, s * .45, .42), (.012, .50, .30), 'gel', .03); rbox(o, (-2.262, s * .45, .53), (.016, .09, .040), 'steel', .012)
    # ladder and platform on the starboard... the port quarter
    rbox(o, (-2.88, .62, .235), (.36, .46, .040), 'gel', .06); rbox(o, (-2.88, .62, .257), (.30, .40, .006), 'eva', .05)
    for y in (.48, .76): tube(o, smooth([(-3.02, y, .275), (-2.80, y, .275), (-2.755, y, .30), (-2.745, y, .52)], 5), .011, 'steel', 9)
    for x in (-2.98, -2.90, -2.82): tube(o, [(x, .48, .275), (x, .76, .275)], .010, 'steel', 8)
    # the sole: cushioned teak in strips with dark seams
    inn = lambda x: min(sy(x) - IN - .085, skin(x, .17) - .06); o.add([(x, y * inn(x), .168) for x in lin(-2.28, 1.72, 30) for y in (-1, 1)], [(2 * i, 2 * i + 1, 2 * i + 3, 2 * i + 2) for i in range(29)], 'gelin')
    for k in range(-8, 9):
        y = k * .098; xs = [x for x in lin(-2.24, 1.66, 50) if inn(x) - .04 > abs(y) + .045]
        if len(xs) > 4: rbox(o, ((xs[0] + xs[-1]) / 2, y, .174), (xs[-1] - xs[0], .090, .010), 'eva', .006, seg=1)
    # the foredeck: raised, its cushion in three pieces, the anchor's hatch
    xs = [x for x in X if x > 1.62]; loft(o, [[(fl(x, sz(x)), y * sy(x), sz(x) + .022 + .030 * (1 - y * y) * min(1, sy(x) * 2)) for y in lin(-1, 1, 13)] for x in xs], 'gelin')
    rows = lambda z: [(1.62, y * (sy(1.62) - .0), z(y)) for y in lin(-1, 1, 13)]; loft(o, [rows(lambda y: sz(1.62) + .022 + .030 * (1 - y * y)), [(1.60, y * min(sy(1.62) - .06, skin(1.60, .60) - .045), .60) for y in lin(-1, 1, 13)], [(1.56, y * min(sy(1.62) - .20, skin(1.6, .17) - .05), .168) for y in lin(-1, 1, 13)]], 'gelin')
    rbox(o, (2.22, 0, .905), (.34, .40, .022), 'gel', .05); rbox(o, (2.08, 0, .920), (.045, .09, .012), 'steel', .01); [rbox(o, (2.375, s * .12, .920), (.05, .04, .012), 'steel', .008) for s in (1, -1)]
    rbox(o, (2.70, 0, .955), (.24, .085, .020), 'steel', .01); lathe(o, [(-.035, .010), (-.035, .030), (-.012, .017), (.012, .017), (.035, .030), (.035, .010)], 'rubber', (2.86, 0, .965), (0, 1, 0), 18); tube(o, smooth([(2.50, 0, .985), (2.84, 0, .995), (2.965, 0, .93), (2.99, 0, .84)], 5), .012, 'galv', 9); plate(o, [(2.945, y, z) for y, z in ((-.115, .87), (0, .80), (.115, .87), (.06, .93), (-.06, .93))], .012, 'galv', (1, 0, .3))
    for y0, y1 in ((-.62, -.02), (.02, .62)): 
        c = [(1.06, y0), (1.56, y0 * .98), (1.56, y1 * .98), (1.06, y1)]; rbox(o, (1.32, (y0 + y1) / 2, .455), (.50, y1 - y0, .10), 'vinyl', .05, seg=6); tube(o, [(1.09, y0 + .03, .503), (1.55, y0 + .03, .503), (1.55, y1 - .03, .503), (1.09, y1 - .03, .503)], .0055, 'pipe', 6, closed=True)
    rbox(o, (1.32, 0, .285), (.52, 1.30, .235), 'gelin', .03); rbox(o, (1.052, 0, .30), (.014, .46, .15), 'gel', .02)
    # ---- the console: moulded, leaning forward, with its dash, wheel, throttle and screen
    pr = [(-.10, .62, .168), (-.095, .62, .30), (-.06, .60, .75), (-.02, .57, 1.00), (.03, .53, 1.075)]; w = lambda z: .345 - .045 * (z - .168)
    rows = []
    for z, xa, xf, r in ((.168, -.13, .56, .05), (.40, -.12, .55, .06), (.80, -.10, .49, .07), (.98, -.07, .44, .07), (1.06, .01, .40, .06), (1.085, .07, .36, .04)):
        q = []; hw = w(z)
        for qx, qy, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
            for k in range(6): a = math.radians(a0 + 18 * k); q.append(((xf if qx > 0 else xa) - qx * r + r * math.cos(a), qy * (hw - r) + r * math.sin(a), z))
        rows.append(q)
    loft(o, rows, 'gel', closed=True); o.add(rows[-1], [tuple(range(24))], 'gel')
    N = Vector((-.84, 0, .54)).normalized(); U = Vector((.54, 0, .84)).normalized(); D0 = Vector((-.045, 0, 1.005))
    def dash(u, v, h=0): return D0 + Vector((0, 1, 0)) * u + U * v + N * h
    o.add([dash(-.265, -.10, .004), dash(.265, -.10, .004), dash(.245, .085, .004), dash(-.245, .085, .004), dash(-.265, -.10, -.03), dash(.265, -.10, -.03), dash(.245, .085, -.03), dash(-.245, .085, -.03)], [(0, 1, 2, 3), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], 'black')
    o.add([dash(u, v, .010) for u, v in ((-.075, -.055), (.105, -.055), (.105, .068), (-.075, .068))], [(0, 1, 2, 3)], 'screen'); tube(o, [dash(u, v, .008) for u, v in ((-.080, -.060), (.110, -.060), (.110, .073), (-.080, .073))], .006, 'black', 6, closed=True)
    for u, v in ((.175, .025), (.175, -.055), (-.150, .030)): lathe(o, [(0, .034), (.008, .034), (.010, .029), (.006, .027), (.006, 0)], 'steel', dash(u, v, .004), N, 20); lathe(o, [(0, .0265), (.001, 0)], 'dial', dash(u, v, .011), N, 20); tube(o, [dash(u, v, .013), dash(u - .012, v + .016, .013)], .0014, 'decalr', 4)
    for k in range(5): lathe(o, [(0, .009), (.004, .009), (.012, .0045), (.013, 0)], 'steel', dash(-.215 + .0 * k, -.075 + .032 * k, .004), N, 10)
    wc = Vector((-.215, 0, .905)); wn = Vector((-.88, 0, .47)).normalized(); tube(o, circle(wc, .185, 40, wn), .0135, 'black', 12, closed=True); a, b = frame(wn)
    for k in range(3): t = tau * k / 3 + .5; d = a * math.cos(t) + b * math.sin(t); tube(o, [wc + d * .180, wc + d * .09 - wn * .022, wc + d * .03 - wn * .030], .0085, 'steel', 8)
    lathe(o, [(-.040, .024), (-.022, .038), (-.012, .036), (-.008, 0)], 'black', wc, wn, 18); tube(o, [wc - wn * .04, wc - wn * .16], .020, 'black', 12)
    rbox(o, (-.055, -.375, .900), (.13, .085, .16), 'black', .03); tube(o, smooth([(-.055, -.415, .945), (-.065, -.440, 1.02), (-.10, -.440, 1.09)], 4), .011, 'steel', 9); lathe(o, [(-.045, .010), (-.035, .020), (.035, .020), (.045, .010)], 'black', (-.10, -.44, 1.095), (0, 1, 0), 14)
    # the screen of smoked acrylic in its steel frame; the grab rail; the hatch in front
    g = [[(mix(.30, .115, v) + .10 * (1 - u * u), u * (.315 + .02 * v), mix(1.05, 1.395, v)) for u in lin(-1, 1, 13)] for v in lin(0, 1, 5)]; loft(o, g, 'smoke'); loft(o, [[(x - .006, y, z) for x, y, z in r] for r in g][::-1], 'smoke')
    tube(o, smooth([(.20, -.335, 1.02), (.205, -.335, 1.15), (.11, -.345, 1.405)], 4) + [Vector((mix(.115, .115, 0) + .10 * (1 - u * u), u * .335, 1.405)) for u in lin(-1, 1, 11)][1:-1] + smooth([(.11, .345, 1.405), (.205, .335, 1.15), (.20, .335, 1.02)], 4), .0115, 'steel', 9)
    rbox(o, (.553, 0, .50), (.018, .44, .44), 'gelin', .04); rbox(o, (.562, .17, .50), (.014, .04, .10), 'steel', .01); rbox(o, (.43, 0, .235 + .0), (.40, .60, .02), 'gel', .02) if False else None
    rbox(o, (.68, 0, .325), (.30, .56, .31), 'gelin', .05, seg=6); rbox(o, (.68, 0, .505), (.31, .57, .080), 'vinyl', .06, seg=6); tube(o, [(p[0], p[1], .543) for p in ((.55, -.25, 0), (.81, -.25, 0), (.81, .25, 0), (.55, .25, 0))], .0055, 'pipe', 6, closed=True)
    # ---- the leaning post: steel legs, the bolster, four rods standing in their tubes, a cool box under it
    for s in (1, -1):
        tube(o, smooth([(-.62, s * .40, .18), (-.70, s * .40, .55), (-.735, s * .40, .86)], 5), .0165, 'steel', 10); tube(o, smooth([(-1.05, s * .40, .18), (-.99, s * .40, .55), (-.955, s * .40, .86)], 5), .0165, 'steel', 10); tube(o, [(-.665, s * .40, .40), (-1.015, s * .40, .40)], .012, 'steel', 9)
        for x in (-.62, -1.05): lathe(o, [(0, .036), (.007, .036), (.012, .019)], 'steel', (x, s * .40, .180), (0, 0, 1), 16)
    rows = [[(-.845 + (.185 + .012 * math.sin(3 * a)) * math.cos(a), y, .905 + .062 * math.sin(a) + (.012 if math.sin(a) > 0 else 0) * math.cos(y * 7)) for a in [tau * k / 20 for k in range(20)]] for y in lin(-.44, .44, 15)]; loft(o, rows, 'vinyl', closed=True); [o.add(r, [tuple(range(20))], 'vinyl') for r in (rows[0], rows[-1])]; [tube(o, [(p[0], p[1] + d, p[2]) for p in r], .0055, 'pipe', 6, closed=True) for r, d in ((rows[0], -.001), (rows[-1], .001))]
    tube(o, smooth([(-1.02, -.42, .90), (-1.07, -.42, 1.10), (-1.07, .42, 1.10), (-1.02, .42, .90)], 4), .0125, 'steel', 9)
    for k in range(4):
        y = -.30 + .20 * k; lathe(o, [(-.13, .019), (-.13, .023), (.11, .023), (.12, .028), (.13, .028), (.13, .019)], 'steel', (-1.10, y, 1.05), (-.10, 0, 1), 14)
        a = Vector((-1.085, y, .93)); d = Vector((-.16 - .03 * k, .03 * (k - 1.5), 1)).normalized(); L = 1.95 + .10 * (k % 2); tube(o, [a, a + d * .16], .013, 'cork', 9); tube(o, [a + d * .16, a + d * .24], .009, 'black', 8); tube(o, [a + d * .24, a + d * .40], .014, 'cork', 9); tube(o, [a + d * (.40 + (L - .40) * t) + Vector((-.10 * t * t, 0, 0)) for t in lin(0, 1, 9)], lambda t: .0065 - .0045 * t, 'decalk' if k % 2 else 'decalr', 6)
        for t in (.12, .30, .50, .70, .88, 1): p = a + d * (.40 + (L - .40) * t) + Vector((-.10 * t * t, 0, 0)); tube(o, circle(p + Vector((-.014, 0, 0)), .012 - .008 * t, 10, d), .0016, 'steel', 4, closed=True)
        c = a + d * .205 + Vector((-.050, 0, 0)); lathe(o, [(-.024, .012), (-.024, .025), (-.018, .018), (.018, .018), (.024, .025), (.024, .012)], 'alu' if k % 2 else 'black', c + Vector((-.012, 0, 0)), d, 14); rbox(o, c, (.045, .022, .05), 'black', .01); tube(o, [c + Vector((0, .012, 0)), c + Vector((0, .048, 0)), c + Vector((-.030, .050, .02))], .0035, 'steel', 6); lathe(o, [(-.012, .006), (.012, .006)], 'black', c + Vector((-.030, .050, .028)), (0, 1, 0), 8)
    rbox(o, (-.845, 0, .325), (.36, .58, .29), 'blue', .05, seg=6); rbox(o, (-.845, 0, .490), (.38, .60, .050), 'white', .055, seg=6); [rbox(o, (-.65, s * .16, .455), (.018, .04, .07), 'white', .008) for s in (1, -1)]; tube(o, smooth([(-.845, -.305, .40), (-.845, -.345, .38), (-.845, -.345, .30)], 4), .008, 'black', 7)
    # ---- what is left lying about: a towel on the cushion, a line flaked on the sole, a landing net, the extinguisher, a pair of goggles
    rows = [[(-2.31 + .19 * v + .01 * math.sin(6 * u), .60 + .17 * u, .748 + .006 * math.sin(9 * u + 5 * v) + (0 if v < .7 else -(v - .7) * .55)) for u in lin(-1, 1, 14)] for v in lin(-.9, 1.25, 14)]; loft(o, rows, lambda i, j: 'decal' if j in (1, 2, 10, 11) else 'towel')
    coil(o, (-1.62, .42, .180), .155, .0085, 'ropeb', 6); lathe(o, [(0, 0), (0, .038), (.02, .043), (.25, .043), (.285, .025), (.30, .013), (.33, .013), (.332, 0)], 'red', (.02, .345 + .055, .30), (0, 0, 1), 18); [lathe(o, [(0, .0455), (.018, .0455)], 'steel', (.02, .400, z), (0, 0, 1), 18) for z in (.36, .50)]; tube(o, smooth([(.02, .40, .625), (.05, .44, .60), (.055, .455, .46), (.045, .45, .40)], 5), .006, 'black', 7)
    tube(o, smooth([(-1.9, -.70, .19), (-.9, -.745, .20)], 3), .010, 'alu', 8); c = Vector((-.62, -.72, .215)); tube(o, [c + Vector((.27 * math.cos(t), .11 * math.sin(t) + .04, .02 + .02 * math.cos(t))) for t in [tau * k / 26 for k in range(26)]], .007, 'alu', 7, closed=True)
    for k in range(-5, 6): x = k * .045; w = .11 * math.sqrt(max(0, 1 - (x / .27) ** 2)); tube(o, [c + Vector((x, .04 - w, .02)), c + Vector((x * .8, .04, -.022)), c + Vector((x, .04 + w, .02))], .0022, 'net', 4)
    for k in range(-2, 3): y = k * .042; w = .27 * math.sqrt(max(0, 1 - (y / .11) ** 2)); tube(o, [c + Vector((-w, .04 + y, .02)), c + Vector((0, .04 + y * .8, -.022)), c + Vector((w, .04 + y, .02))], .0022, 'net', 4)
    tube(o, [(-2.58, .86, .66), (-2.58, .86, 1.62)], .0095, 'steel', 8); lathe(o, [(0, .020), (.045, .024), (.060, .018), (.062, 0)], 'glass_w', (-2.58, .86, 1.62), (0, 0, 1), 14)          # the all-round light
    tube(o, [(.33, .24, 1.06), (.20, .245, 2.35)], lambda t: .009 - .006 * t, 'decal', 7); lathe(o, [(0, .020), (.03, .016), (.12, .011)], 'white', (.33, .24, 1.06), (-.1, 0, 1), 12); lathe(o, [(0, .040), (.022, .042), (.045, .030), (.052, 0)], 'white', (.27, -.20, 1.085), (0, 0, 1), 18)
    # the bimini folded and sheathed across the stern
    rows = [[(-1.98 + r * 1.1 * math.cos(a), y, 1.13 + .03 * (1 - (y / .95) ** 2) + r * .85 * math.sin(a)) for a in [tau * k / 14 for k in range(14)]] for y, r in [(y, (.050 + .008 * math.sin(i * 2.1)) * (1 if abs(y) < .90 else .55)) for i, y in enumerate(lin(-.95, .95, 26))]]; loft(o, rows, 'canvas', closed=True); [o.add(r, [tuple(range(14))], 'canvas') for r in (rows[0], rows[-1])]
    for s in (1, -1): tube(o, smooth([(-1.98, s * .93, 1.13), (-1.72, s * .965, .90), (-1.38, s * .955, .68)], 5), .011, 'steel', 8); tube(o, [(-1.98, s * .90, 1.10), (-2.28, s * .945, .665)], .009, 'steel', 8); [tube(o, circle((-1.98, s * y, 1.145), .050, 14, (0, 1, 0)), .006, 'black', 5, closed=True) for y in (.30, .72)]
    put(o, outboard(1, 'ADRIA', '100', 'cowl', 'decal'), at(XA - .035, 0, .66, 0, math.radians(58)))
    # fenders on the pier's side (starboard)
    for x in (-1.85, -.35, 1.05): fender(o, x, -(sy(x) + .125), .30, -1, 'white' if x != -.35 else 'navy', .50, .095, (x, -(sy(x) - .03), sz(x) + .03))
    return o, None

# ================================================================== 3. the inflatable
def rib():
    o = Obj('rib'); RT = .225; XA = -2.15
    # the tube's middle line, port half from the stern's cone to the stem
    half = smooth([(-2.42, .74, .345), (-1.6, .745, .345), (-.6, .745, .350), (.4, .725, .365), (1.15, .615, .400), (1.70, .400, .455), (2.00, .150, .505), (2.06, 0, .515)], 8); path = half[:-1] + [Vector((p.x, -p.y, p.z)) for p in half[::-1]]
    n = len(path); L = [0]
    for a, b in zip(path, path[1:]): L.append(L[-1] + (b - a).length)
    def rad(l): e = min(l, L[-1] - l); return RT if e > .46 else max(.035, RT * (e / .46) ** .62 * .98 + .004)
    SEG = 26; rows = []; fr = []
    for i, p in enumerate(path):
        d = (path[min(i + 1, n - 1)] - path[max(i - 1, 0)]).normalized(); s = Vector((0, 0, 1)).cross(d).normalized(); u = d.cross(s); fr.append((s, u)); r = rad(L[i]); rows.append([p + s * r * math.cos(t) + u * r * math.sin(t) for t in [tau * k / SEG for k in range(SEG)]])
    # s points inboard on both sides: k 0 is inboard, a quarter the top, a half outboard
    loft(o, rows, lambda i, k: 'hypd' if k in (0, SEG - 1) or L[i] < .30 or L[-1] - L[i] < .30 else 'hyp', closed=True); [o.add(r, [tuple(range(SEG))], 'black') for r in (rows[0], rows[-1])]
    def on(l, a, h=0.0):
        """a point of the tube's skin: [l] along it, [a] degrees from the top towards outboard"""
        i = min(n - 2, max(0, next((k for k in range(n - 1) if L[k + 1] >= l), n - 2))); t = (l - L[i]) / (L[i + 1] - L[i]); p = path[i].lerp(path[i + 1], t); s = fr[i][0].lerp(fr[i + 1][0], t).normalized(); u = fr[i][1].lerp(fr[i + 1][1], t).normalized(); q = math.radians(90 - a); d = s * math.cos(q) + u * math.sin(q); return p + d * (rad(l) + h), d
    T = L[-1]
    # welded bands round the tube at the chambers' ends, the rubbing strake with its ribs, patches with the grab line, handles, valves
    for l in (.62, 1.75, 2.85, 3.75, T - 3.75, T - 2.85, T - 1.75, T - .62): loft(o, [[on(l + w, a, h)[0] for a in range(-150, 181, 15)] for w, h in ((-.028, .0006), (-.026, .0028), (.026, .0028), (.028, .0006))], 'hypd')
    ls = lin(.42, T - .42, 130)
    for a, h, w in ((90, .0, 20), ): loft(o, [[on(l, a + q, e)[0] for q, e in ((-w, .001), (-w * .8, .010), (-w * .35, .012), (-w * .25, .024), (0, .028), (w * .25, .024), (w * .35, .012), (w * .8, .010), (w, .001))] for l in ls], 'rubber')
    ps = [.85 + .38 * k for k in range(int((T - 1.7) / .38) + 1)]
    for l in ps: c, d = on(l, 34, .001); lathe(o, [(0, .052), (.004, .050), (.006, .020), (.018, .017), (.024, .010)], 'hypd', c, d, 18); p, _ = on(l, 34, .018); tube(o, circle(p, .012, 10, on(l + .01, 34, .018)[0] - p), .0035, 'steel', 5, closed=True)
    g = []
    for a, b in zip(ps, ps[1:]): g += [on(a, 34, .020)[0]] + [on(mix(a, b, t), 34 + 13 * math.sin(math.pi * t), .010)[0] for t in (.25, .5, .75)]
    tube(o, smooth(g + [on(ps[-1], 34, .020)[0]], 3), .0065, 'ropew', 6)
    for l in (1.25, 2.35, T - 2.35, T - 1.25):
        for w in (-.10, .10): c, d = on(l + w, -20, .001); lathe(o, [(0, .040), (.004, .038), (.008, .016)], 'hypd', c, d, 16)
        tube(o, smooth([on(l - .10, -20, .008)[0], on(l - .085, -20, .036)[0], on(l + .085, -20, .036)[0], on(l + .10, -20, .008)[0]], 5), .0115, 'black', 9)
    for l in (1.05, 3.3, T - 3.3, T - 1.05): c, d = on(l, -52, .001); lathe(o, [(0, .034), (.006, .032), (.009, .024), (.016, .022), (.018, 0)], 'black', c, d, 18)
    for s in (1, -1):
        l = 1.55 if s > 0 else T - 1.55; c, d = on(l, 62, .004); words(o, 'BARENA 480', .105, 'decal', c, x=(-s, 0, 0), up=(0, -s * .53, 1), depth=.0015)
        for q in lin(-.62, .62, 9): a, _ = on(l + s * (.72 + .10 * q), 62 + 16 * q, .002)
        for k in range(3): p = [on((3.05 if s > 0 else T - 3.05) + s * (.06 * k + e), a, .0025)[0] for e, a in ((0, 48), (.035, 48), (.105, 76), (.07, 76))]; o.add(p, [(0, 1, 2, 3)], 'decalr')
    # the V hull under it: white laminate, its chine tucked under the tube; the deck, the locker forward
    hx = [XA, -1.4, -.5, .4, 1.1, 1.6, 1.90]; hy = spline(hx, [.60, .61, .61, .585, .455, .245, .02]); hc = spline(hx, [.12, .12, .125, .15, .21, .30, .40]); hk = spline(hx, [-.27, -.285, -.29, -.275, -.20, -.02, .30]); X = lin(XA, 1.90, 34)
    for s in (1, -1):
        loft(o, [[(x, s * hy(x) * t, mix(hk(x), hc(x), t - .10 * math.sin(math.pi * t))) for t in lin(0, 1, 8)] + [(x, s * (hy(x) + .02), hc(x) + .10)] for x in X], lambda i, j: 'gel'); loft(o, [[(x, s * hy(x) * (.6 + d), mix(hk(x), hc(x), .505) - h) for d, h in ((-.03, 0), (.02, .020), (.035, 0))] for x in lin(XA + .04, 1.3, 16)], 'gel')
    tp = [(XA, y, z) for y, z in ((0, hk(XA)), (.30, -.06), (.60, .12), (.62, .30), (.60, .52), (.32, .56), (.30, .60))]; ring = tp + [(x, -y, z) for x, y, z in tp[:0:-1]]; plate(o, ring, .055, 'gel', (1, 0, 0)); rbox(o, (XA + .03, 0, .42), (.03, .46, .34), 'black', .03)
    deck = [x for x in lin(XA + .03, 1.62, 26)]; w = lambda x: min(hy(x) + .06, .66); o.add([(x, y * w(x), .165 + max(0, x - .9) * .10) for x in deck for y in (-1, 1)], [(2 * i, 2 * i + 1, 2 * i + 3, 2 * i + 2) for i in range(25)], 'gelin')
    for k in range(-5, 6):
        y = k * .108; xs = [x for x in lin(XA + .30, .98, 40) if w(x) - .10 > abs(y) + .04]
        if len(xs) > 3: rbox(o, ((xs[0] + xs[-1]) / 2, y, .172), (xs[-1] - xs[0], .098, .010), 'hypd', .006, seg=1)
    rows = [[(x, y * (w(x) - .02), z + .03 * (1 - y * y)) for y in lin(-1, 1, 9)] for x, z in ((1.00, .18), (1.02, .40), (1.06, .435), (1.35, .455), (1.62, .47))]; loft(o, rows, 'gel'); rbox(o, (1.27, 0, .482), (.36, .56, .012), 'gelin', .05); rbox(o, (1.13, 0, .492), (.035, .09, .012), 'steel', .01)
    # ---- a narrow console with its screen, the wheel, the jockey seat behind it
    rows = []
    for z, xa, xf, hw, r in ((.17, .0, .46, .235, .05), (.50, .01, .45, .225, .06), (.80, .04, .40, .215, .06), (.90, .09, .36, .200, .05), (.92, .13, .33, .18, .04)):
        q = []
        for qx, qy, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
            for k in range(5): a = math.radians(a0 + 22.5 * k); q.append(((xf if qx > 0 else xa) - qx * r + r * math.cos(a), qy * (hw - r) + r * math.sin(a), z))
        rows.append(q)
    loft(o, rows, lambda i, k: 'gel' if i < 3 else 'black', closed=True); o.add(rows[-1], [tuple(range(20))], 'black')
    g = [[(mix(.33, .22, v) + .06 * (1 - u * u), u * (.205 - .03 * v), mix(.90, 1.16 - .03 * u * u, v)) for u in lin(-1, 1, 11)] for v in lin(0, 1, 4)]; loft(o, g, 'smoke'); loft(o, [[(x - .005, y, z) for x, y, z in r] for r in g][::-1], 'smoke'); tube(o, g[-1], .005, 'black', 6)
    wc = Vector((-.085, 0, .80)); wn = Vector((-.90, 0, .43)).normalized(); a, b = frame(wn); tube(o, circle(wc, .155, 34, wn), .0125, 'black', 10, closed=True); lathe(o, [(-.03, .022), (-.016, .032), (-.006, .028), (-.004, 0)], 'black', wc, wn, 16); tube(o, [wc - wn * .03, wc - wn * .14], .018, 'black', 10)
    for k in range(4): t = tau * k / 4 + .78; d = a * math.cos(t) + b * math.sin(t); tube(o, [wc + d * .15, wc + d * .03 - wn * .018], .0075, 'steel', 7)
    for y in (-.10, .0, .10): lathe(o, [(0, .036), (.010, .036), (.012, .030), (.008, .028), (.008, 0)], 'steel', (.155, y, .905), (-.55, 0, .83), 18); lathe(o, [(0, .0275), (.001, 0)], 'dial', Vector((.155, y, .905)) + Vector((-.55, 0, .83)) * .0105, (-.55, 0, .83), 18)
    rbox(o, (.09, -.265, .74), (.10, .06, .13), 'black', .025); tube(o, [(.085, -.300, .77), (.075, -.315, .88)], .010, 'steel', 8); lathe(o, [(-.012, .012), (0, .022), (.022, .020), (.034, 0)], 'black', (.075, -.316, .885), (0, 0, 1), 12)
    rbox(o, (-.74, 0, .330), (.92, .34, .32), 'gel', .06, seg=6); rows = [[(x, y * wd, z + .055 * (1 - abs(y) ** 3)) for y in lin(-1, 1, 11)] for x, wd, z in ((-1.20, .150, .47), (-1.19, .172, .525), (-1.02, .180, .545), (-.80, .178, .530), (-.76, .178, .530), (-.55, .170, .520), (-.32, .155, .530), (-.28, .135, .47))]; loft(o, rows, 'vinylk')
    for x in (-.78,): tube(o, [(x, y * .182, .535 + .055 * (1 - abs(y) ** 3)) for y in lin(-1, 1, 11)], .005, 'red', 6)
    for k in range(2): rows = [[(-1.20 - .02 * z * 0 + d, y * .16 * (1 - .15 * max(0, z - .8) / .1), z) for y in lin(-1, 1, 7)] for z, d in ((.56, .0), (.66, -.045), (.80, -.055), (.86, -.04))]; loft(o, [[(x + (.055 if k else 0), y, z) for x, y, z in r] for r in rows], 'vinylk')
    for y in (-.16, .16): tube(o, [(-1.215, y, .56), (-1.225, y, .66), (-1.225, y * .95, .80), (-1.20, y * .86, .865)], .030, 'vinylk', 10)
    # ---- the roll bar: two hoops braced together, lights, aerial, the lifebuoy on it, a towing post
    for x, h in ((-1.62, 1.62), (-1.88, 1.58)): tube(o, smooth([(x + .10, .60, .20), (x + .06, .60, .70), (x, .57, h - .18), (x - .02, .44, h), (x - .02, 0, h + .03), (x - .02, -.44, h), (x, -.57, h - .18), (x + .06, -.60, .70), (x + .10, -.60, .20)], 6), .0205, 'steel', 12)
    for s in (1, -1):
        for z, y in ((.62, .60), (1.05, .585), (1.40, .575)): tube(o, [(-1.60 + .05 * (1.4 - z), s * y, z), (-1.86 + .05 * (1.4 - z), s * y, z)], .013, 'steel', 9)
        tube(o, [(-1.53, s * .60, .72), (-1.18, s * .60, .19)], .015, 'steel', 9); lathe(o, [(0, .04), (.008, .04), (.012, .02)], 'steel', (-1.18, s * .60, .180), (0, 0, 1), 14); rbox(o, (-1.62, s * .34, 1.675), (.06, .11, .065), 'black', .012); rbox(o, (-1.588, s * .34, 1.675), (.008, .095, .050), 'glass_w', .006)
    rbox(o, (-1.77, 0, 1.63), (.30, .40, .018), 'black', .03); lathe(o, [(0, .03), (.06, .034), (.085, .026), (.09, 0)], 'glass_w', (-1.77, 0, 1.64), (0, 0, 1), 16); tube(o, [(-1.80, .30, 1.62), (-1.95, .31, 2.62)], lambda t: .008 - .005 * t, 'decal', 7)
    c = Vector((-1.99, 0, 1.20)); rows = [[c + Vector((.048 * math.cos(q) - .02, (.225 + .058 * math.sin(q)) * math.cos(a), (.225 + .058 * math.sin(q)) * math.sin(a))) for q in [tau * k / 12 for k in range(12)]] for a in [tau * k / 40 for k in range(41)]]; loft(o, rows, lambda i, k: 'white' if i % 10 in (0, 1, 9) else 'orange', closed=True); tube(o, [c + Vector((-.055, (.292 if k % 4 else .283) * math.cos(tau * k / 32), (.292 if k % 4 else .283) * math.sin(tau * k / 32))) for k in range(32)], .005, 'ropew', 6, closed=True)
    for z in (1.42, .98): tube(o, [(-1.90, -.55, z), (-1.90, .55, z)], .010, 'steel', 8)
    # ---- on the deck: two paddles, the foot pump, a fuel can strapped by the seat, a line, the anchor in its bag
    for s, x in ((1, -.55), (-1, -.62)): tube(o, [(x - .55, s * .47, .215), (x + .42, s * .455, .225)], .0135, 'alu', 9); rows = [[(x + .42 + e, s * .455 + q * wd, .225 + .006 * (1 - q * q)) for q in (-1, -.5, 0, .5, 1)] for e, wd in ((0, .016), (.06, .055), (.18, .078), (.34, .080), (.39, .066))]; loft(o, rows, 'black'); loft(o, [[(a, b, c - .009) for a, b, c in r] for r in rows][::-1], 'black'); tube(o, [(x - .56, s * .47 - .05, .215), (x - .56, s * .47 + .05, .215)], .011, 'black', 8)
    q = Obj('q'); rows = [[(r * math.cos(t) * .9, r * math.sin(t), z) for t in [tau * k / 20 for k in range(20)]] for z, r in ((0, .11), (.012, .11), (.022, .095), (.034, .108), (.046, .093), (.058, .106), (.070, .091), (.082, .100), (.094, .100))]; loft(q, rows, lambda i, k: 'red' if i in (0, 7) else 'hypd', closed=True); q.add(rows[-1], [tuple(range(20))], 'red'); tube(q, smooth([(.09, 0, .03), (.20, .04, .02), (.26, .16, .02), (.14, .24, .02), (-.02, .20, .02)], 6), .013, 'black', 9); put(o, q, at(.70, .24, .185, .4))
    rbox(o, (.72, -.24, .315), (.22, .32, .26), 'red', .035, seg=6); lathe(o, [(0, .026), (.03, .026), (.032, 0)], 'black', (.66, -.32, .445), (0, 0, 1), 14); tube(o, smooth([(.76, -.33, .44), (.76, -.31, .49), (.76, -.18, .49), (.76, -.15, .44)], 4), .010, 'red', 8); tube(o, [(.60, -.24, .18), (.605, -.24, .448), (.835, -.24, .448), (.84, -.24, .18)], .009, 'seam', 4)
    coil(o, (1.30, .0, .490), .120, .0085, 'ropeb', 6); lathe(o, [(0, .028), (.006, .028), (.010, .013), (.085, .013), (.090, .026), (.100, .026), (.102, 0)], 'steel', (1.55, 0, .495), (0, 0, 1), 16)
    put(o, outboard(.75, 'ADRIA', '60', 'cowlg', 'decalk'), at(XA - .040, 0, .585, 0, math.radians(58)))
    for x in (-1.2, .35): fender(o, x, -(1.045 if x < 0 else 1.035), .34, -1, 'canvas' if False else 'navy', .42, .080, (x, -.80, .565))
    return o, None

BOATS = {'topetta': wood, 'console': console, 'rib': rib}
def line(o, a, b, sag, r=.0095, m='rope'):
    """a mooring line, slack, from [a] on the boat to [b] on the pier"""
    a, b = Vector(a), Vector(b); rope(o, [a.lerp(b, t) - Vector((0, 0, sag * 4 * t * (1 - t))) for t in lin(0, 1, 7)], r, m, 5)
def turns(o, c, r, m='rope', k=3, rr=.0095, ax=(0, 0, 1)): [tube(o, circle(Vector(c) + Vector(ax) * (rr * 1.9 * j), r, 16, ax), rr, m, 7, closed=True) for j in range(k)]
def ring(o, c, n=(0, 1, 0)): lathe(o, [(0, .035), (.010, .035), (.012, .010), (.03, .010)], 'galv', c, n, 14); tube(o, circle(Vector(c) + Vector(n) * .035 + Vector((0, 0, -.045)), .045, 18, n), .0075, 'galv', 8, closed=True)

names = [a for a in sys.argv[2:] if a in BOATS] or list(BOATS); D = {}
for n in names:
    o, _ = BOATS[n]()
    # the lines, to the pier each one lies at (see core/FuelBoats for the places): port for the topetta, starboard for the other two
    if n == 'topetta':
        line(o, (-2.18, .67, .49), (-2.02, 1.16, 1.16), .02); turns(o, (-2.18, .660, .492), .032); line(o, (1.72, .20, .70), (2.05, .93, .88), .06); turns(o, (1.72, .20, .665), .036); ring(o, (2.05, .955, .90), (0, -1, 0)); line(o, (-1.95, .69, .47), (.10, .95, .88), .05); ring(o, (.12, .955, .90), (0, -1, 0))
    if n == 'console':
        for x, bx in ((-2.35, -2.75), (2.30, 1.95), (.25, -.9)): line(o, (x, -(.99 if x < 1 else .43), .72 if x < 1 else .93), (bx, -1.42, .50), .05, m='ropew'); turns(o, (x, -(.99 if x < 1 else .43), .715 if x < 1 else .925), .036, 'ropew', 2); cleat(o, bx, -1.43, .452, 0, 1.3, 'galv'); turns(o, (bx, -1.43, .485), .040, 'ropew', 3)
    if n == 'rib':
        line(o, (1.55, 0, .55), (1.25, -1.30, .50), .06, .0085, 'ropeb'); turns(o, (1.55, 0, .54), .024, 'ropeb', 3, .0085); line(o, (-1.86, -.60, .64), (-2.10, -1.28, .50), .05, .0085, 'ropeb'); turns(o, (-1.862, -.60, .625), .030, 'ropeb', 3, .0085)
        for bx in (1.25, -2.10): cleat(o, bx, -1.30, .452, 0, 1.3, 'galv'); turns(o, (bx, -1.30, .485), .040, 'ropeb', 3, .0085)
    if n == 'topetta': o.v = [(x, y, z + .05) for x, y, z in o.v]          # light, she floats high
    D[n] = o.build(.0, 34); print(n, sum(len(p.vertices) - 2 for p in D[n].data.polygons), 'triangles', [round(v, 2) for v in D[n].dimensions], flush=True)

if 'render' in sys.argv:
    studio((1100, 700), int(os.environ.get('SPP', 28))); g = plane(0, (.025, .075, .070), .10)
    for n, o in D.items():
        for q in D.values(): q.hide_render = q is not o
        s = 1 if n == 'topetta' else -1
        shot(f'{OUT}/{n}_1.png', (5.6, 4.6 * -s, 3.0), (.1, 0, .35), 52); shot(f'{OUT}/{n}_2.png', (-5.8, 4.2 * -s, 3.2), (-.25, 0, .35), 52); shot(f'{OUT}/{n}_3.png', (-.4, 2.6 * -s, 3.6), (-.1, 0, .25), 32); shot(f'{OUT}/{n}_4.png', (-3.9, 1.5 * s, 1.35), (-2.2, 0, .55), 34)
# ------------------------------------------------------------------ into the game
def lighter(o, tag, goal, angle, least):
    """a lighter copy for further off. The long skins (planks, hull, tubes, decks) lose only points on what is nearly flat, and never across a
    stripe or the edge of a colour; the things aboard are thinned out, the smallest left out. (Thinning all of it alike tore the hulls to pieces.)"""
    LOOSE = {'rope', 'ropeb', 'ropew', 'net', 'steel', 'alu', 'black', 'cork', 'decalk', 'decalr', 'galv', 'canvas', 'varn'}
    me = o.data; n = len(me.vertices); up = list(range(n))
    def root(a):
        while up[a] != a: up[a] = up[up[a]]; a = up[a]
        return a
    for e in me.edges: a, b = root(e.vertices[0]), root(e.vertices[1]); up[a] = b
    co = np.zeros(n * 3, 'f4'); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3); r = np.array([root(a) for a in range(n)]); part = {}
    for k in np.unique(r): q = co[r == k]; d = q.max(0) - q.min(0); part[k] = [float(np.linalg.norm(d)), float(d.max()), set()]
    for f in me.polygons: part[r[f.vertices[0]]][2].add(me.materials[f.material_index].name)
    skin = {k for k, (g, l, m) in part.items() if l > 1.05 and not m <= LOOSE}; gone = {k for k, (g, l, m) in part.items() if k not in skin and (g < least or least > .2 and m <= {'decalk', 'decalr', 'cork'})}
    out = []
    for name, keep in (('skin', lambda k: k in skin), ('kit', lambda k: k not in skin and k not in gone)):
        c = o.copy(); c.data = me.copy(); S.collection.objects.link(c); bm = bmesh.new(); bm.from_mesh(c.data); bm.verts.ensure_lookup_table(); bmesh.ops.delete(bm, geom=[v for v in bm.verts if not keep(r[v.index])], context='VERTS'); bm.to_mesh(c.data); bm.free(); tris = sum(len(p.vertices) - 2 for p in c.data.polygons)
        if name == 'skin': d = c.modifiers.new('d', 'DECIMATE'); d.decimate_type = 'DISSOLVE'; d.angle_limit = math.radians(angle); d.delimit = {'MATERIAL', 'UV'}
        else: d = c.modifiers.new('d', 'DECIMATE'); d.ratio = min(1, max(.05, (goal - used) / max(1, tris))); d.use_collapse_triangulate = True
        m2 = bpy.data.meshes.new_from_object(c.evaluated_get(bpy.context.evaluated_depsgraph_get())); used = sum(len(p.vertices) - 2 for p in m2.polygons); bpy.data.objects.remove(c); q = bpy.data.objects.new(name, m2); S.collection.objects.link(q); out.append(q); print('  ', tag, name, tris, '->', used)
    bpy.ops.object.select_all(action='DESELECT'); [q.select_set(True) for q in out]; bpy.context.view_layer.objects.active = out[0]; bpy.ops.object.join(); q = out[0]; q.name = tag; return q
if 'export' in sys.argv:
    PX = 2048; ob = list(D.values()); unwrap(ob, METAL, .0008); ao = bake(ob, 'AO', PX, 110); emissive(); atlas(f'{OUT}/moored.webp', bake(ob, 'EMIT', PX), ao, PX)
    for o in ob:
        nm = o.name
        for lod, a in enumerate((None, (17000, 3.0, .055), (5200, 4.5, .30))):
            q = o if a is None else lighter(o, f'far{lod}', *a); q.name = f'{nm}_x'; export(q, OUT, METAL, (1,), None); os.replace(f'{OUT}/{q.name}_0.mesh', f'{OUT}/{nm}_{lod}.mesh')
            if q is not o: bpy.data.objects.remove(q)
            else: o.name = nm
