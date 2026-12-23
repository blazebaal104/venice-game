"""The furniture of the changing room, the cells, the commander's office and the armoury. Same rules as things.py. What can be opened is a piece of its own,
hinge_NAME, turned by the game about its spot; what can be taken, or is only there if you earned it, is item_NAME."""
from things2 import *

class own:
    """what is built inside goes into a piece of its own"""
    def __init__(s, name): s.n = name
    def __enter__(s): s.keep = CUR[0]; piece(s.n)
    def __exit__(s, *a): CUR[0] = s.keep
def locker(k, w=.42, h=1.82, d=.48, m='p_grey', open_=None):
    """one door of a row; [open_]: its door is a hinge the game turns, and it can be looked into"""
    n = f'arm_{k}'
    if open_ is None: box(m, -w / 2, 0, .10, w / 2, d, h, .004); lk_front(w, h, d, m, n)
    else:
        box(m, -w / 2, 0, .10, w / 2, .012, h); [box(m, s * (w / 2 - .008) - .008, 0, .10, s * (w / 2 - .008) + .008, d, h) for s in (-1, 1)]; [box(m, -w / 2, 0, z, w / 2, d - .02, z + .016) for z in (.10, h - .34, h - .016)]
        tube('chrome', [(-w / 2, d / 2, h - .40), (w / 2, d / 2, h - .40)], .009, 8); light('POINT', (0, d - .04, h - .05), 5.5, (.03, .03)); light('POINT', (0, d - .05, 1.30), 5.5, (.03, .03)); light('POINT', (0, d - .05, .45), 4, (.03, .03))
        with own('hinge_' + open_): lk_front(w, h, d, m, n)
        spot('hinge_' + open_, -w / 2, d, z=0)
    box('p_dark', -w / 2, .02, 0, w / 2, d - .03, .10); 
def lk_front(w, h, d, m, n):
    box(m, -w / 2 + .004, d - .001, .105, w / 2 - .004, d + .018, h - .004, .004); decal(n, 0, d + .0186, h - .30, w=.16)
    for q in (0, 1):
        for r in range(4): box('p_dark', -w * .28, d + .018, (h - .16 if q == 0 else .26) + r * .022, w * .28, d + .0188, (h - .152 if q == 0 else .268) + r * .022)
    box('chrome', w / 2 - .06, d + .018, .96, w / 2 - .035, d + .034, 1.06, .004)
def bench_slat(L=1.8):
    [box('oak', -L / 2, .02 + k * .10, .42, L / 2, .10 + k * .10, .45, .006) for k in range(4)]; [box('steel_dark', s * (L / 2 - .2) - .02, .04, 0, s * (L / 2 - .2) + .02, .40, .42, .006) for s in (-1, 1)]; solid(-L / 2, 0, L / 2, .42, .45); [spot('seat', x, .24, z=.45) for x in (-L * .27, L * .27)]
def boots(x, y, z=0, rz=0):
    with at(x, y, rz, z):
        for s in (-1, 1): box('leather', s * .06 - .045, -.13, 0, s * .06 + .045, .14, .075, .02); tube('leather', [(s * .06, -.07, .06), (s * .06, -.075, .26)], [.046, .052], 10)
def basin(w=.55):
    box('ceramic', -w / 2, 0, .76, w / 2, .44, .90, .03); box('p_grey', -w / 2 + .05, .05, .895, w / 2 - .05, .37, .902, .01); tube('chrome', [(0, .05, .90), (0, .05, 1.04), (0, .16, 1.05), (0, .17, 1.0)], .012, 8); tube('p_white', [(0, .2, .76), (0, .12, .5), (0, .02, .48)], .025, 8); solid(-w / 2, 0, w / 2, .44, .9)
