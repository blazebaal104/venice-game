"""Venezia Santa Lucia railway station with its square, rebuilt from the maintainer's own video (4K, 24 December 2026,
filmed from a vaporetto passing in front). Measured on the frames: the pairs of porphyry pillars stand 20 m apart, which
gives 93 m from the left corner to the OSM corner, as on the map; the four small windows on the right show that the front
goes on to about x = 101, beside the Scalzi convent.

What stands here, seen from the water, left to right:
  - a low wing with five red courses, a ramp with a glass parapet before it, three flags
  - the canopy: a thin slab with a red-brown front over three glazed bays, between pairs of red porphyry pillars
  - above it a white band with one red line and a dark ledge, then the tall blank wall of Istrian slabs, set back,
    with a winged wheel in relief in the middle (a plain one: no railway company's letters)
  - on the right four small windows, a glazed front with white pilasters, the terrace with its sloping shelter, the clock
  - 14 wide steps, the red porphyry square with its white lines, three-armed lamps, the stone steps to the water

Local frame: origin at the facade's south corner (OSM vertex), +x along the facade, +y into the building, -y towards the
Grand Canal. z in metres above mean water (the square is at 1.1 m).
Four distance levels and a layer of fine things (render/LodChain.kt, ferrovia.lods):
  ferrovia_d<k>.mesh   what only a visitor sees: handles, slats, scrolls, seams, studs. In pieces, each drawn close by only
  ferrovia.mesh        level 1, the whole station with its close-up textures (ferrovia_atlas.py)
  ferrovia_lod.mesh    level 2: big shapes only, the front and the square wearing pictures of level 1
  ferrovia_lod2/3.mesh a few hundred triangles, then a few dozen, wearing the same pictures
Run:  python3 tools/procedural/ferrovia.py --bake  -> all the meshes, and the sheet with its two pictures (needs bpy)
      python3 tools/procedural/ferrovia.py         -> the meshes only"""
import math, os, random, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from meshlib import *
import struct, zlib
import numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '../blender')); import zfight
import ferrovia_atlas as FA
from contextlib import contextmanager

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/src/main/assets/landmarks/')
G = 1.1                                 # the square
RISE, TREAD, STEPS = 0.16, 0.34, 14
FLOOR = G + RISE * STEPS                # the station's floor, 3.34
WX0, WX1 = -21.2, 101.0                 # the whole front
LY = -5.4                               # the lower front's plane (OSM: the wing stands 5.4 m forward)
LX1 = 77.8                              # where the lower front ends on the right
LEDGE, TOP = 11.2, 15.3                 # the dark ledge; the roof of the tall block
LAMPS = ((22.4, -41.0), (41.1, -40.6), (58.6, -40.6), (77.1, -40.6), (22.4, -19.5), (49.8, -19.5), (77.1, -19.5))
SETTS = (0.80, 0.80, 0.86)              # the brick setts of layer 24, their colours pulled together: the sheet's own setts lie over them
CX = 46.4                               # the middle: the winged wheel, the entrance
CAN0, CAN1, CANY = 8.6, 82.6, -11.6     # the canopy: left end, right end, front edge
CZ = 8.0                                # its underside
PAIRS = (16.0, 36.3, 56.5, 76.6)        # the pairs of pillars
SY = -9.6                               # the top step's edge
SX0, SX1 = 9.0, 83.2                    # the steps
# colours are albedo in linear light, read off the video and set by eye in the game's own light (tools/preview): its sun
# burns pale stone out above about 0.4. A textured layer multiplies: Istrian averages
# 0.25, the worn one 0.48, the grey paving 0.11, the fine grain 1.0
BULB = (0.9, 0.85, 0.6, 0.6)            # the colour the shaders light at night


class M(Mesh):
    """boxes with outward normals and without the faces nobody sees; pictures off the sheet; the fine things kept apart"""
    def __init__(s): super().__init__(); s.d = []; s.tags = []; s.dtags = []; s.tag = 'b'; s.on = True
    def tri(s, a, b, c):
        n = len(s.v); super().tri(a, b, c)
        if len(s.v) > n: s.tags.append(s.tag)
    @contextmanager
    def fine(s):
        """what goes into the close-up pieces"""
        a = s.attr; s.v, s.d = s.d, s.v; s.tags, s.dtags = s.dtags, s.tags
        try: yield
        finally: s.v, s.d = s.d, s.v; s.tags, s.dtags = s.dtags, s.tags; s.attr = a
    def pic(s, name, p0, p1, p2, p3, a0=0.0, a1=1.0, b0=0.0, b1=1.0, layer=16):
        """a picture on four corners (left below, right below, right above, left above), over the relief of a texture layer"""
        keep = s.attr; s.attr = (200.0 + layer, 1.0, 1.0, 1.0); t = [FA.uv(name, a, b) for a, b in ((a0, b0), (a1, b0), (a1, b1), (a0, b1))]
        for q, w in (((p0, p1, p2), (t[0], t[1], t[2])), ((p0, p2, p3), (t[0], t[2], t[3]))):
            n = len(s.v); s.tri(*q)
            if len(s.v) > n:
                for k in range(3): v = s.v[n + k]; s.v[n + k] = v[:6] + w[k] + v[8:]
        s.attr = keep
    def face(s, *p):
        for i in range(1, len(p) - 1): s.tri(p[0], p[i], p[i + 1])
    def bx(s, x0, x1, y0, y1, z0, z1, skip=''):
        a, b, c, d = (x0, y0), (x1, y0), (x1, y1), (x0, y1)
        lo = lambda p: (p[0], p[1], z0)
        hi = lambda p: (p[0], p[1], z1)
        for n, p, q in (('f', a, b), ('r', b, c), ('b', c, d), ('l', d, a)):
            if n not in skip: s.face(lo(p), lo(q), hi(q), hi(p))
        if 't' not in skip: s.face(hi(a), hi(b), hi(c), hi(d))
        if 'd' not in skip: s.face(lo(d), lo(c), lo(b), lo(a))
    def bar(s, a, b, r):
        """a thin square bar from a to b"""
        s.tube([a, b], r, 4, caps=False)
    def turned(s, x, y, prof, n):
        """a turned shape: (radius, z) from the bottom up"""
        P = [[(x + r * math.cos(2 * math.pi * k / n), y + r * math.sin(2 * math.pi * k / n), z) for k in range(n)] for r, z in prof]
        for i in range(len(P) - 1):
            for k in range(n): s.face(P[i][k], P[i][(k + 1) % n], P[i + 1][(k + 1) % n], P[i + 1][k])
        s.face(*P[-1])


def curve(P, n):
    """a smooth line through the points (Catmull-Rom), n pieces between two"""
    Q = [P[0]] + list(P) + [P[-1]]; out = []
    for i in range(1, len(Q) - 2):
        for k in range(n):
            t = k / n; out.append(tuple(0.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3) for a, b, c, d in zip(Q[i - 1], Q[i], Q[i + 1], Q[i + 2])))
    return out + [P[-1]]


