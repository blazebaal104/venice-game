#!/usr/bin/env python3
"""What the mototopo carries, and the depot's gear: each a real thing at its real size (docs/jobs-sources.md). Origin: the
middle of its foot; x its long side, z up, metres. The same sizes are in assets/jobs/cargo.txt.
usage: cargo_goods.py OUTDIR [render] [export]"""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from cargo_lib import *
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
mat('pine', (.50, .36, .21), .75, grain=.35, gscale=10, stretch=(.25, 6, 6), wear=(.58, .47, .32), wscale=30, spots=((.30, .22, .14), .4), sscale=9)
mat('oldpine', (.33, .26, .18), .85, grain=.40, gscale=10, stretch=(.25, 6, 6), wear=(.45, .38, .28), wscale=30, spots=((.16, .13, .10), .6), sscale=9)
mat('oak', (.27, .15, .07), .6, grain=.35, gscale=12, stretch=(6, 6, .3), spots=((.12, .05, .035), .5), sscale=8); mat('hoop', (.17, .165, .16), .55, .6, grain=.3, spots=((.25, .12, .06), .6), sscale=20)
mat('card', (.44, .30, .17), .85, grain=.10, gscale=18, wear=(.55, .42, .28), wscale=30, spots=((.33, .22, .13), .3), sscale=9); mat('tape', (.55, .40, .22), .3, coat=.4, grain=.05); mat('ink', (.05, .045, .04), .7)
mat('orange', (.85, .30, .02), .45, grain=.12, gscale=120); mat('tomato', (.60, .035, .02), .25, grain=.10, gscale=30, coat=.4); mat('stalk', (.12, .22, .05), .7, grain=.3)
mat('leaf', (.16, .33, .06), .6, grain=.45, gscale=40); mat('leafd', (.075, .16, .055), .65, grain=.5, gscale=50); mat('arti', (.20, .23, .13), .7, grain=.4, gscale=60, spots=((.22, .10, .16), .5), sscale=30)
mat('crate', (.42, .035, .03), .5, grain=.08, wear=(.50, .16, .13), wscale=30, spots=((.25, .03, .03), .3), sscale=12); mat('bottle', (.03, .11, .045), .12, grain=.1, coat=.6); mat('cap', (.70, .56, .10), .3, .6)
mat('jute', (.46, .35, .21), .95, grain=.30, gscale=150, spots=((.35, .26, .15), .4), sscale=8); mat('jprint', (.10, .14, .28), .95, grain=.3, gscale=150)
mat('velvet', (.05, .16, .17), .8, grain=.25, gscale=60, wear=(.12, .27, .27), wscale=20); mat('leg', (.16, .075, .035), .35, grain=.3, coat=.3)
mat('enamel', (.80, .81, .80), .25, grain=.02, coat=.5, spots=((.68, .67, .63), .2)); mat('glass', (.03, .035, .04), .05, coat=.8); mat('drumwall', (.33, .345, .35), .3, .8, grain=.2); mat('plast', (.10, .10, .11), .5, grain=.1); mat('screen', (.02, .05, .06), .1)
mat('blue', (.03, .12, .33), .4, grain=.10, gscale=20, wear=(.33, .30, .27), wscale=25, spots=((.20, .12, .08), .4), sscale=10, streak=((.20, .10, .05), .4))
mat('cement', (.50, .485, .45), .95, grain=.12, gscale=25, spots=((.62, .61, .58), .5), sscale=12); mat('cband', (.55, .13, .04), .8, grain=.08); mat('brick', (.47, .155, .075), .9, grain=.30, gscale=30, spots=((.55, .27, .17), .5), sscale=20)
mat('film', (.55, .66, .72), .15, grain=.10, gscale=6, coat=.7, spots=((.75, .82, .85), .6), sscale=10); mat('label', (.05, .22, .50), .4, grain=.05); mat('pcap', (.06, .25, .60), .4)
mat('timber', (.55, .39, .21), .7, grain=.30, gscale=7, stretch=(.2, 9, 9), spots=((.36, .22, .10), .4), sscale=9); mat('endgrain', (.40, .26, .13), .8, grain=.35, gscale=25)
mat('blanket', (.15, .17, .22), .95, grain=.30, gscale=90, spots=((.23, .24, .27), .5), sscale=8); mat('strap', (.70, .30, .03), .7, grain=.2, gscale=200)
mat('ply', (.52, .39, .24), .6, grain=.28, gscale=6, stretch=(1, 1, .2), spots=((.38, .27, .15), .3), sscale=6); mat('stencil', (.42, .03, .025), .7); mat('foamb', (.05, .05, .055), .9)
mat('terra', (.45, .19, .095), .85, grain=.18, gscale=16, spots=((.58, .42, .32), .5), sscale=14); mat('soil', (.05, .034, .024), .95, grain=.6, gscale=120); mat('bark', (.16, .11, .07), .9, grain=.4, gscale=60); mat('cypress', (.032, .085, .035), .85, grain=.6, gscale=40)
mat('green', (.05, .19, .10), .45, grain=.08, gscale=15, wear=(.35, .33, .30), wscale=25, spots=((.18, .11, .07), .35), sscale=12); mat('rubber', (.03, .03, .032), .9, grain=.4, gscale=60); mat('black', (.03, .03, .033), .5, grain=.2)
mat('paper', (.80, .79, .74), .9, grain=.03, gscale=20); mat('slate', (.035, .05, .045), .85, grain=.25, gscale=9, spots=((.11, .125, .12), .5), sscale=5); mat('chalk', (.72, .72, .68), .95); mat('galv', (.40, .42, .43), .45, .8, grain=.2, spots=((.30, .18, .10), .4), sscale=12)
mat('chain', (.50, .52, .53), .35, 1); mat('inox', (.55, .57, .59), .25, 1); mat('rod', (.66, .68, .70), .2, 1)
METAL = {'chain': (-1.75, .42, .44, .45), 'inox': (-1.80, .52, .54, .56), 'rod': (-1.92, .66, .68, .70), 'glass': (-1.95, .02, .022, .026)}

