"""The furniture and fittings of the rooms, each at its own origin: back at y = 0, front to +y (lib.at puts it somewhere)."""
import math, random
from lib import *
R = random.Random(11)
S = math.sin; C = math.cos
def monitor(x, y, z, rz=0, ui='m_registro', w=.54, lit=.85, n=None):
    with at(x, y, rz, z):
        h = w * 9 / 16; boxc('p_black', 0, 0, 0, .22, .17, .012, .004); box('p_black', -.02, -.045, .01, .02, -.028, .20, .004); boxc('p_black', 0, -.02, .12, w + .02, .026, h + .024, .006)
        if n is None: decal(ui, 0, -.0065, .132, w=w, h=h, lit=lit)
        else: live(n, 0, -.0065, .132, w, h, lit)
def keyboard(x, y, z, rz=0):
    with at(x, y, rz, z): boxc('p_black', 0, 0, 0, .44, .14, .016, .005, 'z'); decal('tastiera', 0, -.068, .0165, w=.43, h=.135, flat=True, gloss=.2)
def mouse(x, y, z): boxc('p_black', x, y, z, .06, .105, .03, .013, 'z')
def phone(x, y, z, rz=0):
    with at(x, y, rz, z):
        with at(rx=-14): boxc('p_black', 0, 0, .012, .19, .21, .035, .01); decal('telefono', .035, -.095, .0478, w=.11, h=.17, flat=True, gloss=.2); box('p_black', -.09, -.10, .05, -.045, .10, .078, .014); box('p_black', -.094, -.105, .045, -.041, -.055, .07, .012); box('p_black', -.094, .055, .045, -.041, .105, .07, .012)
        tube('p_black', [(-.09 - .012 * S(k * 1.6), .02 - k * .006, .02 + .010 * C(k * 1.6)) for k in range(24)], .0032, 5)
def papers(x, y, z, k=0, n=3, rz=0):
    for i in range(n):
        with at(x + R.uniform(-.02, .02), y + R.uniform(-.02, .02), rz + R.uniform(-9, 9), z + i * .0022): boxc('paper', 0, 0, 0, .21, .297, .002, 0, 'z'); decal(f'carta{(k + i) % 3}', 0, -.1485, .0023, w=.21, h=.297, flat=True)
def stack(x, y, z, n=30, rz=0):
    with at(x, y, rz, z): boxc('paper', 0, 0, 0, .21, .297, n * .0016, 0, 'z'); decal(f'carta{n % 3}', 0, -.1485, n * .0016 + .0004, w=.21, h=.297, flat=True)
def folder(x, y, z, m='p_blue', rz=0, t=.02):
    with at(x, y, rz, z): boxc(m, 0, 0, 0, .24, .32, t, .004, 'z'); boxc('paper', .004, .004, .003, .225, .30, t - .005)
def cup(x, y, z, m='ceramic', r=.036, h=.085, full=True):
    lathe(m, x, y, [(r * .74, z), (r * .80, z + .004), (r, z + h), (r * .92, z + h), (r * .74, z + h * .8)], 14)
    if full: disc('soil', x, y, z + h * .8, r * .78, 14)
    if m == 'ceramic': tube(m, [(x + r * .9, y, z + h * .82), (x + r * 1.55, y, z + h * .74), (x + r * 1.6, y, z + h * .40), (x + r * .85, y, z + h * .24)], .0055, 6)
def pens(x, y, z):
    lathe('p_dark', x, y, [(.034, z), (.036, z + .10), (.032, z + .10), (.030, z + .02)], 14)
    for k, m in enumerate(('p_blue', 'p_red', 'p_black', 'p_yellow')): a = k * 1.7; tube(m, [(x + .010 * C(a), y + .010 * S(a), z + .02), (x + .028 * C(a), y + .028 * S(a), z + .155 + .01 * k)], .004, 6)
def lamp_desk(x, y, z, rz=0):
    with at(x, y, rz, z):
        lathe('brass', 0, 0, [(.085, 0), (.085, .012), (.03, .022), (.011, .04), (.011, .30)], 18); tube('brass', [(0, 0, .30), (0, .05, .335), (0, .10, .33)], .008, 8)
        lathe('p_green', 0, .10, [(.115, .27), (.112, .282), (.075, .335), (.03, .352), (.0001, .353)], 20); disc('dim', 0, .10, .283, .09, 16); light('POINT', (0, .10, .25), 5, (.03, .03), (1, .78, .5))
def radio_base(x, y, z, rz=0):
    with at(x, y, rz, z):
        boxc('p_dark', 0, 0, 0, .30, .22, .10, .012); box('p_black', -.12, .1105, .035, .02, .1115, .08); decal('m_posta', -.05, .1125, .04, w=.13, h=.035, lit=.5)
        for k in range(3): tube('p_grey', [(.05 + k * .035, .109, .055), (.05 + k * .035, .126, .055)], .012, 12)
        tube('p_dark', [(.10, -.02, .10), (.10, 0, .16), (.09, .06, .235), (.075, .13, .26)], .006, 7); ball('p_black', .072, .145, .262, .019, 10, 6)
