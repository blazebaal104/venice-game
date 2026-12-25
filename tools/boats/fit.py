"""What is fitted to boats: cleats, rails, seats, consoles, wheels, motors, canvas, gear. Everything small is left out of the light version."""
import math, random
import kit
from kit import *

def hi(f):
    def g(*a, **k):
        if not kit.LOD: return f(*a, **k)
    return g
def side(m):
    return (1, -1)

# ---- on deck
@hi
def cleat(m, p, yaw=0., s=.16, mat=CHROME):
    with m.at(p, yaw):
        m.box((0, 0, .004), (s * .55, s * .22, .008), mat, .003); [m.cyl((x * s * .16, 0, .004), (x * s * .16, 0, s * .26), s * .055, mat, 6, caps=False) for x in (-1, 1)]
        m.tube([(-s * .5, 0, s * .34), (-s * .25, 0, s * .28), (s * .25, 0, s * .28), (s * .5, 0, s * .34)], [s * .035, s * .06, s * .06, s * .035], mat, 6)
def bollard(m, p, s=.22, mat=DARKW, bar=True):
    m.box((p[0], p[1], p[2] + s / 2), (s * .45, s * .45, s), mat, .012)
    if bar and not kit.LOD: m.cyl((p[0], p[1] - s * .42, p[2] + s * .68), (p[0], p[1] + s * .42, p[2] + s * .68), s * .08, ZINC, 6)
