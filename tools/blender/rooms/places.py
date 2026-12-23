"""What each of the two houses has for itself. HQ: a glass hall with a boat in it, rings of light, a ship's bridge of glass. San Lorenzo: a court with its well,
an outside stair, shutters, a stone fountain, a stove with the coffee on it. Nothing here is used by both."""
from things3 import *

def steps_solid(x0, x1, y0, y1, z0, z1, n, m, ax=0, side=None, nose=None):
    """a flight filled to the ground, rising along x (0) or y (1) from z0 to z1"""
    for k in range(n):
        a = k / n; z = z0 + (z1 - z0) * (k + 1) / n; lo = min(z0, z1)
        if ax == 0: p, q = x0 + (x1 - x0) * a, x0 + (x1 - x0) * (a + 1 / n); box(m, min(p, q), y0, lo, max(p, q), y1, z, .004); nose and box(nose, p - .012, y0, z - .03, p + .02, y1, z + .001, .003)
        else: p, q = y0 + (y1 - y0) * a, y0 + (y1 - y0) * (a + 1 / n); box(m, x0, min(p, q), lo, x1, max(p, q), z, .004); nose and box(nose, x0, p - .012, z - .03, x1, p + .02, z + .001, .003)
    stairs_at(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1), z0, z1, ax)
def rail_glass(x0, y0, x1, y1, z0, z1=None, h=1.0):
    z1 = z0 if z1 is None else z1; face(((x0, y0, z0), (x1, y1, z1), (x1, y1, z1 + h), (x0, y0, z0 + h)), 'glass'); tube('chrome', [(x0, y0, z0 + h), (x1, y1, z1 + h)], .022, 10); [tube('chrome', [(x, y, z), (x, y, z + h)], .014, 8) for x, y, z in ((x0, y0, z0), (x1, y1, z1))]
