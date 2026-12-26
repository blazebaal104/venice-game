"""What floats along a race: the gates' buoys, the towers and the panel of the start and the finish, the marks one drives up to, the illegal races' own.
Made with the boat maker's toolbox (tools/boats/kit.py: bevels, cloth, baked shade). Frame: x along the course, y to port, z up, water at 0.
  python3 tools/race/props.py        writes assets/race/p_<name>.mesh and p_<name>_far.mesh"""
import os, sys, math
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, '../boats'))
import kit
from kit import Made, v, col, PI, save, STEEL, BLACK, RUBBER, WHITE, ROPE, ROPEW, GREY
from fontTools.ttLib import TTFont
from fontTools.pens.recordingPen import DecomposingRecordingPen
OUT = os.path.join(HERE, '../../app/src/main/assets/race'); FONT = TTFont(os.environ.get('RACE_FONT', '/usr/share/fonts/truetype/google-fonts/Poppins-Bold.ttf'))
ORANGE = col(.86, .20, .02, .35); RED = col(.72, .03, .03, .4); GREEN = col(.02, .42, .16, .4); YEL = col(.95, .62, .03, .35); NAVY = col(.02, .06, .17, .45); INK = col(.02, .025, .04, .35); TEAL = col(.02, .45, .47, .4)
LRED = (-2.9, .95, .05, .03); LYEL = (-2.9, 1., .72, .18); LWH = (-2.9, 1., .95, .82); LGR = (-2.9, .05, .95, .35); LMAG = (-2.95, 1., .08, .55); LCY = (-2.95, .08, .85, 1.)
RUST = col(.20, .09, .04, .1); TAR = col(.03, .03, .035, .15); DIRTY = col(.55, .53, .47, .05)

def text(m, s, mat, w, h, x=0., z=0., face=1, d=.012):
    """words on a plane across the course, seen from astern (face 1) or from ahead (-1), fitted in w x h round (x, 0, z)"""
    gs = FONT.getGlyphSet(); cm = FONT.getBestCmap(); at = 0; polys = []; up = getattr(FONT['OS/2'], 'sCapHeight', 0) or .7 * FONT['head'].unitsPerEm
    for ch in s:
        g = gs[cm[ord(ch)]]; pen = DecomposingRecordingPen(gs); g.draw(pen); cur = []; cs = []
        for op, a in pen.value:
            if op == 'moveTo': cur = [a[0]]
            elif op == 'lineTo': cur.append(a[0])
            elif op == 'qCurveTo':
                pts = list(a); p0 = cur[-1]
                for i in range(len(pts) - 1):
                    c = pts[i]; e = pts[i + 1] if i == len(pts) - 2 else ((pts[i][0] + pts[i + 1][0]) / 2, (pts[i][1] + pts[i + 1][1]) / 2); n = 3 if not kit.LOD else 1
                    for k in range(1, n + 1): t = k / n; cur.append(((1 - t) ** 2 * p0[0] + 2 * t * (1 - t) * c[0] + t * t * e[0], (1 - t) ** 2 * p0[1] + 2 * t * (1 - t) * c[1] + t * t * e[1]))
                    p0 = e
            elif op in ('closePath', 'endPath'): cs.append([(at + q[0], q[1]) for i, q in enumerate(cur) if i == 0 or q != cur[i - 1]])
        area = lambda c: sum(c[i][0] * c[(i + 1) % len(c)][1] - c[(i + 1) % len(c)][0] * c[i][1] for i in range(len(c))) / 2
        cs = [c[:-1] if c[0] == c[-1] else c for c in cs]; outer = [c for c in cs if area(c) < 0]; inner = [c for c in cs if area(c) > 0]
        def inside(p, c):
            r = False
            for i in range(len(c)):
                a, b = c[i], c[i - 1]
                if (a[1] > p[1]) != (b[1] > p[1]) and p[0] < (b[0] - a[0]) * (p[1] - a[1]) / (b[1] - a[1]) + a[0]: r = not r
            return r
        for o in outer: polys.append((o, [i for i in inner if inside(i[0], o)]))
        at += g.width
    k = min(w / at, h / up)
    # seen from astern (looking along +x) port is on the left: letters run from +y to -y
    P = lambda q: v(x - face * d, -face * (q[0] - at / 2) * k, z + (q[1] - up / 2) * k)
    for o, hs in polys: m.poly([P(q) for q in o], mat, holes=[[P(q) for q in hh] for hh in hs], flip=False, cr=10) if face_ok(P, o, face) else m.poly([P(q) for q in o], mat, holes=[[P(q) for q in hh] for hh in hs], flip=True, cr=10)