def printer(x, y, z, rz=0):
    with at(x, y, rz, z): boxc('p_white', 0, .22, 0, .46, .42, .30, .03); box('p_dark', -.17, .43, .10, .17, .436, .17); box('p_white', -.16, .40, .07, .16, .54, .082, .004); boxc('paper', 0, .47, .083, .21, .16, .01); box('p_dark', .08, .3, .301, .21, .40, .306); decal('m_posta', .145, .31, .3064, w=.10, h=.07, flat=True, lit=.5)
def chair_task(x, y, rz=0, m='fabric', arms=True):
    """a swivel chair whose sitter looks along +y; its seat's middle at x, y, the top at 0.47"""
    with at(x, y, rz):
        for k in range(5):
            a = k * 2 * math.pi / 5 + .3; tube('p_dark', [(.03 * C(a), .03 * S(a), .105), (.27 * C(a), .27 * S(a), .072)], [.022, .015], 7); 
            for s in (-1, 1): tube('rubber', [(.275 * C(a) - s * .008 * S(a), .275 * S(a) + s * .008 * C(a), .029), (.275 * C(a) - s * .024 * S(a), .275 * S(a) + s * .024 * C(a), .029)], .028, 12)
        cyl('p_dark', 0, 0, .09, .26, .026, 12); cyl('chrome', 0, 0, .24, .40, .014, 10); boxc('p_dark', 0, 0, .385, .24, .26, .03, .01); cushion(m, -.245, -.235, .41, .245, .235, .47, .035, .012)
        tube('p_dark', [(0, -.10, .395), (0, -.27, .41), (0, -.305, .52), (0, -.285, .70)], .017, 8)
        with at(0, -.265, 0, .56, rx=7): cushion_back(m, .44, .50, .06)
        if arms:
            for s in (-1, 1): tube('p_dark', [(s * .20, .02, .40), (s * .285, .02, .42), (s * .29, .02, .62)], .014, 8); box('p_black', s * .29 - .028, -.13, .62, s * .29 + .028, .13, .65, .012)
def cushion_back(m, w, h, t):
    """a padded back, its face to +y, foot at z = 0"""
    G[0] += 1; g = G[0]; n = 7; X = [-w / 2 + w * i / (n - 1) for i in range(n)]; Z = [h * i / (n - 1) for i in range(n)]
    def f(i, j): e = min(1, 2.4 * min(i, n - 1 - i) / (n - 1)) * min(1, 2.4 * min(j, n - 1 - j) / (n - 1)); return .018 + (t - .018) * math.sqrt(e) - .05 * (1 - (2 * X[i] / w) ** 2) * .5 + .018
    for i in range(n - 1):
        for j in range(n - 1): face(((X[i + 1], f(i + 1, j), Z[j]), (X[i], f(i, j), Z[j]), (X[i], f(i, j + 1), Z[j + 1]), (X[i + 1], f(i + 1, j + 1), Z[j + 1])), m, g); face(((X[i], -.03 * (1 - (2 * X[i] / w) ** 2) - .012, Z[j]), (X[i + 1], -.03 * (1 - (2 * X[i + 1] / w) ** 2) - .012, Z[j]), (X[i + 1], -.03 * (1 - (2 * X[i + 1] / w) ** 2) - .012, Z[j + 1]), (X[i], -.03 * (1 - (2 * X[i] / w) ** 2) - .012, Z[j + 1])), 'p_dark', g)
    b = lambda i: -.03 * (1 - (2 * X[i] / w) ** 2) - .012
    for i in range(n - 1): face(((X[i], b(i), h), (X[i + 1], b(i + 1), h), (X[i + 1], f(i + 1, n - 1), h), (X[i], f(i, n - 1), h)), m); face(((X[i], f(i, 0), 0), (X[i + 1], f(i + 1, 0), 0), (X[i + 1], b(i + 1), 0), (X[i], b(i), 0)), m)
    for j in range(n - 1): face(((X[0], b(0), Z[j]), (X[0], b(0), Z[j + 1]), (X[0], f(0, j + 1), Z[j + 1]), (X[0], f(0, j), Z[j])), m); face(((X[-1], f(n - 1, j), Z[j]), (X[-1], f(n - 1, j + 1), Z[j + 1]), (X[-1], b(n - 1), Z[j + 1]), (X[-1], b(n - 1), Z[j])), m)
def chair_wood(x, y, rz=0, col=True):
    with at(x, y, rz):
        for sx in (-1, 1): tube('walnut', [(sx * .19, .18, 0), (sx * .185, .175, .44)], [.014, .019], 8); tube('walnut', [(sx * .18, -.22, 0), (sx * .185, -.19, .44), (sx * .18, -.25, .90)], [.014, .019, .014], 8); tube('walnut', [(sx * .187, .17, .20), (sx * .183, -.205, .20)], .009, 6)
        box('walnut', -.215, -.205, .43, .215, .205, .465, .012)
        for z in (.60, .72, .84): tube('walnut', [(-.18, -.212 - (z - .44) * .12, z), (0, -.235 - (z - .44) * .12, z + .006), (.18, -.212 - (z - .44) * .12, z)], .017, 6)
        if col: solid(-.22, -.27, .22, .21)