# ------------------------------------------------------------------ the headquarters
def boat_shown(L=5.4):
    """an old patrol boat on its cradle: lapstrake hull, varnished deck and cabin. Along x, bow to +x, its keel's line at y = 0"""
    n = 26; g = G; prof = [(0., 0.), (.42, .10), (.78, .34), (.92, .62), (1., .92)]
    beam = lambda t: (.80 * (1 - max(0, t - .45) ** 2.2 * 3.6) if t > .45 else .74 + .06 * (t / .45)); sheer = lambda t: .10 * (t - .35) ** 2 * 5; keel = lambda t: .32 * max(0, t - .62) ** 1.8 * 3.2; Z = .62
    P = [[(L * (t - .5), max(.012, beam(t)) * b, Z + keel(t) * (1 - z) + z * .82 + sheer(t) * z) for b, z in prof] for t in [i / n for i in range(n + 1)]]
    for s in (1, -1):
        for k in range(len(prof) - 1):
            G[0] += 1; m = 'p_white' if k > 0 else 'p_blue'
            for i in range(n): q = [P[i][k], P[i + 1][k], P[i + 1][k + 1], P[i][k + 1]]; q = [(x, s * y, z) for x, y, z in q]; face(q if s < 0 else q[::-1], m, G[0])
        for k in range(1, len(prof)): tube('p_white' if k < 4 else 'walnut', [(P[i][k][0], s * (P[i][k][1] + .006), P[i][k][2]) for i in range(n + 1)], .012 if k < 4 else .03, 6)
        tube('p_blue', [(P[i][3][0], s * (P[i][3][1] + .012), P[i][3][2] + .06) for i in range(n)], .03, 6)
    face([(P[0][k][0], P[0][k][1], P[0][k][2]) for k in range(5)][::-1] + [(P[0][k][0], -P[0][k][1], P[0][k][2]) for k in range(5)], 'walnut')
    # the deck forward, the well, the cabin
    for i in range(n): t = (i + .5) / n; a, b = P[i][4], P[i + 1][4]; z = -.03 if t > .58 or t < .12 else -.42; face(((a[0], -a[1], a[2] + z), (b[0], -b[1], b[2] + z), (b[0], b[1], b[2] + z), (a[0], a[1], a[2] + z)), 'oak' if z > -.1 else 'walnut')
    box('walnut', -.55, -.58, 1.32, .75, .58, 1.62, .03); box('p_white', -.62, -.62, 2.02, .55, .62, 2.08, .02)
    for x, y in ((-.50, -.55), (-.50, .55), (.42, -.55), (.42, .55)): tube('walnut', [(x, y, 1.60), (x - .05, y, 2.04)], .022, 7)
    for s in (-1, 1): box('glass', -.45, s * .56 - .004, 1.62, .38, s * .56 + .004, 2.02)
    face(((.46, -.54, 1.62), (.46, .54, 1.62), (.38, .54, 2.02), (.38, -.54, 2.02)), 'glass'); tube('p_blue', [(0, 0, 2.08), (0, 0, 2.17)], .055, 14); tube('chrome', [(.75, 0, 1.62), (.75, 0, 1.70), (.80, 0, 1.76)], .012, 7); tube('chrome', [(-1.0, 0, 1.36), (-1.0, 0, 1.72)], .02, 8); tube('walnut', [(-1.0 + .0, .20 * C(a), 1.72 + .20 * S(a)) for a in [2 * math.pi * k / 24 for k in range(25)]], .014, 7)
    for x in (-1.6, 0.0, 1.5): box('steel_dark', x - .04, -.62, 0, x + .04, .62, .07, .006); [tube('steel_dark', [(x, s * .52, .05), (x, s * .66, .92)], .025, 8) for s in (-1, 1)]; box('rubber', x - .06, -.35, .55, x + .06, .35, .62, .01)
    solid(-L / 2, -.9, L / 2, .9, 2.0); box('steel', -L / 2 + .2, -1.25, 0, L / 2 - .2, -1.20, .03); [tube('chrome', [(x, y, 0), (x, y, .85)], .02, 8) for x in (-L / 2 - .1, L / 2 + .1) for y in (-1.15, 1.15)]
    for y in (-1.15, 1.15): tube('p_blue', [(-L / 2 - .1 + (L + .2) * k / 10, y, .82 - .16 * S(math.pi * k / 10)) for k in range(11)], .016, 7)
def island():
    """the reception: a long low curve of white, lit from under its lip; the public on +y"""
    n = 22; R0 = 3.4; A = .62; pt = lambda r, k: (r * S(A * (2 * k / n - 1)), R0 * -1 + r * C(A * (2 * k / n - 1)) + .30)
    for k in range(n):
        a, b = pt(R0, k), pt(R0, k + 1); c, d = pt(R0 - .30, k), pt(R0 - .30, k + 1); e, f = pt(R0 - .82, k), pt(R0 - .82, k + 1)
        face(((*b, .08), (*a, .08), (*a, 1.04), (*b, 1.04)), 'p_white', 9001); face(((*a, 1.04), (*c, 1.04), (*d, 1.04), (*b, 1.04)), 'p_white', 9002); face(((*c, .74), (*d, .74), (*d, 1.04), (*c, 1.04)), 'p_white', 9003); face(((*c, .74), (*e, .74), (*f, .74), (*d, .74)), 'oak', 9004); face(((*e, .70), (*e, .74), (*f, .74), (*f, .70))[::-1], 'oak', 9005)
        o, q = pt(R0 + .012, k), pt(R0 + .012, k + 1); face(((*q, .055), (*o, .055), (*o, .080), (*q, .080)), 'dim', 0); face(((*q, .52), (*o, .52), (*o, .54), (*q, .54)), 'p_blue', 0)
    for s in (0, n): a, e = pt(R0, s), pt(R0 - .82, s); q = ((*a, 0), (*e, 0), (*e, .74), (*a, 1.04)); face(q, 'p_white'); face(q[::-1], 'p_white')
    for k in range(6): u = -1.75 + k * .7; solid(u - .35, .30 - (abs(u) / 2) ** 2 * .9 - .72, u + .35, .34 - (abs(u) / 2) ** 2 * .75, 1.05)
