"""What you see out of the dealer's windows and gate (render/DealerScene draws it, lit by the game's time of day): not the
real city, which stays unloaded while you are inside, but a light backdrop of it built here in the showroom's own
coordinates (metres; x along the hall, the gate at +x; y across, the shore at +y; water at z = 0):
  north (+y)  the fondamenta of Sant'Elena: stone quay, lamps, benches, a row of plane trees, Venetian houses in
              stucco with stone window frames and funnel chimneys, the brick campanile of Sant'Elena
  south (-y)  the lagoon: a channel marked by bricole, the Giudecca and San Giorgio far off to the west, the Lido on
              the horizon
  east (+x)   out of the gate: the channel and the open lagoon
  the sky     a dome the game paints with the sky of the hour (code 17)
No baking: plain albedo, lit live. Material codes in attr.x: -1 - gloss (lit by the sun and the sky), 16.x a window
(dark glass by day, lit at night when the fraction says so), 17 the sky, 15 lamps.
  python3 dealer_outside.py OUTDIR"""
import math, os, random, struct, sys, zlib
import numpy as np

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else 'out')
os.makedirs(OUT, exist_ok=True)
rnd = random.Random(7)
HL, HW = 36.0, 19.0
TRI = []          # rows of 12 floats


def tri(a, b, c, code, rgb):
    a = np.array(a, float); b = np.array(b, float); c = np.array(c, float)
    n = np.cross(b - a, c - a); l = np.linalg.norm(n)
    if l < 1e-9: return
    n /= l
    for p in (a, b, c):
        TRI.append([p[0], p[1], p[2], n[0], n[1], n[2], 0, 0, code, rgb[0], rgb[1], rgb[2]])


def quad(a, b, c, d, code, rgb):
    tri(a, b, c, code, rgb); tri(a, c, d, code, rgb)


def box(c, h, code, rgb, rz=0.0, top=True, bottom=False):
    cx, cy, cz = c; hx, hy, hz = h
    co, si = math.cos(rz), math.sin(rz)
    P = lambda x, y, z: (cx + x * co - y * si, cy + x * si + y * co, cz + z)
    v = [P(-hx, -hy, -hz), P(hx, -hy, -hz), P(hx, hy, -hz), P(-hx, hy, -hz), P(-hx, -hy, hz), P(hx, -hy, hz), P(hx, hy, hz), P(-hx, hy, hz)]
    faces = [(0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)]
    if top: faces.append((4, 5, 6, 7))
    if bottom: faces.append((0, 3, 2, 1))
    for f in faces: quad(v[f[0]], v[f[1]], v[f[2]], v[f[3]], code, rgb)


def cyl(p0, p1, r, code, rgb, segs=8, r1=None):
    p0 = np.array(p0, float); p1 = np.array(p1, float); r1 = r if r1 is None else r1
    for k in range(segs):
        a0 = 2 * math.pi * k / segs; a1 = 2 * math.pi * (k + 1) / segs
        o0 = np.array([math.cos(a0), math.sin(a0), 0]); o1 = np.array([math.cos(a1), math.sin(a1), 0])
        quad(p0 + o0 * r, p0 + o1 * r, p1 + o1 * r1, p1 + o0 * r1, code, rgb)


def blob(c, r, code, rgb, rings=4, segs=8, squash=1.0):
    """a rough sphere (tree crowns, domes)"""
    for i in range(rings):
        t0 = math.pi * i / rings - math.pi / 2; t1 = math.pi * (i + 1) / rings - math.pi / 2
        for k in range(segs):
            a0 = 2 * math.pi * k / segs; a1 = 2 * math.pi * (k + 1) / segs
            P = lambda t, a: (c[0] + r * math.cos(t) * math.cos(a), c[1] + r * math.cos(t) * math.sin(a), c[2] + r * squash * math.sin(t))
            quad(P(t0, a0), P(t0, a1), P(t1, a1), P(t1, a0), code, rgb)