ALL = []
def done(o, bevel=.003, seg=1): ALL.append(o.build(bevel, seg=seg)); return ALL[-1]
def ball(o, c, r, m, sq=1.0, n=12):
    c = Vector(c); v = [c + Vector((0, 0, r * sq))]; f = []; k = n // 2
    for i in range(1, k): a = math.pi * i / k; v += [c + Vector((r * math.sin(a) * math.cos(tau * j / n), r * math.sin(a) * math.sin(tau * j / n), r * sq * math.cos(a))) for j in range(n)]
    v.append(c - Vector((0, 0, r * sq))); f += [(0, 1 + j, 1 + (j + 1) % n) for j in range(n)]
    for i in range(k - 2): b = 1 + i * n; f += [(b + j, b + n + j, b + n + (j + 1) % n, b + (j + 1) % n) for j in range(n)]
    b = 1 + (k - 2) * n; f += [(b + j, len(v) - 1, b + (j + 1) % n) for j in range(n)]; o.add(v, f, m)
def leafp(o, base, d, up, L, W, m, curl=.3, n=5):
    """a curled leaf: from [base] along [d]"""
    d = Vector(d).normalized(); s = d.cross(Vector(up)).normalized(); u = s.cross(d); rows = []
    for i in range(n + 1): t = i / n; w = W * math.sin(math.pi * (.12 + .80 * t)) * .5; c = Vector(base) + d * L * t + u * (curl * L * t * t); rows.append([c - s * w + u * w * .5, c - s * w * .5, c, c + s * w * .5, c + s * w + u * w * .5] if n > 3 else [c - s * w + u * w * .3, c, c + s * w + u * w * .3])
    loft(o, rows, m)

# ---- the wooden fruit crate: thin slats nailed to corner posts
def slats(o, L=.50, W=.35, H=.26):
    for x in (-1, 1):
        for y in (-1, 1): beam(o, (x * (L / 2 - .030), y * (W / 2 - .022), 0), (x * (L / 2 - .030), y * (W / 2 - .022), H), .028, .028, 'pine', (1, 0, 0))
    for z in (.045, .135, .222):
        for y in (-1, 1): beam(o, (-L / 2, y * (W / 2 - .004), z), (L / 2, y * (W / 2 - .004), z), .007, .070, 'pine')
        for x in (-1, 1): beam(o, (x * (L / 2 - .010), -W / 2 + .010, z), (x * (L / 2 - .010), W / 2 - .010, z), .010, .072, 'pine')
    for k in range(5): y = (k - 2) * .066; beam(o, (-L / 2 + .012, y, .010), (L / 2 - .012, y, .010), .056, .007, 'pine')
    for x in (-1, 1):
        for y in (-1, 1): [lathe(o, [(0, .0032), (.0015, .003), (.002, 0)], 'inox', (x * (L / 2 - .030), y * (W / 2 - .0005), z + d), (0, y, 0), 7) for z in (.045, .222) for d in (-.018, .018)]
def fruit():
    o = Obj('fruit'); slats(o); r = .040
    for lay in range(2):
        for i in range(6 - lay):
            for j in range(4 - lay): x = (i - (5 - lay) / 2) * .078 + R.uniform(-.004, .004); y = (j - (3 - lay) / 2) * .077 + R.uniform(-.004, .004); ball(o, (x, y, .165 + lay * .052), r, 'orange', .93); lathe(o, [(0, .0045), (.0025, .003), (.003, 0)], 'stalk', (x, y, .165 + lay * .052 + r * .915), (R.uniform(-.2, .2), R.uniform(-.2, .2), 1), 6)
    [leafp(o, (R.uniform(-.18, .18), R.uniform(-.11, .11), .245), (R.uniform(-1, 1), R.uniform(-1, 1), .15), (0, 0, 1), .07, .030, 'leafd', .15) for _ in range(5)]
    o.add([(-.23, -.16, .13), (.23, -.16, .13), (.23, .16, .13), (-.23, .16, .13)], [(0, 1, 2, 3)], 'black'); return done(o, .0012)
def veg():
    o = Obj('veg'); slats(o); o.add([(-.23, -.16, .10), (.23, -.16, .10), (.23, .16, .10), (-.23, .16, .10)], [(0, 1, 2, 3)], 'leafd')
    for i in range(3):          # heads of lettuce in one half, artichokes and tomatoes in the other
        for j in range(1):
            c = Vector((-.155 + .085 * i * .95, (-1) ** i * .068, .17))
            for ring, (n, e, L, W) in enumerate(((9, .45, .12, .10), (8, .9, .10, .085), (6, 1.35, .075, .06))):
                for k in range(n): a = tau * (k + .5 * ring) / n; leafp(o, c + Vector((0, 0, -.02)), (math.cos(a) * math.cos(e), math.sin(a) * math.cos(e), math.sin(e)), (0, 0, 1), L, W, 'leaf' if ring else 'leafd', .35)
    for i in range(2):
        for j in range(3):
            c = Vector((.085 + .075 * i, (j - 1) * .092, .195)); ball(o, c, .035, 'arti', 1.05, 10)
            for q in range(4):
                for k in range(8): a = tau * (k + .5 * q) / 8; z = -.022 + .014 * q; rr = .037 * math.cos(q * .33); leafp(o, c + Vector((rr * math.cos(a), rr * math.sin(a), z)), (math.cos(a) * (.45 - .16 * q), math.sin(a) * (.45 - .16 * q), 1), (-math.cos(a), -math.sin(a), 0), .034, .030, 'arti', .12)
    [ball(o, (.21, (j - 1.5) * .073, .205), .032, 'tomato', .85, 10) for j in range(4)]; return done(o, .0012)