def ring_light(x, y, z, r, power=60, drop=1.2):
    p = [(x + r * C(a), y + r * S(a), z - drop) for a in [2 * math.pi * k / 40 for k in range(41)]]; tube('p_white', p, .045, 8); tube('dim', [(a, b, c - .045) for a, b, c in p], .026, 6); [tube('chrome', [(x + r * C(a), y + r * S(a), z - drop), (x, y, z)], .003, 4) for a in (0, 2.09, 4.19)]
    for k in range(4): a = k * math.pi / 2 + .4; light('POINT', (x + r * C(a), y + r * S(a), z - drop - .10), power / 4, (.12, .12))
def slats(x0, x1, h, m='oak', gap=.10):
    """upright timbers along y = 0"""
    n = int((x1 - x0) / gap); box('p_dark', x0, 0, 0, x1, .012, h); [box(m, x0 + gap * k + .02, .012, .02, x0 + gap * k + .065, .055, h - .02, .004, 'y') for k in range(n)]
def green_wall(w, h, z=.4):
    box('p_dark', -w / 2, 0, z, w / 2, .06, z + h, .01)
    for k in range(int(w * h * 46)):
        x = R.uniform(-w / 2 + .05, w / 2 - .05); q = R.uniform(z + .05, z + h - .03); l = R.uniform(.12, .26); a = R.uniform(-1.1, 1.1); d = R.uniform(.09, .20); t = (S(a) * l, d, -C(a) * l * .55); u = (C(a) * l * .22, 0, S(a) * l * .22); m = R.choice(('leaf', 'leaf', 'leaf2'))
        p = ((x, .05, q), (x + t[0] * .5 + u[0], .05 + d * .75, q + t[2] * .3 + u[2] + .03), (x + t[0], .05 + d, q + t[2]), (x + t[0] * .5 - u[0], .05 + d * .75, q + t[2] * .3 - u[2] + .03)); face(p, m); face(p[::-1], m)
def sofa_round(r=.95, a0=0, a1=3.3, m='panel_blue'):
    n = 16
    for k in range(n):
        a, b = a0 + (a1 - a0) * k / n, a0 + (a1 - a0) * (k + 1) / n; q = lambda rr, t, z: (rr * C(t), rr * S(t), z); g = 9100
        for (r0, z0), (r1, z1) in zip(((r - .62, .06), (r - .62, .42), (r - .10, .44), (r - .06, .80), (r + .08, .80), (r + .10, .06)), ((r - .62, .42), (r - .10, .44), (r - .06, .80), (r + .08, .80), (r + .10, .06))): g += 1; face((q(r0, b, z0), q(r0, a, z0), q(r1, a, z1), q(r1, b, z1)), m, g)
    for t in (a0, a1): p = [(r1 * C(t), r1 * S(t), z) for r1, z in ((r - .62, .06), (r - .62, .42), (r - .10, .44), (r - .06, .80), (r + .08, .80), (r + .10, .06))]; face(p, m); face(p[::-1], m)
    for k in range(3): t = a0 + (a1 - a0) * (k + .5) / 3; spot('seat', (r - .36) * C(t), (r - .36) * S(t), math.degrees(t) + 180, z=.43)
    for k in range(5): t = a0 + (a1 - a0) * (k + .5) / 5; x, y = (r - .1) * C(t), (r - .1) * S(t); solid(x - .22, y - .22, x + .22, y + .22, .8)