def bench_modern(n=4):
    """a row of steel seats on a beam, along x"""
    w = .56; L = n * w; box('steel_dark', -L / 2 + .05, .22, .30, L / 2 - .05, .28, .36, .006)
    for s in (-1, 1): tube('chrome', [(s * (L / 2 - .3), .25, .33), (s * (L / 2 - .3), .25, .03)], .022, 10); box('chrome', s * (L / 2 - .3) - .03, .02, 0, s * (L / 2 - .3) + .03, .54, .03, .008)
    for i in range(n):
        x = -L / 2 + w * (i + .5); G[0] += 1; g = G[0]; pr = [(.54, .405), (.515, .432), (.44, .437), (.30, .425), (.17, .425), (.11, .455), (.08, .52), (.05, .68), (.025, .84)]
        for (a, b), (c, d) in zip(pr, pr[1:]):
            for q0, q1 in ((-.255, -.24), (-.24, .24), (.24, .255)): dz = lambda q: .010 if abs(q) > .25 else 0; face(((x + q1, a, b + dz(q1)), (x + q0, a, b + dz(q0)), (x + q0, c, d + dz(q0)), (x + q1, c, d + dz(q1))), 'perf', g); face(((x + q0, a - .004, b - .014), (x + q1, a - .004, b - .014), (x + q1, c - .012, d - .008), (x + q0, c - .012, d - .008)), 'steel_dark', g)
        spot('seat', x, .33, z=.43)
    for i in range(n + 1): x = -L / 2 + w * i; tube('chrome', [(x, .10, .40), (x, .12, .63), (x, .42, .63), (x, .46, .40)], .011, 8)
    solid(-L / 2, 0, L / 2, .55, .5)
def bench_wood(L=1.7):
    """an old waiting bench: turned legs, slats, a high back"""
    for s in (-1, 1): tube('walnut', [(s * (L / 2 - .07), .44, 0), (s * (L / 2 - .07), .44, .62)], [.024, .03], 10); tube('walnut', [(s * (L / 2 - .07), .06, 0), (s * (L / 2 - .07), .09, .44), (s * (L / 2 - .07), .03, 1.0)], [.024, .03, .022], 10); tube('walnut', [(s * (L / 2 - .07), .05, .64), (s * (L / 2 - .07), .26, .655), (s * (L / 2 - .07), .48, .63)], .026, 10)
    for k in range(4): box('walnut', -L / 2 + .04, .09 + k * .10, .425, L / 2 - .04, .18 + k * .10, .455, .008)
    box('walnut', -L / 2 + .06, .02, .93, L / 2 - .06, .05, 1.02, .01); box('walnut', -L / 2 + .06, .055, .52, L / 2 - .06, .08, .58, .008)
    for k in range(int(L / .11) - 1): x = -L / 2 + .13 + k * .11; tube('walnut', [(x, .066, .56), (x, .04, .95)], .010, 7)
    for x in (-L / 4, L / 4): spot('seat', x, .30, z=.455)
    solid(-L / 2, 0, L / 2, .48, .5)
def counter_modern(L=3.4):
    """the front desk: the public's side is +y. High shelf 1.08, inside a desk at 0.74"""
    box('p_white', -L / 2, .62, .10, L / 2, .68, 1.06, .006); box('steel_dark', -L / 2 + .02, .60, 0, L / 2 - .02, .645, .10); box('oak', -L / 2 - .03, .46, 1.06, L / 2 + .03, .78, 1.10, .008)
    n = int(L / .085)
    for k in range(n): x = -L / 2 + .04 + k * (L - .08) / (n - 1); box('oak', x - .016, .68, .13, x + .016, .705, 1.04, .004, 'y')
    box('dim', -L / 2 + .02, .708, 1.045, L / 2 - .02, .75, 1.052); box('oak', -L / 2, -.12, .70, L / 2, .62, .74, .006)
    for s in (-1, 1): box('p_white', s * (L / 2 - .02) - .02, -.10, 0, s * (L / 2 - .02) + .02, .62, 1.06, .006)
    light('AREA', (0, .74, 1.03), 9, (L - .2, .03), (1, .92, .8), (0, .80, 0)); solid(-L / 2 - .02, -.12, L / 2 + .02, .78, 1.1)
