"""Where the shops, the tables, the stalls and the small things of the quays go, on the ground tools/town/ground.c found, and what they are made of.
Usage: python3 place.py DIR ASSETS -> ASSETS/town/things.bin (the meshes, in squares of 64 m, each deflated: its large things first, then what is only drawn close by), DIR/places.txt (for plan.cpp: what stands in the way, seats, doors, sellers, buyers) """
import sys, os, struct, math, zlib, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import art
D, ASSETS = sys.argv[-2:]; NX, NY = 8560, 6400; X0, Y0 = -1500.0, -520.0
floor = np.fromfile(D + '/floor.f32', np.float32).reshape(NY, NX); room = np.fromfile(D + '/room.u8', np.uint8).reshape(NY, NX); seen = np.fromfile(D + '/seen.u8', np.uint8).reshape(1600, 2140); far = np.fromfile(D + '/far.u8', np.uint8).reshape(1600, 2140); house = np.fromfile(D + '/house.u8', np.uint8).reshape(NY, NX); land = np.fromfile(D + '/land.bin', np.uint8).reshape(NY, NX)
taken = np.zeros((NY, NX), bool); R = np.random.default_rng(26)
def ij(x, y): return int((y - Y0) * 4), int((x - X0) * 4)
def z(x, y): j, i = ij(x, y); return float(floor[j, i]) if 0 <= j < NY and 0 <= i < NX else float('nan')
def ours(x, y): return not (y > 1080 - .80 * (x - 60) - 190 and x > -180) and not (y < -250 and x < -760 or y < -330 and x < -560) and not (x > 330 and y < -300) and not (x < -1380 and y < 560)
def saw(x, y):
    if not ours(x, y): return 0
    j, i = int(y - Y0), int(x - X0); return int(seen[j, i]) if 0 <= j < 1600 and 0 <= i < 2140 else 0
def flat(x, y, c, s, hl, hw, m=0.0):
    """a rectangle about (x, y), long side along (c, s): all of it level ground nobody has taken"""
    a = np.arange(-hl - m, hl + m + 0.01, 0.24); b = np.arange(-hw - m, hw + m + 0.01, 0.24); A, B = np.meshgrid(a, b); J = ((y + A * s + B * c - Y0) * 4).astype(int); I = ((x + A * c - B * s - X0) * 4).astype(int)
    if J.min() < 0 or I.min() < 0 or J.max() >= NY or I.max() >= NX: return False
    f = floor[J, I]; return not (np.isnan(f).any() or f.max() - f.min() > 0.06 or taken[J, I].any())
def take(x, y, c, s, hl, hw):
    a = np.arange(-hl, hl + 0.01, 0.2); b = np.arange(-hw, hw + 0.01, 0.2); A, B = np.meshgrid(a, b); taken[((y + A * s + B * c - Y0) * 4).astype(int), ((x + A * c - B * s - X0) * 4).astype(int)] = True; out.append('box %.2f %.2f %.4f %.4f %.2f %.2f' % (x, y, c, s, hl, hw))
out = []
PLAIN, PICTURE, ROOM, LIGHT, CLOTH = range(5); ALWAYS, DRY, OPEN, WET = range(4); SHOP, CAFE, MARKET, NONE = range(4)
class Pen:
    def __init__(s): s.v = {}; s.show = ALWAYS; s.cat = NONE; s.fine = False; s.f = np.eye(3); s.o = np.zeros(3)
    def at(s, x, y, zz, c=1.0, n=0.0): s.f = np.array([[c, n, 0], [-n, c, 0], [0, 0, 1.0]]); s.o = np.array([x, y, zz]); return s
    def poly(s, P, col, kind=PLAIN, uv=None, par=0):
        W = np.asarray(P, float) @ s.f + s.o; n = np.cross(W[1] - W[0], W[2] - W[0]); l = np.linalg.norm(n); 
        if l < 1e-9: return
        n /= l; k = (int(math.floor(s.o[0] / 64)), int(math.floor(s.o[1] / 64))); L = s.v.setdefault(k, ([], [], [])); b = len(L[0]); uv = uv or [(0, 0)] * len(P)
        for p, q in zip(W, uv): L[0].append((p, n, q, tuple(np.clip(np.asarray(col, float), 0, 1)), kind | s.show << 3 | s.cat << 5, par))
        for i in range(1, len(P) - 1): L[2 if s.fine else 1].extend((b, b + i, b + i + 1))
    def box(s, x0, y0, z0, x1, y1, z1, col, kind=PLAIN, skip=''):
        x0, x1 = min(x0, x1), max(x0, x1); y0, y1 = min(y0, y1), max(y0, y1); A = [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)]
        for n, f in (('f', (0, 1, 5, 4)), ('r', (1, 2, 6, 5)), ('b', (2, 3, 7, 6)), ('l', (3, 0, 4, 7)), ('t', (4, 5, 6, 7)), ('d', (3, 2, 1, 0))):
            if n not in skip: s.poly([A[i] for i in f], col, kind)
    def tube(s, x, y, z0, z1, r0, r1, col, n=8, top=True, kind=PLAIN):
        p = [(math.cos(2 * math.pi * i / n), math.sin(2 * math.pi * i / n)) for i in range(n)]
        for i in range(n): a, b = p[i], p[(i + 1) % n]; s.poly([(x + a[0] * r0, y + a[1] * r0, z0), (x + b[0] * r0, y + b[1] * r0, z0), (x + b[0] * r1, y + b[1] * r1, z1), (x + a[0] * r1, y + a[1] * r1, z1)] if r1 > 1e-3 else [(x + a[0] * r0, y + a[1] * r0, z0), (x + b[0] * r0, y + b[1] * r0, z0), (x, y, z1)], col, kind)
        if top and r1 > 1e-3: s.poly([(x + a[0] * r1, y + a[1] * r1, z1) for a in p], col, kind)
    def pic(s, P, which, i, par=0): u0, v0, u1, v1 = art.rect(which, i); s.poly(P, (1, 1, 1), PICTURE, [(u0, v1), (u1, v1), (u1, v0), (u0, v0)], par)