def mirror(w, h, z): box('chrome', -w / 2 - .015, 0, z - .015, w / 2 + .015, .012, z + h + .015, .003); quad('mirror', (w / 2, .0125, z), (-w / 2, .0125, z), (-w / 2, .0125, z + h), (w / 2, .0125, z + h))
def towel(x, z, m='p_white'): box(m, x - .15, .03, z - .55, x + .15, .055, z, .01, ''); tube('chrome', [(x - .2, .0, z), (x - .2, .045, z), (x + .2, .045, z), (x + .2, .0, z)], .008, 7)
# ---- what is taken from the locker
def kit():
    """on the locker's shelf and in it: each a piece of its own, its spot in the middle of it"""
    z = 1.50
    with own('item_torcia'): tube('p_dark', [(-.15, .30, z + .03), (-.02, .30, z + .03)], .019, 12); tube('p_dark', [(-.02, .30, z + .03), (.03, .30, z + .03)], [.019, .030], 12); tube('warm', [(.030, .30, z + .03), (.031, .30, z + .03)], .026, 12)
    spot('item_torcia', -.06, .30, z=z + .03)
    with own('item_radio'): boxc('p_black', .10, .28, z, .062, .036, .13, .008); tube('p_black', [(.082, .28, z + .13), (.082, .28, z + .27)], .006, 7); box('p_grey', .075, .299, z + .03, .125, .301, z + .07); tube('p_yellow', [(.118, .28, z + .13), (.118, .28, z + .145)], .008, 8)
    spot('item_radio', .10, .28, z=z + .07)
    with own('item_manette'):
        for s in (-1, 1): tube('chrome', [(-.10 + s * .045 + .034 * C(a), .40, .13 + .034 + .034 * S(a)) for a in [2 * math.pi * k / 18 for k in range(19)]], .005, 6)
        tube('chrome', [(-.113, .40, .16), (-.087, .40, .16)], .004, 5)
    spot('item_manette', -.10, .40, z=.17)
    with own('item_batteria'): boxc('p_dark', .10, .36, .117, .11, .07, .10, .01); box('p_yellow', .05, .3955, .14, .15, .3965, .19); decal('m_radio', .10, .3968, .15, w=.07, h=.03, lit=.5)
    spot('item_batteria', .10, .36, z=.17)
    with own('item_divisa'): jacket(0, .22, 1.40, 'p_blue', .36, .62)
    spot('item_divisa', 0, .22, z=1.1)
# ---- cells
def bars(x0, x1, h=2.4, m='steel_dark', gap=.105):
    """a wall of bars from x0 to x1 at y = 0"""
    n = int((x1 - x0) / gap)
    for k in range(n + 1): cyl(m, x0 + (x1 - x0) * k / n, 0, .03, h, .011, 8, caps=False)
    for z in (.03, .95, 1.55, h - .02): box(m, x0, -.02, z - .02, x1, .02, z + .02, .003)
    solid(x0, -.06, x1, .06, h)
def gate(x0, x1, h=2.1):
    box('steel', x0 - .02, -.035, 0, x0 + .03, .035, 2.4, .004); box('steel', x1 - .03, -.035, 0, x1 + .02, .035, 2.4, .004); box('steel', x0, -.03, h, x1, .03, h + .06, .004); bars(x0 + .05, x1 - .05, h, 'steel'); box('steel_dark', x1 - .20, -.05, .92, x1 - .05, .05, 1.14, .008); tube('brass', [(x1 - .125, .05, 1.03), (x1 - .125, .058, 1.03)], .016, 12)
def bunk(L=1.95, w=.72):
    """along x, its back against y = 0"""
    box('steel_dark', -L / 2, 0, .36, L / 2, w, .40, .01); cushion('p_blue', -L / 2 + .02, .03, .40, L / 2 - .02, w - .03, .49, .03, .01); cushion('p_white', -L / 2 + .06, .12, .49, -L / 2 + .40, w - .12, .57, .035, .02); [box('steel_dark', s * (L / 2 - .1) - .03, .1, 0, s * (L / 2 - .1) + .03, w - .1, .36, .006) for s in (-1, 1)]
    cushion('p_grey', L / 2 - .55, .08, .49, L / 2 - .12, w - .10, .55, .02, .01); solid(-L / 2, 0, L / 2, w, .5)