def face_ok(P, o, face):
    a = [P(q) for q in o]; n = sum((np.cross(a[i], a[(i + 1) % len(a)]) for i in range(len(a))), np.zeros(3)); return n[0] * -face > 0
def flag(m, p, w, h, f, yaw=PI, wave=.10):
    """a flag flying: f(i, j) its colour by squares"""
    nx, nz = (8, 5) if not kit.LOD else (4, 3)
    with m.at(p, yaw=yaw): m.sheet([[v(w * i / nx, wave * math.sin(i / nx * 6.1 + j * .35) * (i / nx) ** .6, -h * .16 * (i / nx) ** 1.4 + h * j / nz) for j in range(nz + 1)] for i in range(nx + 1)], f, t=.008)
def buoy(m, A, lamp):
    """an inflatable racing mark, 1.75 m of it out of the water, on a skirt, with its seams, handles, a band and a light"""
    n = 22; pr = [(.10, -.42), (.52, -.40), (.66, -.30), (.70, -.12), (.66, .02), (.60, .10), (.585, .40), (.555, .72), (.55, .74), (.52, 1.02), (.515, 1.04), (.47, 1.34), (.40, 1.52), (.24, 1.63), (.0, 1.66)]
    m.rev(pr, lambda j: BLACK if j < 3 else RUBBER if j < 5 else WHITE if j in (8, 9) else A, n, cr=60)
    if not kit.LOD:
        for k in range(6):
            a = k * PI / 3; m.tube([v(r * 1.008 * math.cos(a), r * 1.008 * math.sin(a), z) for r, z in pr[5:13]], .009, A if k % 2 else WHITE, n=4)
        for k in range(3):
            a = k * 2 * PI / 3 + .5; c, s = math.cos(a), math.sin(a); m.tube([v(.60 * c - .12 * s, .60 * s + .12 * c, .28), v(.68 * c - .08 * s, .68 * s + .08 * c, .28), v(.68 * c + .08 * s, .68 * s - .08 * c, .28), v(.60 * c + .12 * s, .60 * s - .12 * c, .28)], .014, WHITE, n=5)
        m.torus((0, 0, .06), .645, .020, ROPEW, n=26, k=5); m.cyl((.0, .50, 1.18), (.0, .56, 1.19), .035, BLACK, n=8)
    m.cyl((0, 0, 1.6), (0, 0, 1.78), .035, STEEL, n=8); m.rev([(.055, 0), (.075, .03), (.07, .10), (.035, .15), (0, .16)], lamp, 12, p=(0, 0, 1.76))
def pontoon(m, l=3.2, b=2.2):
    """two grey tubes and a planked deck"""
    TUBE = col(.33, .35, .38, .25)
    for s in (1, -1):
        y = s * (b / 2 - .26); n = seg = 12 if not kit.LOD else 6
        P = [v(-l / 2 + .02, y, .16), v(-l / 2 + .16, y, .12), v(0, y, .12), v(l / 2 - .5, y, .13), v(l / 2 - .12, y - s * .06, .22), v(l / 2, y - s * .10, .30)]; m.tube(P, [.05, .25, .27, .27, .20, .05], TUBE, n=n)
        if not kit.LOD: m.torus((-.6, y, .12), .275, .012, BLACK, axis='x', n=16, k=4); m.torus((.6, y, .12), .275, .012, BLACK, axis='x', n=16, k=4)
    for i in range(9 if not kit.LOD else 1): 
        if kit.LOD: m.box((-.1, 0, .40), (l - .5, b - .34, .05), col(.42, .30, .18, .1), 0)
        else: m.box((-l / 2 + .32 + i * .30, 0, .40), (.27, b - .34, .035), col(.45, .32, .19, .1) if i % 2 else col(.40, .28, .16, .1), .006)
def truss(m, h, z0=.42, w=.34, mat=STEEL):
    """a square lattice mast"""
    q = [(w / 2, w / 2), (w / 2, -w / 2), (-w / 2, -w / 2), (-w / 2, w / 2)]
    for x, y in q: m.cyl((x, y, z0), (x, y, h), .026, mat, n=6)
    n = max(1, round((h - z0) / .5)) if not kit.LOD else max(1, round((h - z0) / 1.6)); d = (h - z0) / n
    for k in range(n + 1):
        z = z0 + d * k
        for i in range(4):
            a, b = q[i], q[(i + 1) % 4]
            if not kit.LOD: m.cyl((*a, z), (*b, z), .013, mat, n=4, caps=False)
            if k < n: m.cyl((*(a if (k + i) % 2 else b), z), (*(b if (k + i) % 2 else a), z + d), .012 if not kit.LOD else .03, mat, n=4 if not kit.LOD else 3, caps=False)