def counter_old(L=2.1):
    """a dark panelled counter with a pane of glass on top"""
    box('walnut', -L / 2, .10, 0, L / 2, .56, .12, .008); box('walnut', -L / 2 + .02, .12, .12, L / 2 - .02, .54, 1.0); box('walnut', -L / 2 - .04, .02, 1.0, L / 2 + .04, .62, 1.05, .014)
    n = 3
    for k in range(n):
        a = -L / 2 + .06 + k * (L - .08) / n; b = a + (L - .08) / n - .04
        for q in ((a, .20, b, .26), (a, .88, b, .94), (a, .26, a + .07, .88), (b - .07, .26, b, .88)): box('walnut', q[0], .54, q[1], q[2], .562, q[3], .006, 'y')
    for x in (-L / 2 + .03, 0, L / 2 - .03): box('brass', x - .012, .36, 1.05, x + .012, .384, 1.62, .003)
    box('glass', -L / 2 + .04, .369, 1.17, -.012, .376, 1.60); box('glass', .012, .369, 1.17, L / 2 - .04, .376, 1.60); box('brass', -L / 2 + .02, .36, 1.61, L / 2 - .02, .384, 1.63, .003)
    box('walnut', -L / 2, -.42, .70, L / 2, .12, .74, .008); box('walnut', -L / 2, -.40, 0, -L / 2 + .035, .12, .70); box('walnut', L / 2 - .035, -.40, 0, L / 2, .12, .70); solid(-L / 2 - .03, -.42, L / 2 + .03, .62, 1.6)
def board(w=1.8, h=1.1, frame='steel', sheets=()):
    """a cork board, its lower edge at z = 0"""
    box('cork', -w / 2, 0, 0, w / 2, .018, h, 0, 'y')
    for q in ((-w / 2 - .03, -.03, w / 2 + .03, 0), (-w / 2 - .03, h, w / 2 + .03, h + .03), (-w / 2 - .03, 0, -w / 2, h), (w / 2, 0, w / 2 + .03, h)): box(frame, q[0], 0, q[1], q[2], .032, q[3], .005, 'y')
    for n, x, z, hh in sheets:
        a = SHEET[n][4]; ww = hh * a; t = R.uniform(-2.5, 2.5)
        with at(x, .0195, 0, z, ry=t): box('paper', -ww / 2, -.001, 0, ww / 2, .0004, hh, 0, 'y'); decal(n, 0, .0008, 0, h=hh); ball(R.choice(['p_red', 'p_blue', 'p_yellow', 'p_green']), 0, .008, hh - .02, .007, 8, 4)
def frame(n, w, m='walnut', z=0, t=.03):
    h = w / SHEET[n][4]
    for q in ((-w / 2 - t, z - t, w / 2 + t, z), (-w / 2 - t, z + h, w / 2 + t, z + h + t), (-w / 2 - t, z, -w / 2, z + h), (w / 2, z, w / 2 + t, z + h)): box(m, q[0], 0, q[1], q[2], .025, q[3], .006, 'y')
    decal(n, 0, .008, z, w=w, gloss=.55)
def dial(n, x, y, z, r, k=32):
    u0, v0, u1, v1, _ = SHEET[n]; P = [(math.cos(2 * math.pi * i / k), math.sin(2 * math.pi * i / k)) for i in range(k)]; face([(x - c * r, y, z + q * r) for c, q in P][::1], 'decal', 0, ('d', [((u0 + u1) / 2 + c * (u1 - u0) / 2, (v0 + v1) / 2 - q * (v1 - v0) / 2) for c, q in P], .5))
def clock(r=.17):
    """only its case and face: the hands are the game's"""
    tube('p_dark', [(0, 0, 0), (0, .045, 0)], r + .014, 32); dial('orologio', 0, .0462, 0, r); spot('clock', 0, .052, z=0, r=r)
def plate(n, w, z, m='steel'): h = w / SHEET[n][4]; box(m, -w / 2 - .01, 0, z - .01, w / 2 + .01, .008, z + h + .01, .002, 'y'); decal(n, 0, .0095, z, w=w, gloss=.3)
def exit_sign(z, w=.42): h = w / SHEET['uscita'][4]; box('p_white', -w / 2 - .015, 0, z - .015, w / 2 + .015, .05, z + h + .015, .006); decal('uscita', 0, .0515, z, w=w, lit=.9)
def extinguisher():
    lathe('p_red', 0, .11, [(.075, .12), (.08, .14), (.08, .52), (.06, .585), (.025, .61)], 18); cyl('p_black', 0, .11, .61, .65, .022, 10); box('chrome', -.012, .11, .64, .012, .20, .655, .003); tube('p_black', [(0, .11, .63), (.07, .14, .60), (.095, .15, .42), (.09, .15, .28)], .011, 8); tube('steel', [(-.08, .02, .40), (-.08, .11, .40)], .006, 6); decal('estintore', 0, .1905, .30, w=.09); box('steel', -.04, 0, .36, .04, .03, .50, .003); plate('e_segn', .20, 1.5); solid(-.10, 0, .10, .20, .7)