def carton():
    o = Obj('carton'); L, W, H = .50, .35, .36; rbox(o, (0, 0, H / 2), (L, W, H), 'card', .004, seg=2); rbox(o, (0, 0, H + .0006), (L - .002, .055, .0012), 'tape', .001, seg=1)
    for x in (-1, 1): rbox(o, (x * (L / 2 + .0006), 0, H - .045), (.0012, .055, .09), 'tape', .0005, seg=1); plate(o, [(x * (L / 2 + .0008), .045 * math.cos(a), H * .55 + .016 * math.sin(a)) for a in [tau * k / 12 for k in range(12)]], .001, 'ink', (1, 0, 0))
    beam(o, (-L / 2, 0.0, H + .0015), (L / 2, 0.0, H + .0015), .002, .0006, 'ink')
    for s in (1, -1): words(o, 'FRAGILE', .062, 'stencil', (-.05, s * (W / 2 + .0004), .12), (-s, 0, 0), (0, 0, 1), .0006); words(o, 'ALTO', .035, 'ink', (.16, s * (W / 2 + .0004), .30), (-s, 0, 0), (0, 0, 1), .0006); plate(o, [(.185 + .010 * q, s * (W / 2 + .0006), z) for q, z in ((-2.5, .20), (0, .26), (2.5, .20), (.8, .20), (.8, .14), (-.8, .14), (-.8, .20))], .0012, 'ink')
    plate(o, [(x, -(W / 2 + .001), z) for x, z in ((-.20, .20), (-.07, .20), (-.07, .29), (-.20, .29))], .0012, 'paper'); [beam(o, (-.19 + .0065 * k, -(W / 2 + .002), .215), (-.19 + .0065 * k, -(W / 2 + .002), .245), .0028 if k % 3 else .0045, .0006, 'ink', (0, 1, 0)) for k in range(17)]; return done(o, .003, 2)
def bottles():
    o = Obj('bottles'); L, W, H = .42, .32, .20; shell(o, (0, 0, H / 2), (L, W, H), 'crate', 'crate', .018, .008, .97, .004)
    for z in (.055, .115):
        for s in (1, -1): [rbox(o, (x, s * (W / 2 + .001), z), (.075, .004, .036), 'black', .006, seg=2) for x in (-.13, -.045, .045, .13)]
    for s in (1, -1): rbox(o, (s * (L / 2 + .001), 0, .150), (.004, .11, .032), 'black', .010, seg=3)
    for i in range(4):
        for j in range(3): x, y = (i - 1.5) * .097, (j - 1) * .097; lathe(o, [(.012, 0), (.012, .036), (.02, .040), (.165, .040), (.195, .034), (.225, .017), (.275, .0145), (.277, .017), (.285, .017), (.290, .0155)], 'bottle', (x, y, 0), (0, 0, 1), 14); lathe(o, [(.274, .0165), (.292, .0165), (.294, .013), (.294, 0)], 'cap', (x, y, 0), (0, 0, 1), 12); lathe(o, [(.09, .0405), (.15, .0405)], 'paper', (x, y, 0), (0, 0, 1), 14)
    return done(o, .0015)
def cushion(o, L, W, H, m, at=(0, 0, 0), pinch=.20, n=14, turn=0, p=3.2):
    """a filled sack or cushion: a squashed rounded box, fuller in the middle"""
    v = []; f = []; at = Vector(at); c, s = math.cos(turn), math.sin(turn)
    for top in (1, -1):
        for i in range(n + 1):
            for j in range(n + 1):
                u, w = 2 * i / n - 1, 2 * j / n - 1; h = max(0, 1 - abs(u) ** p) ** .5 * max(0, 1 - abs(w) ** p) ** .5; k = 1 - pinch * .12 * (1 - h) * (abs(u * w)); x, y = u * L / 2 * k, w * W / 2 * k; z = H / 2 + top * H / 2 * h * (1 + .035 * math.sin(9 * u + 3 * w)); v.append(at + Vector((x * c - y * s, x * s + y * c, z)))
        b = (n + 1) ** 2 * (0 if top == 1 else 1); f += [(b + i * (n + 1) + j, b + (i + 1) * (n + 1) + j, b + (i + 1) * (n + 1) + j + 1, b + i * (n + 1) + j + 1) for i in range(n) for j in range(n)]
    o.add(v, f, m)
def sack():
    o = Obj('sack'); cushion(o, .66, .42, .17, 'jute', n=18)
    for s in (1, -1): tube(o, [(s * .322, (k / 12 - .5) * .38, .085 + .006 * (-1) ** k) for k in range(13)], .0035, 'paper', 6)
    words(o, 'FARINA', .085, 'jprint', (0, .03, .172), (1, 0, 0), (0, 1, 0), .003); words(o, '25 kg', .06, 'jprint', (0, -.065, .170), (1, 0, 0), (0, 1, 0), .003); return done(o, 0)