def tower(m, side, end):
    pontoon(m); truss(m, 6.0); m.box((0, 0, 6.03), (.5, .5, .06), STEEL, .01); m.box((0, 0, .47), (.62, .62, .06), GREY, .01)
    # a wrap round the foot: stripes, or squares at the finish
    n = 6
    for i in range(n):
        z = 1.0 + i * .34
        for f in range(4):
            yaw = f * PI / 2
            with m.at((0, 0, 0), yaw=yaw):
                if end:
                    for k in (0, 1): m.quad(v(.205, -.2 + k * .2, z), v(.205, k * .2, z), v(.205, k * .2, z + .34), v(.205, -.2 + k * .2, z + .34), WHITE if (i + k + f) % 2 else INK, cr=10)
                else: m.quad(v(.205, -.2, z), v(.205, .2, z), v(.205, .2, z + .34), v(.205, -.2, z + .34), WHITE if i % 2 else (RED if side > 0 else GREEN), cr=10)
    m.cyl((0, 0, 6.0), (0, 0, 8.3), .028, STEEL, n=8, r2=.016); m.rev([(.05, 0), (.06, .05), (0, .10)], YEL, 8, p=(0, 0, 8.3)); flag(m, (0, 0, 7.15), 1.55, .98, (lambda i, j: WHITE if (i + j) % 2 else INK) if end else (lambda i, j: (RED if side > 0 else GREEN) if j > 2 else WHITE))
    m.rev([(.09, 0), (.12, .05), (.11, .16), (.05, .22), (0, .23)], LWH if end else (LRED if side > 0 else LGR), 12, p=(0, side * -.36, 5.7))
    if not kit.LOD:
        # stays to the corners, a battery box, a coil of rope, an anchor line
        for x in (1.05, -1.05):
            for y in (.75, -.75): m.tube([v(x, y, .43), v(x * .2, y * .25, 4.2)], .007, BLACK, n=4)
        m.box((-.95, .3, .60), (.42, .30, .34), col(.75, .42, .02, .3), .02); m.torus((.85, -.35, .45), .17, .03, ROPE, n=16, k=6); m.torus((.85, -.35, .49), .13, .028, ROPE, n=16, k=6); m.tube([v(1.45, 0, .42), v(1.7, 0, .05), v(1.9, 0, -.5)], .012, ROPEW, n=5)
def span(m):
    """the beam between the towers, one metre of it: drawn as often as it takes"""
    w = .30; q = [(w / 2, w / 2), (-w / 2, w / 2), (-w / 2, -w / 2), (w / 2, -w / 2)]
    for x, z in q: m.cyl((x, -.5, 5.55 + z), (x, .5, 5.55 + z), .022, STEEL, n=6 if not kit.LOD else 3, caps=False)
    for i in range(4):
        a, b = q[i], q[(i + 1) % 4]; m.cyl((a[0], -.5, 5.55 + a[1]), (b[0], 0, 5.55 + b[1]), .011 if not kit.LOD else .02, STEEL, n=4 if not kit.LOD else 3, caps=False); m.cyl((b[0], 0, 5.55 + b[1]), (a[0], .5, 5.55 + a[1]), .011 if not kit.LOD else .02, STEEL, n=4 if not kit.LOD else 3, caps=False)