P = Pen(); W_ = lambda *c: tuple(c)
IRON = (.10, .11, .12); WOOD = (.36, .24, .15); DARK = (.16, .11, .08); STONE = (.72, .70, .65); SEAT = .90       # from the table's middle: room to stand up between chair and table
CLOTHS = [(.62, .14, .12), (.14, .30, .20), (.80, .76, .66), (.16, .22, .38), (.70, .50, .20)]
# ---- the front of a shop: a frame before the wall with rooms behind its panes. x along the wall, -y out to the street
def front(x, y, c, s, zz, w, kind, sign, col, cat, awn, awn2, door=1):
    P.fine = False
    P.at(x, y, zz, c, s); P.cat = cat; P.show = ALWAYS; h = w / 2; d = 0.24; f = 0.09
    P.box(-h, -d, 0, h, 0, 0.42, np.array(col) * .8, skip='bd'); P.box(-h, -d, 2.42, h, 0, 3.06, col, skip='bd'); P.box(-h - .06, -d - .10, 3.02, h + .06, 0, 3.14, np.array(col) * 1.15, skip='bd')
    cuts = [-h] + ([-h + (w - 1.0) / 2, -h + (w - 1.0) / 2 + 1.0] if w > 3.2 else [h - 1.0]) + [h]; dr = 1 if len(cuts) > 3 else len(cuts) - 2
    for i in range(len(cuts)): xx = min(max(cuts[i], -h + f / 2), h - f / 2); P.box(xx - f / 2, -d, 0.0 if i in (dr, dr + 1) else 0.42, xx + f / 2, 0, 2.42, col, skip='bdt')
    rm = art.ROOMS.index(kind)
    for i in range(len(cuts) - 1):
        a, b = cuts[i] + f / 2, cuts[i + 1] - f / 2; lo = 0.10 if i == dr else 0.42; hh = 2.42 - lo; m = -d + 0.07
        P.poly([(a, m, lo), (b, m, lo), (b, m, 2.42), (a, m, 2.42)], (rm / 255., (b - a) / 8.0, hh / 4.0), ROOM, [(0, 0), (1, 0), (1, 1), (0, 1)])
        if i == dr: P.box(a, -d, 0, b, 0, 0.12, STONE, skip='bd'); P.box((a + b) / 2 + .32, m - .05, 1.0, (a + b) / 2 + .36, m, 1.3, (.7, .6, .3)); P.box(a, m - .03, 0.95, b, m, 1.02, col, skip='b')
        else: P.box(a, m - .02, 1.88, b, m, 1.93, col, skip='b')
    sw = min(w - .3, 3.0); sh = sw * 48 / 256; mid = 2.74 if awn is None else 3.16 + sh / 2; awn is not None and P.box(-sw / 2 - .05, -d, 3.12, sw / 2 + .05, -d + .06, 3.20 + sh, np.array(col) * .7); P.pic([(-sw / 2, -d - .03, mid - sh / 2), (sw / 2, -d - .03, mid - sh / 2), (sw / 2, -d - .03, mid + sh / 2), (-sw / 2, -d - .03, mid + sh / 2)], 'sign', sign)
    for xx in (-sw / 3, sw / 3): P.box(xx - .015, -d - .22, 3.10, xx + .015, -d, 3.13, IRON); P.box(xx - .07, -d - .26, 3.02, xx + .07, -d - .16, 3.10, (1., .80, .50), LIGHT)
    if awn is not None:
        n = max(4, int(w / .42)); t = 1.35
        for i in range(n):
            a, b = -h + w * i / n, -h + w * (i + 1) / n; k = awn if i % 2 == 0 else awn2; P.poly([(a, -t, 2.42), (b, -t, 2.42), (b, -d, 2.98), (a, -d, 2.98)], k, CLOTH, par=0); P.poly([(a, -t, 2.20), (b, -t, 2.20), (b, -t, 2.42), (a, -t, 2.42)], k, CLOTH, par=60)
        for e in (-h, h): P.poly([(e, -t, 2.42), (e, -d, 2.98), (e, -d, 2.42)], awn)
    P.cat = NONE; out.append('door %.2f %.2f %.4f %.4f %d %s' % (x + (cuts[dr] + cuts[dr + 1]) / 2 * c, y + (cuts[dr] + cuts[dr + 1]) / 2 * s, s, -c, cat, art.SIGNS[sign][0].split()[0]))