def roof(x0, x1, y0, y1, z, h, code, rgb):
    """a pitched roof along x, ridge in the middle of y"""
    ym = (y0 + y1) / 2
    quad((x0, y0, z), (x1, y0, z), (x1, ym, z + h), (x0, ym, z + h), code, rgb)
    quad((x1, y1, z), (x0, y1, z), (x0, ym, z + h), (x1, ym, z + h), code, rgb)
    tri((x0, y1, z), (x0, y0, z), (x0, ym, z + h), code, rgb)
    tri((x1, y0, z), (x1, y1, z), (x1, ym, z + h), code, rgb)


M = lambda gloss: -1.0 - gloss          # a lit material with this gloss
STONE = (0.86, 0.84, 0.78); BRICK = (0.58, 0.28, 0.18); TILE = (0.62, 0.28, 0.17); TRUNK = (0.32, 0.25, 0.18)
LEAF = [(0.20, 0.36, 0.14), (0.25, 0.42, 0.16), (0.18, 0.32, 0.13)]
STUCCO = [(0.86, 0.66, 0.42), (0.72, 0.30, 0.22), (0.90, 0.78, 0.62), (0.84, 0.52, 0.46), (0.93, 0.86, 0.70), (0.66, 0.42, 0.30), (0.80, 0.70, 0.48)]

# ---- the sky dome (code 17: painted in the game)
R, ZT = 1800.0, 900.0
for k in range(32):
    a0 = 2 * math.pi * k / 32; a1 = 2 * math.pi * (k + 1) / 32
    p = lambda a, z, rr=R: (rr * math.cos(a), rr * math.sin(a), z)
    quad(p(a1, -40), p(a0, -40), p(a0, 260), p(a1, 260), 17.0, (0, 0, 0))
    quad(p(a1, 260), p(a0, 260), p(a0, ZT, R * 0.55), p(a1, ZT, R * 0.55), 17.0, (0, 0, 0))
    tri(p(a1, ZT, R * 0.55), p(a0, ZT, R * 0.55), (0, 0, ZT + 200), 17.0, (0, 0, 0))

# ---- north: the fondamenta of Sant'Elena
YQ0, YQ1 = HW + 0.7, HW + 9.0
quad((-260, YQ0, 0.9), (260, YQ0, 0.9), (260, YQ1 + 60, 0.9), (-260, YQ1 + 60, 0.9), M(0.05), (0.62, 0.60, 0.55))   # paving
quad((-260, YQ0, -0.5), (260, YQ0, -0.5), (260, YQ0, 0.9), (-260, YQ0, 0.9), M(0.1), STONE)                       # quay edge
quad((-260, YQ0 - 0.25, 0.9), (260, YQ0 - 0.25, 0.9), (260, YQ0 + 0.35, 0.95), (-260, YQ0 + 0.35, 0.95), M(0.1), STONE)
for x in range(-250, 260, 18):                     # lamps (lanterns lit at night)
    cyl((x, YQ0 + 1.2, 0.9), (x, YQ0 + 1.2, 4.2), 0.07, M(0.4), (0.08, 0.09, 0.09), 6)
    box((x, YQ0 + 1.2, 4.45), (0.2, 0.2, 0.25), 16.95, (0.95, 0.80, 0.50))
for x in range(-243, 260, 18):                     # benches
    box((x, YQ0 + 2.0, 1.35), (0.9, 0.22, 0.04), M(0.1), (0.45, 0.30, 0.18))
    box((x, YQ0 + 2.2, 1.6), (0.9, 0.03, 0.2), M(0.1), (0.45, 0.30, 0.18))
    for e in (-0.8, 0.8): box((x + e, YQ0 + 2.0, 1.12), (0.04, 0.2, 0.22), M(0.3), (0.1, 0.1, 0.1))
for x in range(-255, 260, 9):                      # the plane trees of the park
    xx = x + rnd.uniform(-1.5, 1.5); yy = YQ1 + 1.5 + rnd.uniform(-1, 1)
    h = rnd.uniform(9, 13)
    cyl((xx, yy, 0.9), (xx, yy, h * 0.6), 0.3, M(0.05), TRUNK, 6, r1=0.22)
    for q in range(3):
        blob((xx + rnd.uniform(-2, 2), yy + rnd.uniform(-2, 2), h * rnd.uniform(0.7, 0.95)), rnd.uniform(3.0, 4.6), M(0.05), LEAF[q % 3], squash=0.8)