def build(level):
    DET = level == 1
    m = M(); R = random.Random(1952)
    STONE = lambda k=1.0: m.mat(FINE_GRAIN, 0.335 * k, 0.310 * k, 0.277 * k)      # smooth pale slabs: the marble layer veins too much here
    RED = lambda: m.mat(FINE_GRAIN, 0.150, 0.050, 0.036)            # red porphyry: pillars, courses
    FASCIA = lambda: m.mat(FINE_GRAIN, 0.270, 0.098, 0.060)         # the canopy's front
    DARK = lambda: m.color(0.13, 0.126, 0.118, 0.1)                # the ledge
    STEEL = lambda: m.color(0.20, 0.205, 0.20, 0.45)
    GLASS = lambda k=1.0: m.color(0.030 * k, 0.040 * k, 0.046 * k, 0.88)
    GREEN = lambda: m.color(0.018, 0.085, 0.066, 0.35)              # the lamps' cast iron
    WHITE = lambda: m.color(0.50, 0.505, 0.49, 0.3)

    def slabs(x0, x1, z0, z1, y, course, base=1.0, holes=(), wear=0.25):
        """a wall of stone slabs: each another piece of the sheet, joints broken course by course; [wear]: how many are stained,
        more of them in the top course, where the rain comes over the ledge"""
        if not DET:
            STONE(base); m.face((x0, y, z0), (x1, y, z0), (x1, y, z1), (x0, y, z1)); return
        n = max(1, round((z1 - z0) / course)); h = (z1 - z0) / n
        for j in range(n):
            za, zb = z0 + j * h, z0 + (j + 1) * h; x = x0
            while x < x1 - 1e-4:
                w = R.uniform(1.2, 3.3); e = x + w if x1 - x - w > 0.9 else x1
                k = R.random(); q = wear * (2.2 if j == n - 1 else 1.0)
                i = R.randrange(18, 24) if k < q * 0.45 else R.randrange(12, 18) if k < q else R.randrange(0, 12)
                cuts = [(x, e)]
                for hx0, hx1, hz0, hz1 in holes:
                    if za < hz1 - 1e-3 and zb > hz0 + 1e-3:
                        cuts = [c for a, b in cuts for c in ((a, min(b, hx0)), (max(a, hx1), b)) if c[1] - c[0] > 1e-3]
                span = min(1.0, (e - x) / 3.4) if e - x < 3.4 else 1.0
                for a, b in cuts: m.pic('slab%d' % i, (a, y, za), (b, y, za), (b, y, zb), (a, y, zb), (a - x) / (e - x) * span, (b - x) / (e - x) * span)
                x = e

    # ------------------------------------------------------------ the tall block, set back
    wins = [(x - 0.66, x + 0.66, 10.56, 12.72) for x in (85.4, 89.6, 93.8, 98.0)]
    courses = 6
    slabs(0.0, WX1, LEDGE, TOP, 0.0, (TOP - LEDGE) / courses,
          holes=[(a, b, LEDGE + (TOP - LEDGE) / courses * 0, LEDGE + (TOP - LEDGE) / courses * 2) for a, b, _, _ in wins])
    STONE(0.93)
    m.face((0, 14, LEDGE), (0, 0, LEDGE), (0, 0, TOP), (0, 14, TOP))
    m.face((WX1, 0, G - 0.5), (WX1, 11, G - 0.5), (WX1, 11, TOP), (WX1, 0, TOP))
    m.face((WX1, 14, 9.0), (0, 14, 9.0), (0, 14, TOP), (WX1, 14, TOP))
    m.face((WX1, 11, G), (WX1, 14, G), (WX1, 14, TOP), (WX1, 11, TOP))
    m.mat(LEAD, 0.72, 0.72, 0.74); m.face((0, 0, TOP), (WX1, 0, TOP), (WX1, 14, TOP), (0, 14, TOP))
    STONE(0.88); m.bx(-0.08, WX1 + 0.08, -0.10, 0.25, TOP - 0.02, TOP + 0.16, 'd')
    if DET:
        m.color(0.35, 0.36, 0.36, 0.2); m.bx(70, 74.5, 5, 8, TOP, TOP + 0.9, 'd'); m.bx(30, 32, 6, 8, TOP, TOP + 0.7, 'd')
    # its lower part on the right of the canopy: wall down to the string course
    z_str0, z_str1 = 8.05, 8.75
    slabs(LX1, WX1, z_str1, LEDGE, 0.0, 0.82, holes=[(a, b, z_str1 + (LEDGE - z_str1) / 3 * 2, LEDGE) for a, b, _, _ in wins])
    for a, b, z0, z1 in wins:
        lo, hi = z_str1 + (LEDGE - z_str1) / 3 * 2, LEDGE + (TOP - LEDGE) / courses * 2        # the hole in the slabs
        STONE(0.95)
        m.face((a, 0, lo), (b, 0, lo), (b, 0, z0), (a, 0, z0)); m.face((a, 0, z1), (b, 0, z1), (b, 0, hi), (a, 0, hi))
        GLASS(1.15); m.face((a, 0.24, z0), (b, 0.24, z0), (b, 0.24, z1), (a, 0.24, z1))
        m.color(0.11, 0.10, 0.085, 0.2); f = 0.11                                             # the dark stone frame
        m.bx(a - f, a, -0.05, 0.24, z0 - f, z1 + f, 'b'); m.bx(b, b + f, -0.05, 0.24, z0 - f, z1 + f, 'b')
        m.bx(a, b, -0.05, 0.24, z1, z1 + f, 'blr'); m.bx(a, b, -0.05, 0.24, z0 - f, z0, 'blr')
        if DET:
            STEEL(); c = (a + b) / 2; m.bx(c - 0.05, c + 0.05, 0.14, 0.22, z0, z1, 'btd')
            with m.fine():
                STEEL(); m.bx(a, b, 0.14, 0.21, z0 + 0.92, z0 + 0.98, 'blr'); m.bx(a, b, 0.03, 0.07, z0 + 0.90, z0 + 0.935, 'blr'); m.bx(a, b, 0.03, 0.07, z0 + 0.08, z0 + 0.105, 'blr')
                for k in range(1, 12): x = a + (b - a) * k / 12; m.bar((x, 0.05, z0 + 0.09), (x, 0.05, z0 + 0.92), 0.009)
                m.color(0.09, 0.09, 0.09, 0.5); m.bx(c - 0.09, c - 0.06, 0.10, 0.15, z0 + 1.25, z0 + 1.42, 'b'); STONE(0.86); m.bx(a - 0.2, b + 0.2, -0.13, 0.02, z0 - 0.19, z0 - 0.11, 'b')
    RED(); m.bx(LX1, WX1, -0.10, 0.1, z_str0, z_str1, 'b')
    # the glazed front between white pilasters
    piers = [82.7, 84.3, 88.7, 89.9, 94.0, 95.2, 99.4, WX1]
    STONE(1.02); m.bx(LX1, 82.7, -0.04, 0.3, G, z_str0, 'bt')
    for a, b in zip(piers[0::2], piers[1::2]): m.bx(a, b, -0.06, 0.45, G, z_str0, 'bt')
    for a, b in zip(piers[1::2], piers[2::2]):
        GLASS(1.3); m.face((a, 0.4, FLOOR), (b, 0.4, FLOOR), (b, 0.4, z_str0), (a, 0.4, z_str0))
        STONE(0.95); m.face((a, 0.4, G), (b, 0.4, G), (b, 0.4, FLOOR), (a, 0.4, FLOOR))
        STEEL(); m.bx(a, b, 0.26, 0.36, 6.0, 6.18, 'blr')
        if DET:
            for k in range(1, 3): x = a + (b - a) * k / 3; m.bx(x - 0.04, x + 0.04, 0.28, 0.36, FLOOR, z_str0, 'btd')

    # ------------------------------------------------------------ the lower front
    # the white band over the canopy with its red line, then the wing with five red courses
    slabs(PAIRS[0] - 3.2, LX1, 9.0, LEDGE - 0.1, LY, 1.05, wear=0.4)
    RED(); m.bx(PAIRS[0] - 3.2, LX1, LY - 0.04, LY, 9.72, 9.86, 'b')
    wing1 = PAIRS[0] - 3.2
    bands = [5.3, 6.55, 7.8, 9.05, 10.3]; z = G
    for b in bands + [LEDGE - 0.1]:
        slabs(WX0, wing1, z, b, LY, 0.65 if b != bands[0] else 1.05, wear=0.7)
        if b in bands: RED(); m.bx(WX0, wing1, LY - 0.035, LY + 0.02, b, b + 0.17, 'b'); z = b + 0.17
    STONE(0.94)
    m.face((WX0, 45, G - 0.5), (WX0, LY, G - 0.5), (WX0, LY, LEDGE), (WX0, 45, LEDGE))
    m.face((wing1, LY, FLOOR), (wing1, 0, FLOOR), (wing1, 0, CZ), (wing1, LY, CZ))
    m.face((LX1, LY, CZ), (LX1, 0, CZ), (LX1, 0, LEDGE), (LX1, LY, LEDGE))
    DARK(); m.bx(WX0 - 0.2, LX1 + 0.22, LY - 0.26, LY + 0.3, LEDGE - 0.1, LEDGE + 0.1, 'd')
    m.face((LX1 + 0.22, LY - 0.26, LEDGE - 0.1), (WX0 - 0.2, LY - 0.26, LEDGE - 0.1), (WX0 - 0.2, LY, LEDGE - 0.1), (LX1 + 0.22, LY, LEDGE - 0.1))
    m.mat(LEAD, 0.75, 0.75, 0.76)
    m.face((WX0, LY, LEDGE + 0.02), (0, LY, LEDGE + 0.02), (0, 14, LEDGE + 0.02), (WX0, 14, LEDGE + 0.02))
    m.face((0, LY, LEDGE + 0.02), (LX1, LY, LEDGE + 0.02), (LX1, 0, LEDGE + 0.02), (0, 0, LEDGE + 0.02))
    # the rest of the building behind, down to the platforms
    m.mat(ISTRIAN_WORN, 0.62, 0.58, 0.51)
    m.face((93.0, 14, G - 0.5), (92.9, 44.7, G - 0.5), (92.9, 44.7, 9.6), (93.0, 14, 9.6))
    # Rear passage to the buffer concourse. Preserve every street-facing surface.
    for left,right,z0,z1 in ((WX0,92.9,G-.5,FLOOR),(WX0,92.9,8.35,9.6),
                             (WX0,-19,FLOOR,8.35),(91,92.9,FLOOR,8.35)):
        m.face((right,44.75,z0),(left,44.75,z0),(left,44.75,z1),(right,44.75,z1))
    m.face((0, 14, 9.6), (WX0, 14, 9.6), (WX0, 14, LEDGE), (0, 14, LEDGE))
    m.mat(LEAD, 0.72, 0.72, 0.72); m.face((WX0, 14, 9.6), (93.0, 14, 9.6), (92.9, 44.7, 9.6), (WX0, 44.8, 9.6))
    if DET:         # skylights over the hall, seen from the drone and the map's flyover
        for k in range(9): x = 6 + k * 9.4; m.color(0.12, 0.16, 0.18, 0.7); m.bx(x, x + 5.6, 20, 38, 9.6, 10.15, 'd')

    # ------------------------------------------------------------ under the canopy
    # floor of the hall and the platform before it
    m.mat(ISTRIAN_WORN, 0.40, 0.392, 0.365); m.face((SX0, SY, FLOOR), (SX1, SY, FLOOR), (SX1, 6, FLOOR), (SX0, 6, FLOOR))
    m.color(0.05, 0.05, 0.05, 0.1); m.face((wing1, 6, CZ - 0.05), (LX1, 6, CZ - 0.05), (LX1, LY, CZ - 0.05), (wing1, LY, CZ - 0.05)); m.face((wing1, LY - 0.02, CZ - 0.05), (SX1, LY - 0.02, CZ - 0.05), (SX1, LY - 0.02, CZ + 0.02), (wing1, LY - 0.02, CZ + 0.02))
    # the pillars: two slabs of red porphyry, a grey stone jamb beside them
    for i, x in enumerate(PAIRS):
        RED()
        for d in (-0.88, 0.88):
            if not DET: m.bx(x + d - 0.5, x + d + 0.5, LY - 0.35, LY + 1.0, FLOOR, CZ, 'td'); continue
            a, b, y0, y1, e = x + d - 0.5, x + d + 0.5, LY - 0.35, LY + 1.0, 0.035; k = R.randrange(2); P = 'pillar%d'
            ring = [(a + e, y0), (b - e, y0), (b, y0 + e), (b, y1), (a, y1), (a, y0 + e)]                          # the arrises are cut
            for q in range(6):
                p, t = ring[q], ring[(q + 1) % 6]; w = math.hypot(t[0] - p[0], t[1] - p[1]); m.pic(P % ((k + q) % 2), (*p, FLOOR), (*t, FLOOR), (*t, CZ), (*p, CZ), 0.02 if w < 0.1 else 0, 0.06 if w < 0.1 else min(1, w))
            with m.fine():
                m.color(0.10, 0.10, 0.10, 0.6); m.bx(a - 0.012, b + 0.012, y0 - 0.012, y1, FLOOR, FLOOR + 0.13, 'bd')                       # the steel skirting
                m.color(0.35, 0.36, 0.36, 0.4); m.bx(a + 0.35, a + 0.65, y0 - 0.02, y0, FLOOR + 1.45, FLOOR + 1.87, 'b')                 # a small frame with a notice
                m.color(0.55, 0.55, 0.53, 0.1); m.bx(a + 0.37, a + 0.63, y0 - 0.028, y0 - 0.02, FLOOR + 1.47, FLOOR + 1.85, 'b')
                m.color(0.05, 0.05, 0.05, 0.1)
                for t in range(5): m.bx(a + 0.40, a + 0.40 + R.uniform(0.10, 0.19), y0 - 0.034, y0 - 0.030, FLOOR + 1.52 + t * 0.06, FLOOR + 1.535 + t * 0.06, 'btdlr')
        m.mat(ISTRIAN_WORN, 0.24, 0.235, 0.22)
        for side in (-1, 1):
            if (i == 0 and side < 0) or (i == 3 and side > 0): continue
            a = x + side * 1.55; b = x + side * 2.5; m.bx(min(a, b), max(a, b), LY + 1.1, 0, FLOOR, CZ, 'td')
        m.mat(ISTRIAN_WORN, 0.17, 0.165, 0.155); m.face((x - 1.55, LY + 1.6, FLOOR), (x + 1.55, LY + 1.6, FLOOR), (x + 1.55, LY + 1.6, CZ), (x - 1.55, LY + 1.6, CZ))
    # the three bays
    door = FLOOR + 2.9
    for i in range(3):
        a, b = PAIRS[i] + 2.5, PAIRS[i + 1] - 2.5; y = -0.6 if i != 1 else -2.6
        # behind the glass: the dim hall, its lights, the lit things in it
        m.color(0.022, 0.022, 0.024, 0.05); m.face((a, 5.8, FLOOR), (b, 5.8, FLOOR), (b, 5.8, CZ), (a, 5.8, CZ))
        # the transom: a row of large panes over the doors
        if DET: m.pic('hall%d' % (i % 2), (a, y + 0.31, FLOOR), (b, y + 0.31, FLOOR), (b, y + 0.31, CZ), (a, y + 0.31, CZ), 0.0 if i < 2 else 1.0, 1.0 if i < 2 else 0.0, layer=5)
        else: GLASS(1.0); m.face((a, y, door + 0.32), (b, y, door + 0.32), (b, y, CZ), (a, y, CZ))
        STEEL(); m.bx(a, b, y - 0.12, y + 0.1, door, door + 0.32, 'b')
        n = 6
        for k in range(n + 1): x = a + (b - a) * k / n; m.bx(x - 0.06, x + 0.06, y - 0.08, y, door + 0.32, CZ, 'btd')
        if i == 1:          # the middle: a steel frame with four openings, two of them shop windows
            for k in range(5): x = a + (b - a) * k / 4; m.bx(x - 0.16, x + 0.16, y - 0.2, y + 0.1, FLOOR, door, 'btd')
            w = (b - a) / 4
            for k, col in () if DET else ((0, (0.05, 0.055, 0.06, 0.85)), (1, (0.03, 0.03, 0.033, 0.7)), (2, (0.03, 0.03, 0.033, 0.7)), (3, (0.34, 0.20, 0.03, 0.35))):
                m.color(*col); x = a + k * w; m.face((x + 0.16, y + 0.02, FLOOR), (x + w - 0.16, y + 0.02, FLOOR), (x + w - 0.16, y + 0.02, door), (x + 0.16, y + 0.02, door))
            if DET:
                m.pic('kiosk', (a + 3 * w + 0.16, y + 0.24, FLOOR), (b - 0.16, y + 0.24, FLOOR), (b - 0.16, y + 0.24, door), (a + 3 * w + 0.16, y + 0.24, door), layer=5)
                STEEL()
                for k in range(4):
                    for q in (1, 2, 3): x = a + w * (k + q / 4); m.bx(x - 0.03, x + 0.03, y - 0.06, y, FLOOR, door, 'btd')
                    m.bx(a + k * w + 0.16, a + (k + 1) * w - 0.16, y - 0.07, y, FLOOR, FLOOR + 0.14, 'blr')
        else:               # the sides: open to the hall, dark, a few things lit inside
            if not DET: GLASS(0.75); m.face((a, y + 0.3, FLOOR), (b, y + 0.3, FLOOR), (b, y + 0.3, door), (a, y + 0.3, door))
            if DET:
                STEEL()
                for k in range(1, 9): x = a + (b - a) * k / 9; m.bx(x - 0.035, x + 0.035, y + 0.2, y + 0.29, FLOOR, door, 'btd')
        if DET:
            if i == 0:      # the departures board
                m.color(0.02, 0.02, 0.025, 0.4); m.bx(a + 0.5, a + 4.1, y - 0.26, y - 0.10, FLOOR + 1.22, FLOOR + 2.76, 'fb')
                m.pic('board', (a + 0.5, y - 0.26, FLOOR + 1.22), (a + 4.1, y - 0.26, FLOOR + 1.22), (a + 4.1, y - 0.26, FLOOR + 2.76), (a + 0.5, y - 0.26, FLOOR + 2.76), layer=5)
                with m.fine():
                    m.color(0.10, 0.10, 0.10, 0.4)
                    for e in (a + 1.2, a + 3.4): m.bar((e, y - 0.18, FLOOR + 2.76), (e, y - 0.18, CZ), 0.02)
                    m.bx(a + 0.46, a + 4.14, y - 0.285, y - 0.24, FLOOR + 2.76, FLOOR + 2.80, 'b'); m.bx(a + 0.46, a + 4.14, y - 0.285, y - 0.24, FLOOR + 1.18, FLOOR + 1.22, 'b')
            if i == 2:      # a red panel in the hall and the red photo booth by the pillars
                m.color(0.14, 0.02, 0.018, 0.2); m.bx(a + 5.2, a + 6.9, y + 0.1, y + 0.26, FLOOR, FLOOR + 2.2, 'b')
                m.color(0.48, 0.022, 0.02, 0.35); m.bx(b - 1.2, b - 0.2, -5.6, -4.4, FLOOR, FLOOR + 2.7, 'fd'); m.pic('booth', (b - 1.2, -5.6, FLOOR), (b - 0.2, -5.6, FLOOR), (b - 0.2, -5.6, FLOOR + 2.7), (b - 1.2, -5.6, FLOOR + 2.7), layer=5)
                WHITE(); m.bx(b - 1.24, b - 0.16, -5.64, -4.36, FLOOR + 2.7, FLOOR + 2.98)
            # the round lights in the ceiling
            m.color(*BULB)
            for k in range(7): x = a + (b - a) * (k + 0.5) / 7; m.bx(x - 0.13, x + 0.13, y - 1.15, y - 0.89, CZ - 0.16, CZ - 0.07, 't')
            # green ticket stampers and bins by the pillars
            m.color(0.03, 0.20, 0.06, 0.3); m.bx(b + 0.1, b + 0.5, LY + 0.3, LY + 0.7, FLOOR, FLOOR + 1.25, 'd')
            for e in ((a + 0.35, a + 1.15) if i != 1 else (a + 0.3,)):                                                 # ticket machines
                m.color(0.42, 0.02, 0.018, 0.3); m.bx(e, e + 0.72, y - 0.75, y - 0.12, FLOOR, FLOOR + 1.56, 'fbd'); m.pic('machine', (e, y - 0.75, FLOOR), (e + 0.72, y - 0.75, FLOOR), (e + 0.72, y - 0.75, FLOOR + 1.56), (e, y - 0.75, FLOOR + 1.56), layer=5)
            with m.fine():
                m.color(0.02, 0.02, 0.022, 0.5); m.bx(b + 0.16, b + 0.44, LY + 0.285, LY + 0.30, FLOOR + 0.92, FLOOR + 1.12, 'b'); m.color(0.60, 0.42, 0.02, 0.2); m.bx(b + 0.18, b + 0.42, LY + 0.28, LY + 0.295, FLOOR + 0.70, FLOOR + 0.78, 'b')   # the stamper's slot
                n = 4 if i == 1 else 9; w = (b - a) / n; g = y - 0.02 if i == 1 else y + 0.2
                for k in range(n):                                                                                       # each door: two pull bars, hinges, kick plate, a closer
                    for e in (-0.12, 0.12): x = a + (k + 0.5) * w + e; m.color(0.42, 0.43, 0.43, 0.8); m.tube([(x, g, FLOOR + 0.86), (x, g - 0.07, FLOOR + 0.90), (x, g - 0.07, FLOOR + 1.46), (x, g, FLOOR + 1.50)], 0.014, 5, caps=False)
                    m.color(0.24, 0.245, 0.245, 0.7); m.bx(a + k * w + 0.07, a + (k + 1) * w - 0.07, g - 0.012, g, FLOOR + 0.015, FLOOR + 0.20, 'b')
                    m.color(0.14, 0.145, 0.145, 0.5); m.bx(a + (k + 0.5) * w - 0.22, a + (k + 0.5) * w + 0.22, g - 0.06, g, door - 0.13, door - 0.06, 'b')
                    for z in (0.3, 1.4, 2.5): m.bx(a + k * w + 0.03, a + k * w + 0.09, g - 0.03, g, FLOOR + z, FLOOR + z + 0.13, 'b')
                m.color(0.17, 0.175, 0.17, 0.4); m.bx(a, b, y - 0.15, y - 0.12, door + 0.13, door + 0.17, 'b')
                for k in range(7):                                                                                       # the rims of the lights
                    x = a + (b - a) * (k + 0.5) / 7; m.color(0.5, 0.5, 0.49, 0.6); m.tube([(x + 0.17 * math.cos(t * math.pi / 5), y - 1.02 + 0.17 * math.sin(t * math.pi / 5), CZ - 0.10) for t in range(11)], 0.018, 4, caps=False)
                m.color(0.12, 0.12, 0.12, 0.2); x = (a + b) / 2                                                          # a long mat before the doors
                m.bx(x - 3.0, x + 3.0, y - 2.0, y - 0.75, FLOOR, FLOOR + 0.018, 'd')
                for k in range(40): t = x - 2.95 + k * 0.15; m.color(0.055, 0.055, 0.055, 0.1); m.bx(t, t + 0.05, y - 1.97, y - 0.78, FLOOR + 0.018, FLOOR + 0.030, 'dfb')
    # the glazed door on the right of the last pillars, the service door and the drainpipe on the left
    a, b = PAIRS[3] + 1.6, 82.5
    GLASS(1.2); m.face((a, LY + 0.6, FLOOR), (b, LY + 0.6, FLOOR), (b, LY + 0.6, CZ), (a, LY + 0.6, CZ))
    STONE(0.97); m.bx(82.5, 83.2, LY + 0.3, 0, FLOOR, CZ + 0.1, 'td'); m.face((LX1, LY + 0.62, CZ), (83.2, LY + 0.62, CZ), (83.2, 0, CZ), (LX1, 0, CZ))
    STEEL(); m.bx(a, b, LY + 0.45, LY + 0.58, 6.1, 6.35, 'b')
    if DET:
        for k in range(5): x = a + (b - a) * k / 4; m.bx(x - 0.05, x + 0.05, LY + 0.48, LY + 0.58, FLOOR, 6.1, 'btd')
        m.color(0.045, 0.05, 0.055, 0.4); m.bx(11.0, 12.3, LY - 0.06, LY, FLOOR, FLOOR + 2.5, 'fbd'); m.pic('door', (11.0, LY - 0.06, FLOOR), (12.3, LY - 0.06, FLOOR), (12.3, LY - 0.06, FLOOR + 2.5), (11.0, LY - 0.06, FLOOR + 2.5), layer=5)
        m.color(0.08, 0.08, 0.08, 0.3); m.bar((13.6, LY - 0.12, FLOOR), (13.6, LY - 0.12, 7.0), 0.07); m.bar((13.6, LY - 0.12, 7.0), (12.2, CANY + 3.4, CZ - 0.05), 0.07)

    # ------------------------------------------------------------ the canopy
    m.mat(FINE_GRAIN, 0.22, 0.222, 0.212)                                                      # the underside
    if DET:
        for k in range(22):
            for j in range(3): a, b = CAN0 + (CAN1 - CAN0) * k / 22, CAN0 + (CAN1 - CAN0) * (k + 1) / 22; c, d = CANY + (LY - CANY) * j / 3, CANY + (LY - CANY) * (j + 1) / 3; m.pic('soffit', (b, c, CZ), (a, c, CZ), (a, d, CZ), (b, d, CZ), layer=5)
    else: m.face((CAN1, CANY, CZ), (CAN0, CANY, CZ), (CAN0, LY, CZ), (CAN1, LY, CZ))
    FASCIA()
    n = 24 if DET else 1                                                                      # sheets, each a little different
    for k in range(n):
        x0, x1 = CAN0 + (CAN1 - CAN0) * k / n, CAN0 + (CAN1 - CAN0) * (k + 1) / n; q = 1 + (R.uniform(-0.07, 0.06) if DET else 0)
        if DET:
            m.pic('fascia', (x0, CANY, CZ), (x1, CANY, CZ), (x1, CANY, CZ + 0.42), (x0, CANY, CZ + 0.42), 0, 1, 0, 0.58, layer=5); m.pic('fascia', (x0, CANY - 0.07, CZ + 0.42), (x1, CANY - 0.07, CZ + 0.42), (x1, CANY - 0.07, CZ + 0.72), (x0, CANY - 0.07, CZ + 0.72), 0, 1, 0.58, 1, layer=5); continue
        m.mat(FINE_GRAIN, 0.270 * q, 0.098 * q, 0.060 * q)
        m.face((x0, CANY, CZ), (x1, CANY, CZ), (x1, CANY, CZ + 0.42), (x0, CANY, CZ + 0.42))
        m.face((x0, CANY - 0.07, CZ + 0.42), (x1, CANY - 0.07, CZ + 0.42), (x1, CANY - 0.07, CZ + 0.72), (x0, CANY - 0.07, CZ + 0.72))
    FASCIA()
    m.face((CAN1, CANY, CZ + 0.42), (CAN0, CANY, CZ + 0.42), (CAN0, CANY - 0.07, CZ + 0.42), (CAN1, CANY - 0.07, CZ + 0.42))
    m.face((CAN0, LY, CZ), (CAN0, CANY - 0.07, CZ), (CAN0, CANY - 0.07, CZ + 0.72), (CAN0, LY, CZ + 0.72))
    m.face((CAN1, CANY - 0.07, CZ), (CAN1, LY + 0.6, CZ), (CAN1, LY + 0.6, CZ + 0.72), (CAN1, CANY - 0.07, CZ + 0.72))
    m.mat(LEAD, 2.4, 2.6, 2.3); m.face((CAN0, CANY - 0.07, CZ + 0.72), (CAN1, CANY - 0.07, CZ + 0.72), (CAN1, LY, CZ + 0.8), (CAN0, LY, CZ + 0.8))
    m.color(0.24, 0.29, 0.26, 0.5); m.bx(12.6, LX1 + 1.0, CANY + 0.45, CANY + 0.60, CZ + 0.70, CZ + 1.12, 'd')         # the glass gutter behind the edge
    if DET:
        m.mat(FINE_GRAIN, 0.085, 0.086, 0.082)                                                 # the beams under it
        x = CAN0 + 1.7
        while x < CAN1: m.bx(x - 0.13, x + 0.13, CANY + 1.5, LY - 0.4, CZ - 0.28, CZ, 't'); x += 3.37
        m.bx(CAN0 + 0.6, CAN1 - 0.6, CANY + 1.3, CANY + 1.5, CZ - 0.24, CZ, 't')
        fin = m.fine(); fin.__enter__(); m.color(0.45, 0.46, 0.46, 0.4)                       # the ladder to the upper roof
        for x in (23.4, 23.95): m.bar((x, LY - 0.35, CZ + 0.8), (x, LY - 0.35, LEDGE + 0.9), 0.025)
        for k in range(10): m.bar((23.4, LY - 0.35, CZ + 1.05 + k * 0.3), (23.95, LY - 0.35, CZ + 1.05 + k * 0.3), 0.018)
        for x in (16, 47, 70):                                                                # small floodlights on the edge
            m.color(0.5, 0.51, 0.5, 0.3); m.bx(x - 0.2, x + 0.2, CANY + 0.1, CANY + 0.4, CZ + 0.95, CZ + 1.2)
            m.bar((x, CANY + 0.25, CZ + 0.72), (x, CANY + 0.25, CZ + 0.95), 0.03)
        for k in range(23):                                                                    # brackets, seams and bolts along the edge
            x = CAN0 + (CAN1 - CAN0) * (k + 0.5) / 23; m.color(0.30, 0.36, 0.33, 0.5); m.bx(x - 0.02, x + 0.02, CANY + 0.40, CANY + 0.45, CZ + 0.72, CZ + 1.16, 'bd')
            m.color(0.18, 0.066, 0.042, 0.2); m.bx(x - 0.006, x + 0.006, CANY - 0.082, CANY - 0.07, CZ + 0.42, CZ + 0.72, 'b')
            m.color(0.10, 0.05, 0.035, 0.5)
            for e in (-1.2, -0.4, 0.4, 1.2): m.bx(x + e - 0.012, x + e + 0.012, CANY - 0.010, CANY, CZ + 0.06, CZ + 0.084, 'b')
        m.color(0.40, 0.47, 0.42, 0.6); m.bx(12.6, LX1 + 1.0, CANY + 0.44, CANY + 0.61, CZ + 1.12, CZ + 1.15, 'd')
        m.color(0.07, 0.07, 0.07, 0.3)                                                         # the drip groove and the cable under the slab
        m.bx(CAN0 + 0.1, CAN1 - 0.1, CANY + 0.12, CANY + 0.15, CZ - 0.004, CZ, 't'); m.bar((CAN0 + 0.7, CANY + 1.25, CZ - 0.05), (CAN1 - 0.7, CANY + 1.25, CZ - 0.05), 0.014)
        for x in (10.0, 36.3, 56.5, 81.0):                                                     # cameras under the edge
            m.color(0.55, 0.56, 0.55, 0.4); m.bar((x, CANY + 0.8, CZ), (x, CANY + 0.8, CZ - 0.16), 0.022); m.bx(x - 0.055, x + 0.055, CANY + 0.62, CANY + 0.92, CZ - 0.27, CZ - 0.16); m.color(0.01, 0.01, 0.012, 0.9); m.bx(x - 0.04, x + 0.04, CANY + 0.605, CANY + 0.62, CZ - 0.255, CZ - 0.175, 'b')
        for x in (20.0, 34.0, 52.0, 66.0):                                                     # aerials and a rod on the roofs
            m.color(0.35, 0.36, 0.36, 0.6); m.bar((x, 3, TOP), (x, 3, TOP + 2.4), 0.02)
            for k in range(4): m.bar((x - 0.5 + k * 0.05, 3, TOP + 1.5 + k * 0.22), (x + 0.5 - k * 0.05, 3, TOP + 1.5 + k * 0.22), 0.010)
        m.color(0.075, 0.073, 0.068, 0.1)                                                      # the ledge's joints
        for k in range(50): x = WX0 + 2 * k; m.bx(x, x + 0.012, LY - 0.268, LY - 0.26, LEDGE - 0.1, LEDGE + 0.1, 'btd')
        fin.__exit__(None, None, None)

    # ------------------------------------------------------------ the winged wheel, in relief
    def rel(pts, y0, y1, k):
        """a flat shape standing out of the wall, outline counterclockwise seen from the canal"""
        P = [(CX + x, z) for x, z in pts]; STONE(k); c = (sum(p[0] for p in P) / len(P), sum(p[1] for p in P) / len(P))
        for i in range(len(P)):
            a, b = P[i], P[(i + 1) % len(P)]
            m.tri((c[0], y1, c[1]), (a[0], y1, a[1]), (b[0], y1, b[1]))
            STONE(k * 0.86); m.face((a[0], y1, a[1]), (a[0], y0, a[1]), (b[0], y0, b[1]), (b[0], y1, b[1])); STONE(k)
    ez = 13.55
    for side in (-1, 1):
        # three rows of feathers, each shorter and lower than the one above, every row standing out a little less
        for r, (z0, z1, x1, y1) in enumerate(((0.35, 0.88, 4.35, -0.26), (-0.15, 0.31, 3.15, -0.21), (-0.60, -0.19, 2.15, -0.16))):
            q = [(0.7, ez + z0), (x1 - 1.0, ez + z0 + 0.12), (x1, ez + z1 - 0.06), (x1 - 0.15, ez + z1), (0.7, ez + z1 - 0.10)]
            if side < 0: q = [(-x, z) for x, z in reversed(q)]
            rel(q, 0.0, y1, 0.60 - 0.02 * r)
    N = 24 if DET else 10
    ring = lambda r: [(r * math.cos(2 * math.pi * k / N), ez + 0.05 + r * math.sin(2 * math.pi * k / N)) for k in range(N)]
    rel(ring(0.98), 0.0, -0.34, 0.56); rel(ring(0.74), -0.34, -0.37, 0.80)
    if DET:
        rel(ring(0.2), -0.37, -0.46, 0.52)
        for k in range(8):                                                                    # the spokes
            a = math.pi * k / 4 + 0.2; c, s = math.cos(a), math.sin(a); w = 0.045
            rel([(0.2 * c + w * s, ez + 0.05 + 0.2 * s - w * c), (0.74 * c + w * s, ez + 0.05 + 0.74 * s - w * c), (0.74 * c - w * s, ez + 0.05 + 0.74 * s + w * c), (0.2 * c - w * s, ez + 0.05 + 0.2 * s + w * c)], -0.37, -0.42, 0.54)

    # ------------------------------------------------------------ the steps
    foot = SY - TREAD * STEPS
    if DET:
        nx = 23; sw = (SX1 - SX0) / nx
        for k in range(STEPS):
            y0 = SY - TREAD * (STEPS - 1 - k); z1 = G + RISE * (k + 1); o = [R.random() < 0.5 for _ in range(nx)]
            for q in range(nx):
                a, b = SX0 + q * sw, SX0 + (q + 1) * sw; u0, u1 = (0, 1) if o[q] else (1, 0)
                m.pic('step', (a, y0, z1 - RISE), (b, y0, z1 - RISE), (b, y0, z1), (a, y0, z1), u0, u1, 0.0, 0.33)
                if k < STEPS - 1: m.pic('step', (a, y0, z1), (b, y0, z1), (b, y0 + TREAD, z1), (a, y0 + TREAD, z1), u0, u1, 0.35, 1.0)
        with m.fine():                                                                         # the nosings: each tread stands out over its riser, two grooves against slipping
            for k in range(STEPS):
                y0 = SY - TREAD * (STEPS - 1 - k); z1 = G + RISE * (k + 1); m.mat(ISTRIAN_WORN, 0.56, 0.55, 0.51)
                for q in range(nx): a, b = SX0 + q * sw, SX0 + (q + 1) * sw; m.bx(a, b, y0 - 0.022, y0, z1 - 0.045, z1 + 0.002, 'b')
                m.color(0.10, 0.10, 0.095, 0.05)
                for e in (0.035, 0.065):
                    for q in range(nx): a, b = SX0 + q * sw, SX0 + (q + 1) * sw; m.face((a + 0.02, y0 + e, z1 + 0.004), (b - 0.02, y0 + e, z1 + 0.004), (b - 0.02, y0 + e + 0.010, z1 + 0.004), (a + 0.02, y0 + e + 0.010, z1 + 0.004))
    else:
        m.mat(ISTRIAN_WORN, 0.38, 0.373, 0.35); m.face((SX0, foot, G), (SX1, foot, G), (SX1, SY, FLOOR), (SX0, SY, FLOOR))
    m.mat(ISTRIAN_WORN, 0.80, 0.79, 0.75)
    for x, q in ((SX0, 1), (SX1, -1)): m.face(*[(x, foot + TREAD, G), (x, SY, G), (x, SY, FLOOR)][::q])
    if DET:         # the handrails by the middle bay
        m.color(0.72, 0.73, 0.73, 0.7)
        for x in (30.0, 62.8):
            for dx in (0.0, 0.9):
                A = (x + dx, foot + 0.2, G); B = (x + dx, SY + 0.35, FLOOR)
                m.tube([A, (A[0], A[1], A[2] + 0.95), (B[0], B[1], B[2] + 0.95), B], 0.028, 6, caps=False)
                c = (x + dx, (foot + SY) / 2, (G + FLOOR) / 2); m.bar(c, (c[0], c[1], c[2] + 0.95), 0.024)
                with m.fine():
                    m.color(0.45, 0.46, 0.46, 0.7)
                    for t in (A, B, c): m.turned(t[0], t[1], [(0.075, t[2]), (0.075, t[2] + 0.012), (0.04, t[2] + 0.03)], 8)
                    m.tube([(A[0], A[1], A[2] + 0.55), (B[0], B[1], B[2] + 0.55)], 0.014, 5, caps=False)

    # ------------------------------------------------------------ left: the ramp behind its wall; right: the terrace
    rx0, rx1, ry = WX0 + 1.5, SX0, -9.6
    zt = lambda x: G + 0.35 + (FLOOR + 0.15 - G - 0.35) * (x - rx0) / (rx1 - rx0)
    nr = 10 if DET else 1
    for k in range(nr):
        a, b = rx0 + (rx1 - rx0) * k / nr, rx0 + (rx1 - rx0) * (k + 1) / nr; q = 1 + (R.uniform(-0.05, 0.04) if DET else 0)
        if DET:
            for c in range(3):
                z0, z1 = G + c * 0.75, G + (c + 1) * 0.75; ta, tb = min(z1, zt(a)), min(z1, zt(b))
                if tb > z0 + 0.01: ta = max(ta, z0); f = R.random() < 0.5; m.pic('quay', (a, ry, z0), (b, ry, z0), (b, ry, tb), (a, ry, ta), 0 if f else 1, 1 if f else 0)
            continue
        m.mat(ISTRIAN_WORN, 0.60 * q, 0.52 * q, 0.375 * q); m.face((a, ry, G), (b, ry, G), (b, ry, zt(b)), (a, ry, zt(a)))
    STONE(0.97); m.face((rx0, ry, zt(rx0)), (rx1, ry, zt(rx1)), (rx1, ry + 0.35, zt(rx1)), (rx0, ry + 0.35, zt(rx0)))
    m.mat(ISTRIAN_WORN, 0.84, 0.83, 0.80); m.face((rx0, ry + 0.35, zt(rx0) - 0.15), (rx1, ry + 0.35, FLOOR), (rx1, LY, FLOOR), (rx0, LY, zt(rx0) - 0.15))
    STONE(0.9); m.face((rx0, LY, G), (rx0, ry, G), (rx0, ry, zt(rx0)), (rx0, LY, zt(rx0)))
    m.color(0.15, 0.235, 0.205, 0.85); m.face((rx0 + 0.3, ry + 0.17, zt(rx0 + 0.3)), (rx1, ry + 0.17, zt(rx1)), (rx1, ry + 0.17, zt(rx1) + 0.95), (rx0 + 0.3, ry + 0.17, zt(rx0 + 0.3) + 0.95))
    if DET:
        with m.fine():                                                                         # the glass stands in steel shoes
            for k in range(20):
                x = rx0 + 0.6 + k * 1.47
                if x < rx1: m.color(0.42, 0.43, 0.43, 0.7); m.bx(x - 0.05, x + 0.05, ry + 0.12, ry + 0.22, zt(x), zt(x) + 0.14, 'd'); m.color(0.10, 0.14, 0.13, 0.6); m.bx(x + 0.72, x + 0.732, ry + 0.155, ry + 0.185, zt(x + 0.72), zt(x + 0.72) + 0.95, 'td')
            for k in range(5): x = 84.4 + k * 1.7; m.color(0.42, 0.43, 0.43, 0.7); m.bx(x - 0.05, x + 0.05, -8.85, -8.75, FLOOR + 0.42, FLOOR + 0.56, 'd')
        m.color(0.70, 0.71, 0.71, 0.6); m.bar((rx0 + 0.3, ry + 0.17, zt(rx0 + 0.3) + 0.98), (rx1, ry + 0.17, zt(rx1) + 0.98), 0.03)
        for x in (-6.4, -2.2): m.color(0.10, 0.10, 0.10, 0.3); m.bx(x, x + 0.6, ry - 0.05, ry, G + 0.7, G + 1.3, 'fb'); m.pic('blue', (x, ry - 0.05, G + 0.7), (x + 0.6, ry - 0.05, G + 0.7), (x + 0.6, ry - 0.05, G + 1.3), (x, ry - 0.05, G + 1.3), layer=5)
    tx0, tx1, ty = SX1, 91.8, -8.9          # beside it the alley to the Scalzi stays open: people come from there
    m.mat(ISTRIAN_WORN, 0.59, 0.50, 0.36); m.bx(tx0, tx1, ty, 0.0, G, FLOOR, 'fbtd' if DET else 'btd')
    if DET:
        for c in range(3):
            for q in range(3): a, b = tx0 + (tx1 - tx0) * q / 3, tx0 + (tx1 - tx0) * (q + 1) / 3; f = R.random() < 0.5; m.pic('quay', (a, ty, G + c * 0.7467), (b, ty, G + c * 0.7467), (b, ty, G + (c + 1) * 0.7467), (a, ty, G + (c + 1) * 0.7467), 0 if f else 1, 1 if f else 0)
    STONE(1.0); m.bx(tx0 - 0.08, tx1 + 0.06, ty - 0.1, ty + 0.3, FLOOR, FLOOR + 0.42, 'd'); m.bx(tx0 - 0.08, tx0 + 0.3, ty + 0.3, LY, FLOOR, FLOOR + 0.42, 'df')
    m.mat(ISTRIAN_WORN, 0.40, 0.392, 0.365); m.face((tx0, ty, FLOOR), (tx1, ty, FLOOR), (tx1, 0.35, FLOOR), (tx0, 0.35, FLOOR))
    m.color(0.15, 0.235, 0.205, 0.85); m.face((tx0 + 0.1, ty + 0.1, FLOOR + 0.42), (tx1, ty + 0.1, FLOOR + 0.42), (tx1, ty + 0.1, FLOOR + 1.1), (tx0 + 0.1, ty + 0.1, FLOOR + 1.1))
    # the sloping shelter on the terrace: a white frame with a long roof falling towards the left
    WHITE(); a, b = 86.0, 91.0
    for y in (-7.9, -5.2):
        m.face((a, y - 0.1, 6.35), (b, y - 0.1, 7.85), (b, y - 0.1, 8.1), (a, y - 0.1, 6.6))
        if DET:
            for x, z in ((a + 0.6, 6.5), (a + 2.6, 7.1), (b - 0.6, 7.65)): m.bx(x - 0.09, x + 0.09, y - 0.09, y + 0.09, FLOOR, z, 'td')
            m.bar((b - 2.4, y, FLOOR + 0.1), (b - 0.6, y, FLOOR + 1.4), 0.05)
    m.face((a - 0.25, -8.3, 6.52), (b + 0.25, -8.3, 8.10), (b + 0.25, -4.8, 8.10), (a - 0.25, -4.8, 6.52))
    m.face((b + 0.25, -8.3, 7.97), (a - 0.25, -8.3, 6.39), (a - 0.25, -4.8, 6.39), (b + 0.25, -4.8, 7.97))
    m.face((a - 0.25, -8.3, 6.39), (b + 0.25, -8.3, 7.97), (b + 0.25, -8.3, 8.10), (a - 0.25, -8.3, 6.52))
    m.tag = 's'
    # the round clock on its green post (11:56, as in the video)
    x, y, zc = 84.9, -10.2, 8.5
    GREEN(); m.tube([(x, y, G), (x, y, zc - 0.7)], 0.085, 8, caps=False)
    nc = 24 if DET else 10; C = lambda r, yy: [(x + r * math.cos(2 * math.pi * k / nc), yy, zc + r * math.sin(2 * math.pi * k / nc)) for k in range(nc)]
    A, B = C(0.78, y - 0.14), C(0.78, y + 0.14)
    for k in range(nc): m.face(A[k], B[k], B[(k + 1) % nc], A[(k + 1) % nc])
    m.face(*B[::-1]); m.face(*A)
    if DET:
        for yy, f in ((y - 0.165, 1), (y + 0.165, -1)): e = 0.68 * f; m.pic('clock', (x - e, yy, zc - 0.68), (x + e, yy, zc - 0.68), (x + e, yy, zc + 0.68), (x - e, yy, zc + 0.68), 0.04, 0.96, 0.04, 0.96, layer=5)
    else: m.color(0.62, 0.63, 0.61, 0.3); m.face(*C(0.68, y - 0.165)); m.face(*C(0.68, y + 0.165)[::-1])
    if DET:
        m.color(0.05, 0.05, 0.06, 0.2)
        for f in (-1, 1):
            yy = y + f * 0.185
            for t, l, w in ((math.radians(358), 0.36, 0.032), (math.radians(336), 0.54, 0.024)):
                s, c = math.sin(t) * -f, math.cos(t)
                m.face(*[(x + r * s + e * c, yy + f * 0.015, zc + r * c - e * s) for r, e in ((-0.08, -w), (-0.08, w), (l, w * 0.6), (l, -w * 0.6))])

    m.tag = 'g'
    # ------------------------------------------------------------ the square: red porphyry, white lines
    # one thin sheet over the map's own ground; the lines are cut out of it, not laid on top, so nothing can flicker
    qx0, qx1, qy0, qy1 = 8.4, 82.0, -47.2, foot
    Zs = G + 0.03
    xs, ys = {qx0, qx1}, {qy0, qy1}; L = []
    def line(x0, x1, y0, y1): L.append((max(qx0, x0), min(qx1, x1), max(qy0, y0), min(qy1, y1))); xs.update(L[-1][:2]); ys.update(L[-1][2:])
    W = 0.34
    for x in (22.4, 41.0, 59.0, 77.0): line(x - 1.45, x - 1.45 + W, qy0, qy1); line(x + 1.1, x + 1.1 + W, qy0, qy1)   # two lines past each lamp
    line(qx0, qx1, qy0, qy0 + 0.45); line(qx0, qx0 + 0.45, qy0, qy1); line(qx1 - 0.45, qx1, qy0, qy1)
    if DET:
        for i, x in enumerate((9.4, 24.4, 43.0, 61.0)):                                        # the broken frames between them
            x1 = (20.4, 39.0, 57.0, 75.0)[i]; c = (x + x1) / 2; f = i % 2
            for k, y in enumerate((-43.6, -39.4, -35.2, -31.0, -26.8, -22.6, -18.4)):
                a, b = (x, c + 2.4) if (k + f) % 2 else (c - 2.4, x1)
                line(a, b, y, y + W); e = a if (k + f) % 2 == 0 else b - W
                if k < 6: line(e, e + W, y, y + 2.5)
    xs, ys = sorted(xs), sorted(ys)
    lit = lambda x, y: any(a <= x <= b and c <= y <= d for a, b, c, d in L)
    grid = [[lit((xs[i] + xs[i + 1]) / 2, (ys[j] + ys[j + 1]) / 2) for i in range(len(xs) - 1)] for j in range(len(ys) - 1)]
    done = [[False] * len(r) for r in grid]
    for j in range(len(grid)):                          # greedy rectangles: as few triangles as the pattern allows
        for i in range(len(grid[0])):
            if done[j][i]: continue
            v = grid[j][i]; e = i
            while e + 1 < len(grid[0]) and grid[j][e + 1] == v and not done[j][e + 1]: e += 1
            t = j
            while t + 1 < len(grid) and all(grid[t + 1][k] == v and not done[t + 1][k] for k in range(i, e + 1)): t += 1
            for a in range(j, t + 1):
                for b in range(i, e + 1): done[a][b] = True
            if v: m.mat(FINE_GRAIN, 0.36, 0.34, 0.30)
            elif DET:                                                                           # the red: setts off the sheet, 3.1 m at a time, over the relief of layer 24
                x0, x1, y0, y1 = xs[i], xs[e + 1], ys[j], ys[t + 1]; q = 3.1; a = math.floor(x0 / q)
                while a * q < x1 - 1e-6:
                    b = math.floor(y0 / q)
                    while b * q < y1 - 1e-6:
                        u0, u1, v0, v1 = max(x0, a * q), min(x1, a * q + q), max(y0, b * q), min(y1, b * q + q)
                        if u1 - u0 > 1e-4 and v1 - v0 > 1e-4: m.pic('setts', (u0, v0, Zs), (u1, v0, Zs), (u1, v1, Zs), (u0, v1, Zs), (u0 - a * q) / q, (u1 - a * q) / q, (v0 - b * q) / q, (v1 - b * q) / q, layer=5)
                        b += 1
                    a += 1
                continue
            else: m.mat(FINE_GRAIN, 0.135, 0.083, 0.079)
            m.face((xs[i], ys[j], Zs), (xs[e + 1], ys[j], Zs), (xs[e + 1], ys[t + 1], Zs), (xs[i], ys[t + 1], Zs))
    # grey stone on the right (the map has a lawn there; in the video it is paved), the pale kerb along the water
    m.mat(MASEGNI, 1.3, 1.28, 1.22); m.face((qx1, -46.0, Zs), (89.6, -44.0, Zs), (91.8, ty, Zs), (qx1, ty, Zs)); m.face((qx1, ty, Zs), (SX1, ty, Zs), (SX1, foot, Zs), (qx1, foot, Zs)) if foot > ty else None
    m.tag = 'q'
    # the stone steps down to the water, following the quay
    def quay(x0, y0, x1, y1):
        dx, dy = x1 - x0, y1 - y0; l = math.hypot(dx, dy); nx, ny = dy / l, -dx / l                    # out over the water
        P = lambda e, d, z: ((x0, x1)[e] + nx * d, (y0, y1)[e] + ny * d, z)
        m.mat(FINE_GRAIN, 0.35, 0.295, 0.215)
        m.face(P(0, 0.10, Zs), P(1, 0.10, Zs), (x1, qy0, Zs), (x0, qy0, Zs))
        if DET:
            n = max(1, round(l / 3.6)); prof = ((0.10, Zs), (0.10, 0.80), (0.48, 0.80), (0.48, 0.48), (0.86, 0.48), (0.86, 0.22)); T = lambda t, d, z: (x0 + dx * t + nx * d, y0 + dy * t + ny * d, z)
            for i in range(5):
                (d0, z0), (d1, z1) = prof[i], prof[i + 1]; o = R.random()
                for k in range(n):
                    f = R.random() < 0.5; a, b = k / n, (k + 1) / n; hi = 0.62 if i % 2 else 1.0
                    m.pic('quay', T(a, d1, z1), T(b, d1, z1), T(b, d0, z0), T(a, d0, z0), 0 if f else 1, 1 if f else 0, 0.0 if i % 2 == 0 else 0.35, hi if i % 2 == 0 else 1.0)
            with m.fine():                                                                   # rings for the boats, weed hanging from the last step
                for k in range(max(1, int(l / 7))):
                    t = (k + 0.5) / max(1, int(l / 7)); c = T(t, 0.88, 0.33); m.color(0.05, 0.045, 0.04, 0.5); m.tube([(c[0] + 0.075 * math.cos(q * math.pi / 5), c[1] - 0.02, c[2] + 0.075 * math.sin(q * math.pi / 5)) for q in range(11)], 0.013, 4, caps=False); m.bx(c[0] - 0.03, c[0] + 0.03, c[1] - 0.03, c[1] + 0.03, c[2] + 0.05, c[2] + 0.11)
                for k in range(int(l * 9)):
                    t = R.random(); c = T(t, 0.875, 0.22); w = R.uniform(0.008, 0.022); e = R.uniform(0.03, 0.16); m.color(0.018 + R.uniform(0, 0.008), 0.028 + R.uniform(0, 0.012), 0.010, 0.2); m.tri((c[0] - w, c[1], c[2]), (c[0] + w * 0.3, c[1] - 0.012, c[2] - e), (c[0] + w, c[1], c[2]))
        prof = () if DET else ((0.10, Zs), (0.10, 0.80), (0.48, 0.80), (0.48, 0.48), (0.86, 0.48), (0.86, 0.22))
        for i in range(0 if DET else 5):
            k = 0.80 if i % 2 == 0 else 1.0; m.mat(FINE_GRAIN, 0.35 * k, 0.295 * k, 0.215 * k); (d0, z0), (d1, z1) = prof[i], prof[i + 1]
            m.face(P(0, d1, z1), P(1, d1, z1), P(1, d0, z0), P(0, d0, z0))
        m.color(0.022, 0.025, 0.018, 0.35); m.face(P(0, 0.86, -0.9), P(1, 0.86, -0.9), P(1, 0.86, 0.22), P(0, 0.86, 0.22))   # weed at the waterline
        m.mat(FINE_GRAIN, 0.28, 0.236, 0.172)
        for e, q in ((0, 1), (1, -1)): m.face(*[P(e, 0, -0.9), P(e, 0.86, -0.9), P(e, 0.86, 0.48), P(e, 0.48, 0.8), P(e, 0.1, Zs), P(e, 0, Zs)][::q])
    for q in ((8.4, -49.1, 12.8, -49.1), (15.4, -49.0, 24.9, -48.9), (37.2, -48.7, 48.7, -48.75), (51.4, -48.7, 64.0, -48.55), (64.0, -48.55, 80.0, -48.25)): quay(*q)

    # ------------------------------------------------------------ what stands in the square
    def lamp(x, y, h=5.6):
        """the three-armed lamp of the square: fluted base, thin column, scrolls, three pink lanterns"""
        n = 14 if DET else 5; GREEN()
        if DET: m.turned(x, y, [(0.46, G), (0.46, G + 0.16), (0.36, G + 0.22), (0.31, G + 0.62), (0.36, G + 0.70), (0.20, G + 0.86), (0.155, G + 1.5), (0.19, G + 1.56), (0.12, G + 1.68), (0.085, G + h - 1.75), (0.14, G + h - 1.68), (0.07, G + h - 1.55), (0.06, G + h - 0.62)], n)
        else: m.turned(x, y, [(0.42, G), (0.30, G + 0.7), (0.12, G + 1.4), (0.07, G + h - 0.6)], n)
        if DET:
            with m.fine():                                                                     # flutes on the base and the shaft, collars, the little door
                GREEN()
                for i in range(16):
                    t = 2 * math.pi * i / 16; c, q = math.cos(t), math.sin(t); m.bar((x + 0.33 * c, y + 0.33 * q, G + 0.24), (x + 0.30 * c, y + 0.30 * q, G + 0.62), 0.018)
                    if i % 2 == 0: m.bar((x + 0.135 * c, y + 0.135 * q, G + 1.68), (x + 0.092 * c, y + 0.092 * q, G + h - 1.8), 0.012)
                for q, z in ((0.40, 0.16), (0.37, 0.70), (0.21, 0.90), (0.20, 1.52), (0.115, 2.6), (0.15, h - 1.70)): m.tube([(x + q * math.cos(i * math.pi / 8), y + q * math.sin(i * math.pi / 8), G + z) for i in range(17)], 0.020, 5, caps=False)
                m.color(0.012, 0.055, 0.043, 0.3); m.bx(x - 0.07, x + 0.07, y - 0.345, y - 0.30, G + 0.30, G + 0.56, 'b')
                for i in range(8): t = 2 * math.pi * (i + 0.5) / 8; m.color(0.05, 0.05, 0.05, 0.6); m.turned(x + 0.41 * math.cos(t), y + 0.41 * math.sin(t), [(0.022, G + 0.16), (0.022, G + 0.185), (0.010, G + 0.20)], 6)
                for i in range(6): t = 2 * math.pi * i / 6; c, q = math.cos(t), math.sin(t); GREEN(); m.tri((x + 0.09 * c - 0.05 * q, y + 0.09 * q + 0.05 * c, G + h - 1.98), (x + 0.09 * c + 0.05 * q, y + 0.09 * q - 0.05 * c, G + h - 1.98), (x + 0.24 * c, y + 0.24 * q, G + h - 1.76))   # leaves
        heads = [(0, h - 0.62)]
        for s in (-1, 1):
            z0 = G + h - 1.72; heads.append((s * 1.12, h - 1.32))
            if DET:
                m.tube(curve([(x, y, z0 + 0.10), (x + s * 0.35, y, z0 - 0.12), (x + s * 0.78, y, z0 - 0.14), (x + s * 1.07, y, z0 + 0.06), (x + s * 1.12, y, z0 + 0.40)], 3), 0.038, 7, caps=False)
                with m.fine(): GREEN(); m.tube(curve([(x, y, z0 + 0.72), (x + s * 0.24, y, z0 + 0.56), (x + s * 0.42, y, z0 + 0.22), (x + s * 0.60, y, z0 + 0.10), (x + s * 0.73, y, z0 + 0.20), (x + s * 0.68, y, z0 + 0.35), (x + s * 0.56, y, z0 + 0.30), (x + s * 0.58, y, z0 + 0.21)], 4), 0.020, 6, caps=False)
            else: m.bx(min(x, x + s * 1.12), max(x, x + s * 1.12), y - 0.03, y + 0.03, z0, z0 + 0.10)
        for dx, z in heads:
            c = x + dx; z += G; k = 6 if DET else 4
            r = lambda q, zz: [(c + q * math.cos(2 * math.pi * i / k + 0.5), y + q * math.sin(2 * math.pi * i / k + 0.5), zz) for i in range(k)]
            a, b, d, e = r(0.13, z + 0.06), r(0.235, z + 0.60), r(0.28, z + 0.62), r(0.07, z + 0.84)
            m.color(0.58, 0.33, 0.31, 0.55)                                                    # the pink glass
            for i in range(k): m.face(a[i], a[(i + 1) % k], b[(i + 1) % k], b[i])
            GREEN()
            for i in range(k): m.face(d[i], d[(i + 1) % k], e[(i + 1) % k], e[i])
            m.face(*d[::-1]); m.turned(c, y, [(0.07, z - 0.04), (0.13, z + 0.06)], k)
            if DET:
                m.turned(c, y, [(0.035, z + 0.84), (0.05, z + 0.92), (0.008, z + 1.04)], 5)
                with m.fine():
                    GREEN()
                    for i in range(k): m.bar(a[i], b[i], 0.012); m.bar(b[i], b[(i + 1) % k], 0.014); m.bar(a[i], a[(i + 1) % k], 0.010); m.bar(d[i], e[i], 0.008); m.bx(d[i][0] - 0.018, d[i][0] + 0.018, d[i][1] - 0.018, d[i][1] + 0.018, d[i][2], d[i][2] + 0.05)
            m.color(*BULB); m.turned(c, y, [(0.135, z + 0.555), (0.2, z + 0.595)], k)          # lit from within at night
    for x, y in LAMPS: lamp(x, y)
    BINS = ((21.2, -41.0), (23.6, -41.0), (39.9, -40.6), (57.4, -40.6), (78.4, -40.6), (21.3, -19.5), (23.5, -19.5))
    if not DET:
        for x, y in BINS: m.color(0.022, 0.024, 0.027, 0.2); m.turned(x, y, [(0.27, G), (0.34, G + 0.97)], 6)
        for x, y in ((43.4, -38.9), (75.0, -36.5)): m.color(0.012, 0.012, 0.014, 0.3); m.bx(x - 0.42, x + 0.42, y - 0.28, y + 0.28, G, G + 1.35, 'td'); m.color(0.65, 0.09, 0.02, 0.3); m.bx(x - 0.42, x + 0.42, y - 0.28, y + 0.28, G + 1.35, G + 1.72, 'd')
        m.color(0.72, 0.73, 0.73, 0.7)
        for x in (30.0, 30.9, 62.8, 63.7): m.bar((x, foot + 0.2, G + 0.95), (x, SY + 0.35, FLOOR + 0.95), 0.03); m.bar((x, foot + 0.2, G), (x, foot + 0.2, G + 0.95), 0.03); m.bar((x, SY + 0.35, FLOOR), (x, SY + 0.35, FLOOR + 0.95), 0.03)
    if DET:
        for x, y in BINS:       # litter bins
            m.color(0.028, 0.030, 0.034, 0.25); m.turned(x, y, [(0.26, G + 0.04), (0.295, G + 0.88), (0.34, G + 0.90), (0.34, G + 0.97), (0.22, G + 0.98)], 10)
            with m.fine():
                for i in range(26): t = 2 * math.pi * i / 26; c, q = math.cos(t), math.sin(t); m.color(0.045, 0.048, 0.052, 0.35); m.bar((x + 0.285 * c, y + 0.285 * q, G + 0.05), (x + 0.322 * c, y + 0.322 * q, G + 0.89), 0.015)
                m.color(0.10, 0.10, 0.105, 0.5); m.tube([(x + 0.345 * math.cos(i * math.pi / 10), y + 0.345 * math.sin(i * math.pi / 10), G + 0.935) for i in range(21)], 0.022, 6, caps=False)
                m.color(0.006, 0.006, 0.007, 0.1); m.turned(x, y, [(0.215, G + 0.975), (0.215, G + 0.986)], 14); m.color(0.30, 0.30, 0.30, 0.6); m.bx(x + 0.33, x + 0.45, y - 0.06, y + 0.06, G + 0.70, G + 0.92)
        with m.fine():                                                                         # drains, covers and the cut edges of the white lines
            for x, y in ((14.0, -45.9), (30.0, -45.9), (46.0, -45.9), (66.0, -45.9), (18.0, -15.6), (44.0, -15.6), (70.0, -15.6)):
                m.color(0.030, 0.030, 0.031, 0.4); m.bx(x - 0.4, x + 0.4, y - 0.2, y + 0.2, Zs, Zs + 0.016, 'd'); m.color(0.004, 0.004, 0.004, 0.0)
                for k in range(12): m.bx(x - 0.36 + k * 0.061, x - 0.335 + k * 0.061, y - 0.16, y + 0.16, Zs + 0.016, Zs + 0.030, 'dfblr')
            for x, y in ((35.0, -29.0), (52.6, -33.0), (67.4, -25.0)):
                m.color(0.055, 0.053, 0.050, 0.45); m.turned(x, y, [(0.36, Zs), (0.36, Zs + 0.015)], 20); m.color(0.030, 0.029, 0.028, 0.4)
                for k in range(-4, 5): e = math.sqrt(max(0, 0.32 ** 2 - (k * 0.075) ** 2)); m.bx(x + k * 0.075 - 0.012, x + k * 0.075 + 0.012, y - e, y + e, Zs + 0.015, Zs + 0.028, 'd'); m.bx(x - e, x + e, y + k * 0.075 - 0.012, y + k * 0.075 + 0.012, Zs + 0.015, Zs + 0.028, 'd')
        for x, y in ((43.4, -38.9), (75.0, -36.5)):                                            # the black and orange notice stands
            m.color(0.012, 0.012, 0.014, 0.3); m.bx(x - 0.42, x + 0.42, y - 0.28, y + 0.28, G, G + 1.35, 'td')
            m.color(0.65, 0.09, 0.02, 0.3); m.bx(x - 0.42, x + 0.42, y - 0.28, y + 0.28, G + 1.35, G + 1.72, 'd')
    # Europe, Italy, Venice
    for i, x in enumerate((-12.5, -8.6, -4.7)):
        y = -12.6; WHITE(); m.tube([(x, y, G), (x, y, G + 12.5)], [0.09, 0.045], 6 if DET else 4)
        cols = (((0.006, 0.025, 0.24),), ((0.005, 0.20, 0.05), (0.75, 0.75, 0.72), (0.52, 0.015, 0.02)), ((0.50, 0.02, 0.012), (0.70, 0.28, 0.02), (0.50, 0.02, 0.012)))[i]
        # no wind: the cloth hangs in folds along the pole
        nz = 5 if DET else 1; F = lambda u, t: (x + 0.05 + u * (0.55 + 0.35 * t), y + 0.10 * math.sin(u * 7 + t * 2.2), G + 12.3 - t * 2.5 - u * 0.75)
        nu = 6
        for a in range(nu):
            m.color(*cols[a * len(cols) // nu], 0.05)
            for k in range(nz): m.face(F(a / nu, (k + 1) / nz), F((a + 1) / nu, (k + 1) / nz), F((a + 1) / nu, k / nz), F(a / nu, k / nz))
    return m


def project(m, tags=('b', 'g')):
    """the faces turned to the canal wear the picture of the front, the ground that of the square"""
    for t in range(0, len(m.v), 3):
        V = m.v[t:t + 3]; n = V[0][3:6]; tag = m.tags[t // 3]; F = lambda v: None
        if V[0][8] < 0 and abs(V[0][8] + 1.6) < 0.01: continue
        if tag == 'b' and n[1] < -0.35 and all(WX0 - 0.3 <= v[0] <= WX1 + 0.3 and G - 0.6 <= v[2] <= FA.FZ1 for v in V):
            F = lambda v: FA.uv('front', min(1, max(0, (v[0] - WX0) / (WX1 - WX0))), min(1, max(0, (v[2] - G) / (FA.FZ1 - G))))
        elif tag == 'g' and n[2] > 0.9 and all(FA.QX0 - 0.1 <= v[0] <= FA.QX1 + 0.1 and FA.QY0 - 0.1 <= v[1] <= FA.QY1 + 0.1 for v in V):
            F = lambda v: FA.uv('square', (v[0] - FA.QX0) / (FA.QX1 - FA.QX0), (v[1] - FA.QY0) / (FA.QY1 - FA.QY0))
        else: continue
        for k in range(3): v = m.v[t + k]; m.v[t + k] = v[:6] + F(v) + (205.0, 1.0, 1.0, 1.0)
    return m


def far(level):
    """the station from far away: its planes and nothing else. 3: with the lamps and flags, 4: the bare shapes"""
    m = M(); foot = SY - TREAD * STEPS; q = lambda y, x0, x1, z0, z1: m.face((x0, y, z0), (x1, y, z0), (x1, y, z1), (x0, y, z1))
    st = lambda k=1.0: m.mat(FINE_GRAIN, 0.325 * k, 0.300 * k, 0.268 * k); lead = lambda: m.color(0.10, 0.105, 0.11, 0.1)
    w1 = PAIRS[0] - 3.2; st()
    q(0.0, 0.0, WX1, LEDGE, TOP + 0.16); q(0.0, LX1, WX1, G, LEDGE); q(LY, WX0, LX1, CZ + 0.72, LEDGE + 0.1); q(LY, WX0, w1, G, CZ + 0.72); q(-3.0, w1, SX1, FLOOR, CZ)
    m.face((0, 14, LEDGE), (0, 0, LEDGE), (0, 0, TOP), (0, 14, TOP)); m.face((WX1, 0, G), (WX1, 14, G), (WX1, 14, TOP), (WX1, 0, TOP)); m.face((WX0, 45, G), (WX0, LY, G), (WX0, LY, LEDGE), (WX0, 45, LEDGE)); m.face((LX1, LY, CZ), (LX1, 0, CZ), (LX1, 0, LEDGE), (LX1, LY, LEDGE)); m.face((WX1, 14, 9.6), (0, 14, 9.6), (0, 14, TOP), (WX1, 14, TOP))
    m.face((92.9, 44.7, G), (WX0, 44.8, G), (WX0, 44.8, 9.6), (92.9, 44.7, 9.6)); m.face((93, 14, G), (92.9, 44.7, G), (92.9, 44.7, 9.6), (93, 14, 9.6))
    lead(); m.face((0, 0, TOP + 0.16), (WX1, 0, TOP + 0.16), (WX1, 14, TOP + 0.16), (0, 14, TOP + 0.16)); m.face((WX0, LY, LEDGE + 0.1), (LX1, LY, LEDGE + 0.1), (LX1, 0, LEDGE + 0.1), (WX0, 0, LEDGE + 0.1)); m.face((WX0, 0, LEDGE), (0, 0, LEDGE), (0, 14, LEDGE), (WX0, 14, LEDGE)); m.face((WX0, 14, 9.6), (93, 14, 9.6), (92.9, 44.7, 9.6), (WX0, 44.8, 9.6))
    m.mat(FINE_GRAIN, 0.27, 0.098, 0.06); q(CANY, CAN0, CAN1, CZ, CZ + 0.72)
    m.mat(FINE_GRAIN, 0.155, 0.157, 0.150); m.face((CAN1, CANY, CZ), (CAN0, CANY, CZ), (CAN0, -3.0, CZ), (CAN1, -3.0, CZ)); m.color(0.24, 0.26, 0.24, 0.2); m.face((CAN0, CANY, CZ + 0.72), (CAN1, CANY, CZ + 0.72), (CAN1, LY, CZ + 0.75), (CAN0, LY, CZ + 0.75))
    m.mat(FINE_GRAIN, 0.18, 0.176, 0.16); m.face((SX0, foot, G), (SX1, foot, G), (SX1, SY, FLOOR), (SX0, SY, FLOOR)); m.mat(FINE_GRAIN, 0.23, 0.226, 0.21); m.face((SX0, SY, FLOOR), (SX1, SY, FLOOR), (SX1, -3, FLOOR), (SX0, -3, FLOOR))
    st(); m.face((WX0 + 1.5, SY, G), (SX0, SY, G), (SX0, SY, FLOOR + 1.1), (WX0 + 1.5, SY, G + 1.2)); q(-8.9, SX1, 91.8, G, FLOOR + 1.1); m.face((SX1, -8.9, FLOOR), (91.8, -8.9, FLOOR), (91.8, 0, FLOOR), (SX1, 0, FLOOR))
    m.tag = 'g'; z = G + 0.03; m.mat(FINE_GRAIN, 0.15, 0.10, 0.095); m.face((8.4, -47.2, z), (82.0, -47.2, z), (82.0, foot, z), (8.4, foot, z)); m.mat(FINE_GRAIN, 0.15, 0.148, 0.14); m.face((82, -46, z), (89.6, -44, z), (91.8, -9.7, z), (82, -9.7, z))
    m.tag = 'q'; m.mat(FINE_GRAIN, 0.31, 0.262, 0.19); m.face((8.4, -49.2, z), (80, -48.4, z), (80, -47.2, z), (8.4, -47.2, z))
    for a, b, c, d in ((8.4, -49.2, 12.8, -49.2), (15.4, -49.1, 24.9, -49.0), (37.2, -48.9, 48.7, -48.9), (51.4, -48.9, 80, -48.4)): m.mat(FINE_GRAIN, 0.29, 0.245, 0.178); m.face((a, b - 0.8, 0.22), (c, d - 0.8, 0.22), (c, d, z), (a, b, z)); m.color(0.022, 0.025, 0.018, 0.2); m.face((a, b - 0.8, -0.9), (c, d - 0.8, -0.9), (c, d - 0.8, 0.22), (a, b - 0.8, 0.22))
    m.tag = 's'
    for x, y in LAMPS:
        n = 3 if level == 3 else 2; m.color(0.018, 0.085, 0.066, 0.2)
        for k in range(n):
            t = math.pi * k / n; c, s = math.cos(t), math.sin(t); m.face((x - 0.13 * c, y - 0.13 * s, G), (x + 0.13 * c, y + 0.13 * s, G), (x + 0.07 * c, y + 0.07 * s, G + 5.0), (x - 0.07 * c, y - 0.07 * s, G + 5.0))
        if level == 3:
            m.face((x - 1.12, y, G + 3.86), (x + 1.12, y, G + 3.86), (x + 1.12, y, G + 4.0), (x - 1.12, y, G + 4.0))
            for dx, h in ((0, 4.98), (-1.12, 4.28), (1.12, 4.28)):
                a = [(x + dx + 0.21 * math.cos(k * math.pi / 2), y + 0.21 * math.sin(k * math.pi / 2)) for k in range(4)]; h += G
                for k in range(4): m.color(0.45, 0.27, 0.25, 0.3); p, t = a[k], a[(k + 1) % 4]; m.face((*p, h), (*t, h), (*t, h + 0.62), (*p, h + 0.62)); m.color(0.018, 0.085, 0.066, 0.2); m.tri((*p, h + 0.62), (*t, h + 0.62), (x + dx, y, h + 0.95))
                m.color(*BULB); m.face((x + dx - 0.12, y, h + 0.2), (x + dx + 0.12, y, h + 0.2), (x + dx + 0.12, y, h + 0.5), (x + dx - 0.12, y, h + 0.5))
    if level == 3:
        for x, c in ((-12.5, (0.006, 0.025, 0.24)), (-8.6, (0.42, 0.42, 0.38)), (-4.7, (0.55, 0.10, 0.015))):
            m.color(0.5, 0.505, 0.49, 0.3); m.face((x - 0.07, -12.6, G), (x + 0.07, -12.6, G), (x + 0.05, -12.6, G + 12.5), (x - 0.05, -12.6, G + 12.5)); m.color(*c, 0.05); m.face((x, -12.6, G + 9.8), (x + 0.8, -12.6, G + 9.2), (x + 0.6, -12.6, G + 11.7), (x, -12.6, G + 12.3))
        m.color(0.62, 0.63, 0.61, 0.3); m.face((84.3, -10.35, 7.9), (85.5, -10.35, 7.9), (85.5, -10.35, 9.1), (84.3, -10.35, 9.1))
    return m


def write(v, name, fix=True):
    a = np.array(v, np.float32).reshape(-1, 12); a = zfight.fix(a, verbose=False) if fix else a; f = os.path.join(OUT, name)
    open(f, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9)); print('%-20s %6d triangles %7d bytes' % (name, len(a) // 3, os.path.getsize(f))); return a

CELL = 14.6          # metres along the front each close-up piece is wide
def pieces(d):
    """the fine things in pieces: by where they stand along the front, the building apart from the square"""
    out = {}
    for t in range(0, len(d), 3):
        x = sum(v[0] for v in d[t:t + 3]) / 3; y = sum(v[1] for v in d[t:t + 3]) / 3
        out.setdefault((int((x - WX0) // CELL), y < -14.6), []).extend(d[t:t + 3])
    return [out[k] for k in sorted(out)]

if __name__ == '__main__':
    m = build(1)
    if '--bake' in sys.argv:
        import ferrovia_bake; ferrovia_bake.run(m)
    write(m.v, 'ferrovia.mesh'); write(project(build(2)).v, 'ferrovia_lod.mesh'); write(project(far(3)).v, 'ferrovia_lod2.mesh', False); write(project(far(4)).v, 'ferrovia_lod3.mesh', False)
    P = pieces(m.d); L = ['# the levels of ferrovia.mesh (render/LodChain.kt). levels: metres from the box to _lod, _lod2, _lod3; detail: how near the pieces are drawn',
        'box %.1f %.1f %.1f %.1f' % (WX0, -49.5, WX1, 14.0), 'levels 75 170 380', 'detail 34']
    for k, d in enumerate(P):
        a = write(d, 'ferrovia_d%d.mesh' % k); lo, hi = a[:, :3].min(0), a[:, :3].max(0); L.append('piece ferrovia_d%d %.1f %.1f %.1f %.1f %.1f %.1f' % (k, lo[0], lo[1], hi[0], hi[1], lo[2], hi[2]))
    open(os.path.join(OUT, 'ferrovia.lods'), 'w').write('\n'.join(L) + '\n')