def armchair():
    o = Obj('armchair'); L, W = .84, .80     # the back at -x, facing +x
    rbox(o, (.02, 0, .26), (.74, .70, .20), 'velvet', .04); cushion(o, .60, .50, .17, 'velvet', (.09, 0, .34), p=5)
    rows = []
    for i in range(9): z = .26 + .62 * i / 8; x = -.28 - .10 * (i / 8) ** 1.3; w = .35 * (1 - .10 * (i / 8) ** 2); t = .075 - .02 * i / 8; rows.append([(x + t * math.copysign(abs(math.cos(a)) ** .6, math.cos(a)), w * math.copysign(abs(math.sin(a)) ** .35, math.sin(a)), z) for a in [tau * k / 28 for k in range(28)]])
    top = [(p[0] * .6 + rows[-1][0][0] * .0 + sum(q[0] for q in rows[-1]) / 28 * .4, p[1] * .93, .915) for p in rows[-1]]; rows.append(top); loft(o, rows, 'velvet', closed=True); o.add(rows[-1], [tuple(range(28))], 'velvet')
    for i in range(3):
        for j in range(4 - i % 2): y = (j - (3 - i % 2) / 2) * .155; z = .50 + .13 * i; x = -.28 - .10 * ((z - .26) / .62) ** 1.3 + .070 - .02 * (z - .26) / .62; lathe(o, [(-.006, .012), (.0, .011), (.005, .006), (.006, 0)], 'leg', (x, y, z), (1, 0, .15), 10)
    for s in (1, -1): rows = [[(x, s * .335 + .060 * math.cos(a), .335 + r + .062 * math.sin(a) + (.17 if math.sin(a) > -.2 else 0)) for a in [tau * k / 18 for k in range(18)]] for x, r in ((-.30, .02), (-.1, .01), (.15, 0), (.34, -.01), (.385, -.02))]; loft(o, rows, 'velvet', closed=True); [o.add(q, [tuple(range(18))], 'velvet') for q in (rows[0], rows[-1])]
    for x in (-.28, .33):
        for y in (-.29, .29): lathe(o, [(0, .014), (.02, .016), (.10, .022), (.15, .030), (.165, .026)], 'leg', (x, y, 0), (.10 if x > 0 else -.15, .08 * (1 if y > 0 else -1), 1), 14)
    return done(o, 0)
def washer():
    o = Obj('washer'); rbox(o, (0, 0, .43), (.595, .595, .82), 'enamel', .022); rbox(o, (0, 0, .842), (.60, .60, .022), 'enamel', .020); f = .2985        # the door on +x
    lathe(o, [(0, .205), (.012, .205), (.022, .195), (.026, .165)], 'inox', (f - .002, 0, .43), (1, 0, 0), 36); lathe(o, [(.026, .165), (.045, .14), (.05, .05), (.05, 0)], 'glass', (f - .002, 0, .43), (1, 0, 0), 30); rbox(o, (f + .028, -.185, .43), (.022, .030, .10), 'plast', .008)
    rbox(o, (f + .001, .17, .765), (.006, .20, .085), 'enamel', .006); rbox(o, (f + .002, -.13, .765), (.006, .17, .055), 'screen', .004); lathe(o, [(0, .034), (.006, .034), (.024, .028), (.026, 0)], 'inox', (f, .015, .765), (1, 0, 0), 24); [lathe(o, [(0, .009), (.004, .008), (.005, 0)], 'plast', (f + .004, -.235 + .022 * k, .728), (1, 0, 0), 10) for k in range(5)]
    rbox(o, (f + .001, .20, .06), (.005, .12, .07), 'plast', .004); [lathe(o, [(0, .022), (.018, .022), (.02, .010)], 'plast', (x, y, 0), (0, 0, 1), 12) for x in (-.24, .24) for y in (-.24, .24)]
    for z in (.20, .66): rbox(o, (0, 0, z), (.604, .604, .022), 'tape', .022)
    return done(o, .003, 2)
def cask():
    o = Obj('cask'); H = .80; n = 22; prof = lambda t: .222 + .058 * math.sin(math.pi * t) ** .9
    for k in range(n):
        rows = []; a0, a1 = tau * (k + .03) / n, tau * (k + .97) / n
        for i in range(11): t = i / 10; r = prof(t); rows.append([((r - e) * math.cos(a), (r - e) * math.sin(a), H * t) for e, a in ((0, a0), (-.0015, (a0 + a1) / 2), (0, a1), (.022, a1), (.022, a0))])
        loft(o, rows, 'oak', closed=True); [o.add(q, [(0, 1, 2, 3, 4)], 'oak') for q in (rows[0], rows[-1])]
    lathe(o, [(.03, 0), (.03, .205)], 'oak', axis=(0, 0, 1), seg=32); lathe(o, [(H - .03, 0), (H - .03, .205)], 'oak', axis=(0, 0, 1), seg=32)
    for t in (.045, .17, .30, .70, .83, .955): r = prof(t) + .002; z = H * t; lathe(o, [(z - .020, prof(t - .025) + .0005), (z - .020, prof(t - .025) + .0035), (z + .020, prof(t + .025) + .0035), (z + .020, prof(t + .025) + .0005)], 'hoop', axis=(0, 0, 1), seg=44)
    lathe(o, [(0, .026), (.014, .024), (.016, 0)], 'pine', (prof(.5) - .001, 0, H / 2), (1, 0, 0), 14); words(o, 'RABOSO', .05, 'ink', (0, .03, H - .029), (1, 0, 0), (0, 1, 0), .001); return done(o, 0)