def table_low(r=.36): lathe('p_white', 0, 0, [(.20, 0), (.20, .02), (.03, .03), (.03, .36), (r, .37), (r, .40), (.0001, .40)], 28); solid(-r * .7, -r * .7, r * .7, r * .7, .4)
def totem():
    """a lit column with the notices and the tickets"""
    box('p_white', -.36, 0, 0, .36, .16, 1.95, .02); decal('n_orari', -.0, .162, 1.02, w=.60, lit=.85); decal('numero', 0, .162, .70, w=.24) if 'numero' in SHEET else None; box('p_dark', -.12, .16, .60, .12, .19, .64, .004); solid(-.36, 0, .36, .16, 1.95); spot('board', 0, 1.1); spot('ticket', .0, .75)
def bar_modern(L=2.6):
    box('p_dark', -L / 2, .02, 0, L / 2, .58, .08); box('p_white', -L / 2, 0, .08, L / 2, .60, .90, .006); box('marble' if False else 'istria', -L / 2 - .03, 0, .90, L / 2 + .03, .64, .94, .006); solid(-L / 2, 0, L / 2, .62, .94)
    with at(-L * .22, .30, 0, .94): box('chrome', -.30, -.18, 0, .30, .18, .06, .01); box('p_red', -.29, -.17, .10, .29, .10, .42, .03); box('chrome', -.30, -.19, .42, .30, .16, .45, .006); [tube('chrome', [(x, .10, .22), (x, .17, .20), (x, .30, .19)], .013, 8) for x in (-.13, .13)]; [cup(x, .14, .06, 'ceramic', .03, .055) for x in (-.13, .13)]; [cup(-.22 + k * .075, -.06, .45, 'ceramic', .03, .055, False) for k in range(7)]
    spot('coffee', -L * .22, 1.12, -90); [cup(.28 + k * .09, .2 + .08 * (k % 2), .94, 'ceramic', .03, .055, False) for k in range(4)]; lathe('p_dark', L * .40, .3, [(.05, .94), (.055, 1.16), (.02, 1.19)], 14)
    for z in (1.45, 1.85): box('oak', -L / 2 + .1, 0, z, L / 2 - .1, .24, z + .03, .005); [lathe(R.choice(('ceramic', 'p_blue', 'terracotta')), -L / 2 + .25 + k * .2, .12, [(.035, z + .03), (.045, z + .12), (.03, z + .18)], 12) for k in range(int((L - .4) / .2))]
def stool(x, y): lathe('chrome', x, y, [(.20, 0), (.20, .012), (.025, .03), (.025, .68)], 20); lathe('fabric', x, y, [(.17, .68), (.18, .70), (.17, .75), (.0001, .755)], 20)
def tap_wall(): box('steel', -.17, 0, .86, .17, .30, 1.0, .04); box('steel', -.17, 0, 1.0, .17, .05, 1.55, .02); tube('chrome', [(0, .05, 1.18), (0, .16, 1.22), (0, .19, 1.17)], .011, 8); spot('water', 0, .95, -90); solid(-.17, 0, .17, .3, 1.0)
def tree_pot(h=2.6):
    lathe('concrete', 0, 0, [(.24, 0), (.32, .55), (.29, .55), (.27, .48)], 20); disc('soil', 0, 0, .49, .27, 16); tube('walnut', [(0, 0, .45), (.03, .02, h * .5), (-.02, 0, h * .78)], [.035, .018], 8); solid(-.3, -.3, .3, .3, 1.)
    for k in range(120):
        a = R.uniform(0, 6.28); u = R.uniform(-1, 1); r = R.uniform(.25, .62); x, y, z = r * C(a) * math.sqrt(1 - u * u), r * S(a) * math.sqrt(1 - u * u), h * .80 + u * .5; l = R.uniform(.10, .19); b = a + R.uniform(-.6, .6); p = ((x, y, z), (x + l * .5 * C(b) - l * .28 * S(b), y + l * .5 * S(b) + l * .28 * C(b), z + .02), (x + l * C(b), y + l * S(b), z - .05), (x + l * .5 * C(b) + l * .28 * S(b), y + l * .5 * S(b) - l * .28 * C(b), z + .02)); m = R.choice(('leaf', 'leaf2')); face(p, m); face(p[::-1], m)