def wc(): box('steel', -.18, 0, 0, .18, .5, .40, .05); box('p_dark', -.12, .14, .40, .12, .44, .404, .02); box('steel', -.20, 0, .40, .20, .14, 1.0, .03); solid(-.2, 0, .2, .5, 1.)
def table_steel(L=1.3, d=.75): box('steel', -L / 2, -d / 2, .70, L / 2, d / 2, .74, .008); [box('steel_dark', s * (L / 2 - .15) - .03, -.03, 0, s * (L / 2 - .15) + .03, .03, .70, .006) for s in (-1, 1)]; [boxc('steel_dark', s * (L / 2 - .15), 0, 0, .10, d * .8, .02, .006) for s in (-1, 1)]; tube('chrome', [(-.10, d * .22, .74), (-.10, d * .22, .775), (.10, d * .22, .775), (.10, d * .22, .74)], .008, 8); solid(-L / 2, -d / 2, L / 2, d / 2, .74)
def recorder(x, y, z, rz=0):
    with at(x, y, rz, z): boxc('p_black', 0, 0, 0, .20, .15, .045, .008); [tube('p_grey', [(s * .045, .0, .045), (s * .045, .0, .049)], .024, 14) for s in (-1, 1)]; tube('p_red', [(.08, -.055, .045), (.08, -.055, .050)], .007, 8); tube('p_black', [(-.13, .04, 0), (-.13, .04, .12)], .005, 6); ball('p_black', -.13, .04, .13, .016, 8, 6)
# ---- the commander's
def desk_big(L=1.95, d=.92):
    box('walnut', -L / 2 - .03, -.12, .72, L / 2 + .03, d - .12, .765, .012); box('leather', -L / 2 + .25, -.02, .765, L / 2 - .25, d - .28, .768)
    for s in (-1, 1):
        x0, x1 = sorted((s * L / 2, s * (L / 2 - .46))); box('walnut', x0, -.08, .06, x1, d - .16, .72, .006)
        for k in range(3): box('walnut', x0 + .03, -.095, .10 + k * .205, x1 - .03, -.075, .285 + k * .205, .006); ball('brass', (x0 + x1) / 2, -.105, .19 + k * .205, .013, 8, 6)
    box('walnut', -L / 2, d - .18, .06, L / 2, d - .15, .72, .004); [box('walnut', -L / 2 + .06 + k * (L - .12) / 4, d - .152, .14, -L / 2 + .04 + (k + 1) * (L - .12) / 4 - .02, d - .138, .66, .010) for k in range(4)]; solid(-L / 2 - .03, -.12, L / 2 + .03, d - .12, .77)
def armchair(m='leather'):
    cushion(m, -.27, .08, .24, .27, .66, .45, .05, .02); box(m, -.36, .02, .05, .36, .70, .26, .03)
    with at(0, .02, 0, .30, rx=6): cushion_back(m, .60, .58, .14)
    for s in (-1, 1): cushion(m, s * .33 - .07, .02, .22, s * .33 + .07, .70, .60, .05, .01)
    [tube('walnut', [(x, y, 0), (x, y, .06)], .02, 8) for x in (-.3, .3) for y in (.08, .62)]; solid(-.40, 0, .40, .70, .6); spot('seat', 0, .36, z=.44)
def books(w=1.2, h=2.2, d=.32, m='walnut', n=6):
    box(m, -w / 2, 0, 0, w / 2, .012, h); [box(m, s * (w / 2 - .015) - .015, 0, 0, s * (w / 2 - .015) + .015, d, h, .003) for s in (-1, 1)]; cols = ('p_red', 'p_blue', 'p_green', 'leather', 'walnut', 'terracotta', 'p_dark')
    for k in range(n + 1): z = .05 + k * (h - .08) / n; box(m, -w / 2 + .02, .01, z, w / 2 - .02, d, z + .025, .003)
    for k in range(n):
        z = .075 + k * (h - .08) / n; x = -w / 2 + .05
        while x < w / 2 - .09:
            if R.random() < .10: x += .09; continue
            t = R.uniform(.022, .05); q = R.uniform(.18, (h - .08) / n - .05); box(R.choice(cols), x, .06, z, x + t, d - R.uniform(.05, .09), z + q, .003); (R.random() < .5) and box('brass', x + .003, d - .052, z + q * .7, x + t - .003, d - .0505, z + q * .74); x += t + .003
    solid(-w / 2, 0, w / 2, d, h)
