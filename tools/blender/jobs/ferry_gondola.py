#!/usr/bin/env python3
"""The gondola da parada of the ferry job, modelled by hand from the published measures of the real boat and what photographs
of the Santa Sofia ferry show (docs/jobs-sources.md): 11 m, flat-bottomed, both ends high out of the water, the port side wider than the
starboard one so that a single oar to starboard drives it straight; ferro at the bow, risso at the stern, a carved walnut
forcola and a 4.2 m oar. Metres, x to the bow, y to port, z up from the water.
Parts: hull_0..3, oar_a..c, forcola_a..c (what the oar ladder fits) and the kits of the other two ladders.
usage: python3 ferry_gondola.py OUTDIR WOOD.png [render] [export]"""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ferry_common as F; from ferry_common import *
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True); F.start(sys.argv[2])
XB, XS = 5.32, -5.38                                   # the stem and the stern post at the sheer
WELL0, WELL1 = -2.72, 2.95                              # the open part, between the two decks
PIVOT = (-3.22, -.735, 1.215)                           # the forcola's mouth, where the oar turns (core/FerryRower.PIVOT)
def kz(x):       # the bottom's line: flat amidships, sweeping up to both ends
    t = max(0, abs(x) - 1.6) / 3.6; return -.17 + (.93 if x > 0 else 1.16) * t ** 2.25
def sz(x):       # the sheer
    t = max(0, abs(x) - .8) / 4.4; return .50 + (.70 if x > 0 else .92) * t ** 2.35
def taper(x, p): e = (x / XB) if x > 0 else (x / XS); return max(0, 1 - abs(e) ** p)
def off(x): return .115 * taper(x, 1.8)                 # the port side stands wider: the axis bows to port
def gb(x): return max(.022, .80 * taper(x, 2.25) ** .92)   # half the beam at the sheer
def bb(x): return max(.012, .50 * taper(x * 1.06, 2.0) ** 1.15)    # half the bottom
def side(x, s, k):
    """the skin: s -1 starboard .. +1 port, k 0 at the chine .. 1 at the sheer (a little hollow low, full above)"""
    a, b = bb(x), gb(x); y = off(x) * (.55 + .45 * k) + s * (a + (b - a) * (k ** .82)); return Vector((x, y, kz(x) + .012 + (sz(x) - kz(x) - .012) * k))
def xs(n, x0=XS, x1=XB):
    # closer together towards the ends, where it bends
    return [x0 + (x1 - x0) * (.5 - .5 * math.cos(math.pi * i / n)) * .55 + (x1 - x0) * i / n * .45 for i in range(n + 1)]
LAC = ('s', 'lacquer'); BOT = ('s', 'bottom'); FER = ('s', 'ferro')
def curl(c, w, s):      # an acanthus scroll: a long stem that rolls up
    out = [c + Vector((-w * 1.7, -s * w * .9, 0)), c + Vector((-w * .9, -s * w * .95, .004))]
    for k in range(12): a = -1.45 + k * .52; r = w * (1 - .068 * k); out.append(c + Vector((r * math.cos(a), s * r * math.sin(a) * .85, .004 + .008 * k / 11)))
    return out
def lerp(a, b, t): return a + (b - a) * t