def chair(x, y, a, col):
    P.fine = True
    c, s = math.cos(a), math.sin(a); O, F = P.o.copy(), P.f.copy(); P.o = O + np.array([x, y, 0]) @ F; P.f = np.array([[c, s, 0], [-s, c, 0], [0, 0, 1.0]]) @ F      # it faces +x
    P.box(-.21, -.21, .42, .21, .21, .46, col); P.box(-.23, -.20, .46, -.19, .20, .88, col)
    for a1 in (-.18, .18):
        for b1 in (-.18, .18): P.box(a1 - .015, b1 - .015, 0, a1 + .015, b1 + .015, .42, IRON, skip='td')
    P.o, P.f = O, F
def table(x, y, zz, c, s, seats, cloth, chairs, cat, tid, eat):
    P.fine = True
    P.at(x, y, zz, c, s); P.cat = cat; P.show = ALWAYS; P.tube(0, 0, 0, .70, .035, .035, IRON, 6, False); P.tube(0, 0, 0, .03, .24, .22, IRON, 8); P.tube(0, 0, .70, .735, .34, .34, cloth, 12)
    for i in range(seats): a = math.pi * 2 * i / seats + (math.pi / 2 if seats == 2 else .5); q = SEAT; chair(math.cos(a) * q, math.sin(a) * q, a + math.pi, chairs); lx, ly = math.cos(a) * q, math.sin(a) * q; w = math.atan2(s, c) + a + math.pi; out.append('seat %.2f %.2f %.2f %.3f %d %d %d' % (x + lx * c - ly * s, y + lx * s + ly * c, zz, w, cat, tid, eat))
    P.show = DRY
    for i in range(seats): a = math.pi * 2 * i / seats + (math.pi / 2 if seats == 2 else .5); q = .20; P.tube(math.cos(a) * q, math.sin(a) * q, .735, .80, .03, .04, (.93, .92, .88), 6); eat and P.tube(math.cos(a + .6) * q, math.sin(a + .6) * q, .735, .75, .09, .10, (.95, .94, .90), 8)
    P.tube(0, 0, .735, .82, .025, .025, (.75, .25, .12), 5); P.show = ALWAYS; P.cat = NONE
def parasol(x, y, zz, c, s, r, col, cat):
    P.fine = False
    P.at(x, y, zz, c, s); P.tube(0, 0, 0, 2.55, .03, .03, WOOD, 6, False); P.tube(0, 0, 0, .09, .27, .25, (.3, .3, .3), 8); q = [(-r, -r), (r, -r), (r, r), (-r, r)]
    for i in range(4): a, b = q[i], q[(i + 1) % 4]; P.poly([(a[0], a[1], 2.15), (b[0], b[1], 2.15), (0, 0, 2.62)], np.array(col) * (.94 if i % 2 else 1), CLOTH); P.poly([(b[0], b[1], 2.15), (a[0], a[1], 2.15), (0, 0, 2.62)], np.array(col) * .55, CLOTH); P.poly([(a[0], a[1], 1.97), (b[0], b[1], 1.97), (b[0], b[1], 2.15), (a[0], a[1], 2.15)], col, CLOTH, par=70)
def planter(x, y, zz, c, s, l=.5, which=None):
    P.fine = True
    P.at(x, y, zz, c, s); P.box(-l, -.17, 0, l, .17, .42, (.52, .30, .20), skip='d'); k = art.TILES.index(which or ('gerani' if R.random() < .4 else 'ciclamini'))
    for (a, b, e) in ((-l, l, .17),): P.pic([(a, -e - .04, .40), (b, -e - .04, .40), (b * .9, 0, .78), (a * .9, 0, .78)], 'tile', k); P.pic([(b, e + .04, .40), (a, e + .04, .40), (a * .9, 0, .78), (b * .9, 0, .78)], 'tile', k)
def lamp_heat(x, y, zz):
    P.fine = False
    P.at(x, y, zz); P.cat = CAFE; P.tube(0, 0, 0, .6, .2, .16, (.55, .56, .58), 8); P.tube(0, 0, .6, 1.95, .03, .03, (.6, .6, .62), 6, False); P.tube(0, 0, 1.95, 2.12, .10, .10, (1., .42, .12), 8, kind=LIGHT); P.tube(0, 0, 2.12, 2.22, .42, .05, (.66, .67, .69), 10); P.cat = NONE