def medal_case(w=1.0, z=1.15, h=.62, n=6):
    """a flat glass case on the wall; each medal is there when it is earned: item_medaglia_K"""
    box('walnut', -w / 2, 0, z, w / 2, .02, z + h, .006); quad('fabric_red', (w / 2 - .04, .0215, z + .04), (-w / 2 + .04, .0215, z + .04), (-w / 2 + .04, .0215, z + h - .04), (w / 2 - .04, .0215, z + h - .04))
    for q in ((-w / 2, z, w / 2, z + .04), (-w / 2, z + h - .04, w / 2, z + h), (-w / 2, z, -w / 2 + .04, z + h), (w / 2 - .04, z, w / 2, z + h)): box('walnut', q[0], 0, q[1], q[2], .075, q[3], .006)
    box('glass', -w / 2 + .04, .068, z + .04, w / 2 - .04, .071, z + h - .04); light('AREA', (0, .30, z + h + .12), 5, (w * .8, .05), (1, .9, .75), (0, .02, z + h * .4)); tube('brass', [(-w * .4, .30, z + h + .13), (w * .4, .30, z + h + .13)], .012, 8); tube('brass', [(0, 0, z + h + .10), (0, .30, z + h + .13)], .007, 6)
    for k in range(n):
        x = -w / 2 + .04 + (w - .08) * (k + .5) / n; y = .030
        with own(f'item_medaglia_{k}'): m = ('p_blue', 'p_green', 'p_yellow', 'p_red', 'p_white', 'p_blue')[k]; box(m, x - .024, y, z + h * .52, x + .024, y + .004, z + h * .52 + .12); box('p_white', x - .006, y + .001, z + h * .52, x + .006, y + .005, z + h * .52 + .12); tube('brass', [(x, y, z + h * .43), (x, y + .008, z + h * .43)], .036, 22); tube('chrome' if k % 2 else 'brass', [(x, y + .008, z + h * .43), (x, y + .011, z + h * .43)], .024, 5 + k)
        spot(f'item_medaglia_{k}', x, y, z=z + h * .5)
def award(k, w=.40, z=1.4):
    with own(f'item_encomio_{k}'): frame(f'encomio{k}', w, 'walnut', z)
    spot(f'item_encomio_{k}', 0, .02, z=z)
def safe(): box('steel_dark', -.28, 0, 0, .28, .52, .78, .012); box('p_dark', -.23, .52, .06, .23, .535, .72, .008); tube('chrome', [(.02, .535, .42), (.02, .565, .42)], .042, 20); tube('chrome', [(-.13, .535, .40), (-.13, .575, .40), (-.13, .575, .30)], .012, 8); solid(-.28, 0, .28, .54, .78)
def ship_model(x, y, z, rz=0, L=.62):
    with at(x, y, rz, z):
        boxc('walnut', 0, 0, 0, L * 1.1, .16, .025, .006); [tube('brass', [(s * L * .28, 0, .025), (s * L * .28, 0, .07)], .008, 7) for s in (-1, 1)]; G[0] += 1; g = G[0]; n = 12
        P = [[(L * (i / n - .5), s * .068 * math.sin(math.pi * min(1, (i / n) * 1.12 + .16)) ** .7 * (1 - q * .55), .07 + .075 * (1 - q) + .02 * (i / n) ** 3) for i in range(n + 1)] for s in (-1, 1) for q in (0, 1)]
        for a, b, f in ((0, 1, 0), (2, 3, 1)):
            for i in range(n): q = (P[a][i], P[b][i], P[b][i + 1], P[a][i + 1]); face(q[::-1] if f else q, 'p_white', g)
        for i in range(n): face((P[0][i], P[0][i + 1], P[2][i + 1], P[2][i]), 'oak', 0)
        boxc('p_white', -.04, 0, .14, L * .34, .085, .07, .01); boxc('p_blue', -.04, 0, .15, L * .345, .088, .02, .004); boxc('p_dark', .01, 0, .178, L * .20, .088, .024, .004); tube('p_blue', [(-.06, 0, .21), (-.06, 0, .225)], .012, 8); tube('chrome', [(-.10, 0, .21), (-.10, 0, .30)], .003, 5)