def pod(ui, n=0):
    """two places back to back in the open office"""
    for s in (0, 180):
        with at(0, 0, s): box('p_white', -.80, -.70, .71, .80, -.01, .735, .006); monitor(0, -.20, .735, 180, ui[s > 0], .54); keyboard(0, -.46, .735); mouse(.30, -.44, .735); [box('p_white', q * .78 - .02, -.66, 0, q * .78 + .02, -.62, .71, .004) for q in (-1, 1)]; (papers(-.52, -.40, .735, n, 3, 12) if s == 0 else folder(-.5, -.4, .735, 'p_red', 9))
    box('panel_blue', -.80, -.015, .735, .80, .015, 1.12, .006); solid(-.8, -.7, .8, .7, .74); chair_task(-.05, -1.12, 8); chair_task(.08, 1.12, 172)
    if n == 0: spot('work', 0, -1.12, 90, z=.47)
    if n == 1: spot('work', 0, 1.12, 270, z=.47)
# ------------------------------------------------------------------ San Lorenzo
def finta(w=.9, z0=2.6, h=1.5, m='shutter', open_=1.15, lit=False):
    """a window of the house round the court, seen from it: stone frame, dark panes, two shutters"""
    for q in ((-w / 2 - .11, z0 - .10, -w / 2, z0 + h + .11), (w / 2, z0 - .10, w / 2 + .11, z0 + h + .11), (-w / 2 - .11, z0 + h, w / 2 + .11, z0 + h + .13)): box('istria', q[0], 0, q[1], q[2], .06, q[3], .008)
    box('istria', -w / 2 - .17, 0, z0 - .12, w / 2 + .17, .15, z0, .01); quad('lit_win' if lit else 'win_dark', (w / 2, .012, z0), (-w / 2, .012, z0), (-w / 2, .012, z0 + h), (w / 2, .012, z0 + h)); box('walnut', -.02, .01, z0, .02, .035, z0 + h); box('walnut', -w / 2, .01, z0 + h * .62, w / 2, .035, z0 + h * .62 + .03)
    for s in (-1, 1):
        with at(s * (w / 2 + .02), .07, s * -math.degrees(open_ * .12), 0):
            a, b = sorted((0, s * w / 2)); box(m, a, 0, z0, b, .035, z0 + h, .004); [box(m, a + .04, .035, z0 + .08 + k * .075, b - .04, .045, z0 + .13 + k * .075) for k in range(int((h - .16) / .075))]
def well():
    """the vera da pozzo in the middle of the court"""
    [lathe(m, 0, 0, p, 8 if k == 0 else 28) for k, (m, p) in enumerate((('istria', [(1.02, 0), (1.02, .16), (.0001, .16)]), ('istria', [(.58, .16), (.60, .22), (.50, .30), (.52, .62), (.66, .82), (.68, .92), (.52, .92), (.50, .86)])))]; disc('rust', 0, 0, .88, .51, 26); tube('rust', [(.40 * C(a), .40 * S(a), .885) for a in [2 * math.pi * k / 24 for k in range(25)]], .012, 6); [tube('rust', [(-.5 * C(a), -.5 * S(a), .885), (.5 * C(a), .5 * S(a), .885)], .012, 6) for a in (0, 1.05, 2.09)]
    for k in range(8): a = math.pi / 4 * k; tube('istria', [(.545 * C(a), .545 * S(a), .34), (.585 * C(a), .585 * S(a), .62)], .035, 8)
    solid(-.78, -.78, .78, .78, 1.); spot('well', 0, -1.35, 90)
