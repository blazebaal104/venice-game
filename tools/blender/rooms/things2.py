"""More furniture: the control room's desks and screens, blinds, fans, the server rack. Same rules as things.py: back at y = 0, front to +y."""
from things import *

def desk(L=1.8, d=.80, top='oak', leg='steel_dark', screen=False, z=.74):
    """a table to sit at from -y (its near edge at y = -.12, like the counter's inside)"""
    box(top, -L / 2, -.12, z - .03, L / 2, d - .12, z, .008)
    for s in (-1, 1): x = s * (L / 2 - .05); box(leg, x - .025, -.06, 0, x + .025, d - .18, .03, .006); box(leg, x - .025, d / 2 - .16, .03, x + .025, d / 2 - .08, z - .03, .006)
    box(leg, -L / 2 + .06, d - .22, z - .32, L / 2 - .06, d - .20, z - .04, .003)
    if screen: box('fabric', -L / 2 + .02, d - .135, z, L / 2 - .02, d - .105, z + .36, .008)
    solid(-L / 2, -.12, L / 2, d - .12, z)
def headset(x, y, z, rz=0):
    with at(x, y, rz, z):
        lathe('p_dark', 0, 0, [(.045, 0), (.045, .008), (.012, .014), (.010, .24)], 14); box('p_dark', -.045, -.012, .235, .045, .012, .245, .004)
        tube('p_black', [(.075 * C(a), 0, .185 + .085 * S(a)) for a in [math.pi * k / 12 for k in range(13)]], .006, 6)
        for s in (-1, 1): tube('rubber', [(s * .060, 0, .175), (s * .088, 0, .175)], .034, 14)
        tube('p_black', [(-.085, 0, .165), (-.09, .05, .12), (-.07, .085, .10)], .0035, 5); ball('p_black', -.068, .088, .10, .009, 8, 5)
def ops_desk(n, ui, L=2.05):
    """one dispatcher's place: three screens in an arc, the radio, the telephone, a headset; whoever sits there looks along +y"""
    desk(L, .85, 'p_grey', screen=True); chair_task(0, -.62)
    monitor(-.60, .34, .74, 205, ui[0], .52); monitor(0, .42, .74, 180, ui[1], .56, n=ui[3] if len(ui) > 3 else None); monitor(.60, .34, .74, 155, ui[2], .52)
    keyboard(0, .05, .74); mouse(.30, .06, .74); phone(-.80, .02, .74, 14); radio_base(.84, .14, .74, 200); headset(.60, .02, .74, 30); spot('disp', 0, -.62, z=.47, n=n)
def screen_wall(w, h, z, n, k=1.0, bez=.018):
    """a big picture made of 2 x 2 panels: live picture [n]"""
    box('p_black', -w / 2 - .03, 0, z - .03, w / 2 + .03, .07, z + h + .03, .008); live(n, 0, .0715, z, w, h, k)
    for x in (-w / 2, 0, w / 2): box('p_black', x - bez / 2, .07, z, x + bez / 2, .075, z + h)
    box('p_black', -w / 2, .07, z + h / 2 - bez / 2, w / 2, .075, z + h / 2 + bez / 2)
def tv(w, z, n, k=1.0):
    h = w * 9 / 16; box('p_black', -w / 2 - .02, .03, z - .02, w / 2 + .02, .075, z + h + .02, .008); live(n, 0, .0765, z, w, h, k); box('p_dark', -.12, 0, z + h * .3, .12, .03, z + h * .7)
def rack(w=.62, h=1.95, d=.72):
    box('p_black', -w / 2, 0, 0, w / 2, d, h, .008); decal('rack', 0, d + .002, .30, w=w - .10, h=h - .42, lit=.55); box('steel_dark', w / 2 - .035, d, .08, w / 2 - .015, d + .012, h - .08, .003); solid(-w / 2, 0, w / 2, d, h)
    for k in range(5): box('p_dark', -w / 2 + .05, d, .07 + k * .035, w / 2 - .05, d + .004, .085 + k * .035)
def blind(w, z1, drop=.5, m='fabric'):
    """a roller blind half down, in front of a window"""
    tube('p_white', [(-w / 2, .05, z1 + .06), (w / 2, .05, z1 + .06)], .032, 12); quad(m, (w / 2 - .02, .055, z1 + .06 - drop), (-w / 2 + .02, .055, z1 + .06 - drop), (-w / 2 + .02, .055, z1 + .06), (w / 2 - .02, .055, z1 + .06)); quad(m, (-w / 2 + .02, .051, z1 + .06 - drop), (w / 2 - .02, .051, z1 + .06 - drop), (w / 2 - .02, .051, z1 + .06), (-w / 2 + .02, .051, z1 + .06))
    box('p_white', -w / 2 + .02, .044, z1 + .045 - drop, w / 2 - .02, .062, z1 + .065 - drop, .004); tube('p_white', [(w / 2 - .06, .07, z1 + .04), (w / 2 - .06, .07, z1 - 1.0)], .003, 5)