# ---- the armoury and what was seized
def hatch(x0, x1, z0=1.0, z1=2.0):
    """in a hole of the wall at y = 0: the counter, the grille, the gap to pass things through"""
    box('steel', x0 - .06, -.32, z0 - .04, x1 + .06, .24, z0, .008); [box('steel_dark', x - .02, -.14, z0, x + .02, -.10, z1, .003) for x in (x0 + .02, (x0 + x1) / 2, x1 - .02)]; box('steel_dark', x0, -.14, z0 + .26, x1, -.10, z0 + .30, .003); box('steel_dark', x0, -.14, z1 - .04, x1, -.10, z1, .003)
    n = int((x1 - x0) / .09)
    for k in range(1, n): x = x0 + (x1 - x0) * k / n; cyl('steel_dark', x, -.12, z0 + .30, z1, .006, 6, caps=False)
def weapon_cab(w=.9, h=1.9):
    """closed steel, a small window: nothing to be seen in it but the numbers of its places"""
    box('steel_dark', -w / 2, 0, 0, w / 2, .5, h, .006); [box('p_dark', s * w / 4 - w / 4 + .02, .50, .05, s * w / 4 + w / 4 - .02, .512, h - .04, .004) for s in (-1, 1)]; [box('chrome', s * .04 - .01, .512, .9, s * .04 + .01, .535, 1.1, .004) for s in (-1, 1)]; decal('tag0', -w / 4, .513, h - .35, w=.18); decal('tag0', w / 4, .513, h - .35, w=.18); solid(-w / 2, 0, w / 2, .53, h)
def shelf_steel(w=1.6, h=2.0, d=.5, n=4):
    for x in (-w / 2, w / 2 - .035):
        for y in (0, d - .035): box('steel_dark', x, y, 0, x + .035, y + .035, h, .002)
    for k in range(n): z = .12 + k * (h - .16) / (n - 1); box('steel', -w / 2, 0, z, w / 2, d, z + .025, .003)
    solid(-w / 2, 0, w / 2, d, h); return [.145 + k * (h - .16) / (n - 1) for k in range(n)]
def carton(x, y, z, w=.38, d=.32, h=.26, tag=0, rz=0):
    with at(x, y, rz, z): boxc('cork', 0, 0, 0, w, d, h, .004, 'z'); box('p_yellow', -.03, -d / 2 - .001, h - .001, .03, d / 2 + .001, h + .001); decal(f'tag{tag % 3}', 0, d / 2 + .0015, h * .35, w=.15)
def tagged(x, y, z, k=0, rz=0):
    with at(x, y, rz, z): tube('p_white', [(0, 0, .10), (0, .02, .04)], .0015, 4); decal(f'tag{k % 3}', 0, .021, -.04, w=.13)
def outboard(m='p_dark'):
    """an outboard engine on a stand, its propeller to -y"""
    boxc('steel_dark', 0, 0, 0, .5, .5, .03, .005); [tube('steel_dark', [(s * .2, .2, .03), (s * .06, 0, .72)], .014, 7) for s in (-1, 1)]; [tube('steel_dark', [(s * .2, -.2, .03), (s * .06, 0, .72)], .014, 7) for s in (-1, 1)]; box('steel_dark', -.10, -.03, .70, .10, .03, .80, .004)
    boxc(m, 0, -.10, .78, .26, .40, .30, .06); box('p_white', -.131, -.24, .90, -.1305, .06, .95); box('p_white', .1305, -.24, .90, .131, .06, .95); boxc(m, 0, -.12, .28, .09, .16, .52, .03); boxc('p_grey', 0, -.12, .16, .07, .30, .10, .03); tube('p_grey', [(0, -.26, .21), (0, -.31, .21)], .03, 10)
    for k in range(3): a = 2 * math.pi * k / 3; f = lambda r, o, y: (r * C(a + o), y, .21 + r * S(a + o)); q = (f(.03, -.4, -.29), f(.115, -.35, -.31), f(.115, .45, -.27), f(.03, .4, -.27)); face(q, 'p_grey', 0); face(tuple((x, y + .004, z) for x, y, z in q[::-1]), 'p_grey', 0)
    tube('p_black', [(0, .10, .92), (0, .42, 1.0)], .018, 8); solid(-.25, -.3, .25, .25, 1.0)