def drum():
    o = Obj('drum'); r = .286; p = [(.012, 0), (.012, r - .012), (0, r - .006), (0, r + .004), (.014, r + .006), (.022, r)]
    for z in (.29, .58): p += [(z - .028, r), (z - .010, r + .009), (z + .010, r + .009), (z + .028, r)]
    p += [(.858, r), (.866, r + .006), (.880, r + .004), (.880, r - .006), (.866, r - .012), (.866, 0)]; lathe(o, p, 'blue', axis=(0, 0, 1), seg=44); lathe(o, [(0, .034), (.010, .034), (.013, .028), (.013, 0)], 'inox', (.19, 0, .866), (0, 0, 1), 12); lathe(o, [(0, .018), (.008, .018), (.010, 0)], 'inox', (-.19, .02, .866), (0, 0, 1), 10)
    plate(o, [(r * math.cos(a) * 1.004, r * math.sin(a) * 1.004, z) for z, q in ((.34, 1), (.53, -1)) for a in [q * (k / 8 - .5) * .75 for k in range(9)]], .002, 'paper', (1, 0, 0)); words(o, 'OLIO', .055, 'ink', (r + .006, 0, .45), (0, 1, 0), (0, 0, 1), .003); return done(o, 0)
# ---- the EUR pallet, 1.20 x 0.80 x 0.144
def pallet(o, z=0, m='oldpine'):
    for y, w in ((-.3275, .145), (-.0, .145), (.3275, .145)):
        beam(o, (-.6, y, z + .011), (.6, y, z + .011), w if y == 0 else .100, .022, m); [beam(o, (x - .0725, y, z + .061), (x + .0725, y, z + .061), w if y == 0 else .100, .078, m) for x in (-.5275, 0, .5275)]
    for x in (-.5275, 0, .5275): beam(o, (x, -.4, z + .111), (x, .4, z + .111), .145, .022, m)
    for y, w in ((-.3275, .145), (-.17, .10), (0, .145), (.17, .10), (.3275, .145)): beam(o, (-.6, y, z + .133), (.6, y, z + .133), w, .022, m)
def pallets():
    o = Obj('pallets'); [pallet(o, .144 * k, 'oldpine' if k % 2 else 'pine') for k in range(5)]; return done(o, .002)
def p_cement():
    o = Obj('p_cement'); pallet(o)
    for lay in range(6):
        z = .144 + lay * .118
        for x, y, t in (((-.395, .20, 0), (-.395, -.20, 0), (.0, .20, 0), (.0, -.20, 0), (.395, .20, 0), (.395, -.20, 0))): q = R.uniform(-.03, .03); cushion(o, .385, .385, .125, 'cement', (x + R.uniform(-.006, .006), y, z), n=8, turn=q, p=6); s = 1 if y > 0 else -1; beam(o, (x - .10, s * .392, z + .062), (x + .10, s * .392, z + .062), .006, .048, 'cband')
    return done(o, .002)
def p_bricks():
    o = Obj('p_bricks'); pallet(o); L, W, H = .25, .12, .055
    for lay in range(11):
        z = .144 + lay * (H + .002) + H / 2
        for i in range(4):
            for j in range(6):
                if lay == 10 and (i + j) % 5 == 0: continue
                edge = i in (0, 3) or j in (0, 5) or lay > 9
                if edge: x = (i - 1.5) * .262 + R.uniform(-.003, .003); y = (j - 2.5) * .128 + R.uniform(-.003, .003); rbox(o, (x, y, z), (L, W, H), 'brick', .003, seg=1)
    for x in (-.32, .32): tube(o, [(x, -.392, .13), (x, -.392, .785), (x, .392, .785), (x, .392, .13)], .004, 'black', 5)
    return done(o, 0)
def p_water():
    o = Obj('p_water'); pallet(o)
    for lay in range(3):
        z = .15 + lay * .33
        for i in range(4):
            for j in range(3):
                cx, cy = (i - 1.5) * .295, (j - 1) * .262; rbox(o, (cx, cy, z + .125), (.285, .252, .25), 'film', .03, seg=4); rbox(o, (cx, cy, z + .125), (.288, .255, .075), 'label', .032, seg=4)
                for a in range(3):
                    for b in range(2): lathe(o, [(.245, .040), (.27, .034), (.298, .015), (.300, .0165), (.318, .0165), (.320, 0)], 'film', (cx + (a - 1) * .09, cy + (b - .5) * .115, z), (0, 0, 1), 10); lathe(o, [(.300, .0172), (.319, .0172), (.321, 0)], 'pcap', (cx + (a - 1) * .09, cy + (b - .5) * .115, z), (0, 0, 1), 10)
        if lay < 2: rbox(o, (0, 0, z + .324), (1.18, .79, .006), 'card', .01)
    return done(o, .002)
def beams():
    o = Obj('beams')
    for x in (-.8, .8): beam(o, (x, -.22, .03), (x, .22, .03), .07, .06, 'oldpine')
    for i in range(3):
        for j in range(4): e = R.uniform(-.025, .025); y = (j - 1.5) * .108; z = .06 + .055 + .112 * i; beam(o, (-1.18 + e, y, z), (1.18 + e, y, z), .10, .10, 'timber'); [beam(o, (s * 1.1805 + e, y, z), (s * 1.182 + e, y, z), .097, .097, 'endgrain') for s in (-1, 1)]
    for x in (-.62, .62): z0, z1 = .055, .402; tube(o, [(x, -.222, z0), (x, -.222, z1), (x, .222, z1), (x, .222, z0), (x, -.222, z0)], .005, 'black', 5)
    return done(o, .004)