def cat():
    """Mosè, asleep on the lid: curled up, his tail round him"""
    G[0] += 1; n = 20; p = [(.17 * C(a), .13 * S(a), .075) for a in [-.4 + 4.6 * k / n for k in range(n + 1)]]; tube('fur', p, [.045 + .045 * S(math.pi * min(1, k / n * 1.25)) for k in range(n + 1)], 12); ball('fur', .165, -.075, .085, .062, 14, 10, .85)
    for s in (-1, 1): q = (.175 + s * .030, -.062, .125); face(((q[0] - .02, q[1], q[2]), (q[0] + .02, q[1], q[2]), (q[0], q[1] + .008, q[2] + .042)), 'fur'); face(((q[0] + .02, q[1] + .01, q[2]), (q[0] - .02, q[1] + .01, q[2]), (q[0], q[1] + .008, q[2] + .042)), 'fur')
    ball('p_white', .182, -.125, .068, .022, 10, 6, .8); ball('p_red', .184, -.146, .073, .006, 6, 4); tube('fur', [(-.13, .06, .05), (-.20, -.03, .035), (-.12, -.15, .03), (.02, -.19, .03), (.12, -.17, .03)], [.030, .018], 9)
def fountain():
    """a stone basin on the wall with a brass spout"""
    box('istria', -.36, 0, .55, .36, .10, 1.55, .02); lathe('istria', 0, .0, [(.10, .30), (.30, .62), (.38, .72), (.34, .72), (.28, .64)], 26); ball('istria', 0, .11, 1.18, .10, 14, 10, .9); tube('brass', [(0, .18, 1.16), (0, .27, 1.13), (0, .28, 1.09)], .014, 9); disc('water', 0, .0, .675, .30, 24); box('istria', -.30, 0, 0, .30, .22, .34, .02); spot('water', 0, .95, -90); solid(-.38, 0, .38, .38, .8)
def stove():
    """the coffee, here: an iron stove, its pipe, the moka on top; cups on a shelf"""
    box('rust', -.34, .10, .14, .34, .62, .78, .02); box('p_black', -.37, .07, .78, .37, .65, .82, .008); [tube('p_black', [(x, y, 0), (x, y, .15)], .025, 8) for x in (-.27, .27) for y in (.18, .54)]; box('p_black', -.20, .62, .30, .20, .635, .60, .008); quad('warm', (.13, .6355, .34), (-.13, .6355, .34), (-.13, .6355, .40), (.13, .6355, .40)); tube('brass', [(-.10, .64, .66), (-.10, .67, .66), (.10, .67, .66), (.10, .64, .66)], .008, 7); tube('p_black', [(.18, .24, .82), (.18, .24, 2.35), (.18, .02, 2.55)], .06, 14)
    lathe('steel', -.12, .38, [(.062, .82), (.050, .89), (.046, .90), (.060, .99), (.0001, 1.01)], 8); ball('p_black', -.12, .38, 1.02, .012, 8, 6); tube('p_black', [(-.17, .38, .97), (-.215, .38, .96), (-.21, .38, .88)], .009, 7); light('POINT', (0, .75, .36), 3, (.05, .05), (1, .5, .2)); box('walnut', -.95, 0, 1.40, -.42, .20, 1.43, .005); [cup(-.88 + k * .11, .10, 1.43, 'ceramic', .032, .06, False) for k in range(5)]; spot('coffee', 0, 1.15, -90); solid(-.38, .05, .38, .66, .9)
def lantern(x, y, z, rz=0, power=16):
    with at(x, y, rz, z): tube('p_black', [(0, 0, .30), (0, .16, .36), (0, .34, .30)], .011, 8); tube('p_black', [(0, 0, .05), (0, .16, .20), (0, .30, .30)], .007, 6); box('p_black', -.09, .25, .24, .09, .43, .27, .01); box('p_black', -.07, .27, -.06, .07, .41, -.04, .006); [tube('p_black', [(sx * .065, .34 + sy * .065, -.05), (sx * .085, .34 + sy * .085, .25)], .006, 5) for sx in (-1, 1) for sy in (-1, 1)]; ball('warm', 0, .34, .08, .035, 10, 6); light('POINT', (0, .34, .06), power, (.05, .05), (1, .74, .46))