# the houses behind the park: a row of stucco fronts with stone-framed windows, pitched tiled roofs, funnel chimneys
x = -220.0
YH = YQ1 + 16.0
while x < 220:
    w = rnd.uniform(8, 15); floors = rnd.randint(3, 5); fh = 3.2; h = floors * fh + 1.0
    col = STUCCO[rnd.randrange(len(STUCCO))]
    d = rnd.uniform(9, 12)
    quad((x, YH, 0.9), (x + w, YH, 0.9), (x + w, YH, 0.9 + h), (x, YH, 0.9 + h), M(0.05), col)      # the front (faces -y)
    box((x + w / 2, YH + d / 2, 0.9 + h / 2), (w / 2, d / 2, h / 2), M(0.05), tuple(c * 0.85 for c in col), top=False)
    box((x + w / 2, YH - 0.12, 0.9 + h + 0.12), (w / 2 + 0.2, 0.2, 0.12), M(0.1), STONE)            # cornice
    roof(x - 0.2, x + w + 0.2, YH - 0.3, YH + d + 0.3, 0.9 + h + 0.2, rnd.uniform(1.6, 2.4), M(0.1), TILE)
    nwin = max(2, int(w / 2.6))
    for f in range(floors):
        zf = 0.9 + 1.3 + f * fh
        for k in range(nwin):
            wx = x + (k + 0.5) * w / nwin
            if f == 0 and k == nwin // 2:          # the street door
                quad((wx - 0.6, YH - 0.03, 0.9), (wx + 0.6, YH - 0.03, 0.9), (wx + 0.6, YH - 0.03, 3.2), (wx - 0.6, YH - 0.03, 3.2), M(0.2), (0.25, 0.15, 0.08))
                continue
            quad((wx - 0.62, YH - 0.02, zf - 0.08), (wx + 0.62, YH - 0.02, zf - 0.08), (wx + 0.62, YH - 0.02, zf + 1.75), (wx - 0.62, YH - 0.02, zf + 1.75), M(0.1), STONE)
            lit = 0.1 + 0.85 * rnd.random()
            quad((wx - 0.5, YH - 0.04, zf), (wx + 0.5, YH - 0.04, zf), (wx + 0.5, YH - 0.04, zf + 1.6), (wx - 0.5, YH - 0.04, zf + 1.6), 16.0 + min(0.99, lit), (0.10, 0.12, 0.13))
            if f > 0 and rnd.random() < 0.6:       # green shutters, open
                for e in (-1, 1):
                    quad((wx + e * 0.52, YH - 0.05, zf), (wx + e * 1.05, YH - 0.05, zf), (wx + e * 1.05, YH - 0.05, zf + 1.6), (wx + e * 0.52, YH - 0.05, zf + 1.6), M(0.2), (0.15, 0.30, 0.20))
    for k in range(rnd.randint(1, 3)):              # funnel chimneys
        cxh = x + rnd.uniform(1.5, w - 1.5); cyh = YH + rnd.uniform(2, d - 2); zr = 0.9 + h + 1.8
        cyl((cxh, cyh, zr), (cxh, cyh, zr + 1.6), 0.25, M(0.05), BRICK, 6)
        cyl((cxh, cyh, zr + 1.6), (cxh, cyh, zr + 2.3), 0.25, M(0.05), BRICK, 6, r1=0.55)
    x += w + rnd.uniform(0.0, 0.4)
# the campanile of Sant'Elena and its church
CX_, CY_ = -55.0, YH + 30.0
box((CX_, CY_, 0.9 + 17), (3.6, 3.6, 17), M(0.05), BRICK)
box((CX_, CY_, 0.9 + 36.2), (3.9, 3.9, 2.2), M(0.1), STONE)
for e in (-1, 1):
    for side in range(4):
        pass