def wardrobe():
    o = Obj('wardrobe'); L, W, H = 1.20, .58, 1.98; n = 20
    ring = lambda z, e: [(math.copysign(min(L / 2, abs(L * .72 * math.cos(a)) ** 1), math.cos(a)) + e * math.cos(a) + .006 * math.sin(7 * a + 6 * z), math.copysign(min(W / 2, abs(W * .85 * math.sin(a))), math.sin(a)) + e * math.sin(a) + .006 * math.sin(5 * a - 7 * z), z) for a in [tau * (k + .5) / 48 for k in range(48)]]
    rows = [ring(.10 + (H - .11) * i / n, .012 * math.sin(3 * i) - (.02 if i in (5, 14) else 0)) for i in range(n + 1)]; loft(o, rows, 'blanket', closed=True); cap = [(p[0] * .96, p[1] * .94, H) for p in rows[-1]]; loft(o, [rows[-1], cap], 'blanket', closed=True); o.add(cap, [tuple(range(48))], 'blanket')
    rbox(o, (0, 0, .055), (L - .03, W - .03, .11), 'leg', .008); [rbox(o, (0, 0, .10 + (H - .11) * i / n), (L + .026, W + .026, .045), 'strap', .03) for i in (5, 14)]
    for i in (5, 14): rbox(o, (.2, W / 2 + .02, .10 + (H - .11) * i / n), (.10, .02, .055), 'inox', .004)
    return done(o, .003)
def artcase():
    o = Obj('artcase'); L, W, H = 1.10, .62, 2.55
    for y in (-.22, .22): beam(o, (-L / 2, y, .05), (L / 2, y, .05), .09, .10, 'pine')
    rbox(o, (0, 0, .10 + (H - .10) / 2), (L - .05, W - .05, H - .10), 'ply', .004, seg=1)
    for z in (.145, 1.30, H - .045):
        for s in (1, -1): beam(o, (-L / 2, s * (W / 2 - .0125), z), (L / 2, s * (W / 2 - .0125), z), .025, .09, 'pine'); beam(o, (s * (L / 2 - .0125), -W / 2 + .025, z), (s * (L / 2 - .0125), W / 2 - .025, z), .025, .09, 'pine')
    for s in (1, -1):
        for x in (-1, 1): beam(o, (x * (L / 2 - .045), s * (W / 2 - .0125), .19), (x * (L / 2 - .045), s * (W / 2 - .0125), H - .09), .09, .025, 'pine', (0, 1, 0)); beam(o, (x * (L / 2 - .0125), s * (W / 2 - .07), .19), (x * (L / 2 - .0125), s * (W / 2 - .07), H - .09), .025, .09, 'pine', (0, 1, 0))
        q = W / 2 - .0225
        words(o, "OPERA D'ARTE", .115, 'stencil', (0, s * q, 1.62), (-s, 0, 0), (0, 0, 1), .001); words(o, 'FRAGILE', .17, 'stencil', (0, s * q, .98), (-s, 0, 0), (0, 0, 1), .001)
        for x in (-.14, .14): plate(o, [(x + .05 * a, s * q, 2.02 + .05 * b) for a, b in ((-1.6, .6), (0, 2.8), (1.6, .6), (.55, .6), (.55, -2.2), (-.55, -2.2), (-.55, .6))], .002, 'stencil')
        plate(o, [(.30, s * q, .55), (.44, s * q, .55), (.44, s * q, .72), (.30, s * q, .72)], .003, 'paper')
    for x in (-1, 1):
        for z in (.70, 1.95): rbox(o, (x * (L / 2 + .012), 0, z), (.02, .16, .05), 'galv', .006)
    return done(o, .002)
def cypress():
    o = Obj('cypress'); lathe(o, [(0, 0), (0, .19), (.02, .20), (.33, .265), (.335, .29), (.40, .295), (.405, .27), (.36, .255), (.36, 0)], 'terra', axis=(0, 0, 1), seg=36); lathe(o, [(.362, .256), (.375, .10), (.378, 0)], 'soil', axis=(0, 0, 1), seg=24); tube(o, [(0, 0, .35), (.01, 0, .9), (0, .01, 2.7)], lambda t: .034 * (1 - .8 * t), 'bark', 9)
    for k in range(560):        # tufts of scaly sprays all round, closing to the point
        t = (k + .5) / 560; z = .56 + 2.32 * t ** 1.02; r = .235 * (math.sin(math.pi * min(1, .10 + .90 * t)) ** .55) * (1 - .35 * t) * R.uniform(.82, 1.05); a = k * 2.39996; d = Vector((math.cos(a), math.sin(a), 0)); L = .17 * (1 - .35 * t); c = d * (r - .05) + Vector((0, 0, z - .06)); leafp(o, c, d * .34 + Vector((0, 0, 1)), -d, L, .085, 'cypress', -.05, 2); leafp(o, c, d * .55 + Vector((0, 0, 1)), d.cross(Vector((0, 0, 1))), L * .8, .06, 'cypress', .1, 2)
    for i in range(12):
        t = i / 11; z = .60 + 2.15 * t; r = .17 * (math.sin(math.pi * min(1, .12 + .88 * t)) ** .55) * (1 - .35 * t); lathe(o, [(z - .1, r), (z + .1, r * .95)], 'cypress', axis=(0, 0, 1), seg=12)
    return done(o, 0)