def crate(w=.6, d=.42, h=.36, m='oak'):
    for z in (.01, h * .36, h * .70): [box(m, -w / 2, s * d / 2 - .009, z, w / 2, s * d / 2 + .009, z + h * .27, .003) for s in (-1, 1)]; [box(m, s * w / 2 - .009, -d / 2, z, s * w / 2 + .009, d / 2, z + h * .27, .003) for s in (-1, 1)]
    [box(m, sx * (w / 2 - .02) - .014, sy * (d / 2 - .02) - .014, 0, sx * (w / 2 - .02) + .014, sy * (d / 2 - .02) + .014, h, .002) for sx in (-1, 1) for sy in (-1, 1)]; [box(m, -w / 2 - .01, -d / 2 + k * d / 4 + .004, h, w / 2 + .01, -d / 2 + (k + 1) * d / 4 - .004, h + .016, .003) for k in range(4)]
def goods(where):
    """the goods, each by itself, hung on places given as (name, x, y, z, turn) in this frame"""
    F = dict(motore=lambda: outboard(), cassa=lambda: (crate(), tagged(0, .23, .30, 1)), reti=lambda: (lathe('p_green', 0, 0, [(.0001, .20), (.16, .19), (.25, .12), (.27, .03), (.24, 0)], 18), [tube('leaf2', [(.25 * C(a) * (1 - k * .13), .25 * S(a) * (1 - k * .13), .06 + k * .035 + .012 * S(a * 5)) for a in [2 * math.pi * i / 22 for i in range(23)]], .008, 5) for k in range(5)], [ball('p_red', .22 * C(a), .22 * S(a), .18, .032, 8, 6) for a in (.4, 2.1, 4.0)], tagged(0, .26, .16, 0)),
             chiavi=lambda: (tube('chrome', [(.02 * C(a), .02 * S(a), .008) for a in [2 * math.pi * i / 12 for i in range(13)]], .002, 4), [box('brass', .02 + k * .012, -.006 + k * .012, .004, .075 + k * .008, .004 + k * .012, .008, .001) for k in range(2)], ball('p_red', -.045, 0, .022, .022, 10, 6), tagged(.02, .05, .03, 2)),
             stereo=lambda: (boxc('p_black', 0, 0, 0, .52, .30, .34, .02), [tube('p_dark', [(s * .14, .15, .17), (s * .14, .158, .17)], .10, 20) for s in (-1, 1)], [tube('p_grey', [(s * .14, .158, .17), (s * .14, .165, .17)], .035, 14) for s in (-1, 1)], tagged(.2, .16, .12, 1)),
             bottiglie=lambda: ([lathe('p_green' if k % 2 else 'terracotta', -.16 + k * .08, .03 * (k % 2), [(.034, 0), (.036, .02), (.036, .17), (.013, .22), (.013, .28)], 12) for k in range(5)], tagged(0, .09, .10, 0)),
             pistola=lambda: (boxc('p_grey', 0, 0, 0, .34, .24, .07, .012), box('p_dark', -.15, .121, .02, .15, .1215, .055), decal('tag1', 0, .1222, .012, w=.12), box('p_yellow', -.17, -.12, .0705, .17, .12, .0715)),
             documenti=lambda: (papers(0, 0, 0, 1, 4, 8), folder(.05, .02, .012, 'p_yellow', -12, .012), tagged(.06, .17, .05, 2)))
    for n, x, y, z, rz in where:
        with at(x, y, rz, z):
            with own('item_' + n): keep = len(SOLID); F[n](); 
            spot('item_' + n, 0, 0, z=.12)