box((CX_, CY_, 0.9 + 39.0), (3.6, 3.6, 0.6), M(0.05), BRICK)
for k in range(4):
    a0 = math.pi / 2 * k + math.pi / 4; a1 = a0 + math.pi / 2
    tri((CX_ + 5.1 * math.cos(a0), CY_ + 5.1 * math.sin(a0), 0.9 + 39.6), (CX_ + 5.1 * math.cos(a1), CY_ + 5.1 * math.sin(a1), 0.9 + 39.6), (CX_, CY_, 0.9 + 48), M(0.1), TILE)
box((CX_ + 20, CY_ + 4, 0.9 + 9), (14, 8, 9), M(0.05), BRICK)
roof(CX_ + 6, CX_ + 34, CY_ - 4, CY_ + 12, 0.9 + 18, 4.0, M(0.1), TILE)

# ---- south and east: the lagoon. Bricole along the channel, the islands far off
for x in range(-420, 600, 26):
    for yy in (-58.0, -96.0):
        bx = x + rnd.uniform(-1, 1)
        for (dx, dy) in ((0, 0), (0.45, 0.1), (0.1, 0.45)):
            cyl((bx + dx, yy + dy, -1.0), (bx + dx, yy + dy, rnd.uniform(3.2, 4.0)), 0.16, M(0.02), (0.36, 0.30, 0.22), 6)
        cyl((bx + 0.2, yy + 0.2, 2.2), (bx + 0.2, yy + 0.2, 2.5), 0.42, M(0.05), (0.20, 0.18, 0.14), 6)
for x in range(int(HL) + 10, int(HL) + 140, 22):              # the approach to the gate: a pair of bricole every 22 m
    for yy in (-8.0, 8.0):
        for (dx, dy) in ((0, 0), (0.45, 0.1), (0.1, 0.45)):
            cyl((x + dx, yy + dy, -1.0), (x + dx, yy + dy, 3.6), 0.16, M(0.02), (0.36, 0.30, 0.22), 6)
# the Lido on the horizon: a long low strip of trees and houses, with a few taller blocks
for x in range(-1600, 1700, 20):
    yy = -1350 + rnd.uniform(-20, 20)
    h = rnd.uniform(6, 12) if rnd.random() < 0.75 else rnd.uniform(14, 22)
    col = LEAF[rnd.randrange(3)] if h < 12 else STUCCO[rnd.randrange(len(STUCCO))]
    box((x, yy, h / 2), (11, 14, h / 2), M(0.0), col)
# the Giudecca and San Giorgio to the west
for x in range(-2300, -900, 16):
    h = rnd.uniform(9, 16)
    box((x, -820 + rnd.uniform(-10, 10), h / 2), (8, 12, h / 2), M(0.0), STUCCO[rnd.randrange(len(STUCCO))])
SG = (-850.0, -520.0)
box((SG[0], SG[1], 14), (34, 14, 14), M(0.0), (0.88, 0.86, 0.80))                    # the church
box((SG[0] + 34, SG[1], 20), (3, 16, 20), M(0.0), (0.92, 0.90, 0.84))                # the facade
blob((SG[0] - 8, SG[1], 30), 11, M(0.05), (0.62, 0.64, 0.66), rings=4, squash=1.0)   # the dome
cyl((SG[0] - 8, SG[1], 40), (SG[0] - 8, SG[1], 47), 2.5, M(0.05), (0.88, 0.86, 0.80), 8)
box((SG[0] - 36, SG[1] - 22, 32), (5, 5, 32), M(0.0), BRICK)                         # the campanile
for k in range(4):
    a0 = math.pi / 2 * k + math.pi / 4; a1 = a0 + math.pi / 2
    tri((SG[0] - 36 + 7 * math.cos(a0), SG[1] - 22 + 7 * math.sin(a0), 64), (SG[0] - 36 + 7 * math.cos(a1), SG[1] - 22 + 7 * math.sin(a1), 64), (SG[0] - 36, SG[1] - 22, 78), M(0.05), (0.40, 0.42, 0.40))
box((SG[0] - 10, SG[1] + 30, 8), (60, 20, 8), M(0.0), (0.86, 0.80, 0.70))            # the monastery

a = np.array(TRI, np.float32)
open(os.path.join(OUT, 'outside.mesh'), 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
print('EXPORT outside.mesh', len(a), 'verts')