# ---- the depot's gear
def trolley():
    """the two-wheeled hand truck of every Venetian porter, standing upright; wheels at the origin, the blade to +x"""
    o = Obj('trolley')
    for s in (1, -1): tube(o, [(.03, s * .17, .06), (.0, s * .17, .30), (-.02, s * .17, .95), (-.06, s * .17, 1.12), (-.17, s * .17, 1.20)], .013, 'green', 10); lathe(o, [(0, .017), (.12, .018), (.125, .014)], 'black', (-.05, s * .17, 1.115), (-.80, 0, .56), 12)
    for z in (.32, .56, .80, 1.0): tube(o, [(-.005 - .02 * z, -.17, z), (.012 - .02 * z, 0, z), (-.005 - .02 * z, .17, z)], .010, 'green', 8)
    plate(o, [(.03, -.20, .022), (.30, -.18, .010), (.30, .18, .010), (.03, .20, .022)], .006, 'galv', (0, 0, 1)); beam(o, (.032, -.20, .06), (.032, .20, .06), .006, .09, 'galv')
    for s in (1, -1): lathe(o, [(-.036, .075), (-.034, .118), (-.02, .130), (.02, .130), (.034, .118), (.036, .075)], 'rubber', (-.06, s * .235, .130), (0, 1, 0), 26); lathe(o, [(-.026, 0), (-.026, .078), (.026, .078), (.026, 0)], 'galv', (-.06, s * .235, .130), (0, 1, 0), 18); beam(o, (-.06, s * .17, .13), (.02, s * .17, .13), .02, .03, 'green')
    tube(o, [(-.06, -.28, .13), (-.06, .28, .13)], .010, 'inox', 10); return done(o, .0015)
def board():
    """the order board on its trestle: the day's loads chalked up. It faces +x"""
    o = Obj('board')
    for s in (1, -1): beam(o, (.10, s * .50, 0), (-.02, s * .46, 1.92), .05, .032, 'oldpine', (1, 0, 0)); beam(o, (-.52, s * .48, 0), (-.03, s * .44, 1.80), .045, .028, 'oldpine', (1, 0, 0)); tube(o, [(.07, s * .49, .45), (-.40, s * .47, .45)], .003, 'chain', 5)
    beam(o, (.055, -.49, .62), (.055, .49, .62), .04, .06, 'oldpine'); nx = Vector((1, 0, .0625)).normalized(); up = Vector((-.0625, 0, 1)).normalized(); c = Vector((.050, 0, 1.27)); P = lambda y, z, d=0: c + Vector((0, y, 0)) + up * z + nx * d
    plate(o, [P(-.44, -.58), P(.44, -.58), P(.44, .58), P(-.44, .58)], .012, 'slate', nx); f = .60
    for a, b in ((P(-.47, -f), P(.47, -f)), (P(-.47, f), P(.47, f))): beam(o, a, b, .035, .05, 'pine')
    for s in (1, -1): beam(o, P(s * .455, -f), P(s * .455, f), .05, .035, 'pine', nx)
    words(o, 'CONSEGNE DI OGGI', .085, 'chalk', P(0, .48, .0075), (0, 1, 0), up, .0005); [beam(o, P(-.41, z, .0072), P(.41, z, .0072), .004, .001, 'chalk', nx) for z in (.415, .16, -.10, -.36)]
    for z, a, b, d in ((.29, 'FRUTTA', 'Cannaregio', '€'), (.03, 'CEMENTO', 'Castello', '€'), (-.23, 'MOBILI', 'Giudecca', '€')): words(o, a, .072, 'chalk', P(-.20, z + .045, .0075), (0, 1, 0), up, .0005); words(o, b, .052, 'chalk', P(-.20, z - .045, .0075), (0, 1, 0), up, .0005); words(o, 'entro le ' + str(9 + int(z * -9 + 3)), .045, 'chalk', P(.24, z, .0075), (0, 1, 0), up, .0005)
    for k in range(3): q = P(.30 - .16 * k, -.47, .008); plate(o, [q + Vector((0, y, 0)) + up * z for y, z in ((-.06, -.08), (.06, -.08), (.06, .08), (-.06, .08))], .002, 'paper', nx); [beam(o, q + Vector((0, -.045, 0)) + up * (.05 - .025 * i) + nx * .002, q + Vector((0, .04 - .02 * (i % 2), 0)) + up * (.05 - .025 * i) + nx * .002, .004, .0005, 'ink', nx) for i in range(5)]; lathe(o, [(0, .006), (.005, .005), (.006, 0)], 'inox', q + up * .07, nx, 8)
    return done(o, .002)
def gangplank():
    """1.70 long from the quay's end (origin) along +x, cleats across"""
    o = Obj('gangplank'); [beam(o, (0, y, .022), (1.70, y, .022), .195, .044, 'oldpine') for y in (-.205, 0, .205)]; [beam(o, (x, -.29, .052), (x, .29, .052), .035, .018, 'pine') for x in (.18, .48, .78, 1.08, 1.38)]; [beam(o, (x, -.30, -.012), (x, .30, -.012), .07, .024, 'pine') for x in (.25, 1.45)]
    beam(o, (1.60, -.30, -.035), (1.60, .30, -.035), .06, .07, 'pine'); [tube(o, [(.0, s * .28, .05), (-.10, s * .28, .03)], .012, 'galv', 8) for s in (1, -1)]; return done(o, .003)