def board(x, y, zz, c, s):
    P.fine = True
    P.at(x, y, zz, c, s); P.cat = CAFE; P.show = OPEN; k = art.TILES.index('menu'); P.pic([(-.3, -.22, 0.05), (.3, -.22, 0.05), (.3, 0, .95), (-.3, 0, .95)], 'tile', k); P.pic([(.3, .22, 0.05), (-.3, .22, 0.05), (-.3, 0, .95), (.3, 0, .95)], 'tile', k); P.show = ALWAYS; P.cat = NONE
def bench(x, y, zz, c, s):
    P.fine = True
    P.at(x, y, zz, c, s); [P.box(-.85, -.22 + .15 * i, .42, .85, -.11 + .15 * i, .46, WOOD) for i in range(3)]; [P.box(-.85, .21, .56 + .14 * i, .85, .25, .66 + .14 * i, WOOD) for i in range(2)]; [P.box(e - .03, -.2, 0, e + .03, .24, .42 if k == 0 else .84, IRON) for e in (-.7, .7) for k in (0,)]; [P.box(e - .03, .2, .4, e + .03, .24, .84, IRON) for e in (-.7, .7)]
    for e in (-.45, .45): a = math.atan2(s, c) - math.pi / 2; out.append('seat %.2f %.2f %.2f %.3f %d %d %d' % (x + e * c, y + e * s, zz, a, 3, 9000 + len(out), 2))