def pots(n=4, w=1.4):
    for k in range(n):
        x = -w / 2 + w * (k + .5) / n; r = R.uniform(.10, .15); lathe('terracotta', x, .18, [(r * .7, 0), (r, r * 1.7), (r * 1.1, r * 1.7), (r * 1.1, r * 1.95), (r * .92, r * 1.95), (r * .9, r * 1.7)], 16); disc('soil', x, .18, r * 1.75, r * .9, 14); z = r * 1.75
        for q in range(26): a = R.uniform(0, 6.28); l = R.uniform(.10, .26); d = R.uniform(.02, .12); p = ((x, .18, z), (x + d * C(a) - .018 * S(a), .18 + d * S(a) + .018 * C(a), z + l * .7), (x + d * 1.7 * C(a), .18 + d * 1.7 * S(a), z + l), (x + d * C(a) + .018 * S(a), .18 + d * S(a) - .018 * C(a), z + l * .7)); m = 'leaf' if q % 3 else 'leaf2'; face(p, m); face(p[::-1], m)
        for q in range(5 if k % 2 else 0): a = R.uniform(0, 6.28); ball('p_red', x + .10 * C(a), .18 + .10 * S(a), z + R.uniform(.12, .24), .018, 7, 5)
def iron_gate(name, x, y, rz, w, h, to):
    """a leaf of wrought iron one sees through; hinged like any door"""
    keep = CUR[0]
    with at(x, y, rz):
        for s in (-1, 1): box('istria', s * w / 2, -.20, 0, s * (w / 2 + .16), .20, h + .16, .014)
        box('istria', -w / 2, -.20, h, w / 2, .20, h + .16, .014); quad('istria', (-w / 2, .2, .003), (-w / 2, -.2, .003), (w / 2, -.2, .003), (w / 2, .2, .003)); hx = -w / 2; p = W((hx, 0, 0)); DOORS.append((name, p.x, p.y, wdir() - 90, w, h, 1, to)); piece('door_' + name)
        for a, b in (((-w / 2 + .02, .03), (-w / 2 + .02, h - .02)), ((w / 2 - .02, .03), (w / 2 - .02, h - .02)), ((-w / 2, .05), (w / 2, .05)), ((-w / 2, 1.0), (w / 2, 1.0)), ((-w / 2, h - .03), (w / 2, h - .03))): tube('p_black', [(a[0], 0, a[1]), (b[0], 0, b[1])], .016, 7)
        n = int(w / .13); [tube('p_black', [(-w / 2 + w * k / n, 0, .05), (-w / 2 + w * k / n, 0, h - .03)], .008, 6) for k in range(1, n)]
        for k in range(n): x_ = -w / 2 + w * (k + .5) / n; tube('p_black', [(x_ + .045 * C(a), 0, 1.09 + .045 * S(a)) for a in [2 * math.pi * q / 12 for q in range(13)]], .005, 5)
        box('p_black', w / 2 - .14, -.03, .95, w / 2 - .03, .03, 1.10, .006); tube('brass', [(w / 2 - .09, .03, 1.02), (w / 2 - .09, .08, 1.02), (w / 2 - .15, .08, 1.02)], .009, 7); tube('brass', [(w / 2 - .09, -.03, 1.02), (w / 2 - .09, -.08, 1.02), (w / 2 - .15, -.08, 1.02)], .009, 7)
    CUR[0] = keep