def radiator(L=.9, h=.70):
    n = int(L / .055)
    for k in range(n):
        x = -L / 2 + (k + .5) * L / n
        for y in (.05, .12): tube('radiator', [(x, y, .12), (x, y, h)], .018, 8, False)
        tube('radiator', [(x, .05, h), (x, .085, h + .028), (x, .12, h)], .018, 8, False); tube('radiator', [(x, .05, .12), (x, .085, .095), (x, .12, .12)], .018, 8, False)
    for z in (.15, h - .04): tube('radiator', [(-L / 2 - .02, .085, z), (L / 2 + .02, .085, z)], .021, 8)
    tube('radiator', [(L / 2 + .02, .085, .15), (L / 2 + .10, .085, .15), (L / 2 + .10, .085, 0)], .011, 8); cyl('p_white', L / 2 + .10, .085, .15, .20, .02, 10); solid(-L / 2, 0, L / 2 + .1, .17, .75)
def plant(kind=0, s=1.0):
    q = random.Random(int(s * 100) + kind)
    if kind == 0: lathe('pot', 0, 0, [(.13 * s, 0), (.18 * s, .32 * s), (.19 * s, .34 * s), (.165 * s, .34 * s), (.16 * s, .29 * s)], 20)
    else: lathe('terracotta', 0, 0, [(.12 * s, 0), (.165 * s, .26 * s), (.185 * s, .26 * s), (.185 * s, .31 * s), (.16 * s, .31 * s), (.155 * s, .27 * s)], 20)
    disc('soil', 0, 0, (.295 if kind == 0 else .275) * s, .16 * s, 14)
    for k in range(16 if kind == 0 else 22):
        a = k * 2.4 + q.uniform(-.3, .3); L = q.uniform(.55, 1.05) * s; up = q.uniform(.5, 1.0); m = 'leaf' if k % 3 else 'leaf2'; G[0] += 1; g = G[0]; w = (.055 if kind == 0 else .035) * s; pt = []
        for i in range(7): t = i / 6; r = L * t * (.45 + .25 * (1 - up)); z = .28 * s + L * up * (t * 1.25 - .55 * t * t * (1.4 - up)); pt.append((r, z, w * math.sin(math.pi * min(1, .06 + t * .97)) ** .7))
        for (r0, z0, w0), (r1, z1, w1) in zip(pt, pt[1:]):
            for sd in (-1, 1): p = [(r0, 0, z0), (r1, 0, z1), (r1, sd * w1, z1 + w1 * .35), (r0, sd * w0, z0 + w0 * .35)]; p = p if sd < 0 else p[::-1]; v = [(x * C(a) - y * S(a), x * S(a) + y * C(a), z) for x, y, z in p]; face(v, m, g); face(v[::-1], m)
    solid(-.17 * s, -.17 * s, .17 * s, .17 * s, 1.2)
def bin_(x, y, m='steel_dark'): lathe(m, x, y, [(.10, 0), (.13, .32), (.122, .32), (.095, .02)], 18)
def water_cooler():
    box('p_white', -.16, .02, 0, .16, .34, 1.0, .02); lathe('water', 0, .18, [(.05, 1.0), (.055, 1.05), (.13, 1.10), (.135, 1.38), (.12, 1.43), (.03, 1.45)], 22); box('p_dark', -.11, .335, .66, .11, .343, .90)
    for s, m in ((-1, 'p_blue'), (1, 'p_red')): box(m, s * .05 - .014, .34, .80, s * .05 + .014, .385, .83, .004)
    box('steel', -.10, .34, .64, .10, .43, .66, .004)
    for k in range(6): lathe('p_white', .20, .16, [(.030, .70 + k * .013), (.037, .78 + k * .013)], 12)
    spot('water', 0, .80); solid(-.17, 0, .17, .42, 1.4)
def coffee_machine():
    box('p_dark', -.33, .02, 0, .33, .66, 1.72, .02); decal('caffe', 0, .6615, .32, w=.60, lit=.55); box('steel', -.18, .655, .33, .18, .70, .345, .004); cup(0, .68, .345, 'p_white', .03, .07); spot('coffee', 0, 1.05); solid(-.34, 0, .34, .70, 1.7)
def ticket_machine(): cyl('steel', 0, .16, 0, .95, .024, 12); lathe('steel_dark', 0, .16, [(.14, 0), (.14, .012), (.03, .03)], 20); box('p_red', -.075, .09, .95, .075, .23, 1.19, .015); decal('ticket', 0, .2315, .965, w=.13, lit=.35); boxc('paper', 0, .235, .955, .05, .01, .03); spot('ticket', 0, .65); solid(-.12, .04, .12, .28, 1.2)
def queue_display(w=.62): h = w / SHEET['numero'][4]; box('p_black', -w / 2 - .03, 0, -.03, w / 2 + .03, .07, h + .03, .01); live(1, 0, .0715, 0, w, h, 1.0)
def umbrella_stand():
    lathe('steel_dark', 0, .15, [(.12, 0), (.12, .50), (.112, .50), (.105, .02)], 20)
    for k, m in enumerate(('p_black', 'p_blue', 'p_red')): a = k * 2.1 + .4; x = .05 * C(a); y = .15 + .05 * S(a); tube(m, [(x, y, .05), (x * 1.25, y + .01, .30), (x * 1.4, y + .015, .66)], [.008, .032, .018], 10); tube('walnut', [(x * 1.4, y + .015, .66), (x * 1.5, y + .02, .80), (x * 1.5 + .03, y + .02, .835), (x * 1.5 + .06, y + .02, .80)], .009, 8)
    solid(-.13, .02, .13, .28, .8)