def hull(lod):
    o = Obj(f'hull_{lod}'); n = (76, 40, 20, 12)[lod]; X = xs(n); KS = ((0, .16, .165, .33, .5, .505, .68, .84, .845, 1), (0, .33, .66, 1), (0, .5, 1), (0, 1))[lod]
    for s in (-1, 1):
        # the planks, each standing a few millimetres proud of the one below it
        def pt(x, k):
            p = side(x, s, k)
            if lod == 0: p.y += s * .005 * (1 if k in (.165, .33, .505, .68, .845, 1) else 0) * min(1, gb(x) * 4)
            return p
        o.grid([[pt(x, k) for k in KS] for x in X], lambda i, j: BOT if (kz(X[i]) + (sz(X[i]) - kz(X[i])) * KS[j + 1]) < .06 else LAC)
        # the bottom, and the wale along the top: a thick rounded strake standing out of the side
        o.grid([[Vector((x, off(x) * .55, kz(x) - .012)), side(x, s, 0)] for x in X], BOT)
        if lod < 3:
            sec = ((.0, -.105), (.022, -.092), (.030, -.060), (.022, -.028), (.030, -.012), (.018, .012), (-.030, .016), (-.052, .010), (-.052, -.03)) if lod == 0 else ((.0, -.10), (.028, -.05), (.018, .012), (-.05, .012)) if lod == 1 else ((.012, -.09), (.018, .012), (-.05, .012))
            o.grid([[side(x, s, 1) + Vector((0, s * a * min(1, gb(x) * 5 + .25), b * min(1, .5 + gb(x) * 2))) for a, b in sec] for x in X], LAC)
    # ---- the open part
    IN = [x for x in xs((40, 22, 10, 5)[lod], WELL0, WELL1)]; fl = lambda x: max(.035, kz(x) + .075)
    def fw(x, s): k = max(0, (fl(x) - kz(x)) / (sz(x) - kz(x))); return side(x, s, k).y - s * .045
    blackin = ('w', 13)
    for s in (-1, 1):
        o.grid([[Vector((x, side(x, s, k).y - s * .042, lerp(fl(x), sz(x) + .008, (k - .22) / .78) if k > .22 else fl(x))) for k in (.22, .6, 1.0)] for x in IN], blackin, lambda i, j: wuv(13, (IN[i] - WELL0) / 5.8, .15 + .33 * j))
    if lod < 2:
        # the floor: loose boards over the frames, one lifted a little; the frames up the sides
        nb = 7; g = .008
        for q in range(nb):
            pts = IN if lod else [x for x in IN]; ro = (4, 3, 4, 5, 4, 3, 4)[q]; u0 = R.random() * .1 - .0; dz = R.uniform(0, .005)
            for a, b in ((0, len(pts) // 2), (len(pts) // 2, len(pts) - 1)):
                P = pts[a:b + 1]; u0 = R.random() * .28
                def yy(x, e): l = fw(x, -1); r = fw(x, 1); return lerp(l, r, (q + e) / nb) + (g if e == 0 else -g)
                top = [[Vector((x, yy(x, 0), fl(x) + .004)), Vector((x, yy(x, 0), fl(x) + .020 + dz)), Vector((x, yy(x, 1), fl(x) + .020 + dz)), Vector((x, yy(x, 1), fl(x) + .004))] for x in P]
                if a: top = [[p + Vector((.006, 0, 0)) for p in r] for r in top[:1]] + top[1:]
                o.grid(top, ('w', ro), lambda i, j: wuv(ro, u0 + (P[i] - P[0]) / LEN, (.03, .06, .94, .97)[j])); o.face([top[0][k] for k in (0, 1, 2, 3)], [wuv(ro, u0, .5)] * 4, ('w', ro)); o.face([top[-1][k] for k in (3, 2, 1, 0)], [wuv(ro, u0, .5)] * 4, ('w', ro))
        for i in range(13 if lod == 0 else 7):
            x = WELL0 + .22 + i * (.44 if lod == 0 else .88)
            if x > WELL1 - .1: break
            for s in (-1, 1):
                for a, b in ((.22, .5), (.5, .76), (.76, .985)):
                    pa, pb = [Vector((x, side(x, s, k).y - s * .058, lerp(fl(x), sz(x), (k - .22) / .78))) for k in (a, b)]; board(o, pa, pb, .038, .034, 13, (0, -s, 0), .004, lod)
    else: o.grid([[Vector((x, fw(x, -1), fl(x) + .02)), Vector((x, fw(x, 1), fl(x) + .02))] for x in IN], ('w', 4), lambda i, j: wuv(4, (IN[i] - WELL0) / 5.8, j))
    # ---- the decks: cambered, a raised seam down the middle, moulding along the edge, a carved head where they end
    def deck(x0, x1, end):
        n = (26, 14, 7, 4)[lod]; D = [lerp(x0, x1, (i / n)) for i in range(n + 1)]; J = (-1, -.8, -.5, -.05, 0, .05, .5, .8, 1) if lod == 0 else (-1, 0, 1)
        def p(x, j): b = max(.0, gb(x) - .03); c = .055 * min(1, b * 2.2) * (1 - j * j) + (.012 if j == 0 else 0); return Vector((x, off(x) + j * b, sz(x) + .010 + c))
        o.grid([[p(x, j) for j in J] for x in D], LAC)
        x = D[0]; sg = -end; q = lambda k, s_: side(x, s_, k) - Vector((0, s_ * .035, 0))                # the bulkhead under the deck's head, to the shape of the hull
        ks = (.12, .4, .7, 1.0); pts = [q(k, -1) for k in ks] + [p(x, 0)] + [q(k, 1) for k in ks[::-1]]; o.face(pts, [wuv(13, .2 + v.y / LEN, .5 - v.z * .6) for v in pts], blackin)
        if lod < 2:
            m = 12 if lod == 0 else 6; tube(o, [p(x, -1 + 2 * k / m) + Vector((sg * .012, 0, .004)) for k in range(m + 1)], .020, LAC, 8)
        if lod == 0:
            for s in (-1, 1): tube(o, [p(x, s * .86) + Vector((0, 0, .006)) for x in D[:-2]], .009, LAC, 6)
        return p
    pd = deck(WELL1, XB - .05, 1); ad = deck(WELL0, XS + .05, -1)
    # the fore deck's carving: two scrolls of leaves either side of a shell
    if lod == 0:
        for s in (-1, 1):
            for q in range(6):
                x = 3.16 + q * .155; c = pd(x, s * .42) + Vector((0, 0, .004)); w = .075 * (1 - q * .08)
                tube(o, curl(c, w, s), lambda t: .004 + .012 * math.sin(math.pi * min(1, t * 1.1 + .05)) , LAC, 6)
        for q in range(7): a = (q - 3) * .36; c = pd(3.05, 0); tube(o, [c + Vector((.02, 0, .004)), c + Vector((.02 + .13 * math.cos(a), .10 * math.sin(a), .010))], lambda t: .008 + .009 * t, LAC, 7)
    # ---- where the rower stands: a flat platform of worn boards let into the poppa, and the wedge for the back foot
    if lod < 3:
        zt = PLAT
        for q in range(5 if lod < 2 else 1):
            w = .118 if lod < 2 else .59; y = off(-3.6) + (q - 2) * .122 if lod < 2 else off(-3.6); board(o, (-4.12, y, zt - .013), (-3.02, y, zt - .013), w, .026, (4, 0, 3, 2, 4)[q], ch=.005, lod=lod)
        for x in (-3.98, -3.55, -3.12): board(o, (x, off(x) - .30, zt - .055), (x, off(x) + .30, zt - .055), .05, .06, 13, lod=lod)
        for s in (-1, 1): board(o, (-4.12, off(-3.6) + s * .315, zt - .05), (-3.02, off(-3.6) + s * .315, zt - .05), .022, .12, 13, lod=lod)
        if lod < 2: board(o, (-3.95, off(-3.9) - .02, zt + .02), (-3.95, off(-3.9) + .26, zt + .02), .11, .045, 4, (-.45, 0, 1), lod=lod)
    # the blocks the two forcole are stepped in: stern to starboard, bow to port
    for (x, s) in ((PIVOT[0], -1), (2.15, 1)):
        if lod < 3: c = side(x, s, 1); board(o, (x - .19, c.y - s * .035, c.z - .012), (x + .19, c.y - s * .035, c.z - .012), .115, .10, 13 if lod else 15, lod=lod)
    # two thwarts, low, to brace the sides
    for x in (WELL0 + .20, WELL1 - .22):
        if lod < 3: board(o, (x, fw(x, -1), .30), (x, fw(x, 1), .30), .20, .032, 15, lod=lod)
    # iron rings on both decks for the lines
    if lod < 2:
        for x, dk in ((4.0, pd), (-4.5, ad)): c = dk(x, 0) + Vector((0, 0, .02)); tube(o, [c + Vector((.035 * math.cos(t), 0, .035 + .035 * math.sin(t))) for t in [tau * k / 12 for k in range(13)]], .006, ('c', 'iron'), 6)
    # ---- the ferro: one plate standing on the stem, six teeth forward for the sestieri, one back, the rounded head; its strap
    # runs down the stem under the bow
    def stem(k): return Vector((XB + .012, off(XB), lerp(kz(XB), sz(XB), k)))
    zt = sz(XB); t = .010; arc = lambda cx, cz, r, a0, a1, n: [(cx + r * math.cos(math.radians(lerp(a0, a1, i / n))), cz + r * math.sin(math.radians(lerp(a0, a1, i / n)))) for i in range(n + 1)]
    f = [(-.030, -.60), (.016, -.60), (.020, -.40), (.030, -.30)]
    if lod < 3:
        for q in range(6): z = -.26 + q * .072; f += [(.036, z), (.150 - .004 * abs(q - 2), z + .004), (.158 - .004 * abs(q - 2), z + .020), (.150 - .004 * abs(q - 2), z + .036), (.036, z + .040)]
    f += [(.040, .19), (.060, .235), (.115, .262)] + arc(.075, .385, .128, -65, 112, 9 if lod == 0 else 5) + [(-.030, .478), (-.052, .40), (-.050, .30), (-.044, .20)]
    if lod < 3: f += [(-.048, .125), (-.150, .120), (-.158, .100), (-.150, .080), (-.044, .076)]
    f += [(-.040, -.05)]
    plate(o, f, -t, t, FER, (XB, off(XB), zt))
    # the strap down the stem and a hand's breadth along the bottom
    if lod < 3: tube(o, [(x + .010, off(x) * .55 if x < XB - .1 else off(XB), kz(x) - .016) for x in (XB - .02, XB - .18, XB - .42, XB - .75, XB - 1.1)], .017, FER, 6, flat=lambda t: (.45, 1.3))
    # ---- the risso: the stern post's iron, curling over at the top
    zs = sz(XS); c = [(XS - .012, off(XS), kz(XS) - .02), (XS - .020, off(XS), lerp(kz(XS), zs, .5)), (XS - .030, off(XS), zs + .02)]
    cu = [(XS - .030 + .02 - .072 * math.cos(a) * (1 - .10 * a), off(XS), zs + .10 + .072 * math.sin(a) * (1 - .10 * a) + .012 * a) for a in [k * .42 for k in range(-1, (15 if lod == 0 else 9))]] if lod < 3 else []
    tube(o, c + cu, lambda t: .020 * (1 - .45 * t), FER, 8 if lod == 0 else 5, flat=lambda t: (1, .7))
    if lod == 0: lathe(o, [(-.016, 0), (-.010, .013), (0, .017), (.010, .013), (.016, 0)], FER, cu[-1], (0, 1, 0), 12)
    return o
PLAT = .815        # the platform's top (core/FerryRower.PLAT)

# ---- the oar along +x: origin at the grip end of the loom (the giron), blade at the far end
OARL = 4.2
def oar(kind, lod=0):
    o = Obj(f'oar_{"abcd"[kind]}' + ('' if lod == 0 else '_far')); row = (2, 15, 11, 11)[kind]; seg = 14 if lod == 0 else 6; n = 34 if lod == 0 else 8
    def rad(t):
        x = t * OARL
        if x < .06: return .016 + .006 * (x / .06)
        if x < 1.5: return .0215 + .0065 * (x / 1.5)
        return .028 - .006 * (x - 1.5) / 2.7
    def sq(t):       # round at the hands, square-ish where it bears on the forcola, then beaten flat into the blade
        x = t * OARL; k = min(1, max(0, (x - 2.35) / .75)); k = k * k * (3 - 2 * k); return (1 - .66 * k, 1 + (2.55 + (.35 if x > 3.6 else 0)) * k)
    end = OARL - .02; X = [end * (i / n) for i in range(n + 1)]; tube(o, [(x, 0, 0) for x in X[:-1]] + [(end, 0, 0), (OARL, 0, 0)], lambda t: rad(t) * (.72 if t > .999 else 1), None, seg, row, flat=sq)
    if lod == 0:
        # the leather where it turns in the forcola
        lathe(o, [(-.19, .0285), (-.185, .0315), (.185, .0315), (.19, .0285)], ('w', 13) if False else ('c', 'iron') if kind == 2 else ('c', 'blackm'), (1.22, 0, 0), (1, 0, 0), 16)
        if kind == 3:       # the balanced one: a brass weight let into the grip's end, two brass bands
            lathe(o, [(-.012, 0), (-.012, .014), (-.006, .020), (.050, .0235), (.054, .0215)], ('c', 'brass'), (0, 0, 0), (1, 0, 0), 16)
            for x in (.92, 3.05): r0 = rad(x / OARL); fx = sq(x / OARL); o.grid([[(x + dx, math.cos(tau * k / 18) * r0 * fx[1] * m_, math.sin(tau * k / 18) * r0 * fx[0] * m_) for k in range(18)] for dx, m_ in ((-.012, 1.0), (-.010, 1.07), (.010, 1.07), (.012, 1.0))], ('c', 'brass'), None, True)
        if kind == 2:       # the racing oar: painted bands on the blade
            for x, c in ((3.42, 'red'), (3.50, 'white'), (3.58, 'red')): o.grid([[(xx, math.cos(tau * k / 20) * rad(xx / OARL) * sq(xx / OARL)[1] * 1.03, math.sin(tau * k / 20) * rad(xx / OARL) * sq(xx / OARL)[0] * 1.06) for k in range(20)] for xx in (x, x + .062)], ('c', c), None, True)
    return o
# ---- the stern forcola, carved out of one walnut block: the leg stepped in the gunwale, the elbow (sanca) pushed out, the
# mouth (morso) between its two noses, the ear above it. Origin at the mouth, x forward, y to port
def forcola(kind, lod=0):
    o = Obj(f'forcola_{"abc"[kind]}' + ('' if lod == 0 else '_far')); row = (15, 10, 10)[kind]
    # sections up the carving: centre x, centre y, z, half length along x, half thickness along y, twist, exponent (squarer low)
    K = [(-.02, .018, -.62, .070, .030, 0, .55), (-.02, .018, -.50, .072, .031, 0, .55), (-.022, .016, -.455, .080, .036, 0, .6), (-.030, .008, -.40, .074, .034, .05, .75), (-.052, -.006, -.31, .058, .031, .12, .85), (-.075, -.020, -.215, .050, .030, .22, .9),
         (-.070, -.024, -.145, .055, .031, .28, .9), (-.040, -.016, -.080, .066, .031, .22, .9), (-.008, -.006, -.038, .066, .028, .12, .85), (-.004, 0, -.024, .062, .025, .06, .8)]
    seg = 18 if lod == 0 else 8; KK = []
    m = (4 if kind else 3) if lod == 0 else 1
    for a, b in zip(K, K[1:]):
        for q in range(m): t = q / m; t2 = t * t * (3 - 2 * t); KK.append([lerp(p, r, t2 if i in (0, 1, 3, 4) else t) for i, (p, r) in enumerate(zip(a, b))])
    KK.append(list(K[-1])); sq = lambda c, e: math.copysign(abs(c) ** e, c)
    def ring(k): x, y, z, a, b, tw, e = k; return [Vector((x + a * sq(math.cos(t), e) * math.cos(tw) - b * sq(math.sin(t), e) * math.sin(tw), y + a * sq(math.cos(t), e) * math.sin(tw) + b * sq(math.sin(t), e) * math.cos(tw), z)) for t in [tau * j / seg for j in range(seg)]]
    rows = [ring(k) for k in KK]; o.grid(rows, ('w', row), lambda i, j: wuv(row, .2 + (KK[i][2] + .62) / LEN * 1.6, .32 + .30 * abs((j / seg * 2) % 2 - 1)), True)
    # the head: a hooked plate in the x-z plane, thick below, its mouth open aft-up; lower nose behind, upper nose over it
    head = [(-.066, -.030), (-.074, .004), (-.060, .026), (-.044, .022), (-.030, .000), (-.012, -.012), (.010, -.010), (.026, .006), (.030, .030), (.018, .050), (.002, .062), (.000, .078), (.018, .092), (.046, .092), (.072, .070), (.082, .034), (.076, -.004), (.058, -.034)]
    if lod: head = head[::2]
    for y0, y1, k in ((-.024, .024, 1.0),):
        n = len(head); c = Vector((.01, 0, .02)); lay = [(-.026, .90), (-.018, 1), (.018, 1), (.026, .90)] if lod == 0 else [(-.024, 1), (.024, 1)]
        r = [[Vector((c.x + (x - c.x) * s, y, c.z + (z - c.z) * s)) for x, z in head] for y, s in lay]; uv = lambda p: wuv(row, .62 + p.z / LEN * 1.6, .47 + p.x * 1.5)
        for a, b in zip(r, r[1:]):
            for i in range(n): j = (i + 1) % n; q = [a[i], a[j], b[j], b[i]]; o.face(q, [uv(p) for p in q], ('w', row))
        o.face(r[0], [uv(p) for p in r[0]], ('w', row)); o.face(r[-1][::-1], [uv(p) for p in r[-1][::-1]], ('w', row))
    if kind == 2 and lod == 0:       # the master's: a brass collar at the step and a carved line down the leg
        lathe(o, [(-.012, .070), (-.010, .086), (.010, .086), (.012, .070)], ('c', 'brass'), (-.022, .016, -.47), (0, 0, 1), 20)
    return o

# ---- what the two other ladders add
def kit_cushions():          # comfort 1: cushions on the two thwarts, corded
    o = Obj('kit_cushions')
    for x in (WELL0 + .20, WELL1 - .22):
        for y in (-.27, .27):
            c = Vector((x, off(x) + y, .365)); n = 9; hx, hy, hz = .115, .235, .042
            def p(i, j, s): a = -1 + 2 * i / n; b = -1 + 2 * j / n; q = (1 - a ** 6) * (1 - b ** 6); return c + Vector((hx * a, hy * b, s * hz * (.25 + .75 * max(0, q) ** .5) - (.012 if abs(a) < .12 and abs(b) < .08 and s > 0 else 0)))
            for s in (-1, 1): o.grid([[p(i, j, s) for j in range(n + 1)] for i in range(n + 1)], ('c', 'velvet'))
            e = [c + Vector((hx * a, hy * b, 0)) for a, b in [(-1, -1), (-1, 1), (1, 1), (1, -1), (-1, -1)]]; tube(o, e, .009, ('c', 'gold'), 6)
    return o
def kit_brass():             # comfort 4: the sea horses, the rails along the well, studs
    o = Obj('kit_brass'); B = ('c', 'brass')
    for s in (-1, 1):
        for x0, x1 in ((WELL0 + .7, WELL1 - .7),):
            P = [side(x, s, 1) + Vector((0, -s * .02, .055)) for x in [lerp(x0, x1, i / 14) for i in range(15)]]; 
        for x in (-2.62, 2.75):
            b = side(x, s, 1) + Vector((0, -s * .015, .012)); lathe(o, [(0, .034), (.010, .034), (.016, .022), (.030, .020), (.036, .012)], B, b, (0, 0, 1), 16)
            # a sea horse: curled tail, belly, arched neck, nose forward
            h = [(.035, .040), (.055, .055), (.060, .085), (.035, .100), (.012, .115), (.004, .150), (.020, .185), (.030, .215), (.018, .245), (.0, .262)]; tube(o, [b + Vector((-x1, 0, z)) for x1, z in h], lambda t: .009 + .012 * math.sin(math.pi * min(1, t * 1.05)) , B, 10); tube(o, [b + Vector((0, 0, .262)), b + Vector((.028, 0, .262)), b + Vector((.062, 0, .243))], lambda t: .013 - .006 * t, B, 8)
            tube(o, [b + Vector((-.02, 0, .13 + .02 * k)) + Vector((-.03 * (k % 2), 0, 0)) for k in range(7)], .004, B, 5)
    for x in [lerp(WELL1 + .12, 4.6, i / 13) for i in range(14)]:
        for s in (-1, 1): lathe(o, [(0, .010), (.004, .009), (.008, 0)], B, (x, off(x) + s * (gb(x) - .03) * .93, sz(x) + .022), (0, 0, 1), 8)
    return o
def kit_gilt():              # comfort 5: the new gondola: gilded carving on both decks, a carpet, flowers on the bow
    o = Obj('kit_gilt'); G = ('c', 'gold')
    dk = lambda x, j: Vector((x, off(x) + j * (gb(x) - .03), sz(x) + .010 + .055 * min(1, (gb(x) - .03) * 2.2) * (1 - j * j)))
    for x0, sg, m in ((3.16, 1, 6), (-4.28, -1, 3)):
        for s in (-1, 1):
            for q in range(m):
                x = x0 + sg * q * .155; c = dk(x, s * .42) + Vector((0, 0, .010)); w = .075 * (1 - q * .08); tube(o, curl(c, w, s * 1), lambda t: .005 + .013 * math.sin(math.pi * min(1, t * 1.1 + .05)), G, 7)
            X = [lerp(WELL1 + .03, 4.75, i / 16) for i in range(17)] if sg > 0 else [lerp(-4.2, -4.95, i / 6) for i in range(7)]; tube(o, [dk(x, s * .86) + Vector((0, 0, .010)) for x in X], .0105, G, 6)
    fl = lambda x: max(.035, kz(x) + .075) + .027; X = [lerp(-1.9, 2.1, i / 16) for i in range(17)]
    o.grid([[Vector((x, off(x) + y, fl(x) + (.004 if abs(y) < .30 else 0))) for y in (-.32, -.26, .26, .32)] for x in X], lambda i, j: ('c', 'velvet') if j == 1 else ('c', 'gold'))
    v = dk(4.35, 0) + Vector((0, 0, .008)); lathe(o, [(0, .035), (.004, .040), (.055, .048), (.075, .040), (.09, .044)], ('c', 'brass'), v, (0, 0, 1), 18)
    for k in range(26):
        a = k * 2.4; r = .018 + .015 * (k ** .5); c = v + Vector((r * math.cos(a), r * math.sin(a), .125 + .05 * (1 - r / .1) + .01 * (k % 3))); tube(o, [v + Vector((0, 0, .07)), c], .0028, ('c', 'leaf'), 4)
        lathe(o, [(-.012, 0), (-.008, .012), (0, .019), (.008, .016), (.013, .008), (.010, 0)], ('c', 'red' if k % 3 else 'white'), c, (math.cos(a) * .5, math.sin(a) * .5, 1), 9)
    return o
def kit_fenders():           # hull 1: three rope fenders a side
    o = Obj('kit_fenders')
    for s in (-1, 1):
        for x in (-1.9, .1, 2.05):
            c = side(x, s, .52) + Vector((0, s * .062, 0)); e = side(x, s, 1) + Vector((0, s * .012, .02)); tube(o, [e + Vector((0, -s * .05, .0)), e, c + Vector((0, 0, .16))], .008, ('c', 'rope'), 6)
            lathe(o, [(-.150, 0), (-.145, .030), (-.12, .044), (.12, .044), (.145, .030), (.150, .012)], ('c', 'rope'), c, (0, 0, 1), 12)
            for t0 in (0, math.pi): tube(o, [c + Vector((.049 * math.cos(t0 + a), .049 * math.sin(t0 + a), -.13 + .26 * a / (tau * 2.6))) for a in [tau * 2.6 * k / 34 for k in range(35)]], .010, ('c', 'ropew'), 5)
    return o
def kit_oak():               # hull 3: an oak rubbing strake with bronze screws
    o = Obj('kit_oak')
    for s in (-1, 1):
        X = [lerp(-3.6, 3.7, i / 34) for i in range(35)]
        for i in range(34):
            a, b = [side(x, s, .70) + Vector((0, s * .020, 0)) for x in X[i:i + 2]]
            n = Vector((0, s, .12)).normalized(); u0 = (i % 17) * (X[1] - X[0]) / LEN; hw, ht = .034, .017
            q = [[p + Vector((0, 0, z)) + n * t for z, t in ((-hw, -ht), (-hw * .8, ht), (hw * .8, ht), (hw, -ht))] for p in (a, b)]
            for j in range(3): o.face([q[0][j], q[1][j], q[1][j + 1], q[0][j + 1]], [wuv(15, u0, .1 + .28 * j), wuv(15, u0 + .054, .1 + .28 * j), wuv(15, u0 + .054, .38 + .28 * j), wuv(15, u0, .38 + .28 * j)], ('w', 15))
            if i % 4 == 2: lathe(o, [(0, .010), (.004, .009), (.006, 0)], ('c', 'brass'), a + n * ht, n, 8)
    return o
def kit_elm():               # hull 4: the wale's cap in oiled elm, scarfed
    o = Obj('kit_elm')
    for s in (-1, 1):
        X = [lerp(WELL0, WELL1, i / 26) for i in range(27)]; sec = ((.034, -.004), (.030, .024), (-.054, .026), (-.060, .000)); o.grid([[side(x, s, 1) + Vector((0, s * a, b)) for a, b in sec] for x in X], ('w', 11), lambda i, j: wuv(11, abs(((X[i] - WELL0) / LEN * 1) % 2 - 1) if False else (i % 14) / 14 * .55 + (.4 if i > 13 else 0), .08 + .28 * j))
    return o

PARTS = [hull(0), oar(0), oar(1), oar(2), oar(3), forcola(0), forcola(1), forcola(2), kit_cushions(), kit_brass(), kit_gilt(), kit_fenders(), kit_oak(), kit_elm()]
FAR = [hull(1), hull(2), hull(3), oar(1, 1), forcola(1, 1)]
D = {}
for o in PARTS + FAR: q = build(o); D[o.name] = q; q.data.calc_loop_triangles(); print(o.name, len(q.data.loop_triangles), 'triangles', [round(v, 2) for v in q.dimensions])
if 'export' in sys.argv:
    for n, q in D.items(): export(q, f'{OUT}/{n}.mesh')
if 'render' in sys.argv:
    studio()
    for q in D.values(): q.hide_render = True
    D['hull_0'].hide_render = False
    pv = Vector(PIVOT); d = Vector((-.62, -.60, -.50)).normalized()
    def put(oa, fo):
        for k in 'abcd': D['oar_' + k].hide_render = k != oa
        for k in 'abc': D['forcola_' + k].hide_render = k != fo
        D['forcola_' + fo].location = pv; q = D['oar_' + oa]; q.location = pv - d * 1.22 + Vector((0, 0, .03)); q.rotation_mode = 'QUATERNION'; q.rotation_quaternion = d.to_track_quat('X', 'Z')
    put('a', 'a'); w = sys.argv[sys.argv.index('render') + 1:]; w = [x for x in w if x != 'export']; go = lambda n: not w or n in w
    if go('side'): shot(f'{OUT}/v_side.png', (1.0, -14, 2.2), (0, 0, .55), 42)
    if go('q'): shot(f'{OUT}/v_q.png', (8.5, -6.5, 3.4), (.6, 0, .4), 40)
    if go('top'): shot(f'{OUT}/v_top.png', (0, -.01, 14), (0, 0, 0), 44)
    if go('bow'): shot(f'{OUT}/v_bow.png', (7.4, -2.2, 1.9), (4.9, 0, 1.15), 55)
    if go('stern'): shot(f'{OUT}/v_stern.png', (-6.2, -3.9, 2.9), (-3.5, 0, .95), 42)
    if go('in'): shot(f'{OUT}/v_in.png', (-3.6, .1, 2.45), (1.6, .05, .1), 26)
    put('c', 'c')
    if go('forc'): shot(f'{OUT}/v_forc.png', (-2.55, -1.85, 1.65), (-3.24, -.72, 1.0), 60)
    for k in ('kit_cushions', 'kit_brass', 'kit_gilt', 'kit_fenders', 'kit_oak', 'kit_elm'): D[k].hide_render = False
    if go('full'): shot(f'{OUT}/v_full.png', (7.4, -5.4, 3.6), (1.2, 0, .4), 42)
    if go('kit'): shot(f'{OUT}/v_kit.png', (4.4, -2.9, 2.1), (3.0, 0, .55), 42)
