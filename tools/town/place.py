"""Where the shops, the tables, the stalls and the small things of the quays go, on the ground tools/town/ground.c found, and what they are made of.
Usage: python3 place.py DIR ASSETS -> ASSETS/town/things.bin (the meshes, in squares of 64 m, each deflated: its large things first, then what is only drawn close by), DIR/places.txt (for plan.cpp: what stands in the way, seats, doors, sellers, buyers) """
import sys, os, struct, math, zlib, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import art
D, ASSETS = sys.argv[1:3]; AREA = sys.argv[3] if len(sys.argv) > 3 else 'centro'          # which of core/TownAreas
import re; A_ = {m[0]: (float(m[1]), float(m[2]), int(m[3]), int(m[4])) for m in re.findall(r'Area\("(\w+)", (-?[\d.]+)f, (-?[\d.]+)f, (\d+), (\d+)\)', open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/src/main/java/com/blazebaal/venice/core/TownAreas.kt')).read())}
X0, Y0, GW, GH = A_[AREA]; NX, NY = GW * 4, GH * 4; ISLE = AREA != 'centro'
floor = np.fromfile(D + '/floor.f32', np.float32).reshape(NY, NX); room = np.fromfile(D + '/room.u8', np.uint8).reshape(NY, NX); seen = np.fromfile(D + '/seen.u8', np.uint8).reshape(GH, GW); far = np.fromfile(D + '/far.u8', np.uint8).reshape(GH, GW); house = np.fromfile(D + '/house.u8', np.uint8).reshape(NY, NX); land = np.fromfile(D + '/land.bin', np.uint8).reshape(NY, NX)
kit_ = zlib.decompress(open(ASSETS + '/town/kit.bin', 'rb').read()); KIT_NAMES = [kit_[16 + i * 68:36 + i * 68].split(b'\0')[0].decode() for i in range(struct.unpack_from('<i', kit_, 4)[0])]
taken = np.zeros((NY, NX), bool); R = np.random.default_rng(26)
def ij(x, y): return int((y - Y0) * 4), int((x - X0) * 4)
def z(x, y): j, i = ij(x, y); return float(floor[j, i]) if 0 <= j < NY and 0 <= i < NX else float('nan')
def ours(x, y): return y < np.interp(x, [-1960, -1440, -1000, -600, -100, 250], [-480, -485, -640, -760, -600, -470]) if AREA == 'giudecca' else ISLE or not (y < np.interp(x, [-1960, -1440, -1000, -600, -100, 250], [-480, -485, -640, -760, -600, -470])) and not (x > 200 and y > 1100) and not (x > 330 and y < -300) and not (x < -1380 and -330 < y < 560) and not (x > 60 and y > 1080 - .80 * (x - 60) - 190 and x > 200)
def saw(x, y):
    if not ours(x, y): return 0
    j, i = int(y - Y0), int(x - X0); return int(seen[j, i]) if 0 <= j < GH and 0 <= i < GW else 0
def flat(x, y, c, s, hl, hw, m=0.0):
    """a rectangle about (x, y), long side along (c, s): all of it level ground nobody has taken"""
    a = np.arange(-hl - m, hl + m + 0.01, 0.24); b = np.arange(-hw - m, hw + m + 0.01, 0.24); A, B = np.meshgrid(a, b); J = ((y + A * s + B * c - Y0) * 4).astype(int); I = ((x + A * c - B * s - X0) * 4).astype(int)
    if J.min() < 0 or I.min() < 0 or J.max() >= NY or I.max() >= NX: return False
    f = floor[J, I]; return not (np.isnan(f).any() or f.max() - f.min() > 0.06 or taken[J, I].any())
def take(x, y, c, s, hl, hw):
    a = np.arange(-hl, hl + 0.01, 0.2); b = np.arange(-hw, hw + 0.01, 0.2); A, B = np.meshgrid(a, b); taken[((y + A * s + B * c - Y0) * 4).astype(int), ((x + A * c - B * s - X0) * 4).astype(int)] = True; out.append('box %.2f %.2f %.4f %.4f %.2f %.2f' % (x, y, c, s, hl, hw))
out = []
SHOP, CAFE, MARKET, NONE = range(4)
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'kit')); import sheet as SH
MODELS = [KIT_NAMES[i] for i in range(len(KIT_NAMES))]; put_ = []
S = lambda h: tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)); WHITE = S('ffffff')
def put(model, x, y, zz, c=1., s=0., tint=WHITE, tint2=WHITE, pic=None, room=0, cat=NONE, long=1.):
    """a thing of the kit (tools/town/kit/kit.py), its x along (c, s)"""
    assert .2 < long < 1.99
    if math.isnan(zz) or math.isnan(x): print('no ground', model, round(x), round(y)); return
    if pic and len(pic) > 2: l, u0, v0, u1, v1 = SH.cell(*pic[:2]); q = pic[2]; hu, hv = (u1 - u0) / 2, (v1 - v0) / 2; u0 += hu * (q % 2); v0 += hv * (q // 2); u1, v1 = u0 + hu, v0 + hv
    else: l, u0, v0, u1, v1 = SH.cell(*pic) if pic else (0, 0, 0, 1, 1)
    put_.append((MODELS.index(model), cat, room, long, x, y, zz, math.atan2(s, c), tint, tint2, l, (u0, v0, u1, v1)))
SEAT = .86       # from the table's middle: room to stand up between chair and table
ROOMS = ['caffe', 'bacaro', 'ristorante', 'pasticceria', 'forno', 'gelateria', 'vetri', 'maschere', 'abiti', 'libreria', 'alimentari', 'farmacia', 'antichita', 'gioielli']
# what a shop is: the sign (art.SIGNS), the room behind it, how its front is made, whether tables stand before it
FOOD = [(0, 'caffe', 'antico legno'), (1, 'bacaro', 'legno pietra'), (5, 'bacaro', 'legno'), (26, 'caffe', 'ferro pietra'), (27, 'bacaro', 'legno antico'), (2, 'ristorante', 'legno pietra'), (3, 'ristorante', 'pietra legno'), (4, 'ristorante', 'antico pietra'), (28, 'forno', 'ferro pietra'), (6, 'gelateria', 'ferro pietra'), (7, 'pasticceria', 'antico legno')]
SHOPS = [(8, 'forno', 'legno pietra'), (15, 'vetri', 'pietra ferro'), (15, 'vetri', 'pietra'), (14, 'maschere', 'legno antico'), (16, 'maschere', 'ferro pietra'), (17, 'abiti', 'pietra ferro'), (18, 'abiti', 'pietra legno'), (9, 'alimentari', 'legno'), (10, 'alimentari', 'legno pietra'), (11, 'farmacia', 'antico pietra'), (13, 'libreria', 'legno antico'), (20, 'libreria', 'legno pietra'), (30, 'abiti', 'pietra legno'), (23, 'gioielli', 'ferro pietra antico'), (19, 'antichita', 'legno antico'), (6, 'gelateria', 'ferro'), (31, 'libreria', 'legno'), (12, 'caffe', 'pietra ferro'), (7, 'pasticceria', 'antico legno')]
PAINT = [S(h) for h in ('4d6b5a', '6b2f2a', '4a5a70', 'b8a888', '7a5a40', '3c4a44', '8a7a5a', '5a3a48', '6f8a86', '9c3b2e')]; AWN = [S(h) for h in ('7a1f22', '2f4f40', 'd8cdb4', '30435f', '8a4a2a', 'c9b98f', '5a1f2a')]; CLOTHS = [S(h) for h in ('f2eee4', '8f2a26', 'e8dcc0', 'f2eee4', '3f5f50', 'd9c07a')]
last = {}
def differ(key, l):
    """one of the list that is not what its neighbour has"""
    k = int(R.integers(0, len(l))); k = (k + 1) % len(l) if last.get(key) == k else k; last[key] = k; return l[k]
named = []; KIN = dict(caffe=(0, 26), bacaro=(1, 5, 27), ristorante=(2, 3, 4), abiti=(17, 18, 30), libreria=(13, 20, 31), forno=(8, 28), alimentari=(9, 10), maschere=(14, 16))
WIDE = (3.0, 3.6, 4.4, 5.2)
def cuts(w): h = w / 2; return [-h, -h + (w - 1.0) / 2, -h + (w - 1.0) / 2 + 1.0, h] if w > 3.2 else [-h, h - 1.0, h]
def front(x, y, c, s, zz, w, sign, room, style, col, cat, awn):
    """a shop's front: x along the wall, the street at -y; the door in the plan's list"""
    for alt in [q[0] for q in FOOD + SHOPS if q[1] == room and q[0] in KIN.get(room, ())]:      # never the same word twice in one glance
        if all(q[2] != sign or math.hypot(q[0] - x, q[1] - y) > 45 for q in named): break
        sign = alt
    named.append((x, y, sign)); ww = '%d' % round(w * 10); put(f'fronte_{style}_{ww}', x, y, zz, c, s, tint=col, pic=('sign', sign), room=ROOMS.index(room), cat=cat); q = cuts(w); m = (q[1] + q[2]) / 2
    if awn is not None: put(f'tenda_{awn[0]}_{ww}', x, y, zz - .02, c, s, tint=awn[1], cat=cat)
    out.append('door %.2f %.2f %.4f %.4f %d %s' % (x + m * c, y + m * s, s, -c, cat, art.SIGNS[sign][0].split()[0]))
def table(x, y, zz, c, s, seats, kind, cloth, chair, col, cat, tid, eat):
    put(f'tavolo_{kind}_{seats}', x, y, zz, c, s, tint=cloth, cat=cat)
    for i in range(seats): a = math.pi * 2 * i / seats + (math.pi / 2 if seats == 2 else .5); lx, ly = math.cos(a) * SEAT, math.sin(a) * SEAT; w = math.atan2(s, c) + a + math.pi; px, py = x + lx * c - ly * s, y + lx * s + ly * c; put('sedia_' + chair, px, py, zz, math.cos(w), math.sin(w), tint=col, cat=cat); out.append('seat %.2f %.2f %.2f %.3f %d %d %d' % (px, py, zz, w, cat, tid, eat))
def bench(x, y, zz, c, s):
    put('panchina', x, y, zz, c, s)
    for e in (-.45, .45): a = math.atan2(s, c) - math.pi / 2; out.append('seat %.2f %.2f %.2f %.3f %d %d %d' % (x + e * c, y + e * s, zz, a, 3, 9000 + len(out), 2))
G = {n: i for i, n in enumerate(SH.GOODS)}; FISH = ('branzini', 'orate', 'triglie', 'sarde', 'gamberi', 'vongole', 'seppie', 'salmone', 'ghiaccio'); GREEN = ('arance', 'mandarini', 'mele', 'limoni', 'pere', 'melograni', 'kiwi', 'cipolle', 'patate', 'pomodori', 'radicchio', 'tardivo', 'insalata', 'carciofi', 'zucche', 'melanzane', 'zucchine', 'carote', 'finocchi', 'banane')
BOX = dict(pomodori='piccola', mandarini='piccola', triglie='piccola', patate='piccola', cipolle='piccola', kiwi='piccola', insalata='foglie', radicchio='foglie', tardivo='foglie', carciofi='tonda', zucchine='lunga', carote='lunga', banane='lunga', finocchi='foglie')
def tray(x, y, zz, c, s, n, cat): put('cassetta_pesce' if n in FISH else 'cassetta_' + BOX.get(n, 'tonda'), x, y, zz, c, s, pic=('goods', G[n]), cat=cat)
CARD = dict(radicchio=(12, 0), tardivo=(12, 0), carciofi=(12, 1), mele=(12, 2), zucche=(12, 3), insalata=(13, 0), limoni=(13, 1), finocchi=(13, 2), patate=(13, 3), branzini=(14, 0), orate=(14, 1), seppie=(14, 2), sarde=(14, 3))      # whose card it is (kit/sheet.py)
def goods(k, n):
    l = list(FISH if k == 2 else ('fiori',) if k == 3 else GREEN); return [l[i % len(l)] for i in (R.permutation(len(l))[:n] if len(l) >= n else range(n))]
def folk(x, y, zz, c, s, k, behind=1.0, before=1.15):
    g = lambda lx, ly: (x + lx * c - ly * s, y + lx * s + ly * c); yaw = math.atan2(s, c); out.append('seller %.2f %.2f %.2f %.3f %d' % (*g(R.uniform(-.6, .6), behind), zz, yaw - math.pi / 2, k))
    for e in (-.85, .05, .9): out.append('buyer %.2f %.2f %.2f %.3f' % (*g(e, -before), zz, yaw + math.pi / 2))
def stall(x, y, zz, c, s, k):
    """a stall with its canvas, who buys at -y: two steps of five trays, prices, empty crates behind"""
    put('banco_pesce' if k == 2 else 'banco_verdura', x, y, zz, c, s, tint=differ('banco', [S('4f6f5c'), S('58725a'), S('6b5240')]), tint2=differ('telo', [S('d9cfb6'), S('46665a'), S('c9b48a'), S('7d2a28')]), cat=MARKET); l = goods(k, 10); l = [GREEN[i] for i in np.random.default_rng(int(abs(x * 7 + y))).permutation(len(GREEN))[:10]] if k == 3 else l; g = lambda lx, ly: (x + lx * c - ly * s, y + lx * s + ly * c)
    for i in range(10): lx, r = -1.12 + .56 * (i % 5), i // 5; px, py = g(lx, -.40 + .40 * r); tray(px, py, zz + .705 + .20 * r, c, s, l[i], MARKET); i % 2 == r and k != 2 and R.integers(0, 2); l[i] in CARD and put('cartello', *g(lx + .08, -.24 + .40 * r), zz + .82 + .20 * r, c, s, pic=('small', *CARD[l[i]]), cat=MARKET)
    put('cassette_vuote' if k != 2 else 'polistirolo', *g(R.choice([-1.05, 1.05]), 1.62), zz, c, s, cat=NONE); folk(x, y, zz, c, s, k)
def fishcounter(x, y, zz, c, s):
    """in the Pescheria: a marble slab of trays on ice"""
    g = lambda lx, ly: (x + lx * c - ly * s, y + lx * s + ly * c); put('banco_marmo', x, y, zz, c, s, cat=MARKET); l = goods(2, 9) + goods(2, 9)
    for i in range(18): q = i % 6; r = i // 6; tray(*g(-1.42 + .568 * q, -.41 + .385 * r), zz + .75 + (.02 + .385 * r) * .20, c, s, l[i], MARKET); l[i] in CARD and put('cartello', *g(-1.42 + .568 * q, -.28 + .385 * r), zz + .86 + .077 * r, c, s, pic=('small', *CARD[l[i]]), cat=MARKET)
    folk(x, y, zz, c, s, 2, 1.25, 1.2)
def edicola(x, y, zz, c, s): put('edicola', x, y, zz, c, s, cat=SHOP, room=ROOMS.index('libreria')); yaw = math.atan2(s, c); [out.append('buyer %.2f %.2f %.2f %.3f' % (x + e * c + 1.65 * s, y + e * s - 1.65 * c, zz, yaw + math.pi / 2)) for e in (-.6, .5)]
def washing(a, b, zz): L = math.hypot(b[0] - a[0], b[1] - a[1]); l = 3 if L < 4 else 5 if L < 6 else 7; put(f'bucato_{l}_{R.integers(0, 2)}', (a[0] + b[0]) / 2, (a[1] + b[1]) / 2, zz, (b[0] - a[0]) / L, (b[1] - a[1]) / L, long=L / l)
# ---- where: the houses' walls that look on ground one sees from the water
# Cannaregio: the canal with its market, the Misericordia and the Ormesini where one drinks by the water; the Zattere, long and sunny; the Fondamente Nove
ZONES = [((-1250, 1230), 130, .70, 1), ((-1090, 1110), 90, .75, 1), ((-900, 1310), 130, .70, 1), ((-700, 1240), 120, .82, 1), ((-540, 1150), 110, .62, 1), ((-1200, -420), 200, .42, 1), ((-950, -530), 140, .58, 1), ((-780, -570), 120, .42, 1), ((-550, -620), 150, .30, 1), ((60, 1010), 200, .45, 1), ((-1330, -680), 160, .35, 1), ((-300, 418), 62, 1.0, 1), ((-245, 398), 48, .95, 1), ((-258, 530), 50, .75, 1), ((-285, 545), 45, .7, 0), ((-1290, 790), 130, .8, 1), ((-1230, 690), 90, .6, 1), ((-370, 370), 70, .7, 1), ((260, -20), 190, .8, 1), ((440, 10), 200, .7, 1), ((60, -60), 100, .5, 1), ((-150, -140), 80, .5, 1), ((-820, -60), 90, .5, 1), ((-860, -130), 80, .5, 1)]
if AREA == 'giudecca': ZONES = [((-1050, -790), 130, .62, 1), ((-1330, -680), 130, .50, 1), ((-600, -900), 160, .45, 1), ((-100, -790), 130, .45, 1)]
if AREA == 'murano': ZONES = [((890, 2030), 110, .80, 1), ((1000, 2170), 110, .85, 1), ((1075, 2330), 90, .75, 1), ((1240, 2420), 140, .55, 1), ((1010, 2470), 120, .50, 1), ((1400, 2330), 120, .40, 1), ((1180, 2080), 60, .6, 1)]
if AREA == 'lido': ZONES = [((2350, -1790), 150, .75, 1), ((2560, -1730), 150, .45, 1)]
def zone(x, y): return max([(q, t) for (c, r, q, t) in ZONES if math.hypot(x - c[0], y - c[1]) < r] or [(.08 if ISLE else .38, 0)])
edges = []
for line in open(D + '/houses.txt'):
    h, t = line.split(':'); h = h.split(); n = [int(q[1:]) for q in h[5:]]; v = np.array(t.split(), float).reshape(-1, 2)[:n[0]]
    if float(h[4]) < 5.5: continue
    area = 0.5 * np.sum(v[:, 0] * np.roll(v[:, 1], -1) - np.roll(v[:, 0], -1) * v[:, 1]); v = v if area > 0 else v[::-1]
    for i in range(len(v)): a, b = v[i], v[(i + 1) % len(v)]; L = math.hypot(*(b - a)); L >= 1.6 and edges.append((a, b, L))
def rot(l, x, y): t = [q.split() for q in open(ASSETS + '/landmarks/landmarks.txt') if q.startswith(l + ' ')][0]; a = math.radians(float(t[3])); return float(t[1]) + x * math.cos(a) - y * math.sin(a), float(t[2]) + x * math.sin(a) + y * math.cos(a), a
# the ways of the gondola ferries' passengers (core/FerryStops) stay free
for l in open(D + '/ferry.txt') if os.path.exists(D + '/ferry.txt') else ():
    q = np.array(l.split(), float).reshape(-1, 2)
    for a, b in zip(q, q[1:]):
        for t in np.arange(0, 1.001, .3 / max(.3, math.hypot(*(b - a)))): x, y = a + (b - a) * t; (X0 + 2 < x < X0 + NX / 4 - 2 and Y0 + 2 < y < Y0 + NY / 4 - 2) and taken.__setitem__((slice(int((y - .8 - Y0) * 4), int((y + .8 - Y0) * 4) + 1), slice(int((x - .8 - X0) * 4), int((x + .8 - X0) * 4) + 1)), True)
# what the map itself knows: benches, wells, lamps, bins, fountains, each where it is in the city (CityMesher leaves them to us in here)
def at_map(k, x, y, d):
    if not (X0 + 8 < x < X0 + GW - 8 and Y0 + 8 < y < Y0 + GH - 8): return
    if house[ij(x, y)]: return
    zz = 1.1; q = float(floor[ij(x, y)]); zz = q if 1. < q < 1.4 else 1.1; san = -60 < x < 640 and -260 < y < 60
    if d >= 0: yaw = math.radians(90 - d)
    else: yaw = max((float(room[ij(x + math.cos(a) * 1.6, y + math.sin(a) * 1.6)]) + .01 * a, a) for a in np.arange(8) * math.pi / 4)[1] + math.pi / 2        # its face to where there is room
    c, s = math.cos(yaw), math.sin(yaw); name = {1: 'panchina', 2: 'pozzo', 5: 'lampione_tre' if san else 'lampione', 8: 'cestino', 9: 'fontana'}[k]; hl, hw = {1: (.9, .28), 2: (1.05, 1.05), 5: (.22, .22), 8: (.22, .22), 9: (.4, .4)}[k]
    if k == 1 and flat(x, y, c, s, .8, .25): bench(x, y, zz, c, s)
    else: put(name, x, y, zz, c, s)
    take(x, y, c, s, hl, hw)
for l in open(D + '/points.txt'): q = l.split(); k = int(q[0]); k in (1, 2, 5, 8, 9) and at_map(k, float(q[1]), float(q[2]), float(q[3]))
for q in [] if ISLE else ([('rialto_erbaria', x, 1.4) for x in (-9., 9.)] + [('rialto_rivavin', x, 1.3) for x in (-28., -8., 12., 28.)] + [('rialto_rivaferro', x, 1.2) for x in (-16., 0., 16.)]): x, y, a = rot(*q); at_map(5, x, y, -1)
# the news-stands and booths of the map (CityMesher.kiosk leaves them out by the same rule), and the souvenir carts of the Molo
nk = 0
for line in open(D + '/houses.txt'):
    h, t = line.split(':'); h = h.split(); n = int(h[5][1:]); v = np.array(t.split(), float).reshape(-1, 2)[:n]; ar = abs(.5 * np.sum(v[:, 0] * np.roll(v[:, 1], -1) - np.roll(v[:, 0], -1) * v[:, 1]))
    if float(h[4]) > 4.01 or not 5 <= ar <= 17 or not (X0 + 8 <= v[0, 0] <= X0 + GW - 8 and Y0 + 8 <= v[0, 1] <= Y0 + GH - 8): continue
    if n > 6 or not all(land[ij(*(v.mean(0) + (a_, b_)))] for a_ in (-1.7, 1.7) for b_ in (-1.7, 1.7)): continue         # (the round ones half over the water: gone)
    if max((saw(*(v.mean(0) + (a_, b_))) for a_ in (-3.5, 0, 3.5) for b_ in (-3.5, 0, 3.5)), default=0) < 12: continue        # (a shed in a yard: nobody misses it)
    e = max(((v[(i + 1) % n] - v[i]) for i in range(n)), key=lambda d: math.hypot(*d)); L = math.hypot(*e); c, s = e / L; m = v.mean(0); r2 = [float(room[ij(m[0] + k_ * s * 3.2, m[1] - k_ * c * 3.2)]) for k_ in (1, -1)]; (c, s) = (c, s) if r2[0] >= r2[1] else (-c, -s); put('edicola', m[0], m[1], 1.1, c, s, cat=SHOP, room=ROOMS.index('libreria'), long=min(1.25, max(.75, L / 3.1))); nk += 1
print(nk, 'booths')
tid = 0; fronts = 0; tables = 0; walls = []
edges.sort(key=lambda e: (round(e[0][0], 1), round(e[0][1], 1)))
for a, b, L in edges:
    c, s = (b - a) / L; nx, ny = s, -c; m = (a + b) / 2       # out of a house whose corners go round to the left: to the right of each side
    if not (X0 + 8 < m[0] < X0 + GW - 10 and Y0 + 8 < m[1] < Y0 + GH - 10) or saw(m[0] + nx * 1.6, m[1] + ny * 1.6) < 5 or far[int(m[1] - Y0), int(m[0] - X0)] > 70: continue
    q, busy = zone(*m); t = .35 + R.random() * .5
    while t < L - 2.7:
        w = min(L - t - .3, [3.0, 3.6, 4.4, 5.2][R.integers(0, 4)])
        if w < 3.0: break
        w = max(q_ for q_ in WIDE if q_ <= w + 1e-6); x, y = a + (b - a) * (t + w / 2) / L; zz = z(x + nx * .9, y + ny * .9)
        if R.random() > q or not (1.0 < zz < 1.3) or not flat(x + nx * 1.1, y + ny * 1.1, c, s, w / 2, .45): t += 1.2; walls.append((x, y, c, s, zz)); continue
        dp = 0.
        while dp < 14 and not math.isnan(z(x + nx * (dp + .3), y + ny * (dp + .3))) and not taken[ij(x + nx * (dp + .3), y + ny * (dp + .3))]: dp += .25
        food = R.random() < (.56 if dp > 4.2 else .28); si, k, st = differ('shop', ([q_ for q_ in FOOD if q_[1] in ('bacaro', 'ristorante')] if AREA == 'giudecca' or AREA == 'centro' and y > 1060 else [q_ for q_ in FOOD if q_[1] in ('gelateria', 'caffe', 'ristorante')] if AREA == 'lido' or y < -330 else FOOD) if food else [q_ for q_ in SHOPS if q_[1] in ('vetri', 'gioielli', 'maschere', 'antichita', 'alimentari')] + [(15, 'vetri', s_) for s_ in ('pietra ferro', 'legno pietra', 'antico', 'pietra legno', 'ferro')] if AREA == 'murano' else [q_ for q_ in SHOPS if q_[1] not in ('maschere', 'vetri', 'gioielli')] if AREA == 'giudecca' else SHOPS); st = R.choice(st.split()); cat = CAFE if food else SHOP; col = differ('paint', PAINT); eat = k in ('ristorante', 'forno')
        aw = ('righe' if R.random() < .22 else 'unita', differ('awn', AWN)) if (food and R.random() < .8 or R.random() < .30) and (dp > 2.6) else None
        front(x, y, c, s, zz, w, si, k, st, col, cat, aw); fronts += 1; take(x + nx * .1, y + ny * .1, c, s, w / 2, .16)
        if si == 11: put('croce', x + c * (w / 2 + .12), y + s * (w / 2 + .12), zz + 2.95, c, s, cat=SHOP)
        if si == 12: put('insegna_t', x + c * (w / 2 + .12), y + s * (w / 2 + .12), zz + 2.8, c, s, cat=SHOP)
        if k == 'ristorante' and w < L - t - .6: put('listino', x + c * (w / 2 + .30), y + s * (w / 2 + .30), zz + 1.45, c, s, pic=('small', 1))
        # tables before it, a passage of two metres and a half left between them and the water
        if food and dp > 4.4 and busy:
            rows = min(3, 1 + int((dp - 4.4) / 1.9)); cols = max(1, int(w / 1.95)); kind = 'tovaglia' if k == 'ristorante' else 'marmo'; cl = differ('cloth', CLOTHS); ch = differ('chair', ['bistrot', 'intreccio', 'ferro'] if kind == 'marmo' else ['intreccio', 'bistrot']); cc = {'bistrot': S('b08a68'), 'intreccio': WHITE, 'ferro': differ('steel', [S('5a7a6a'), S('9a3a34'), S('4a4e52'), S('c8c4b8')])}[ch]; per = R.random() < .62; pc = differ('parasol', [S('efe8d8'), S('8a2624'), S('efe8d8'), S('3f5a4a')])
            for i in range(rows):
                for j in range(cols):
                    u = (j - (cols - 1) / 2) * 1.95; g = 2.25 + i * 1.95 if aw else 1.7 + i * 1.95; px, py = x + c * u + nx * g, y + s * u + ny * g
                    if g > dp - 2.6 or not flat(px, py, c, s, .85, .85): continue
                    ta = R.normal(0, .06); table(px, py, z(px, py), math.cos(math.atan2(s, c) + ta), math.sin(math.atan2(s, c) + ta), 2 if R.random() < .6 else 3, kind, cl, ch, cc, CAFE, tid, int(eat)); take(px, py, c, s, .42, .42); tid += 1; tables += 1
                    if per and j % 2 == 0 and i > 0 or per and not aw and j % 2 == 0: qx, qy = px + c * .97, py + s * .97; flat(qx, qy, c, s, .1, .1) and (put('ombrellone', qx, qy, z(qx, qy), c, s, tint=pc, cat=CAFE), take(qx, qy, c, s, .30, .30))
            pl = differ('fioriera', ['fioriera_ciclamini', 'fioriera_edera', 'fioriera_bosso'])
            for e in (-1, 1):
                px, py = x + c * e * (w / 2 + .15) + nx * 1.7, y + s * e * (w / 2 + .15) + ny * 1.7
                if flat(px, py, -s, c, .5, .25, .1): put(pl, px, py, z(px, py), -s, c); take(px, py, -s, c, .5, .18)
            px, py = x + c * (w / 2 - .4) + nx * 1.0, y + s * (w / 2 - .4) + ny * 1.0
            if flat(px, py, c, s, .3, .2): put('lavagna', px, py, z(px, py), c, s, cat=CAFE); take(px, py, c, s, .3, .2)
            if rows > 1: px, py = x - c * (w / 2 - .1) + nx * 3.0, y - s * (w / 2 - .1) + ny * 3.0; flat(px, py, c, s, .2, .2) and (put('stufa', px, py, z(px, py), cat=CAFE), take(px, py, c, s, .24, .24))
        elif k == 'bacaro' and dp > (2.7 if y > 1060 else 3.4):          # barrels to stand at
            for u in (-w / 2 + .55, w / 2 - .55):
                px, py = x + c * u + nx * 1.05, y + s * u + ny * 1.05
                if flat(px, py, c, s, .42, .42): put('botte', px, py, z(px, py), c, s, cat=CAFE); take(px, py, c, s, .40, .40); [put('sgabello', px + math.cos(q_) * .66, py + math.sin(q_) * .66, z(px, py), math.cos(q_), math.sin(q_), cat=CAFE) for q_ in (math.atan2(ny, nx) + .9, math.atan2(ny, nx) - .9)]
        elif k == 'alimentari':
            for u in (-w / 2 + .75, w / 2 - .75):
                px, py = x + c * u + nx * .62, y + s * u + ny * .62
                if flat(px, py, c, s, .6, .3): [(put('cassette_vuote', px, py, z(px, py), c, s, cat=SHOP, long=.92) if i == 0 else None, tray(px + c * (-.29 + .58 * (i % 2)), py + s * (-.29 + .58 * (i % 2)), z(px, py) + .59, c, s, n, SHOP)) for i, n in enumerate(goods(0, 2))]; take(px, py, c, s, .6, .3)
        elif R.random() < .45: e = R.choice([-1, 1]); px, py = x + c * e * (w / 2 + .45) + nx * .35, y + s * e * (w / 2 + .45) + ny * .35; flat(px, py, c, s, .3, .3) and (put('vaso_ulivo', px, py, z(px, py), c, s), take(px, py, c, s, .28, .28))
        t += w + .35 + R.random() * (1.0 if q > .6 else 5)
# the market: more stalls in the Erbaria and before the fish hall, in rows along the quay
import itertools
ns = 0
if not ISLE:
    for i, (lx, ly) in enumerate(itertools.product(np.arange(-22, 24, 3.7), (3.6, 8.4, 13.2, 18.2, 23.2))):
        x, y, a = rot('rialto_erbaria', lx, ly); c, s = math.cos(a), math.sin(a)
        if ns < 20 and saw(x, y) > 3 and flat(x, y, c, s, 1.6, 1.5): stall(x, y, z(x, y), c, s, [0, 1, 0, 3, 1, 0, 0][i % 7]); take(x, y, c, s, 1.5, .62); ns += 1
    for lx, ly in itertools.product(np.arange(-16, 17, 3.8), (-1.5, )):
        x, y, a = rot('rialto_pescheria', lx, ly); c, s = math.cos(a), math.sin(a)
        if ns < 24 and saw(x, y) > 3 and flat(x, y, c, s, 1.6, 1.5): stall(x, y, z(x, y), c, s, 2); take(x, y, c, s, 1.5, .62); ns += 1
    # in the hall of the Pescheria: two rows of counters, one a bay, the red canvas in the arches on the canal (tools/blender/rialto/market.py: six bays of 5.67 m)
    for i in range(6):
        cx = -17 + (i + .5) * 34 / 6
        for ly, t in ((5.2, 0), (10.8, math.pi)):
            x, y, a = rot('rialto_pescheria', cx + (.3 if i % 2 else -.3), ly); a += t; c, s = math.cos(a), math.sin(a); zz = z(x, y); zz = zz if 1. < zz < 1.4 else 1.1; fishcounter(x, y, zz, c, s); take(x, y, c, s, 1.75, .62); ns += 1
        x, y, a = rot('rialto_pescheria', cx, 1.9); put(('tenda_pescheria', 'pesce_tenda_legata', 'pesce_tenda_alta')[(0, 1, 2, 0, 2, 1)[i]], x, y, 4.45, math.cos(a), math.sin(a), long=4.86 / 3.1)
    for i in range(6):                                    # Riva del Vin: tables under parasols along the water
        for dx, dy in ((-1.2, 3.2), (1.2, 3.4)):
            x, y, a = rot('rialto_rivavin', -26. + i * 10 + dx, dy); c, s = math.cos(a), math.sin(a)
            if flat(x, y, c, s, .8, .8): table(x, y, z(x, y), c, s, 3 if (i + (dx > 0)) % 2 else 2, 'tovaglia' if i % 3 == 0 else 'marmo', CLOTHS[i % 3 and 0], ['intreccio', 'bistrot', 'ferro'][i % 3], [WHITE, S('b08a68'), S('5a7a6a')][i % 3], CAFE, tid, int(i % 3 == 0)); take(x, y, c, s, .42, .42); tid += 1; tables += 1
        x, y, a = rot('rialto_rivavin', -26. + i * 10, 3.3); c, s = math.cos(a), math.sin(a); flat(x, y, c, s, .1, .1) and (put('ombrellone', x, y, z(x, y), c, s, tint=S('efe8d8') if i % 2 else S('8a2624'), cat=CAFE), take(x, y, c, s, .3, .3))
        x, y, a = rot('rialto_rivavin', -26. + i * 10 + 4.6, 2.65); c, s = math.cos(a), math.sin(a); flat(x, y, c, s, .5, .2) and (put(['fioriera_ciclamini', 'fioriera_bosso'][i % 2], x, y, z(x, y), c, s), take(x, y, c, s, .52, .18))
    for i in range(17):          # the café under the Libreria: two rows along the Piazzetta, looking at the Palace
        for j in range(2):
            x, y = 16 + .365 * (13 + 2.6 * i) + .931 * (2.6 + 2.1 * j), -8 - .931 * (13 + 2.6 * i) + .365 * (2.6 + 2.1 * j); c, s = .365, -.931
            if flat(x, y, c, s, .8, .8): table(x, y, z(x, y), c, s, 2 if (i + j) % 3 else 3, 'marmo', WHITE, 'intreccio', WHITE, CAFE, tid, 0); take(x, y, c, s, .42, .42); tid += 1; tables += 1
        if i % 4 == 0: x, y = 16 + .365 * (14.3 + 2.6 * i) + .931 * 3.6, -8 - .931 * (14.3 + 2.6 * i) + .365 * 3.6; flat(x, y, 1, 0, .2, .2) and (put('stufa', x, y, z(x, y), cat=CAFE), take(x, y, 1, 0, .24, .24))
    for e in (11.2, 55.5): x, y = 16 + .365 * e + .931 * 3.6, -8 - .931 * e + .365 * 3.6; flat(x, y, .931, .365, .9, .3) and [(put('fioriera_bosso', x + o_ * .931, y + o_ * .365, z(x, y), .931, .365), take(x + o_ * .931, y + o_ * .365, .931, .365, .5, .18)) for o_ in (-.62, .62)]
    for lx in (-10., -4., 2.):
        x, y, a = rot('rialto_rivaferro', lx, 3.2); c, s = math.cos(a), math.sin(a); flat(x, y, c, s, .9, .4) and (bench(x, y, z(x, y), c, s), take(x, y, c, s, .9, .28))
spots = []
for k_ in R.permutation(np.argwhere(seen > 60)):
    x, y = X0 + k_[1] + .5, Y0 + k_[0] + .5
    if ISLE or not (-90 < x < 600 and -200 < y < 40) or len(spots) >= 22: continue
    r = room[ij(x, y)]
    if not 9 <= r <= 26 or any(math.hypot(x - p, y - q) < (7 if len(spots) % 3 else 16) for p, q in spots): continue
    g = np.array([0., 0.])
    for a in np.arange(16) * math.pi / 8:
        for d in np.arange(1., 9., 1.):
            if not land[ij(x + math.cos(a) * d, y + math.sin(a) * d)]: g += np.array([math.cos(a), math.sin(a)]) / d; break
    l = math.hypot(*g)
    if l < .3: continue
    g /= -l; c, s = -g[1], g[0]          # it turns its back to the water
    if not np.allclose((s, -c), g): c, s = -c, -s
    if not flat(x, y, c, s, 1.3, 1.1, .5): continue
    zz = z(x, y); put('bancarella', x, y, zz, c, s, tint=differ('carro', [S('5c4436'), S('3c5149'), S('5e342c')]), tint2=differ('tetto', [S('7c2f2a'), S('33486a'), S('42604f')]), cat=SHOP); take(x, y, c, s, 1.1, .62); spots.append((x, y)); yaw = math.atan2(s, c); out.append('seller %.2f %.2f %.2f %.3f %d' % (x + .5 * c - .95 * s, y + .5 * s + .95 * c, zz, yaw - math.pi / 2, 1)); [out.append('buyer %.2f %.2f %.2f %.3f' % (x + e * c + 1.25 * s, y + e * s - 1.25 * c, zz, yaw + math.pi / 2)) for e in (-.6, .35)]
print(len(spots), 'souvenir carts')
# posters, benches along the water, bins, crates by the doors, news-stands, washing over the narrow streets
np_ = 0; hung = {}
def name(x, y):
    for (cx, cy, r), i in (((-300, 418, 60), 0), ((-245, 398, 40), 1), ((-262, 535, 34), 7), ((-325, 600, 60), 6)):
        if math.hypot(x - cx, y - cy) < r and R.random() < .6: return i
    return int(R.choice([2, 3, 9, 10, 11, 12, 13, 14, 15]))
for x, y, c, s, zz in walls:
    if not (1. < zz < 1.4) or taken[ij(x + s * .5, y - c * .5)]: continue
    u = R.random(); lone = lambda k, d: all(math.hypot(x - p, y - q) > d for p, q in hung.get(k, []))
    if u < .10: put('manifesto', x + s * .02, y - c * .02, zz + 1.62, c, s, pic=('small', 2 + int(R.integers(0, 3)))); np_ += 1
    elif u < .16 and lone('lettere', 90): put('cassetta_lettere', x + s * .02, y - c * .02, zz, c, s); hung.setdefault('lettere', []).append((x, y))
    elif u < .55 and lone('nome', 22): put('nizioleto', x + s * .03, y - c * .03, zz + 3.15 + R.random() * .4, c, s, pic=('street', name(x, y))); hung.setdefault('nome', []).append((x, y))
ji = np.array([q for q in np.argwhere(seen > 8) if ours(X0 + q[1], Y0 + q[0])]); R.shuffle(ji); nb = nr = nc = ne = nw = npz_ = nf = 0; got = []; wells = []; founts = []
for j, i in ji:
    x, y = X0 + i + .5, Y0 + j + .5; zz = z(x, y) if 9 < i < GW - 10 and 9 < j < GH - 10 else float('nan')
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
    if l > .6 and nb < (40 if ISLE else 130) and lonely:
        g /= l; c, s = -g[1], g[0]        # the bench looks at the water: its -y is g
        c, s = (g[1] * -1, g[0]); 
        if not np.allclose((s, -c), g): c, s = -c, -s
        if flat(x, y, c, s, 1.0, .9, .9): bench(x, y, zz, c, s); take(x, y, c, s, .9, .28); got.append((x, y)); nb += 1; bx, by = x + c * 1.5, y + s * 1.5; nr < (40 if ISLE else 110) and flat(bx, by, c, s, .3, .3) and (put('cestino', bx, by, zz, c, s), take(bx, by, c, s, .22, .22)); nr += 1
    elif ne < (1 if ISLE else 4) and r > 26 and all(math.hypot(x - p, y - q) > 25 for p, q in got) and zone(x, y)[1]: a = R.random() * 6.28; c, s = math.cos(a), math.sin(a); flat(x, y, c, s, 1.9, 1.7, .8) and (edicola(x, y, zz, c, s), take(x, y, c, s, 1.6, 1.0), got.append((x, y))); ne += (x, y) in got
for x, y, c, s, zz in walls:
    if nc < (50 if ISLE else 140) and R.random() < .22: px, py = x + s * .45, y - c * .45; m_ = R.choice(['cassette_vuote', 'casse_plastica', 'cartoni', 'polistirolo', 'carretto', 'carretto', 'carro_rifiuti']); flat(px, py, c, s, .7, .28) and (put(m_, px + s * (.42 if m_ == 'carro_rifiuti' else 0), py - c * (.42 if m_ == 'carro_rifiuti' else 0), z(px, py), *((c, s) if m_[:4] != 'carr' else (-s, c) if m_ == 'carro_rifiuti' else (c, s))), take(px, py, c, s, .7, .26)); nc += bool(taken[ij(px, py)])
lines = []
hs = house[2::4, 2::4]
for a, b, L in edges:
    if L < 5 or nw >= (30 if ISLE else 100) or not (X0 + 14 < (a[0] + b[0]) / 2 < X0 + GW - 20 and Y0 + 14 < (a[1] + b[1]) / 2 < Y0 + GH - 20) or max(abs(a - b)) > 60: continue
    c, s = (b - a) / L; nx, ny = s, -c
    for t in np.arange(2, L - 1.5, 3.1):
        x, y = a + (b - a) * t / L
        if saw(x + nx * 2, y + ny * 2) < 4 or R.random() > .5: continue
        d = 1.0
        while d < 9 and not house[ij(x + nx * d, y + ny * d)]: d += .25
        if 2.4 < d < 8.2 and all(math.hypot(x - p, y - q) > 7 for p, q in lines): h = 5.6 + R.random() * 3; washing((x + nx * .02, y + ny * .02), (x + nx * (d - .02), y + ny * (d - .02)), h); lines.append((x, y)); nw += 1
print(f'{fronts} fronts, {tables} tables, {ns} stalls, {np_} posters, {nb} benches, {nc} crates, {ne} news-stands, {nw} washing lines')
# nothing hangs over a shop's front that came to stand there after it
fr_ = np.array([(q[4], q[5], int(MODELS[q[0]].split('_')[2]) / 20) for q in put_ if MODELS[q[0]].startswith('fronte')]); n0 = len(put_)
def over(q):
    m = MODELS[q[0]]; half = {'nizioleto': .62, 'manifesto': .4, 'cassetta_lettere': .24}.get(m); return half is not None and (np.hypot(fr_[:, 0] - q[4], fr_[:, 1] - q[5]) < fr_[:, 2] + half + .06).any()
put_ = [q for q in put_ if not over(q)]; print(n0 - len(put_), 'hung over a front: taken away')
# two shops of a kind side by side would never last: the second sells something else (nothing moves: people's plan stays good)
FIX = [t for t in SHOPS if t[0] not in (11, 12)]; SIG = {(l0, round(v0, 3)): i for i in range(32) for l0, u0, v0, u1, v1 in [SH.cell('sign', i)]}; seen_ = []; swaps = 0
for k, q in enumerate(put_):
    if not MODELS[q[0]].startswith('fronte'): continue
    me = SIG.get((q[10], round(q[11][1], 3)), -1); near_ = {(a, b) for x, y, a, b in seen_ if (x - q[4]) ** 2 + (y - q[5]) ** 2 < 26 ** 2}
    if q[1] == SHOP and me not in (11, 12) and any(me == a or q[2] == b for a, b in near_):
        for j in range(len(FIX)):
            t = FIX[(k * 7 + j * 5) % len(FIX)]; rm = ROOMS.index(t[1])
            if all(t[0] != a and rm != b for a, b in near_): l0, u0, v0, u1, v1 = SH.cell('sign', t[0]); put_[k] = q[:2] + (rm,) + q[3:10] + (l0, (u0, v0, u1, v1)); me = t[0]; swaps += 1; break
    seen_.append((q[4], q[5], me, put_[k][2]))
print(swaps, 'shops changed trade')
D_ = np.dtype([('m', 'u1'), ('cat', 'u1'), ('room', 'u1'), ('long', 'u1'), ('x', '<i2'), ('y', '<i2'), ('z', '<i2'), ('yaw', '<i2'), ('t', 'u1', 3), ('u', 'u1', 3), ('l', 'u1'), ('o', 'u1'), ('r', '<u2', 4)]); assert D_.itemsize == 28
sq = {}
for q in put_: sq.setdefault((int(q[4] // 64), int(q[5] // 64)), []).append(q)
for k, l in sq.items():
    cx, cy = k; l.sort(key=lambda q: (int((q[5] - cy * 64) // 16), int((q[4] - cx * 64) // 16), q[0])); a = np.zeros(len(l), D_)
    for i, (m, cat, room, lg, x, y, zz, yaw, t, u, la, r) in enumerate(l): a[i] = (m, cat, room, round(lg * 128), round((x - cx * 64) * 256), round((y - cy * 64) * 256), round(zz * 1024), round(math.remainder(yaw, 2 * math.pi) / math.pi * 32767), t, u, la, 0, tuple(round(v * 65535) for v in r))
    sq[k] = (a, max(q[6] for q in l) + 3.6)
import pickle; pickle.dump(sq, open(D + '/part.pkl', 'wb'))          # (this area's; the file of the game holds them all: merge.py)
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import merge; merge.write(ASSETS, sorted(set([D] + merge.known())))
open(D + '/places.txt', 'w').write('\n'.join(out)); np.save(D + '/things.npy', np.array([(q[0], *q[4:8]) for q in put_])); print(len(sq), 'squares', len(put_), 'things')
from collections import Counter; print(Counter(MODELS[q[0]] for q in put_))
