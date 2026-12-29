"""Where the self-test photographs the canals from (app SelfTest.canals reads assets/selftest/canali.txt).

One view of every bridge from the water, a boat's length or two away, and one view along the canal every 55 m where no
bridge's view already shows it. usage: python3 views.py DUMP_DIR ASSETS   (DUMP_DIR from baker.CanalDumpKt)
line: name  kind(p bridge, r canal)  eye x y z  target x y z"""
import sys, os, math, numpy as np
import cv2
dump, assets = sys.argv[1:3]
gx, gy, C, nx, ny = [float(v) for v in open(dump + '/grid.txt').read().split()[:5]]; nx, ny = int(nx), int(ny)
land = np.unpackbits(np.fromfile(dump + '/land.bits', np.uint8), bitorder='little')[:nx * ny].reshape(ny, nx)
f = max(1, int(round(1 / C))); ny2, nx2 = ny // f, nx // f
L = land[:ny2 * f, :nx2 * f].reshape(ny2, f, nx2, f).max((1, 3)).astype(bool); del land
D = cv2.distanceTransform((~L).astype(np.uint8), cv2.DIST_L2, 5); del L; P = C * f
cell = lambda x, y: (min(ny2 - 1, max(0, int((y - gy) / P))), min(nx2 - 1, max(0, int((x - gx) / P))))
clear = lambda x, y: float(D[cell(x, y)]) * P
def sight(ax, ay, bx, by):
    n = int(math.hypot(bx - ax, by - ay)) + 1; return all(clear(ax + (bx - ax) * i / n, ay + (by - ay) * i / n) > .4 for i in range(n + 1))
types = {k.split()[0]: [float(v) for v in k.split()[1:3]] for k in open(assets + '/bridges/bridge_types.txt') if k.strip() and k[0] != '#'}
out = []; eyes = []
for li, l in enumerate(open(assets + '/bridges/bridges.txt')):
    k = l.split()
    if not k or not k[0].startswith('bridge_') or k[0].endswith(('_m', '_z', '_stairs')): continue
    x, y, r = float(k[1]), float(k[2]), math.radians(float(k[3])); ln = types.get(k[0][7:], [20, 4])[0] * float(k[4])
    best = None
    for side in (1, -1):
        for turn in (0, .25, -.25, .5, -.5, .8, -.8):
            for dist in (ln * .55 + 7, ln * .4 + 5, ln * .3 + 4, 6):
                a = r + side * math.pi / 2 + turn; ex, ey = x + math.cos(a) * dist, y + math.sin(a) * dist; c = clear(ex, ey)
                if c < .9 or not sight(ex, ey, x + math.cos(a) * 1.5, y + math.sin(a) * 1.5): continue
                q = min(c, 3) * .5 - abs(turn) * 2 + min(dist, ln * .55 + 7) * .25 + (1.2 if ey < y - 2 else 0)          # (from the sunny side where one can choose)
                if best is None or q > best[0]: best = (q, ex, ey)
    if best is None: print('no view of line', li, k[0], round(x), round(y)); continue
    _, ex, ey = best; out.append(('p%03d' % li, 'p', ex, ey, 1.9, x, y, 2.0)); eyes.append((ex, ey))
for n, *v in [('p900', 160.5, -62.0, 2.0, 157.0, -35.0, 2.6), ('p901', 150.5, -8.0, 1.9, 157.0, -35.0, 2.4)]: out.append((n, 'p', *v)); eyes.append(tuple(v[:2]))      # the Ponte della Paglia (part of the Doge's Palace), from the Bacino and from the rio
np.random.seed(7)
ridge = (D * P > 1.6) & (D * P < 13) & (D >= cv2.dilate(D, np.ones((7, 7), np.uint8)) * .97)
ys, xs = np.nonzero(ridge); o = np.random.permutation(len(ys)); taken = {}
def near(x, y, d):
    i, j = int(x // d), int(y // d); return any(math.hypot(x - a, y - b) < d for u in (-1, 0, 1) for v in (-1, 0, 1) for a, b in taken.get((i + u, j + v), ()))
S = 55.0
for e in eyes: taken.setdefault((int(e[0] // S), int(e[1] // S)), []).append(e)
# only where the city is: houses or quays on both sides within the clear width, and not the ponds of the lagoon's barene
n = 0
for q in o:
    x, y = gx + (xs[q] + .5) * P, gy + (ys[q] + .5) * P
    if near(x, y, S): continue
    best = None
    for a in np.arange(0, 2 * math.pi, math.pi / 18):
        d = 0
        while d < 60 and clear(x + math.cos(a) * (d + 1.5), y + math.sin(a) * (d + 1.5)) > .7: d += 1.5
        if best is None or d > best[0]: best = (d, a)
    if best[0] < 12: continue
    taken.setdefault((int(x // S), int(y // S)), []).append((x, y)); d, a = best; out.append(('r%04d' % n, 'r', x, y, 1.9, x + math.cos(a) * 20, y + math.sin(a) * 20, 2.2)); n += 1
os.makedirs(assets + '/selftest', exist_ok=True)
open(assets + '/selftest/canali.txt', 'w').write(''.join('%s %s %.1f %.1f %.1f %.1f %.1f %.1f\n' % t for t in out)); print(len(out), 'views,', n, 'of canals')