@hi
def ring(m, p, R=.035, axis='y', mat=ZINC): m.torus(p, R, R * .18, mat, axis, 10, 5)
@hi
def coil(m, p, R=.15, turns=3, r=.011, mat=ROPE):
    P = [(p[0] + (R - .012 * k * .4 / 12) * math.cos(2 * PI * k / 12) * (1 - .10 * (k // 12)), p[1] + R * .9 * math.sin(2 * PI * k / 12) * (1 - .10 * (k // 12)), p[2] + r + (k // 12) * r * 1.1) for k in range(12 * turns)]; m.tube(P, r, mat, 5)
@hi
def rope(m, a, b, sag=.05, r=.008, mat=ROPE, n=7):
    a, b = np.array(a, float), np.array(b, float); m.tube([lerp(a, b, i / n) - v(0, 0, sag * 4 * (i / n) * (1 - i / n)) for i in range(n + 1)], r, mat, 5)
def sidelights(m, p, y):
    """red to port, green to starboard, at x, z of p"""
    for sd, c in ((1, LRED), (-1, LGREEN)):
        if kit.LOD: continue
        m.box((p[0], sd * y, p[2]), (.09, .045, .055), BLACK, .008); m.box((p[0] + .02, sd * (y + .018), p[2]), (.06, .03, .036), c, .006)
@hi
def bicolour(m, p):
    m.box(p, (.10, .09, .05), CHROME, .012); m.box((p[0] + .03, p[1] + .025, p[2] + .004), (.07, .04, .036), LRED, .008); m.box((p[0] + .03, p[1] - .025, p[2] + .004), (.07, .04, .036), LGREEN, .008)
def mastlight(m, p, h=.7):
    m.tube([p, (p[0], p[1], p[2] + h)], .012, CHROME, 6)
    if not kit.LOD: m.cyl((p[0], p[1], p[2] + h), (p[0], p[1], p[2] + h + .055), .028, LWHITE, 8); m.cyl((p[0], p[1], p[2] + h + .055), (p[0], p[1], p[2] + h + .07), .032, BLACK, 8)
@hi
def horn(m, p, yaw=0., n=2):
    with m.at(p, yaw):
        for i in range(n): y = (i - (n - 1) / 2) * .05; m.rev([(.0, 0), (.012, 0), (.012, .16 + .05 * i), (.018, .20 + .05 * i), (.040, .25 + .05 * i), (.034, .25 + .05 * i), (0, .17 + .05 * i)], CHROME, 10, (0, y, .035), 'x', cr=60)
        m.box((.05, 0, .012), (.08, .10, .024), CHROME, .004)
@hi
def anchor(m, p, yaw=0., s=1.):
    with m.at(p, yaw):
        m.box((.18 * s, 0, .03), (.55 * s, .022, .03), ZINC, .006); m.cyl((-.10 * s, -.18 * s, .03), (-.10 * s, .18 * s, .03), .010, ZINC, 6)
        for sd in (1, -1): m.poly([(-.10 * s, sd * .03, .035), (.24 * s, sd * .055, .05), (-.02 * s, sd * .15 * s, .045)], ZINC, flip=sd < 0); m.poly([(-.10 * s, sd * .03, .028), (.24 * s, sd * .055, .043), (-.02 * s, sd * .15 * s, .038)], ZINC, flip=sd > 0)
        ring(m, (.47 * s, 0, .03), .03, 'y')
def bowrail(m, h, s0, s1=.985, z=.32, inset=.06, posts=4, r=.012, mat=CHROME, open_bow=False, low=False):
    """a rail round the bow: both sides, joined at the stem"""
    n = seg(12, 4); out = []
    for sd in (1, -1):
        L = []
        for i in range(n + 1):
            s = s0 + (s1 - s0) * i / n; p = h.pt(s, 1., ins=inset, side=sd); u = ss(0, .14, i / n); L.append(v(p[0] + (0 if i == 0 else .02), p[1], p[2] + z * u + .02))
        out.append(L)
        for k in range(1, posts + 1):
            i = max(1, round(n * k / (posts + .3))); q = L[min(i, n)]
            if not kit.LOD or k == 2: m.tube([(q[0] - .03, q[1], q[2] - z), tuple(q)], r * .85, mat, 5); 
            if not kit.LOD: m.cyl((q[0] - .03, q[1], q[2] - z - .01), (q[0] - .03, q[1], q[2] - z + .006), r * 2, mat, 8)
    if open_bow: [m.tube(L, r, mat, 6) for L in out]
    else: m.tube(out[0] + out[1][::-1], r if not kit.LOD else .012, mat, 6)
    if low and not kit.LOD:
        for L in out: m.tube([p - v(0, 0, z * .5) for p in L[2:]], r * .7, mat, 5)
def handrail(m, a, b, h=.05, r=.011, mat=CHROME, n=2):
    if kit.LOD: return
    a, b = np.array(a, float), np.array(b, float); u = v(0, 0, h); m.tube([a, a + u * .8 + (b - a) * .02, lerp(a, b, .06) + u, lerp(a, b, .94) + u, b + u * .8 - (b - a) * .02, b], r, mat, 6)
    for i in range(1, n): q = lerp(a, b, i / n); m.tube([q, q + u], r * .8, mat, 5)

# ---- seats
def bench(m, c, s, z0, cushion=F, base=C, back=None, backside=1, t=.09, lid=True):
    """a moulded seat: c = x, y of its middle, s = depth (x), width (y), top height z above, from the floor z0; back = height of a backrest"""
    x, y, z = c; m.box((x, y, (z0 + z - t) / 2), (s[0], s[1], z - t - z0), base, .02, skip='b'); n = max(1, round(s[1] / .62)) if not kit.LOD else 1; w = s[1] / n
    for i in range(n): m.pad((x, y - s[1] / 2 + w * (i + .5), z - t / 2), (s[0] - .02, w - .012, t), cushion, .035)
    if back:
        for i in range(n): m.pad((x - backside * (s[0] / 2 + .01), y - s[1] / 2 + w * (i + .5), z + back / 2 + .02), (.09, w - .012, back), cushion, .035, pitch=-backside * .16)
        m.box((x - backside * (s[0] / 2 + .075), y, z + back / 2 - .02), (.03, s[1], back + .1), base, .01, pitch=-backside * .16)
def helmseat(m, p, z0, cushion=F, w=.50, arms=True):
    """a pilot's chair: p = x, y, top of the seat"""
    x, y, z = p; m.cyl((x, y, z0), (x, y, z - .1), .045, CHROME, 10); 
    if not kit.LOD: m.cyl((x, y, z0), (x, y, z0 + .02), .15, CHROME, 14)
    m.pad((x, y, z - .05), (.46, w, .11), cushion, .045); m.pad((x - .24, y, z + .24), (.10, w * .96, .46), cushion, .045, pitch=-.18)
    if arms and not kit.LOD:
        for sd in (1, -1): m.box((x - .04, y + sd * (w / 2 + .02), z + .19), (.32, .05, .04), BLACK, .015); m.tube([(x - .20, y + sd * (w / 2 + .01), z + .05), (x - .20, y + sd * (w / 2 + .02), z + .18)], .012, CHROME, 5)
def leaning(m, p, z0, w=.7, cushion=F):
    x, y, z = p; m.pad((x, y, z - .06), (.34, w, .12), cushion, .05)
    for sx in (-.12, .12):
        for sd in (1, -1): m.tube([(x + sx, y + sd * (w / 2 - .05), z0), (x + sx * .8, y + sd * (w / 2 - .05), z - .12)], .018, CHROME, 6)
    if not kit.LOD: m.tube([(x - .15, y - w / 2 + .03, z), (x - .24, y - w / 2 + .03, z + .26), (x - .24, y + w / 2 - .03, z + .26), (x - .15, y + w / 2 - .03, z)], .016, CHROME, 6); m.pad((x - .235, y, z + .24), (.07, w - .12, .16), cushion, .03)
def thwart(m, h, x, z, w=.24, t=.032, mat=OAK, ins=None, knees=True):
    """a plank across the boat at x, its top at z"""
    ins = h.th if ins is None else ins; a = h.at(h.s_of(x - w / 2, z), z - t, ins)[1]; b = h.at(h.s_of(x + w / 2, z), z - t, ins)[1]; m.slab([(x - w / 2, -a), (x + w / 2, -b), (x + w / 2, b), (x - w / 2, a)], z - t, z, mat, bev=.006)
    if knees and not kit.LOD:
        for sd in (1, -1): m.box((x, sd * (min(a, b) - .06), z - t - .03), (.04, .10, .06), mat, .006)
def floorboards(m, h, x0, x1, z, half, n=5, gap=.012, t=.02, mat=LARCH, k=6):
    """loose boards along the bottom, following it"""
    if kit.LOD: return
    w = 2 * half / n; f = h.fz(z); s0, s1 = h.s_of(x0, z + .02), h.s_of(x1, z + .02)
    for i in range(n):
        a = -half + w * i + gap / 2; b = a + w - gap; S = [q for q in h.st(s0, s1, k * 3) if h.at(q, f(q), .03)[1] > max(abs(a), abs(b)) + .01]
        if len(S) < 2: continue
        S = [S[round(q * (len(S) - 1) / min(k, len(S) - 1))] for q in range(min(k, len(S) - 1) + 1)]; P = [(h.at(q, f(q))[0], f(q) + t) for q in S]
        m.grid([[(x, a, c), (x, b, c)] for x, c in P], mat); m.grid([[(x, a, c - t), (x, a, c)] for x, c in P], mat, cr=20); m.grid([[(x, b, c - t), (x, b, c)] for x, c in P], mat, flip=True, cr=20)
        for (x, c), fl in ((P[0], False), (P[-1], True)): m.quad(*(((x, b, c - t), (x, a, c - t), (x, a, c), (x, b, c)) if not fl else ((x, a, c - t), (x, b, c - t), (x, b, c), (x, a, c))), mat)

# ---- the helm
def wheel(m, p, R=.18, tilt=.35, mat=BLACK, spokes=3, rim=.014, hub=CHROME, wooden=False):
    """tilt: from upright, the top away from the driver; the driver looks at the bow"""
    with m.into('wheel'):
        with m.at(p, pitch=tilt):        # its axis along -x (towards the driver)
            m.torus((0, 0, 0), R, rim, MAHO if wooden else mat, 'x', 24, 8)
            for k in range(spokes): a = 2 * PI * k / spokes + PI / 2; m.box((.012, math.cos(a) * R * .5, math.sin(a) * R * .5), (.008, R * .96, .026), hub, .002, roll=a)
            m.cyl((.03, 0, 0), (-.012, 0, 0), .032, mat, 10, bev=.006)
    if not kit.LOD:
        with m.at(p, pitch=tilt): m.cyl((.12, 0, 0), (.03, 0, 0), .024, BLACK, 8)
def lever(m, p, side_=-1, n=1):
    """the throttle's box: p = the knob at neutral"""
    if kit.LOD: return
    x, y, z = p; m.box((x, y, z - .15), (.12, .085, .06), BLACK, .015)
    with m.into('lever'): m.box((x, y + .0, z - .07), (.018, .016, .13), CHROME, .005); m.pad((x, y, z), (.034, .075, .034), BLACK, .014)
def dials(m, p, tilt, n=3, w=.42, r=.040, screen=False):
    """clocks (and a plotter) on a face turned to the driver"""
    if kit.LOD: return
    with m.at(p, pitch=tilt):
        for i in range(n):
            y = (i - (n - 1) / 2) * w / max(1, n - 1 if n > 1 else 1) * .9; m.cyl((.004, y, 0), (-.010, y, 0), r, CHROME, 14, bev=.003); m.cyl((-.009, y, 0), (-.0115, y, 0), r * .84, WHITE if i % 2 else BLACK, 14); m.box((-.013, y + r * .15, r * .1), (.002, r * .07, r * .7), RED, 0, roll=.8 + i)
        if screen: m.box((-.018, 0, .13), (.035, .27, .17), BLACK, .012); m.box((-.037, 0, .132), (.003, .235, .135), col(.05, .16, .24, .8), 0)
def console(m, p, z0, w=.72, h=.95, d=.55, mat=C, screen=True, glass=True, wheelR=.18, wy=0., seatfront=False, lay=None, dash=BLACK):
    """a centre console: p = x of its after face at the wheel's height, y. Returns (wheel, lever)"""
    x, y = p; zt = z0 + h; f = [(x + .08, z0), (x, z0 + h * .55), (x + .03, z0 + h * .78), (x + .15, zt), (x + d * .72, zt + .03), (x + d, z0 + h * .70), (x + d + .05, z0)]
    if kit.LOD: f = [f[0], f[1], f[3], f[4], f[6]]
    b = .0; k = len(f)
    for sd in (1, -1): m.poly([(a, y + sd * w / 2, c) for a, c in f], mat, flip=sd < 0, cr=30)
    m.grid([[(a, y - w / 2, c) for a, c in f], [(a, y + w / 2, c) for a, c in f]][::1], mat, flip=True, cr=50); q = v(x - .10, y + wy, z0 + h * .80); l = v(x + .05, y + wy - w * .33 if wy >= 0 else y + wy + w * .33, zt + .10)
    if not kit.LOD:
        m.box((x + .075, y, z0 + h * .885), (.012, w * .86, h * .20), dash, .004, pitch=-.42); dials(m, (x + .062, y, z0 + h * .895), .42, 3, w * .72, .036, False); m.box((x + .045, y, z0 + h * .30), (.012, w * .6, h * .34), dash, .005, pitch=.10)
        with m.at((x + .27, y, zt + .02)): m.box((0, 0, .08), (.05, .30, .19), BLACK, .014, pitch=-.2); m.box((-.028, 0, .085), (.004, .262, .150), col(.05, .16, .24, .8), 0, pitch=-.2)
        m.tube([(x + d * .55, y - w / 2 + .02, zt), (x + d * .62, y - w / 2 - .02, zt + .12), (x + d * .62, y + w / 2 + .02, zt + .12), (x + d * .55, y + w / 2 - .02, zt)], .013, CHROME, 6)
    wheel(m, q, wheelR, .42); lever(m, l)
    if glass:
        H = .36; a = [(x + d * .62, y + w / 2 - .02, zt + .02), (x + d * .86, y + w * .26, zt + .02), (x + d * .86, y - w * .26, zt + .02), (x + d * .62, y - w / 2 + .02, zt + .02)]; t = [(q_[0] - .14, q_[1] * .96 + y * .04, zt + H - .04 * (i in (0, 3))) for i, q_ in enumerate(a)]
        pane(m, a, t)
    if seatfront: m.pad((x + d + .16, y, z0 + .42), (.34, w * .9, .10), F, .04); m.box((x + d + .15, y, z0 + .19), (.32, w * .9, .38), mat, .02, skip='b')
    if lay: lay.wheel(q, wheelR, .42); lay.lever(l); lay.horn((x + .06, y + w * .3, z0 + h * .93))
    return q, l
def pane(m, a, t, frame=BLACK, glass=GLASS, closed=False):
    """glass standing on the points a, its top at t, with a rim and posts"""
    n = len(a)
    for i in range(n - (not closed)):
        j = (i + 1) % n
        if kit.LOD: o = nrm(np.cross(np.array(a[j], float) - a[i], np.array(t[i], float) - a[i])) * .006; m.quad(a[i] + o, a[j] + o, t[j] + o, t[i] + o, GLASSD); o = o * -1; m.quad(a[j] + o, a[i] + o, t[i] + o, t[j] + o, GLASSD)
        else:
            with m.into('glass'): m.quad(a[i], a[j], t[j], t[i], glass)
    if not kit.LOD:
        m.tube(list(t) + ([t[0]] if closed else []), .010, frame, 6); m.tube(list(a) + ([a[0]] if closed else []), .010, frame, 6)
        for p, q in zip(a, t): m.tube([p, q], .009, frame, 6)

# ---- canvas
def bimini(m, x0, x1, w, z, z0, mat=E, bows=3, y0=None, rise=.08):
    """an awning on hoops: from x0 to x1, w wide, its cloth at z, standing on z0"""
    n = seg(8, 2); k = seg(8, 2); G = [[(lerp(x0, x1, i / n), -w / 2 + w * j / k, z - (abs(2 * j / k - 1) ** 3) * .16 - .035 * math.sin(PI * ((i / n * (bows - 1)) % 1)) - .05 * abs(2 * i / n - 1) ** 3) for j in range(k + 1)] for i in range(n + 1)]; m.sheet(G, mat, .012)
    y0 = w / 2 if y0 is None else y0
    for b in range(bows):
        x = lerp(x0 + .02, x1 - .02, b / (bows - 1)); xm = lerp(x, (x0 + x1) / 2, .75); m.tube([(xm, -y0, z0), (x, -w / 2 - .005, z - .30), (x, -w / 2 + .10, z - .06), (x, 0, z - .012), (x, w / 2 - .10, z - .06), (x, w / 2 + .005, z - .30), (xm, y0, z0)], .013, CHROME, 6)
def bimini_folded(m, x, w, z0, mat=E):
    m.tube([(x + .5, -w / 2, z0), (x, -w / 2, z0 + .55), (x - .02, 0, z0 + .62), (x, w / 2, z0 + .55), (x + .5, w / 2, z0)], .013, CHROME, 6); m.tube([(x - .01, -w / 2 + .02, z0 + .56), (x - .03, 0, z0 + .63), (x - .01, w / 2 - .02, z0 + .56)], .05, mat, 8)
def cover(m, h, s0, s1, lift=.16, mat=E, hump=None, over=.05, drop=.16, n=None):
    """a tarpaulin over the open boat, tied under the gunwale; hump(s): how much higher"""
    n = n or seg(26, 7); k = seg(12, 4); G = []
    for i in range(n + 1):
        s = lerp(s0, s1, i / n); b = h.half(s) + over; zt = h.top(s); r = []; up = lift * min(1, b / (h.B * .3)) + (hump(s) if hump else 0.)
        for j in range(-k, k + 1):
            u = j / k; a = abs(u); wr = .010 * math.sin(s * 95 + a * 9) * (a > .4) * (not kit.LOD)
            if a < .86: y = u / .86 * b; z = zt + .035 + up * (1 - (a / .86) ** 1.7) + wr
            else: y = math.copysign(b + .015, u); z = zt + .03 - drop * (a - .86) / .14 + wr
            r.append((h.x(s, 1.) , y, z))
        G.append(r)
    m.sheet(G, mat, .01, 80)
    if not kit.LOD:
        for i in range(2, n - 1, 3):
            for sd in (1, -1): p = np.array(G[i][0 if sd < 0 else -1]); m.tube([p + v(0, sd * .008, .03), p + v(.03, sd * .012, -.10)], .006, ROPEW, 4)
def flag(m, p, h=.75, w=.42, colours=None, yaw=PI):
    cs = colours or (col(.0, .30, .10, .05), col(.85, .85, .83, .05), col(.62, .03, .04, .05)); x, y, z = p; m.tube([(x, y, z), (x - .12, y, z + h)], .011, DARKW, 6)
    if kit.LOD: return
    with m.into('flag'):
        for k, c in enumerate(cs):
            G = [[(x - .115 - w * (k + i / 3) / 3, y + .03 * math.sin((k + i / 3) * 2.2), z + h - .30 + .28 * j / 3 - .02 * (k + i / 3)) for j in range(4)] for i in range(4)]; m.sheet(G, c, .004)

# ---- gear
def oar(m, a, b, blade=.75, mat=LARCH):
    if kit.LOD: return m.tube([a, lerp(np.array(a, float), np.array(b, float), .92), b], .022, mat)
    a, b = np.array(a, float), np.array(b, float); t = nrm(b - a); l = np.linalg.norm(b - a); m.tube([a, b - t * blade * .9], .021, mat, 6)
    u = nrm(np.cross(v(0, 0, 1), t)); w = np.cross(t, u); S = [(0, .022, .02), (.25, .055, .014), (.8, .075, .009), (1, .068, .007)]; P = []
    for f, hw, ht in S: c = b - t * blade * (1 - f); P.append([c + u * hw, c + w * ht, c - u * hw, c - w * ht])
    m.grid([[P[i][j] for i in range(4)] for j in range(4)][::-1], mat, closed=True, cr=30, flip=True); m.poly(P[-1], mat, flip=False)
def forcola(m, p, yaw=0., s=1., mat=DARKW):
    """the carved rowlock"""
    with m.at(p, yaw):
        if kit.LOD: return m.box((0, 0, .14 * s), (.06, .05, .3 * s), mat, 0)
        prof = [(-.05, -.12), (.05, -.12), (.06, .06), (.10, .14), (.17, .17), (.17, .21), (.09, .215), (.05, .24), (.055, .29), (.02, .36), (-.03, .35), (-.045, .27), (-.02, .2), (-.05, .1)]
        P = [(x * s, z * s) for x, z in prof]; t = .022 * s; m.poly([(x, -t, z) for x, z in P], mat, cr=50); m.poly([(x, t, z) for x, z in P], mat, flip=True, cr=50); m.grid([[(x, t, z), (x, -t, z)] for x, z in P], mat, closed=True, cr=50, flip=False)
@hi
def bucket(m, p, mat=BLUE, r=.13): m.rev([(0, .0), (r * .8, 0), (r, r * 1.9), (r * .94, r * 1.9), (r * .74, .02), (0, .02)], mat, 14, p, cr=40); m.tube([(p[0] + r * math.cos(a), p[1] + r * .5 * 0 + .02, p[2] + r * 1.9 + r * .5 * math.sin(a)) for a in [PI * i / 6 for i in range(7)]], .005, ZINC, 4)
@hi
def tank(m, p, yaw=0., mat=RED, s=1.):
    with m.at(p, yaw): m.box((0, 0, .11 * s), (.42 * s, .28 * s, .20 * s), mat, .04); m.cyl((.10 * s, 0, .2 * s), (.10 * s, 0, .245 * s), .035 * s, BLACK, 10); m.tube([(-.12 * s, 0, .2 * s), (-.10 * s, 0, .26 * s), (0, 0, .26 * s), (.02 * s, 0, .2 * s)], .011, mat, 5)
def crate(m, p, yaw=0., mat=col(.05, .22, .50, .2), s=(.6, .4, .28), fill=None):
    with m.at(p, yaw):
        X, Y, Z = s
        if kit.LOD: return m.box((0, 0, Z / 2), s, mat, 0, top=fill or tuple(q * (.5 if i else 1) for i, q in enumerate(mat)))
        o = [(X / 2, -Y / 2), (X / 2, Y / 2), (-X / 2, Y / 2), (-X / 2, -Y / 2)]; i = [(x * .93, y * .9) for x, y in o]; m.grid([[(x, y, 0), (x, y, Z)] for x, y in o], mat, closed=True, cr=20); m.grid([[(x, y, Z), (x, y, .03)] for x, y in i], mat, closed=True, cr=20); m.grid([[(a, b, Z), (c, d, Z)] for (a, b), (c, d) in zip(o, i)], mat, closed=True, cr=20); m.poly([(x, y, .03) for x, y in i], mat)
        for z in (.35, .65): m.grid([[(x * 1.012, y * 1.02, Z * z - .012), (x * 1.012, y * 1.02, Z * z + .012)] for x, y in o], mat, closed=True, cr=20)
        if fill: r = random.Random(int(p[0] * 100 + p[1] * 37)); m.poly([(x, y, Z * .72) for x, y in i], fill); [m.pad((r.uniform(-.36, .36) * X, r.uniform(-.32, .32) * Y, Z * .74), (.12, .10, .09), fill, .035, yaw=r.uniform(0, 3)) for _ in range(9)]
def parcel(m, p, s, yaw=0., mat=PLY, tape=True):
    m.box((p[0], p[1], p[2] + s[2] / 2), s, mat, .008, yaw=yaw)
    if tape and not kit.LOD: m.box((p[0], p[1], p[2] + s[2] / 2), (s[0] * 1.004, .05, s[2] * 1.004), col(.62, .48, .30, .5), 0, yaw=yaw)
def tyre(m, p, R=.30, axis='y'):
    if kit.LOD: return m.cyl(np.array(p) - v(0, .08, 0), np.array(p) + v(0, .08, 0), R, RUBBER, 12)
    n = seg(16, 8); m.rev([(R * .58, -.07), (R * .86, -.09), (R, -.055), (R, .055), (R * .86, .09), (R * .58, .07), (R * .54, 0), (R * .58, -.07)] if not kit.LOD else [(R * .6, -.07), (R, -.07), (R, .07), (R * .6, .07)], RUBBER, 16, p, axis, cr=40)
def tyres(m, h, xs, z=None, R=.30):
    for x in xs:
        s = h.s_of(x)
        for sd in (1, -1):
            zz = h.top(s) - R - .12 if z is None else z; q = h.at(s, zz, side=sd); a = h.at(min(1, s + .02), zz, side=sd) - h.at(max(0, s - .02), zz, side=sd); yaw = math.atan2(a[1], a[0]); o = v(-math.sin(yaw), math.cos(yaw), 0) * sd
            with m.at(q + o * .10, yaw): tyre(m, (0, 0, 0), R)
            rope(m, h.pt(s, 1., side=sd) + o * .02, q + o * .13 + v(0, 0, R * .9), 0, .012, ROPE, 1)
@hi
def lifering(m, p, axis='y', R=.30): m.rev([(R + .055 * math.cos(2 * PI * j / 8), .045 * math.sin(2 * PI * j / 8)) for j in range(9)], ORANGE, 20, p, axis, cr=80)
def extinguisher(m, p):
    if not kit.LOD: m.rev([(0, 0), (.05, 0), (.05, .28), (.02, .33), (.02, .38), (0, .38)], RED, 10, p, cr=40); m.box((p[0], p[1], p[2] + .38), (.05, .02, .02), BLACK, .003)
def net(m, p, s=(1., .7, .28), mat=col(.05, .20, .12, .05), floats=True, seed=1):
    """a heap of fishing net with its corks"""
    r = random.Random(seed); n = seg(12, 5); k = seg(9, 4); f = [[r.uniform(.75, 1.15) for _ in range(k + 1)] for _ in range(n + 1)]
    G = [[(p[0] + s[0] * (i / n - .5), p[1] + s[1] * (j / k - .5), p[2] + s[2] * max(0, (1 - (2 * i / n - 1) ** 2) * (1 - (2 * j / k - 1) ** 2)) ** .5 * f[i][j]) for j in range(k + 1)] for i in range(n + 1)]; m.grid(G, mat, cr=80)
    if floats and not kit.LOD:
        for q in range(9): i = r.randrange(2, n - 1); j = r.randrange(2, k - 1); g = G[i][j]; m.pad((g[0], g[1], g[2] + .02), (.10, .055, .05), CREAM if q % 3 else ORANGE, .022, yaw=r.uniform(0, 3))
@hi
def pot(m, p, R=.2, h=.55, mat=col(.05, .16, .10, .05)):
    """a lagoon trap: hoops and mesh"""
    for i in range(4): m.torus((p[0], p[1], p[2] + .02 + h * i / 3), R * (1 - .1 * (i % 2)), .008, ZINC, 'z', 12, 4)
    m.rev([(.001, .012), (R * .97, .012), (R * .88, h * .34), (R * .97, h * .67), (R * .88, h), (.001, h * .93)], mat, 12, p, cr=60)
def enginebox(m, c, s, mat=C, top=None, vents=True, exhaust=False):
    x, y, z = c; m.box((x, y, z + s[2] / 2), s, mat, .02, top=top, skip='b')
    if kit.LOD: return
    m.box((x, y, z + s[2] + .012), (s[0] * 1.04, s[1] * 1.04, .03), top or mat, .01)
    if vents:
        for i in range(4):
            for sd in (1, -1): m.box((x, y + sd * (s[1] / 2 + .004), z + s[2] * (.35 + .13 * i)), (s[0] * .5, .012, .022), BLACK, .003, roll=sd * .5)
    for sx in (-.3, .3): m.box((x + sx * s[0], y - s[1] / 2 * 1.03, z + s[2] - .01), (.05, .02, .05), CHROME, .004)
    if exhaust: m.tube([(x - s[0] * .3, y + s[1] * .3, z + s[2]), (x - s[0] * .3, y + s[1] * .3, z + s[2] + .5), (x - s[0] * .42, y + s[1] * .3, z + s[2] + .62)], .035, BLACK, 8)
@hi
def hatch(m, c, s, mat=C, rim=CHROME, glass=False):
    m.box((c[0], c[1], c[2] + .014), (s[0], s[1], .028), rim, .008); m.box((c[0], c[1], c[2] + .03), (s[0] * .88, s[1] * .88, .012), GLASSD if glass else mat, .004)
@hi
def ladder(m, x, y, z, w=.28, n=3):
    for sd in (1, -1): m.tube([(x + .02, y + sd * w / 2, z + .02), (x - .05, y + sd * w / 2, z + .02), (x - .05, y + sd * w / 2, z - .62)], .012, CHROME, 6)
    for i in range(n): m.box((x - .05, y, z - .14 - .21 * i), (.05, w, .018), CHROME, .005)
def antenna(m, p, h=1.6, r=.008):
    if not kit.LOD: m.cyl(p, (p[0], p[1], p[2] + .10), .02, BLACK, 8); m.tube([(p[0], p[1], p[2] + .1), (p[0] - .03 * h, p[1], p[2] + h)], [r, r * .4], WHITE, 5)
def radar(m, p, R=.28): m.rev([(0, 0), (R * .55, 0), (R, .05), (R, .13), (R * .8, .19), (0, .21)], WHITE, 18, p, cr=45)
def beaconbar(m, p, w=1.1, mat=col(.02, .10, .75, .8)):
    m.box((p[0], p[1], p[2] + .03), (.22, w, .05), BLACK, .012)
    for sd in (1, -1): m.box((p[0], p[1] + sd * w * .31, p[2] + .095), (.21, w * .36, .09), mat, .03)
    m.box((p[0], p[1], p[2] + .09), (.2, w * .22, .08), WHITE, .02)
def crane(m, p, z0, reach=3.4, h=1.7, yaw=PI, mat=YELLOW, fold=.0):
    """a hydraulic arm folded over the hold"""
    x, y = p
    with m.at((x, y, z0), yaw):
        m.box((0, 0, .12), (.7, .7, .24), GREY, .03); m.cyl((0, 0, .24), (0, 0, h), .17, mat, 12, r2=.13, bev=.02); m.box((0, 0, h * .45), (.42, .36, .42), GREY, .04)
        a = v(.02, 0, h - .05); b = v(reach * .46, 0, h + .55 - fold); c = v(reach * .95, 0, h - .35 - fold); beam(m, a, b, .20, .17, mat); beam(m, b + v(0, .0, .05), c, .17, .14, mat); 
        if not kit.LOD:
            m.cyl(a - v(-.12, 0, .55), lerp(a, b, .55) - v(0, 0, .07), .055, GREY, 8); m.cyl(lerp(a, b, .3) - v(0, 0, .16), lerp(a, b, .56) - v(0, 0, .07), .03, CHROME, 8); m.cyl(lerp(a, b, .7) + v(0, 0, .16), lerp(b, c, .32) + v(0, 0, .16), .05, GREY, 8); m.cyl(b + v(0, -.13, .02), b + v(0, .13, .02), .07, GREY, 10); m.cyl(c + v(0, 0, .02), c - v(0, 0, .35), .012, BLACK, 5); m.tube([c - v(0, 0, .35), c - v(-.06, 0, .42), c - v(0, 0, .50), c - v(.05, 0, .44)], .016, ZINC, 6)
            for sd in (1, -1): m.tube([a + v(.1, sd * .10, .1), lerp(a, b, .5) + v(0, sd * .11, .11), b + v(-.1, sd * .10, .12), b + v(.12, sd * .10, .10), lerp(b, c, .5) + v(0, sd * .09, .09)], .012, BLACK, 5)
def beam(m, a, b, w, h, mat):
    a, b = np.array(a, float), np.array(b, float); d = b - a; l = np.linalg.norm(d); m.box((a + b) / 2, (l, w, h), mat, .015, yaw=math.atan2(d[1], d[0]), pitch=math.asin(d[2] / l))

# ---- outboards: origin at the clamp on the transom (x 0 its face, z 0 its top); the tilt tube is at the origin, so it turns about it
def outboard(m, hp, cowl, long_=0., tiller=None, label=None):
    """returns the hub of the propeller. The propeller goes into its own part 'prop'"""
    s = .55 + .45 * min(1., math.log(hp / 2.5 + 1) / math.log(81)); tiller = hp <= 25 if tiller is None else tiller; shaft = .47 + .33 * s + long_; big = hp >= 60; cl, cw, ch = .66 * s, .40 * s, .56 * s; dark = BLACK; leg = cowl if cowl[1] < .5 else col(.30, .31, .33, .6)
    x0 = -.30 * s                                                                             # the leg's axis
    # clamp and swivel bracket
    for sd in (1, -1):
        m.box((-.035, sd * .115 * s, -.10 * s), (.05, .035 * s, .34 * s), dark, .008); m.box((.045 * s, sd * .115 * s, .03 * s), (.12 * s, .035 * s, .06 * s), dark, .008)
        if not kit.LOD and not big: m.cyl((.10 * s, sd * .115 * s, -.03 * s), (.03 * s, sd * .115 * s, -.03 * s), .016 * s, ZINC, 8); m.box((.115 * s, sd * .115 * s, -.03 * s), (.012, .012, .10 * s), ZINC, .003)
    if not kit.LOD: m.cyl((0, -.15 * s, .035 * s), (0, .15 * s, .035 * s), .028 * s, ZINC, 10)
    m.box((x0 * .52, 0, -.06 * s), (abs(x0) * .62, .15 * s, .26 * s), dark, .02)
    if big and not kit.LOD: m.cyl((-.07 * s, 0, -.22 * s), (x0 * .75, 0, -.02 * s), .032 * s, CHROME, 8); m.tube([(.05, .06 * s, .02), (.0, .07 * s, .09 * s), (x0 * .5, .06 * s, .12 * s)], .018 * s, dark, 6)
    # cowling: tray, body, crown; loops round the vertical, nose forward
    def loop(z, fx, bx, hw, sq=2.6, n=seg(22, 8)):
        o = []
        for i in range(n):
            a = 2 * PI * i / n; ca, sa = math.cos(a), math.sin(a); r = (abs(ca) ** sq + abs(sa) ** sq) ** (-1 / sq); o.append((lerp(bx, fx, .5) + (fx - bx) / 2 * ca * r, hw * sa * r, z))
        return o
    fx, bx = x0 + cl * .40, x0 - cl * .60; z1 = .10 * s
    T = [loop(z1 - .05 * s, fx - .16 * s, bx + .20 * s, cw * .28), loop(z1, fx - .03 * s, bx + .09 * s, cw * .44), loop(z1 + .07 * s, fx, bx + .045 * s, cw * .49)]
    K = [loop(z1 + .075 * s, fx + .012 * s, bx + .035 * s, cw * .505), loop(z1 + ch * .32, fx + .012 * s, bx + .0, cw * .52), loop(z1 + ch * .62, fx - .015 * s, bx - .015 * s, cw * .50), loop(z1 + ch * .84, fx - .07 * s, bx + .01 * s, cw * .44), loop(z1 + ch * .96, fx - .17 * s, bx + .07 * s, cw * .32), loop(z1 + ch, fx - .28 * s, bx + .17 * s, cw * .16)]
    if kit.LOD: T = T[1:]; K = [K[0], K[2], K[4]]
    n = len(T[0]); m.grid([[q[i] for q in T] for i in range(n)], dark, closed=True, cr=50); m.poly(T[0], dark, flip=True); m.grid([[q[i] for q in K] for i in range(n)], cowl, closed=True, cr=55); m.poly(K[-1], cowl, cr=55)
    if not kit.LOD:
        m.grid([[T[-1][i], K[0][i]] for i in range(n)], RUBBER, closed=True)                     # the seal between them
        for sd in (1, -1):      # air intakes at the back, a sweep line along the side
            m.box((bx + .06 * s, sd * cw * .34, z1 + ch * .74), (.10 * s, .05 * s, .05 * s), dark, .012, yaw=sd * .35)
            m.tube([(fx - .05 * s, sd * cw * .495, z1 + ch * .22), (x0, sd * cw * .525, z1 + ch * .20), (bx + .08 * s, sd * cw * .50, z1 + ch * .34)], .007 * s, CHROME if cowl[1] < .3 else dark, 5)
        m.box((bx + .02 * s, 0, z1 + .10 * s), (.03 * s, .10 * s, .05 * s), dark, .008)              # the latch
        if hp <= 15: m.box((fx + .004, 0, z1 + ch * .52), (.03, .10 * s, .035), dark, .008)            # the starting cord's handle
    # leg: exhaust housing, ventilation plate, gearcase, skeg
    def foil(z, f, b, w, n=seg(10, 4)):
        o = []
        for i in range(n): a = 2 * PI * i / n; ca = math.cos(a); o.append((x0 + (f + b) / 2 + (f - b) / 2 * ca, w / 2 * math.sin(a) * (1 - .25 * -ca), z))
        return o
    G = [foil(z1 - .02 * s, .13 * s, -.16 * s, .17 * s), foil(-.25 * s, .10 * s, -.14 * s, .13 * s), foil(-shaft + .10 * s, .085 * s, -.13 * s, .085 * s), foil(-shaft - .10 * s, .08 * s, -.14 * s, .05 * s)]; n = len(G[0]); m.grid([[G[3 - k][i] for k in range(4)] for i in range(n)], leg, closed=True, cr=55)
    zp = -shaft - .15 * s; pl = [(x0 + .12 * s, 0), (x0 + .02 * s, .10 * s), (x0 - .22 * s, .115 * s), (x0 - .36 * s, .07 * s), (x0 - .36 * s, -.07 * s), (x0 - .22 * s, -.115 * s), (x0 + .02 * s, -.10 * s)]; m.slab(pl, -shaft - .006, -shaft + .010, leg, bev=.004)
    R = .058 * s; pr = [(.001, .20 * s), (R * .55, .165 * s), (R * .9, .10 * s), (R, 0.), (R * .97, -.16 * s), (R * .72, -.225 * s)]; m.rev([(r, h) for r, h in pr[::-1]] if False else [(R * .72, -.225 * s), (R * .97, -.16 * s), (R, 0), (R * .9, .10 * s), (R * .55, .165 * s), (.001, .20 * s)], leg, 12, (x0, 0, zp), 'x', cr=60)
    m.poly([(x0 - .225 * s, R * .72 * math.cos(2 * PI * i / 8), zp + R * .72 * math.sin(2 * PI * i / 8)) for i in range(8)], leg, flip=True)
    sk = [(x0 + .06 * s, zp - R * .7), (x0 - .13 * s, zp - R * .7), (x0 - .16 * s, zp - .20 * s), (x0 - .07 * s, zp - .21 * s)]; e = .008 * s
    with m.solid(): m.poly([(x, -e, z) for x, z in sk], leg); m.poly([(x, e, z) for x, z in sk], leg, flip=True); m.grid([[(x, e, z), (x, -e, z)] for x, z in sk], leg, closed=True)
    hub = (x0 - .285 * s, 0, zp); Rp = .155 * s + .03
    with m.into('prop'): propeller(m, hub, Rp, R * .72, dark if hp < 60 else CHROME)
    if tiller:
        # the grip lies where core/Outboard.tiller says, so that the driver's hand closes on it
        a = fx - .02; g = v(.05 + .30 * s, .065, .19); u = nrm(g - v(-.10, 0, .14)); m.tube([(a, 0, z1 + .02 * s), lerp(v(a, 0, z1 + .02 * s), g - u * .07, .5) + v(0, 0, -.012), g - u * .06], [.022, .018, .016], dark, 6); m.tube([g - u * .08, g + u * .06], .021, RUBBER, 8)
    elif not kit.LOD: m.tube([(fx - .02, -.05 * s, z1 + .02 * s), (fx + .14 * s, -.06 * s, z1 - .02 * s), (fx + .28 * s, -.06 * s, z1 - .14 * s)], .022 * s, RUBBER, 7)
    if label is not None and not kit.LOD:       # the power, on both sides (a cell of the decals)
        u0, v0, u1, v1 = label; lw, lh = cl * .50, ch * .26; zc = z1 + ch * .47
        for sd in (1, -1):
            q = lambda f, z: (x0 - cl * .08 + sd * -f * lw / 2, sd * (cw * .522 + .004), zc + z * lh / 2); m.quad(q(-1, -1), q(1, -1), q(1, 1), q(-1, 1), (300., 1, 1, 1), ((u0, v1), (u1, v1), (u1, v0), (u0, v0)))
    return hub
def propeller(m, p, R, r, mat=BRASS, n=3, skew=.5):
    """blades round the x axis"""
    l = r * 2.6; m.rev([(.001, -l * .75), (r * .7, -l * .5), (r, 0), (r, l * .35), (.001, l * .35)], mat, 10, p, 'x', cr=50)
    k = seg(5, 1)
    for b in range(n):
        a0 = 2 * PI * b / n; G = []
        for i in range(k + 1):
            f = i / k; rr = lerp(r * .8, R, f); w = R * (.55 + .5 * math.sin(PI * min(1, f * .8 + .15)) - .75 * f ** 5) * .62; pitch = lerp(.95, .42, f); g = []
            for j in (-1, 0, 1): a = a0 + skew * f * .5 + j * w / 2 * math.cos(pitch) / rr; g.append((p[0] - j * w / 2 * math.sin(pitch) - .004 * (j == 0), p[1] + rr * math.cos(a), p[2] + rr * math.sin(a)))
            G.append(g)
        m.sheet(G, mat, .008 if not kit.LOD else .004, 60)
def inboard(m, h, x=None, R=.20, rudder=True, r=.02, blade=(.34, .42)):
    """shaft, propeller, rudder under the counter; returns the hub"""
    x = -h.L / 2 + .55 if x is None else x; s = h.s_of(x, h.keel0 * .8); zk = h.keel(s); z = zk - R * .55
    m.cyl((x + 1.1, 0, h.keel(h.s_of(x + 1.1, h.keel0 * .8)) + .04), (x, 0, z), r, BRASS, 7, caps=False)
    with m.into('prop'): propeller(m, (x, 0, z), R, r * 1.7, BRASS)
    if rudder:
        w, H = blade; xr = x - R * .55 - .04
        with m.into('rudder'): m.box((xr - w * .35, 0, z), (w, .03, H), D, .012); m.cyl((xr, 0, z + H / 2), (xr, 0, zk + .25), .018, ZINC, 7)
    return (x, 0, z)

# ---- signs: a cell of the boats' sheet of signs (cells.txt)
_cells = {}
def signcell(k):
    if not _cells: _cells.update({l.split()[0]: tuple(float(x) for x in l.split()[1:]) for l in open(kit.HERE + '/cells.txt')})
    return _cells[k]
def sign(m, a, b, c, d, k):
    """a, b along the bottom (left to right for the reader), c, d along the top"""
    u0, v0, u1, v1 = signcell(k); m.quad(a, b, c, d, (300., 1, 1, 1), ((u0, v1), (u1, v1), (u1, v0), (u0, v0)))
def lettering(m, h, k, x, z0, z1, l, n=6):
    """words along both sides of the hull, x their middle, between the heights z0 and z1 below... (metres above the water)"""
    if kit.LOD: return
    u0, v0, u1, v1 = signcell(k)
    for sd in (1, -1):
        P = [h.s_of(x - sd * l * (i / n - .5), (z0 + z1) / 2) for i in range(n + 1)]; Q = [[h.at(s, z, 0, sd) + v(0, sd * .012, 0) for z in (z0, z1)] for s in P]       # the reader's left is the bow on the port side
        for i in range(n): a, b = u0 + (u1 - u0) * i / n, u0 + (u1 - u0) * (i + 1) / n; m.quad(Q[i][0], Q[i + 1][0], Q[i + 1][1], Q[i][1], (300., 1, 1, 1), ((a, v1), (b, v1), (b, v0), (a, v0)))