def panel(m, word, end):
    """the cloth with the word on both sides, 5.6 x 1.1 m, laced to the beam"""
    W, H, z = 5.6, 1.10, 4.78; base = NAVY if not end else INK
    m.box((0, 0, z), (.05, W, H), base, .012)
    for s in (1, -1):
        for k in range(1):
            if end:
                n = 28; 
                for i in range(n):
                    for j, zz in ((0, z + H / 2 - .11), (1, z - H / 2 + .11)):
                        y = -W / 2 + .1 + (W - .2) * i / n
                        if (i + j) % 2 == k and not kit.LOD: q = [v(-s * .029, y, zz - .08), v(-s * .029, y + (W - .2) / n, zz - .08), v(-s * .029, y + (W - .2) / n, zz + .08), v(-s * .029, y, zz + .08)]; m.poly(q if s < 0 else q[::-1], WHITE, cr=10)
            elif k == 0:
                for zz, c in ((z + H / 2 - .10, YEL), (z - H / 2 + .10, TEAL)): q = [v(-s * .029, -W / 2 + .1, zz - .045), v(-s * .029, W / 2 - .1, zz - .045), v(-s * .029, W / 2 - .1, zz + .045), v(-s * .029, -W / 2 + .1, zz + .045)]; m.poly(q if s < 0 else q[::-1], c, cr=10)
        text(m, word, LWH if False else (-2.7, .95, .95, .92), W - .7, .50, x=0, z=z, face=s, d=.030)
    if not kit.LOD:
        for i in range(12): y = -W / 2 + .2 + i * (W - .4) / 11; m.tube([v(0, y, z + H / 2 - .02), v(.05, y, z + H / 2 + .06), v(0, y + .02, z + H / 2 + .10)], .008, ROPEW, n=4)
def mark(m):
    """where one signs up: a pontoon, a mast, the word on a round board, the chequered flag"""
    pontoon(m, 3.6, 2.6); truss(m, 3.6, w=.26); 
    with m.at((0, 0, 4.25)):
        for s in (1, -1):
            n = 32 if not kit.LOD else 12; R = [v(-s * .06, 1.05 * math.cos(2 * PI * i / n), 1.05 * math.sin(2 * PI * i / n)) for i in range(n)]; r2 = [q * v(1.02, .90, .90) for q in R]
            m.poly(R if s < 0 else R[::-1], YEL, cr=20); m.poly([q + v(-s * .006, 0, 0) for q in (r2 if s < 0 else r2[::-1])], NAVY, cr=20); text(m, 'GARE', (-2.7, 1., .80, .25), 1.45, .42, z=.12, face=s, d=.075)
            for i in range(10):
                for j in range(2): y = -.6 + i * .12; q = [v(-s * .075, y, -.50 + j * .12), v(-s * .075, y + .12, -.50 + j * .12), v(-s * .075, y + .12, -.38 + j * .12), v(-s * .075, y, -.38 + j * .12)]; (not kit.LOD or (i + j) % 2) and m.poly(q if s < 0 else q[::-1], WHITE if (i + j) % 2 else INK, cr=10)
        n = 32 if not kit.LOD else 12; m.grid([[v(-.06, 1.05 * math.cos(2 * PI * i / n), 1.05 * math.sin(2 * PI * i / n)), v(.06, 1.05 * math.cos(2 * PI * i / n), 1.05 * math.sin(2 * PI * i / n))] for i in range(n)], STEEL, closed=True, cr=30)
    m.cyl((0, 0, 5.2), (0, 0, 7.4), .026, STEEL, n=8, r2=.015); flag(m, (0, 0, 6.3), 1.5, .95, lambda i, j: WHITE if (i + j) % 2 else INK)
    for y in (1.12, -1.12): m.rev([(.05, 0), (.07, .04), (.06, .12), (0, .17)], LYEL, 10, p=(1.3, y * .8, .44))
    if not kit.LOD: m.box((-1.1, .45, .62), (.5, .36, .40), col(.55, .05, .04, .3), .02); m.torus((-1.1, -.5, .46), .18, .03, ROPE, n=16, k=6); m.tube([v(1.6, 0, .42), v(1.9, 0, .0), v(2.1, 0, -.5)], .013, ROPEW, n=5)
def drum(m, lamp):
    """the illegal ones mark their way with what there is: an oil drum on two jerrycans, a bicycle lamp, a rag"""
    with m.at((0, 0, .32), roll=.06, pitch=-.05):
        m.rev([(0, -.62), (.285, -.62), (.30, -.60), (.30, -.32), (.315, -.30), (.30, -.28), (.30, .02), (.315, .04), (.30, .06), (.30, .32), (.29, .34), (.27, .325), (0, .325)], lambda j: RUST if j in (3, 6) else TAR, 18, cr=40)
        for y in (.44, -.44): m.box((0, y, -.40), (.36, .20, .46), col(.10, .16, .30, .25) if y > 0 else col(.42, .06, .04, .25), .03)
        if not kit.LOD: m.tube([v(.31 * math.cos(a), .60 * math.sin(a), -.30) for a in np.linspace(0, 2 * PI, 17)[:-1]], .012, ROPE, n=5, closed=True)
        m.cyl((0, 0, .32), (.02, 0, 1.35), .016, col(.35, .26, .16, .1), n=6); m.rev([(.05, 0), (.075, .03), (.075, .13), (.03, .17), (0, .17)], lamp, 10, p=(.02, 0, 1.33)); flag(m, (.012, 0, .95), .52, .30, DIRTY, yaw=PI * .9, wave=.06)