def whiteboard(w=1.4, z=1.0):
    h = w / SHEET['lavagna'][4]; box('steel', -w / 2 - .02, 0, z - .02, w / 2 + .02, .022, z + h + .02, .005); decal('lavagna', 0, .0235, z, w=w, gloss=.5); box('steel', -w / 2 + .1, .02, z - .04, w / 2 - .1, .085, z - .025, .004)
    for k, m in enumerate(('p_blue', 'p_red', 'p_black', 'p_green')): tube(m, [(-.25 + k * .15, .055, z - .016), (-.14 + k * .15, .055, z - .016)], .009, 8)
def fan_desk(x, y, z, rz=0):
    with at(x, y, rz, z):
        lathe('p_dark', 0, 0, [(.10, 0), (.10, .015), (.03, .03), (.014, .05), (.014, .26)], 18); tube('p_dark', [(0, -.07, .30), (0, .02, .30)], .042, 14)
        for r in (.05, .10, .145): tube('chrome', [(r * C(a), .085 - .03 * (r / .145) ** 2, .30 + r * S(a)) for a in [2 * math.pi * k / 24 for k in range(25)]], .0022, 5)
        for k in range(16): a = 2 * math.pi * k / 16; tube('chrome', [(0, .086, .30), (.145 * C(a), .055, .30 + .145 * S(a)), (.145 * C(a), .02, .30 + .145 * S(a)), (.05 * C(a), -.02, .30 + .05 * S(a))], .0014, 4)
        for k in range(3):
            a = 2 * math.pi * k / 3; p = [(.02, -.25), (.11, -.42), (.125, .1), (.02, .25)]; f = lambda r, o, y: (r * C(a + o), y, .30 + r * S(a + o)); face((f(.02, -.25, .035), f(.115, -.42, .05), f(.125, .15, .02), f(.02, .25, .028)), 'p_blue', 0); face((f(.02, .25, .027), f(.125, .15, .019), f(.115, -.42, .049), f(.02, -.25, .034)), 'p_blue', 0)
def fan_ceiling(name, x, y, z, drop=.45, r=.62):
    """hangs from z; its blades are a piece of their own, spin_NAME, that the game turns"""
    with at(x, y, 0, z):
        tube('brass', [(0, 0, 0), (0, 0, -drop + .06)], .012, 8); lathe('brass', 0, 0, [(.05, -.03), (.06, 0)], 16); lathe('brass', 0, 0, [(.0001, -drop - .07), (.06, -drop - .06), (.09, -drop - .01), (.09, -drop + .04), (.03, -drop + .07)], 20)
        keep = CUR[0]; piece('spin_' + name)
        for k in range(4):
            with at(0, 0, k * 90, -drop): box('brass', .08, -.02, -.004, .18, .02, .004, .002); m = 'walnut'; W0 = .055; W1 = .075; face(((.16, -W0, .010), (r, -W1, .016), (r, W1, -.010), (.16, W0, -.008)), m, 0); face(((.16, W0, -.016), (r, W1, -.018), (r, -W1, .008), (.16, -W0, .002)), m, 0); face(((r, -W1, .008), (r, W1, -.018), (r, W1, -.010), (r, -W1, .016)), m, 0)
        CUR[0] = keep; spot('fan', 0, 0, z=-drop, r=r)
def coat_hooks(n=4, coats=2):
    box('oak', -n * .11, 0, 1.62, n * .11, .022, 1.72, .005)
    for k in range(n): x = (k - (n - 1) / 2) * .2; tube('chrome', [(x, .02, 1.66), (x, .07, 1.65), (x, .085, 1.69)], .006, 7)
    for k in range(coats): jacket((k * 2 - (n - 1) / 2) * .2, .08, 1.66, ('p_blue', 'p_dark')[k % 2])
def jacket(x, y, z, m='p_blue', w=.40, h=.72):
    """a jacket on a hook: folds, two sleeves"""
    G[0] += 1; g = G[0]; n = 14; rows = [(0, .10, .035), (.05, .34, .06), (.12, .42, .075), (.40, .40, .085), (h, .44, .095)]
    P = [[(x + a * .5 * C(t), y + b * (S(t) * (1 + .22 * S(3 * t + k))) + .01, z - u) for t in [2 * math.pi * i / n for i in range(n)]] for k, (u, a, b) in enumerate(rows)]
    for k in range(len(rows) - 1):
        for i in range(n): j = (i + 1) % n; face((P[k][i], P[k + 1][i], P[k + 1][j], P[k][j]), m, g)
    for s in (-1, 1): tube(m, [(x + s * .17, y, z - .07), (x + s * .215, y + .01, z - .30), (x + s * .205, y + .02, z - .60)], [.052, .050, .044], 9)
    box('p_yellow', x - .10, y + .080, z - .31, x + .10, y + .092, z - .28, .003)