def shelf_files(w=.9, h=2.0, d=.36, m='oak', n=5):
    box(m, -w / 2, 0, 0, w / 2, .012, h); box(m, -w / 2, 0, 0, -w / 2 + .022, d, h, .003); box(m, w / 2 - .022, 0, 0, w / 2, d, h, .003)
    for k in range(n + 1):
        z = .06 + k * (h - .085) / n; box(m, -w / 2 + .02, .01, z, w / 2 - .02, d - .01, z + .022, .003)
        if k < n and (h - .085) / n > .33: box('p_dark', -w / 2 + .035, .02, z + .022, w / 2 - .035, d - .05, z + .335, 0, 'Yz'); decal('faldoni', 0, d - .049, z + .023, w=w - .07, h=.312); quad('p_dark', (-w / 2 + .035, .02, z + .335), (w / 2 - .035, .02, z + .335), (w / 2 - .035, d - .05, z + .335), (-w / 2 + .035, d - .05, z + .335))
    solid(-w / 2, 0, w / 2, d, h)
def cabinet(w=.80, h=1.0, d=.42, m='p_grey', dr=4):
    box(m, -w / 2, 0, .04, w / 2, d, h, .006); box('p_dark', -w / 2 + .02, .02, 0, w / 2 - .02, d - .03, .04)
    for k in range(dr): z0 = .06 + k * (h - .08) / dr; z1 = z0 + (h - .08) / dr - .012; box(m, -w / 2 + .012, d - .004, z0, w / 2 - .012, d + .014, z1, .004, 'y'); tube('chrome', [(-.07, d + .014, (z0 + z1) / 2 + .04), (-.07, d + .036, (z0 + z1) / 2 + .04), (.07, d + .036, (z0 + z1) / 2 + .04), (.07, d + .014, (z0 + z1) / 2 + .04)], .005, 6)
    solid(-w / 2, 0, w / 2, d + .02, h)