def step():
    """the box step inside the bulwark, .42 high"""
    o = Obj('step'); [beam(o, (-.32, y, .40), (.32, y, .40), .112, .04, 'oldpine') for y in (-.12, 0, .12)]; [beam(o, (x, y, 0), (x, y, .38), .05, .05, 'oldpine') for x in (-.27, .27) for y in (-.14, .14)]; [beam(o, (-.30, y, .30), (.30, y, .30), .022, .10, 'oldpine') for y in (-.17, .17)]; [beam(o, (x, -.16, .30), (x, .16, .30), .022, .10, 'oldpine') for x in (-.30, .30)]; return done(o, .003)
def clipboard():
    """held flat: the sheet up (+z), its top to +x"""
    o = Obj('clipboard'); rbox(o, (0, 0, .002), (.31, .225, .004), 'ply', .008); rbox(o, (-.012, 0, .0048), (.275, .205, .0016), 'paper', .002); rbox(o, (.135, 0, .008), (.030, .10, .008), 'inox', .003); tube(o, [(.150, -.045, .010), (.156, -.045, .016), (.156, .045, .016), (.150, .045, .010)], .002, 'inox', 6)
    [beam(o, (x, -.085, .0060), (x, .085 - .03 * (k % 3), .0060), .0022, .0006, 'ink') for k, x in enumerate([.10, .083, .066, .049, .032, .015, -.002, -.03])]; beam(o, (-.115, -.01, .0060), (-.115, .085, .0060), .0015, .0006, 'ink'); return done(o, .0008)
def pen(): o = Obj('pen'); lathe(o, [(0, .0008), (.012, .0032), (.02, .0042), (.11, .0042), (.112, .0050), (.140, .0048), (.142, 0)], 'label', axis=(0, 0, 1), seg=12); return done(o, 0)
def sling():
    """four chain legs from the hook (origin) to the corners of a 1 x 1 load one metre down: the game stretches it"""
    o = Obj('sling')
    for x in (-1, 1):
        for y in (-1, 1): tube(o, [(x * .5 * t, y * .5 * t, -t) for t in [k / 14 for k in range(15)]], .010, 'chain', 5)
    tube(o, circle((0, 0, 0), .05, 14, (0, 1, 0)), .012, 'chain', 7, True); return done(o, 0)
def lash():
    """a ratchet strap over a load 1 wide (y) and 1 high: the game stretches it"""
    o = Obj('lash'); pts = [(0, -.66, 0), (0, -.503, .97), (0, -.49, 1.004), (0, .49, 1.004), (0, .503, .97), (0, .66, 0)]; rows = [[Vector(p) + Vector((s * .025, 0, 0)) for s in (-1, 1)] for p in pts]; loft(o, rows, 'strap'); rbox(o, (0, .515, .70), (.06, .03, .11), 'galv', .006); return done(o, 0)

for f in (fruit, veg, carton, bottles, sack, armchair, washer, cask, drum, p_cement, p_bricks, p_water, beams, wardrobe, artcase, cypress, pallets, trolley, board, gangplank, step, clipboard, pen, sling, lash): f()
D = {o.name: o for o in ALL}
for o in ALL: bb = [Vector(c) for c in o.bound_box]; print(o.name, sum(len(p.vertices) - 2 for p in o.data.polygons), [round(v, 3) for v in o.dimensions], 'foot', round(min(c.z for c in bb), 3), flush=True)
if 'render' in sys.argv:
    studio(samples=32); plane(-.003, (.30, .29, .27), .8); P = {}
    def put(n, x, y, r=0, z=0): D[n].location = (x, y, z); D[n].rotation_euler = (0, 0, r)
    for o in ALL: o.location = (0, 60, 0)
    for i, n in enumerate(('fruit', 'veg', 'carton', 'bottles', 'sack')): put(n, (i - 2) * .68, 0, .25)
    put('clipboard', -.3, -.45, 2.0); put('pen', .15, -.42); shot(f'{OUT}/g_small.png', (.1, -2.3, 1.55), (0, .0, .12), 42)
    for i, n in enumerate(('armchair', 'washer', 'cask', 'drum', 'trolley')): D[n].location = (0, 60, 0); put(n, (i - 2) * 1.05, 10, -.9)
    shot(f'{OUT}/g_mid.png', (.2, 5.4, 1.9), (0, 10, .42), 40)
    for i, n in enumerate(('p_cement', 'p_bricks', 'p_water', 'pallets')): put(n, (i - 1.5) * 1.6, 20, .3)
    shot(f'{OUT}/g_pallets.png', (.4, 15.2, 2.4), (0, 20, .5), 40)
    for i, n in enumerate(('beams', 'wardrobe', 'artcase', 'cypress', 'board')): put(n, (-2.6, -.6, .8, 2.0, 3.3)[i], 30, (.5, -.5, -.5, 0, -1.3)[i])
    put('gangplank', -1.6, 28.6, -.2); put('step', .5, 28.7, .3); shot(f'{OUT}/g_big.png', (.4, 23.0, 2.2), (.3, 30, 1.15), 38)
if 'export' in sys.argv:
    for o in ALL: o.location = (0, 0, 0); o.rotation_euler = (0, 0, 0); o.hide_render = False
    PX = 2048; unwrap(ALL, METAL); ao = bake(ALL, 'AO', PX, 20); emissive(); atlas(f'{OUT}/goods.webp', bake(ALL, 'EMIT', PX), ao, PX)
    small = ('fruit', 'veg', 'bottles', 'carton', 'sack')
    for o in ALL: export(o, OUT, METAL, (1, .4, .14, .045), 3500 if o.name in small else 10500 if o.name == 'cypress' else 6500)