def nightpole(m, side, end):
    """the start at night: a raft of pallets, a scaffolding pole, a lamp, a sheet"""
    W = col(.36, .27, .17, .05)
    for i in range(7 if not kit.LOD else 1): m.box((-1.05 + i * .35, 0, .22), (.26 if not kit.LOD else 2.4, 1.9, .05), W, .006)
    for y in (.7, -.7): m.rev([(0, -1.1), (.27, -1.1), (.28, -.4), (.28, .4), (.27, 1.1), (0, 1.1)], TAR, 12, p=(0, y, -.02), axis='x')
    m.cyl((0, 0, .2), (0, 0, 5.3), .035, STEEL, n=8); 
    for x, y in ((.9, .6), (-.9, .6), (0, -.8)): m.tube([v(x, y, .24), v(0, 0, 3.6)], .009, ROPE, n=4)
    m.box((.0, 0, 5.32), (.16, .16, .24), BLACK, .02); m.rev([(.09, 0), (.11, .05), (.10, .16), (0, .2)], LMAG if not end else LCY, 12, p=(0, 0, 5.42))
    for k in range(3): m.rev([(.03, 0), (.045, .03), (0, .07)], LMAG if not end else LCY, 6, p=(.0, 0, 1.2 + k * 1.2))
def nightspan(m):
    m.tube([v(0, -.5, 5.18), v(0, 0, 5.16), v(0, .5, 5.18)], .010, BLACK, n=4)
    for y, l in ((-.25, LMAG), (.25, LCY)): m.cyl((0, y, 5.17), (0, y, 5.10), .012, BLACK, n=5); m.rev([(.012, 0), (.045, -.04), (.04, -.09), (0, -.115)][::-1], l, 8 if not kit.LOD else 5, p=(0, y, 5.10))
def nightpanel(m, word):
    """a bed sheet and spray paint"""
    n, k = (14, 5) if not kit.LOD else (6, 2); W, H = 4.6, 1.15
    m.sheet([[v(.05 * math.sin(i * 1.1) * (1 - j / k) + .02 * math.sin(j * 2.), -W / 2 + W * i / n, 3.95 + H * j / k + .04 * math.sin(i * .9)) for j in range(k + 1)] for i in range(n + 1)], DIRTY, t=.01)
    for s in (1, -1): text(m, word, (-2.75, .95, .05, .45), W - .8, .55, z=4.52, face=s, d=.075)
def arrow(m):
    """over the next gate, points along the course"""
    for k in range(2):
        x = k * .62; P = [(x + .55, 0), (x, .62), (x - .22, .62), (x + .33, 0), (x - .22, -.62), (x, -.62)]
        m.slab([P[0], P[1], P[2], P[3], P[4], P[5]], -.07, .07, (-2.95, 1., .78, .10), bev=.02)
P = {'buoy_l': lambda m: buoy(m, RED, LRED), 'buoy_r': lambda m: buoy(m, GREEN, LGR), 'tower_l': lambda m: tower(m, 1, False), 'tower_r': lambda m: tower(m, -1, False), 'end_l': lambda m: tower(m, 1, True), 'end_r': lambda m: tower(m, -1, True),
     'span': span, 'start': lambda m: panel(m, 'PARTENZA', False), 'end': lambda m: panel(m, 'ARRIVO', True), 'mark': mark, 'drum_l': lambda m: drum(m, LMAG), 'drum_r': lambda m: drum(m, LCY), 'npole': lambda m: nightpole(m, 1, False), 'npole_end': lambda m: nightpole(m, 1, True),
     'nspan': nightspan, 'nstart': lambda m: nightpanel(m, 'VIA'), 'nend': lambda m: nightpanel(m, 'FINE'), 'arrow': arrow}
if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    for k in sys.argv[1:] or P:
        r = []
        for lod in (0, 1):
            kit.LOD = lod; m = Made(); P[k](m); r.append(save('%s/p_%s%s.mesh' % (OUT, k, '_far' if lod else ''), m.verts('hull', rays=48 if not lod else 24)))
        kit.LOD = 0; print(k, r)