def bin_(x, y, zz): P.fine = True; P.at(x, y, zz); P.tube(0, 0, .08, .80, .19, .23, (.16, .22, .18), 8); P.tube(0, 0, .80, .84, .25, .25, (.12, .16, .13), 8)
def crates(x, y, zz, c, s, n=5):
    P.fine = True
    P.at(x, y, zz, c, s); hh = [0, 0]
    for i in range(n): k = i % 2; q = R.normal(0, .03); P.box(-.62 + k * .64 + q, -.2 + q, hh[k], -.04 + k * .64 + q, .2 + q, hh[k] + .27, [(.62, .48, .30), (.30, .42, .50), (.72, .70, .64)][(i // 2) % 3], skip='d'); hh[k] += .28
def stall(x, y, zz, c, s, k, w=2.8):
    """customers on the -y side"""
    P.fine = False
    P.at(x, y, zz, c, s); P.cat = MARKET; h = w / 2; P.box(-h, -.55, .62, h, .55, .72, WOOD, skip='d'); [P.box(a - .03, b - .03, 0, a + .03, b + .03, 2.35 if b > 0 else 2.15, IRON, skip='td') for a in (-h + .05, h - .05) for b in (-.55, .55)]; P.poly([(-h, -.56, .1), (h, -.56, .1), (h, -.56, .70), (-h, -.56, .70)], CLOTHS[k % 5], CLOTH, par=20)
    P.show = OPEN; n = 5; goods = [('arance', 'mele', 'insalata', 'radicchio', 'pomodori'), ('insalata', 'pomodori', 'radicchio', 'arance', 'mele'), ('pesce',) * 5, ('gerani', 'ciclamini', 'gerani', 'ciclamini', 'gerani')][k % 4]
    for i in range(n):
        a, b = -h + .06 + (w - .12) * i / n, -h + .02 + (w - .12) * (i + 1) / n
        for r in (0, 1): y0, y1, z0, z1 = -.52 + r * .5, -.06 + r * .5, .80 + r * .20, .92 + r * .20; P.box(a, y0, .72, b, y1, z0, (.58, .44, .28), skip='dtb'); P.pic([(a, y0, z0), (b, y0, z0), (b, y1, z1), (a, y1, z1)], 'tile', art.TILES.index(goods[(i + r * 2) % 5]))
    P.box(-h + .2, .3, 1.75, -h + .32, .42, 1.87, (1., .85, .6), LIGHT); P.box(h - .32, .3, 1.75, h - .2, .42, 1.87, (1., .85, .6), LIGHT); P.show = ALWAYS; q = CLOTHS[(k * 2 + 1) % 5]; m = 7
    for i in range(m): a, b = -h - .12 + (w + .24) * i / m, -h - .12 + (w + .24) * (i + 1) / m; e = q if i % 2 else (.86, .84, .78); P.poly([(a, -1.0, 2.12), (b, -1.0, 2.12), (b, .75, 2.42), (a, .75, 2.42)], e, CLOTH); P.poly([(b, -1.0, 2.12), (a, -1.0, 2.12), (a, .75, 2.42), (b, .75, 2.42)], np.array(e) * .5, CLOTH); P.poly([(a, -1.0, 1.95), (b, -1.0, 1.95), (b, -1.0, 2.12), (a, -1.0, 2.12)], e, CLOTH, par=70)
    P.cat = NONE; g = lambda lx, ly: (x + lx * c - ly * s, y + lx * s + ly * c); yaw = math.atan2(s, c)
    out.append('seller %.2f %.2f %.2f %.3f %d' % (*g(R.uniform(-.6, .6), 1.0), zz, yaw - math.pi / 2, k % 4))
    for e in (-.85, .05, .9): out.append('buyer %.2f %.2f %.2f %.3f' % (*g(e, -1.05), zz, yaw + math.pi / 2))
def poster(x, y, zz, c, s): P.fine = False; P.at(x, y, zz, c, s); P.box(-.40, -.05, 1.15, .40, 0, 2.15, (.30, .30, .30), skip='b'); P.pic([(-.36, -.055, 1.19), (.36, -.055, 1.19), (.36, -.055, 2.11), (-.36, -.055, 2.11)], 'tile', 1 + R.integers(0, 3))
def edicola(x, y, zz, c, s):
    P.fine = False
    P.at(x, y, zz, c, s); P.cat = SHOP; g = (.12, .26, .22); P.box(-1.5, -.9, 0, 1.5, .9, .75, g, skip='d'); P.box(-1.5, -.86, .75, 1.5, .9, 2.35, np.array(g) * .8, skip='d'); P.box(-1.75, -1.35, 2.35, 1.75, 1.1, 2.50, g); k = art.TILES.index('giornali'); [P.pic([(-1.45 + 1.0 * i, -.92, .80), (-.52 + 1.0 * i, -.92, .80), (-.52 + 1.0 * i, -.88, 2.2), (-1.45 + 1.0 * i, -.88, 2.2)], 'tile', k) for i in (0, 2)]
    P.poly([(-.5, -.88, .95), (.5, -.88, .95), (.5, -.88, 2.2), (-.5, -.88, 2.2)], (1 / 255., 1 / 8., 1.25 / 4), ROOM, [(0, 0), (1, 0), (1, 1), (0, 1)]); P.box(-.6, -1.2, 2.28, .6, -1.1, 2.34, (1., .85, .6), LIGHT); P.cat = NONE; yaw = math.atan2(s, c); [out.append('buyer %.2f %.2f %.2f %.3f' % (x + e * c + 1.55 * s, y + e * s - 1.55 * c, zz, yaw + math.pi / 2)) for e in (-.6, .5)]
def washing(a, b, za, zb):
    P.fine = False
    L = math.hypot(b[0] - a[0], b[1] - a[1]); c, s = (b[0] - a[0]) / L, (b[1] - a[1]) / L; P.at(a[0], a[1], 0, c, s); sag = lambda t: za + (zb - za) * t - .28 * 4 * t * (1 - t); n = 8
    for i in range(n): t0, t1 = i / n, (i + 1) / n; P.box(t0 * L, -.008, min(sag(t0), sag(t1)) - .008, t1 * L, .008, max(sag(t0), sag(t1)) + .008, (.8, .8, .78), skip='lrd')
    x = .5; P.show = DRY
    while x < L - 1.0:
        w = R.choice([.45, .6, 1.1, 1.5]); w = min(w, L - .3 - x); 
        if w < .3: break
        h = .55 if w < .7 else .95; col = [(.92, .92, .90), (.55, .68, .82), (.78, .25, .25), (.90, .84, .60), (.30, .38, .55), (.85, .88, .92)][R.integers(0, 6)]; m = 3
        for r in range(m):
            z0, z1 = -h * (r + 1) / m, -h * r / m; t0, t1 = x / L, (x + w) / L; q = [(x, 0, sag(t0) + z0), (x + w, 0, sag(t1) + z0), (x + w, 0, sag(t1) + z1), (x, 0, sag(t0) + z1)]; P.poly(q, col, CLOTH, par=0); L_ = P.v[(int(math.floor(P.o[0] / 64)), int(math.floor(P.o[1] / 64)))][0]
            for k, e in zip(range(-4, 0), (z0, z0, z1, z1)): v = L_[k]; L_[k] = v[:5] + (int(min(255, -e * 210)),)
        x += w + .10
    P.show = ALWAYS
# ---- where: the houses' walls that look on ground one sees from the water
ZONES = [((-300, 418), 62, 1.0, 1), ((-245, 398), 48, .95, 1), ((-258, 530), 50, .75, 1), ((-285, 545), 45, .7, 0), ((-1290, 790), 130, .8, 1), ((-1230, 690), 90, .6, 1), ((-370, 370), 70, .7, 1), ((260, -20), 190, .8, 1), ((440, 10), 200, .7, 1), ((60, -60), 100, .5, 1), ((-150, -140), 80, .5, 1), ((-820, -60), 90, .5, 1), ((-860, -130), 80, .5, 1)]
def zone(x, y): return max([(q, t) for (c, r, q, t) in ZONES if math.hypot(x - c[0], y - c[1]) < r] or [(.38, 0)])
edges = []
for line in open(D + '/houses.txt'):
    h, t = line.split(':'); h = h.split(); n = [int(q[1:]) for q in h[5:]]; v = np.array(t.split(), float).reshape(-1, 2)[:n[0]]
    if float(h[4]) < 5.5: continue
    area = 0.5 * np.sum(v[:, 0] * np.roll(v[:, 1], -1) - np.roll(v[:, 0], -1) * v[:, 1]); v = v if area > 0 else v[::-1]
    for i in range(len(v)): a, b = v[i], v[(i + 1) % len(v)]; L = math.hypot(*(b - a)); L >= 1.6 and edges.append((a, b, L))
tid = 0; fronts = 0; tables = 0; walls = []
edges.sort(key=lambda e: (round(e[0][0], 1), round(e[0][1], 1)))
for a, b, L in edges:
    c, s = (b - a) / L; nx, ny = s, -c; m = (a + b) / 2       # out of a house whose corners go round to the left: to the right of each side
    if not (X0 + 8 < m[0] < X0 + 2130 and Y0 + 8 < m[1] < Y0 + 1590) or saw(m[0] + nx * 1.6, m[1] + ny * 1.6) < 5 or far[int(m[1] - Y0), int(m[0] - X0)] > 70: continue
    q, busy = zone(*m); t = .35 + R.random() * .5
    while t < L - 2.7:
        w = min(L - t - .3, [3.0, 3.6, 4.4, 5.2][R.integers(0, 4)]); x, y = a + (b - a) * (t + w / 2) / L; zz = z(x + nx * .9, y + ny * .9)
        if w < 2.6: break
        if R.random() > q or not (1.0 < zz < 1.3) or not flat(x + nx * 1.1, y + ny * 1.1, c, s, w / 2, .45): t += 1.2; walls.append((x, y, c, s, zz)); continue
        dp = 0.
        while dp < 14 and not math.isnan(z(x + nx * (dp + .3), y + ny * (dp + .3))) and not taken[ij(x + nx * (dp + .3), y + ny * (dp + .3))]: dp += .25
        r = R.random(); food = r < (.52 if dp > 4.2 else .28)
        if food: k = ['bar', 'ristorante'][int(R.random() < .5)]; si = R.choice([0, 1, 5, 26, 27]) if k == 'bar' else R.choice([2, 3, 4, 2, 28]); cat = CAFE
        else: k, si = [('forno', 7), ('forno', 8), ('vetri', 15), ('vetri', 15), ('maschere', 14), ('maschere', 16), ('abiti', 17), ('abiti', 18), ('frutta', 9), ('frutta', 10), ('farmacia', 11), ('abiti', 30), ('vetri', 23), ('bar', 6), ('vetri', 19), ('abiti', 20)][R.integers(0, 16)]; cat = SHOP
        col = [(.20, .30, .24), (.30, .18, .12), (.16, .20, .28), (.44, .36, .26), (.36, .12, .12), (.62, .60, .54), (.13, .13, .14)][R.integers(0, 7)]; aw = CLOTHS[R.integers(0, 5)]; aw = aw if food or R.random() < .35 else None
        front(x, y, c, s, zz, w, k, int(si), col, cat, aw, (.86, .84, .78)); fronts += 1; take(x + nx * .1, y + ny * .1, c, s, w / 2, .16)
        if si == 11: P.at(x, y, zz, c, s); P.box(w / 2 + .1, -.75, 2.6, w / 2 + .16, -.05, 3.3, IRON); [P.pic([(w / 2 + e, y0, 2.62), (w / 2 + e, y1, 2.62), (w / 2 + e, y1, 3.28), (w / 2 + e, y0, 3.28)], 'tile', 15) for e, y0, y1 in ((.095, -.05, -.73), (.165, -.73, -.05))]
        # tables before it, a passage of two metres and a half left between them and the water
        if food and dp > 4.4 and busy:
            rows = min(3, 1 + int((dp - 4.4) / 1.9)); cols = max(1, int(w / 1.95)); cl = [(.90, .88, .82), (.60, .14, .12), (.55, .50, .44), (.86, .84, .78)][R.integers(0, 4)]; ch = [(.42, .28, .16), (.12, .13, .14), (.70, .68, .62), (.20, .32, .26)][R.integers(0, 4)]; per = R.random() < .6; pc = CLOTHS[R.integers(0, 5)] if R.random() < .5 else (.88, .86, .80)
            for i in range(rows):
                for j in range(cols):
                    u = (j - (cols - 1) / 2) * 1.95; g = 2.25 + i * 1.95 if aw else 1.7 + i * 1.95; px, py = x + c * u + nx * g, y + s * u + ny * g
                    if g > dp - 2.6 or not flat(px, py, c, s, .85, .85): continue
                    table(px, py, z(px, py), c, s, 2 if R.random() < .6 else 3, cl, ch, CAFE, tid, int(k == 'ristorante')); take(px, py, c, s, .42, .42); tid += 1; tables += 1
                    if per and j % 2 == 0 and i > 0 or per and not aw and j % 2 == 0: qx, qy = px + c * .97, py + s * .97; flat(qx, qy, c, s, .1, .1) and (parasol(qx, qy, z(qx, qy), c, s, 1.35, pc, CAFE), take(qx, qy, c, s, .12, .12))
            for e in (-1, 1):
                px, py = x + c * e * (w / 2 + .15) + nx * 1.7, y + s * e * (w / 2 + .15) + ny * 1.7
                if flat(px, py, -s, c, .5, .25, .1): planter(px, py, z(px, py), -s, c); take(px, py, -s, c, .5, .18)
            px, py = x + c * (w / 2 - .4) + nx * 1.0, y + s * (w / 2 - .4) + ny * 1.0
            if flat(px, py, c, s, .3, .2): board(px, py, z(px, py), c, s); take(px, py, c, s, .3, .2)
            if rows > 1: px, py = x - c * (w / 2 - .1) + nx * 3.0, y - s * (w / 2 - .1) + ny * 3.0; flat(px, py, c, s, .2, .2) and (lamp_heat(px, py, z(px, py)), take(px, py, c, s, .2, .2))
        elif k == 'frutta':
            for u in (-w / 2 + .75, w / 2 - .75):
                px, py = x + c * u + nx * .62, y + s * u + ny * .62
                if flat(px, py, c, s, .6, .3): P.at(px, py, z(px, py), c, s); P.cat = SHOP; P.show = OPEN; [(P.box(-.6 + .4 * i, -.28, 0, -.22 + .4 * i, .25, .5, (.58, .44, .28), skip='dt'), P.pic([(-.6 + .4 * i, -.28, .5), (-.22 + .4 * i, -.28, .5), (-.22 + .4 * i, .25, .68), (-.6 + .4 * i, .25, .68)], 'tile', 5 + R.integers(0, 5))) for i in range(3)]; P.show = ALWAYS; P.cat = NONE; take(px, py, c, s, .6, .3)
        elif R.random() < .4: px, py = x + c * (w / 2 + .5) + nx * .35, y + s * (w / 2 + .5) + ny * .35; flat(px, py, c, s, .5, .2) and (planter(px, py, z(px, py), c, s), take(px, py, c, s, .5, .2))
        t += w + .35 + R.random() * (1.0 if q > .6 else 5)
# the market: more stalls in the Erbaria and before the fish hall, in rows along the quay
import itertools
def rot(l, x, y): t = [q.split() for q in open(ASSETS + '/landmarks/landmarks.txt') if q.startswith(l + ' ')][0]; a = math.radians(float(t[3])); return float(t[1]) + x * math.cos(a) - y * math.sin(a), float(t[2]) + x * math.sin(a) + y * math.cos(a), a
ns = 0
for lx in (-15.0, -10.6, -6.4, 5.2, 9.6, 14.0):      # the ones that stand there already: only who sells and who buys
    ly = 4.0 + (.4 if [-15.0, -10.6, -6.4, 5.2, 9.6, 14.0].index(lx) % 2 else 0); x, y, a = rot('rialto_erbaria', lx, ly + 1.25); out.append('seller %.2f %.2f %.2f %.3f %d' % (x, y, 1.1, a - math.pi / 2, 0)); [out.append('buyer %.2f %.2f %.2f %.3f' % (*rot('rialto_erbaria', lx + e, ly - 1.35)[:2], 1.1, a + math.pi / 2)) for e in (-.8, .1, .9)]
for i, (lx, ly) in enumerate(itertools.product(np.arange(-22, 24, 3.7), (8.2, 13.2, 18.2, 23.2))):
    x, y, a = rot('rialto_erbaria', lx, ly); c, s = math.cos(a), math.sin(a)
    if ns < 14 and saw(x, y) > 3 and flat(x, y, c, s, 1.6, 1.5): stall(x, y, z(x, y), c, s, [0, 1, 0, 3, 1, 0][i % 6]); take(x, y, c, s, 1.5, .62); ns += 1
for lx, ly in itertools.product(np.arange(-16, 17, 3.8), (-1.5, 2.5, 6.5)):
    x, y, a = rot('rialto_pescheria', lx, ly); c, s = math.cos(a), math.sin(a)
    if ns < 20 and saw(x, y) > 3 and flat(x, y, c, s, 1.6, 1.5): stall(x, y, z(x, y), c, s, 2); take(x, y, c, s, 1.5, .62); ns += 1
for i in range(6):                                    # the tables that Riva del Vin has already
    for dx, dy in ((-1.2, 3.2), (1.2, 3.4)):
        for a0 in (.3, 2.4, 4.4): x, y, a = rot('rialto_rivavin', -26. + i * 10 + dx + math.cos(a0) * .6, dy + math.sin(a0) * .6); out.append('seat %.2f %.2f %.2f %.3f %d %d %d' % (x, y, 1.1, a + a0 + math.pi, 1, tid, 1))
        tid += 1
for lx in (-10., -4., 2.):
    for e in (-.45, .45): x, y, a = rot('rialto_rivaferro', lx + e, 3.2); out.append('seat %.2f %.2f %.2f %.3f 3 %d 2' % (x, y, 1.1, a - math.pi / 2, 9000 + len(out)))
# posters, benches along the water, bins, crates by the doors, news-stands, washing over the narrow streets
np_ = 0
for x, y, c, s, zz in walls:
    if R.random() < .10 and 1. < zz < 1.4 and not taken[ij(x + s * .5, y - c * .5)]: poster(x + s * .02, y - c * .02, zz, c, s); np_ += 1
ji = np.array([q for q in np.argwhere(seen > 8) if ours(X0 + q[1], Y0 + q[0])]); R.shuffle(ji); nb = nr = nc = ne = nw = 0; got = []
for j, i in ji:
    x, y = X0 + i + .5, Y0 + j + .5; zz = z(x, y) if 9 < i < 2130 and 9 < j < 1590 else float('nan')
    if not (1. < zz < 1.35): continue
    r = room[ij(x, y)]
    if r < 5: continue
    g = np.array([0., 0.])       # which way the water is
    for k in range(16):
        a = k * math.pi / 8
        for d in np.arange(.5, 4.1, .5):
            J, I = ij(x + math.cos(a) * d, y + math.sin(a) * d)
            if not land[J, I]: g += np.array([math.cos(a), math.sin(a)]) / d; break
    l = math.hypot(*g); lonely = all(math.hypot(x - p, y - q) > 17 for p, q in got)
    if l > .6 and nb < 70 and lonely:
        g /= l; c, s = -g[1], g[0]        # the bench looks at the water: its -y is g
        c, s = (g[1] * -1, g[0]); 
        if not np.allclose((s, -c), g): c, s = -c, -s
        if flat(x, y, c, s, 1.0, .9, .9): bench(x, y, zz, c, s); take(x, y, c, s, .9, .28); got.append((x, y)); nb += 1; bx, by = x + c * 1.5, y + s * 1.5; nr < 60 and flat(bx, by, c, s, .3, .3) and (bin_(bx, by, zz), take(bx, by, c, s, .22, .22)); nr += 1
    elif ne < 4 and r > 26 and all(math.hypot(x - p, y - q) > 25 for p, q in got) and zone(x, y)[1]: a = R.random() * 6.28; c, s = math.cos(a), math.sin(a); flat(x, y, c, s, 1.9, 1.7, .8) and (edicola(x, y, zz, c, s), take(x, y, c, s, 1.6, 1.0), got.append((x, y))); ne += (x, y) in got
for x, y, c, s, zz in walls:
    if nc < 60 and R.random() < .12: px, py = x + s * .45, y - c * .45; flat(px, py, c, s, .7, .28) and (crates(px, py, z(px, py), c, s, R.integers(2, 6)), take(px, py, c, s, .7, .26)); nc += 1
lines = []
hs = house[2::4, 2::4]
for a, b, L in edges:
    if L < 5 or nw >= 46 or not (X0 + 14 < (a[0] + b[0]) / 2 < X0 + 2120 and Y0 + 14 < (a[1] + b[1]) / 2 < Y0 + 1580) or max(abs(a - b)) > 60: continue
    c, s = (b - a) / L; nx, ny = s, -c
    for t in np.arange(2, L - 1.5, 3.1):
        x, y = a + (b - a) * t / L
        if saw(x + nx * 2, y + ny * 2) < 4 or R.random() > .5: continue
        d = 1.0
        while d < 9 and not house[ij(x + nx * d, y + ny * d)]: d += .25
        if 2.4 < d < 8.2 and all(math.hypot(x - p, y - q) > 7 for p, q in lines): h = 5.6 + R.random() * 3; washing((x + nx * .1, y + ny * .1), (x + nx * (d - .15), y + ny * (d - .15)), h, h + R.normal(0, .2)); lines.append((x, y)); nw += 1
print(f'{fronts} fronts, {tables} tables, {ns} stalls, {np_} posters, {nb} benches, {nc} crates, {ne} news-stands, {nw} washing lines')
B = b''; H = b''; tv = ti = tb = 0
for (cx, cy), (V, I, J) in sorted(P.v.items()):
    q = np.zeros(len(V), np.dtype([('p', '<i2', 3), ('par', 'u1'), ('k', 'u1'), ('n', 'i1', 3), ('x', 'u1'), ('uv', '<u2', 2), ('c', 'u1', 4)])); q['p'] = np.round((np.array([v[0] for v in V]) - [cx * 64, cy * 64, 0]) * 256); q['n'] = np.round(np.array([v[1] for v in V]) * 127); q['uv'] = np.round(np.array([v[2] for v in V]) * 65535); q['c'][:, :3] = np.round(np.array([v[3] for v in V]) * 255); q['k'] = [v[4] for v in V]; q['par'] = [v[5] for v in V]
    u, inv = np.unique(q, return_inverse=True); K = inv.ravel()[np.array(I + J, int)]; assert len(u) < 65536; z1 = max(v[0][2] for v in V); b = zlib.compress(u.tobytes() + K.astype('<u2').tobytes(), 9); H += struct.pack('<6if', cx, cy, len(u), len(I), len(K), len(b), z1); B += b; tv += len(u); ti += len(K); tb += len(I)
open(ASSETS + '/town/things.bin', 'wb').write(b'TTH2' + struct.pack('<i', len(P.v)) + H + B); open(D + '/places.txt', 'w').write('\n'.join(out)); print(len(P.v), 'squares', tv, 'vertices', ti // 3, 'triangles', tb // 3, 'of them large', os.path.getsize(ASSETS + '/town/things.bin'), 'bytes')