def flags(ms=(('p_green', 'p_white', 'p_red'), ('p_red', 'p_yellow', 'p_red'))):
    """two draped flags on poles (Italy's, and a plain red and gold one)"""
    for i, cs in enumerate(ms):
        x = (i - .5) * .42; lathe('brass', x, .22, [(.13, 0), (.13, .02), (.04, .05), (.016, .08)], 18); cyl('walnut', x, .22, .05, 2.15, .014, 10); ball('brass', x, .22, 2.18, .03, 10, 6)
        G[0] += 1; g = G[0]; n = 27; pr = lambda k, z: (x + (.05 + .13 * (2.05 - z) / 1.2) * C(k / n * 5.2 + .6) * (1 + .28 * S(k * 1.9)), .22 + (.05 + .10 * (2.05 - z) / 1.2) * S(k / n * 5.2 + .6) * (1 + .28 * S(k * 1.9)))
        for k in range(n):
            for z0, z1 in ((.80, 1.2), (1.2, 1.6), (1.6, 2.05)): a = (*pr(k, z0), z0 + .10 * S(k * .5)if z0 == .80 else z0); b = (*pr(k + 1, z0), z0 + .10 * S((k + 1) * .5) if z0 == .80 else z0); face((a, b, (*pr(k + 1, z1), z1), (*pr(k, z1), z1)), cs[min(2, k * 3 // n)], g); face(((*pr(k, z1), z1), (*pr(k + 1, z1), z1), b, a), cs[min(2, k * 3 // n)], g + 100000)
    solid(-.38, .04, .38, .42, 2)
# ---- the building
def panel(x, y, z, a=.6, b=.6, power=13, rgb=(1, .955, .89)):
    """a lit square in the ceiling"""
    boxc('p_white', x, y, z - .012, a + .03, b + .03, .012, .003, 'Z'); quad('panel', (x - a / 2, y + b / 2, z - .0125), (x + a / 2, y + b / 2, z - .0125), (x + a / 2, y - b / 2, z - .0125), (x - a / 2, y - b / 2, z - .0125)); light('AREA', (x, y, z - .02), power, (a, b), rgb, (x, y, 0))
def neon(x, y, z, L=1.25, power=34, drop=.5, rz=0):
    with at(x, y, rz, z): box('p_white', -L / 2, -.05, -drop, L / 2, .05, -drop + .05, .006); [tube('steel', [(s * L * .36, 0, 0), (s * L * .36, 0, -drop + .05)], .004, 6) for s in (-1, 1)]; [tube('tube', [(-L / 2 + .03, s * .026, -drop - .018), (L / 2 - .03, s * .026, -drop - .018)], .013, 10) for s in (-1, 1)]; light('AREA', (0, 0, -drop - .04), power, (L, .10), (1, .93, .80), (0, 0, -9))
def pendant(x, y, z, drop=.9, power=60):
    with at(x, y, 0, z): tube('p_black', [(0, 0, 0), (0, 0, -drop)], .004, 6); lathe('brass', 0, 0, [(.05, -.02), (.05, 0)], 14); lathe('ceramic', 0, 0, [(.19, -drop - .16), (.185, -drop - .13), (.10, -drop - .05), (.03, -drop)], 22); ball('warm', 0, 0, -drop - .12, .045, 12, 6); light('POINT', (0, 0, -drop - .17), power, (.06, .06), (1, .80, .55))
def camera_dome(x, y, z): lathe('p_white', x, y, [(.0001, z - .075), (.04, z - .062), (.055, z - .03), (.07, z - .025), (.07, z)], 16); ball('p_black', x, y, z - .035, .034, 10, 6)
def vent(x, y, z): boxc('p_white', x, y, z - .01, .58, .58, .01, .003, 'Z'); [boxc('p_dark', x, y - .21 + k * .07, z - .0125, .48, .022, .003) for k in range(7)]
def sockets(x, z=.30, n=1): [plate('presa', .10, z) if False else None]; box('p_white', x - .055, 0, z, x + .055, .006, z + .075, .002, 'y'); decal('presa', x, .0065, z, w=.107, h=.074)
def switch(x, z=1.1): box('p_white', x - .036, 0, z, x + .036, .007, z + .072, .002, 'y'); decal('interr', x, .0075, z, w=.07, h=.07)
def wall(x0, y0, x1, y1, h, m, holes=(), low=None, low_h=1.1, skirt='p_dark', rail=None, z0=0.0, gaps=()):
    """a wall you see from its left (going from the first point to the second): holes (from, to, z0, z1) along it; low: another material up to low_h"""
    L = math.hypot(x1 - x0, y1 - y0); a = math.degrees(math.atan2(y1 - y0, x1 - x0)); full = holes; holes = [(q[0] - .045, q[1] + .045, q[2], q[3] + .045) if q[2] < .05 and q[1] - q[0] < 1.4 else q for q in holes]        # (under the door's frame)
    with at(x0, y0, a):
        G[0] += 1; gw = G[0]
        U = sorted({0, L, *[v for q in holes for v in q[:2]]}); Z = sorted({z0, h, *([low_h] if low else []), *[v for q in holes for v in q[2:4]]})
        for u0, u1 in zip(U, U[1:]):
            for z, z_ in zip(Z, Z[1:]):
                if any(q[0] - 1e-6 <= u0 and u1 <= q[1] + 1e-6 and q[2] - 1e-6 <= z and z_ <= q[3] + 1e-6 for q in holes): continue
                face(((u1, 0, z), (u0, 0, z), (u0, 0, z_), (u1, 0, z_)), low if low and z_ <= low_h + 1e-6 else m, gw)
        # the skirting board and the rail, broken at the doors
        cuts = sorted([(q[0], q[1]) for q in full if q[2] < .2] + list(gaps)); u = 0
        for a0, a1 in cuts + [(L, L)]:
            if a0 - u > .02:
                if skirt: box(skirt, u, 0, z0, a0, .014, z0 + .09, .003, 'yz')
                if rail:
                    r = u           # (and at the windows it would run across)
                    for b0, b1 in sorted((q[0], q[1]) for q in full if q[2] < low_h - .03 < q[3] and q[0] >= u and q[1] <= a0) + [(a0, a0)]:
                        if b0 - r > .02: box(rail, r, 0, low_h - .02, b0, .024, low_h + .035, .006, 'y')
                        r = b1
                solid(u, -.10, a0, .0, h)
            u = a1
def room(name, x0, y0, x1, y1, h, floor, ceil):
    """floor and ceiling of a room, and that it is one"""
    a, b = W((x0, y0, 0)), W((x1, y1, 0)); ROOMS.append((name, min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y), h, a.z)); quad(floor, (x0, y0, 0), (x1, y0, 0), (x1, y1, 0), (x0, y1, 0))
    if ceil: quad(ceil, (x0, y1, h), (x1, y1, h), (x1, y0, h), (x0, y0, h))
def door(name, x, y, rz, w=.95, h=2.10, m='door_blue', kind='plain', sign=None, thick=.20, swing=1, to='', style='new'):
    """a door in a wall: x, y the middle of its foot in the middle of the wall; it looks along +y (rz). The leaf is its own piece, hinged on the left (swing 1) or right"""
    keep = CUR[0]; fr = 'walnut' if style == 'old' else 'steel_dark'
    with at(x, y, rz):
        for s in (-1, 1): box(fr, s * w / 2, -thick / 2 - .012, 0, s * (w / 2 + .055), thick / 2 + .012, h + .055, .005)
        box(fr, -w / 2, -thick / 2 - .012, h, w / 2, thick / 2 + .012, h + .055, .005); quad(fr, (-w / 2, thick / 2, .002), (-w / 2, -thick / 2, .002), (w / 2, -thick / 2, .002), (w / 2, thick / 2, .002))
        if sign:
            with at(0, thick / 2 + .001): plate(sign, .44, h + .085)
        hx = -w / 2 * swing; p = W((hx, 0, 0)); DOORS.append((name, p.x, p.y, wdir() - 90, w, h, swing, to)); piece('door_' + name); t = .022
        if kind == 'glass':
            for q in ((-w / 2 + .003, .10, -w / 2 + .07, h - .004), (w / 2 - .07, .10, w / 2 - .003, h - .004), (-w / 2 + .003, h - .10, w / 2 - .003, h - .004), (-w / 2 + .003, .008, w / 2 - .003, .16)): box(fr, q[0], -t, q[1], q[2], t, q[3], .004)
            box('glass', -w / 2 + .07, -.004, .16, w / 2 - .07, .004, h - .10)
        elif style == 'old':
            box(m, -w / 2 + .003, -t, .008, w / 2 - .003, t, h - .004, .004)
            for s in (-1, 1):
                for a, b in ((.18, .88), (1.02, h - .16)):
                    for c, d in ((-w / 2 + .12, -.04), (.04, w / 2 - .12)): box(m, c, s * t, a, d, s * (t + .012), b, .011)
        else:
            box(m, -w / 2 + .003, -t, .008, w / 2 - .003, t, h - .004, .003)
            if kind == 'window': box('p_black', w / 2 * swing - swing * .30, -t - .002, 1.35, w / 2 * swing - swing * .16, t + .002, 1.85, .003)
            if kind == 'cell':
                box('p_dark', -.16, -t - .004, 1.45, .16, t + .004, 1.62, .004)
                for z in (.35, 1.0, 1.75): box('steel_dark', -w / 2 + .02, -t - .006, z, w / 2 - .02, t + .006, z + .05, .004)
        lx = (w / 2 - .075) * swing; hm = 'brass' if style == 'old' else 'chrome'
        for s in (-1, 1): boxc(hm, lx, s * (t + .004), .95, .036, .008, .17, .003); tube(hm, [(lx, s * t, 1.05), (lx, s * (t + .052), 1.05), (lx - swing * .115, s * (t + .055), 1.05)], .0095, 9)
    CUR[0] = keep
def window(x, y, rz, w, z0, z1, style='new', n=2, thick=.28, power=150, grille=False, view=0):
    """a window seen from its room (+y): the frame, the sill, the pane (drawn with the real outside) and the day coming in"""
    with at(x, y, rz):
        fr = 'steel_dark' if style == 'new' else 'walnut'; d = -thick + .06; m = 'p_white_r' if style == 'new' else 'cream_hi_r'
        quad(m, (-w / 2, 0, z0), (-w / 2, d, z0), (-w / 2, d, z1), (-w / 2, 0, z1)); quad(m, (w / 2, d, z0), (w / 2, 0, z0), (w / 2, 0, z1), (w / 2, d, z1)); quad(m, (-w / 2, 0, z1), (-w / 2, d, z1), (w / 2, d, z1), (w / 2, 0, z1)); box('istria', -w / 2 - (.04 if z0 > .3 else 0), d, z0 - .03, w / 2 + (.04 if z0 > .3 else 0), .05 if z0 > .3 else 0, z0, .006)
        for q in ((-w / 2, z0, -w / 2 + .05, z1), (w / 2 - .05, z0, w / 2, z1), (-w / 2, z0, w / 2, z0 + .05), (-w / 2, z1 - .05, w / 2, z1)): box(fr, q[0], d - .03, q[1], q[2], d + .03, q[3], .005)
        for k in range(1, n): u = -w / 2 + w * k / n; box(fr, u - .025, d - .03, z0 + .05, u + .025, d + .03, z1 - .05, .005)
        if style == 'old': [box(fr, -w / 2 + .05, d - .015, z0 + (z1 - z0) * k / 3 - .012, w / 2 - .05, d + .015, z0 + (z1 - z0) * k / 3 + .012, .003) for k in (1, 2)]
        if grille:
            for k in range(1, int(w / .12)): u = -w / 2 + k * w / int(w / .12); cyl('p_black', u, d - .12, z0, z1, .008, 6)
            for z in (z0 + .3, (z0 + z1) / 2, z1 - .3): box('p_black', -w / 2, d - .128, z - .008, w / 2, d - .112, z + .008)
        a = [tuple(W(p)) for p in ((w / 2, d, z0), (-w / 2, d, z0), (-w / 2, d, z1), (w / 2, d, z1))]; WINDOWS.append((a, view)); light('AREA', (0, d - .02, (z0 + z1) / 2), power * w * (z1 - z0), (w * .96, (z1 - z0) * .96), (.86, .93, 1.), (0, 5, (z0 + z1) / 2 - 2.0), 'day', 170)