def crt(x, y, z, w=.46, rz=0, n=None, uv=None, ui='m_radio', m='p_grey'):
    """an old set with a deep back; [uv] a piece of the live picture"""
    with at(x, y, rz, z):
        h = w * .80; box(m, -w / 2, -.02, 0, w / 2, .10, h, .02); box(m, -w * .36, -.34, .03, w * .36, -.01, h * .86, .05); a, b, c, d = -w / 2 + .035, w / 2 - .035, .055, h - .03
        if n is None: decal(ui, 0, .1015, c, w=b - a, h=d - c, lit=.8)
        else: keep = CUR[0]; piece(f'live_{keep.name}_{n}'); u0, v0, u1, v1 = uv; face(((b, .1015, c), (a, .1015, c), (a, .1015, d), (b, .1015, d)), 'live', 0, ('l', ((u0, v1), (u1, v1), (u1, v0), (u0, v0)), n, 1.0)); CUR[0] = keep
        [tube('p_black', [(w / 2 - .05 - k * .04, .10, .028), (w / 2 - .05 - k * .04, .112, .028)], .010, 8) for k in range(3)]
def switchboard(L=1.5):
    """the old radio set: a sloping desk of switches and dials with a big round speaker"""
    box('walnut', -L / 2, 0, .0, L / 2, .60, .74, .01); face(((L / 2 - .03, .50, .74), (-L / 2 + .03, .50, .74), (-L / 2 + .03, .16, 1.18), (L / 2 - .03, .16, 1.18)), 'steel_dark'); box('walnut', -L / 2, 0, .74, L / 2, .16, 1.22, .01); [face(p, 'walnut') or face(p[::-1], 'walnut') for x in (-L / 2 + .02, L / 2 - .02) for p in [((x, .16, .74), (x, .52, .74), (x, .16, 1.20))]]
    k_ = (.44 / .34)
    for r in range(3):
        for c in range(11): x = -L / 2 + .14 + c * (L - .60) / 10; t = .2 + r * .26; y, z = .50 - .34 * t, .74 + .44 * t; tube(('p_grey', 'p_red', 'brass')[(r * 7 + c * 3) % 3], [(x, y, z), (x, y + .03, z + .024)], .009, 7); (c + r) % 4 == 0 and ball('warm', x + .03, y + .012, z + .012, .006, 6, 4)
    tube('p_black', [(L / 2 - .25, .30, 1.0), (L / 2 - .25, .335, 1.027)], .13, 22); tube('brass', [(-L / 2 + .2, .52, .75), (-L / 2 + .2, .56, .95), (-L / 2 + .2, .62, 1.02)], .008, 7); ball('p_black', -L / 2 + .2, .64, 1.03, .024, 10, 7); solid(-L / 2, 0, L / 2, .60, 1.2)
def key_board(w=.7, h=.5): box('walnut', -w / 2, 0, 0, w / 2, .02, h, .005); [(tube('brass', [(x, .02, z), (x, .045, z), (x, .05, z + .012)], .003, 5), R.random() < .8 and (tube('steel', [(x + .010 * C(a), .043, z - .02 + .010 * S(a)) for a in [2 * math.pi * q / 8 for q in range(9)]], .002, 4), box('brass', x - .003, .041, z - .075, x + .003, .045, z - .03))) for x in [-w / 2 + .06 + k * (w - .12) / 7 for k in range(8)] for z in (h * .30, h * .58, h * .86)]
def typewriter(x, y, z, rz=0):
    with at(x, y, rz, z): box('p_green', -.17, -.15, 0, .17, .15, .07, .015); box('p_green', -.16, .0, .07, .16, .14, .13, .02); tube('p_black', [(-.20, .08, .155), (.20, .08, .155)], .026, 12); boxc('paper', 0, .09, .15, .20, .003, .20); [lathe('p_black', -.12 + c * .027 + r * .008, -.12 + r * .033, [(.009, .07 + r * .008), (.010, .083 + r * .008), (.0001, .084 + r * .008)], 8) for r in range(4) for c in range(9)]
def wood_locker_row(n, w=.45): pass
