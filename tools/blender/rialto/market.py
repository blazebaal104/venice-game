"""The Rialto market, hand-built: the Pescheria (the neo-Gothic fish-market loggia of 1907 on the Canal Grande, with its
fish counters and the selling dock of the fisherman's job in front), the Erbaria's stalls on the quay north of the
bridge, and the two rive south of it - Riva del Vin (cafes, tables, umbrellas) and Riva del Ferro (the gondola
station's striped poles, lamps, benches). Modelled from public photos and the map's own quay lines; nothing is
copied from imagery into textures: everything is in the city's own texture layers (assets/tex) and flat colours.
Each piece: a full mesh and a light LOD (assets/landmarks/<name>.mesh, <name>_lod.mesh), coplanar faces removed
(tools/blender/zfight.py). Local frame: x along the canal edge, +y inland, origin on the edge, z = 0 the water.
  python3 market.py OUTDIR"""
import sys, os, math, struct, zlib, random
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'workshops')); sys.path.insert(0, os.path.join(HERE, '..'))
import bpy, bmesh
import numpy as np
import zfight
bpy.ops.wm.read_factory_settings(use_empty=True)
import lib
from lib import box, boxp, cyl, poly, quad, disc, sphere, text, build_objects, gm
OUT = os.path.abspath(sys.argv[-1])
os.makedirs(OUT, exist_ok=True)
lib.base_materials()

EXT = {}
def em(name, code, rgb):
    gm(name, rgb, emit=(2.0 if code == -0.5 else 0.0)); EXT[name] = (code, rgb)
# the city's layers: 15 istrian, 16 istrian_worn, 14 brick_red, 11 brick_old, 2 plaster_weathered (tinted), 19 roof coppi
# old, 22 masegni, 26/27 planks, 28 wood pole, 31 lead
em('istria', 15, (1.0, 1.0, 0.98)); em('istria_worn', 16, (1.0, 1.0, 1.0)); em('brick', 14, (1.0, 1.0, 1.0)); em('brick_old', 11, (1.0, 1.0, 1.0))
em('plaster_red', 2, (0.86, 0.52, 0.42)); em('plaster_ochre', 2, (0.96, 0.80, 0.58)); em('roof', 19, (1.0, 1.0, 1.0)); em('masegni', 22, (1.0, 1.0, 1.0))
em('planks', 26, (1.0, 1.0, 1.0)); em('planks_old', 27, (1.0, 1.0, 1.0)); em('pole', 28, (1.0, 1.0, 1.0)); em('lead', 31, (1.0, 1.0, 1.0))
em('dark', -1.1, (0.03, 0.035, 0.04)); em('glass', -1.9, (0.10, 0.14, 0.16)); em('iron', -1.5, (0.07, 0.08, 0.08))
em('marble', -1.55, (0.90, 0.89, 0.86)); em('ice', -1.8, (0.92, 0.96, 0.98)); em('crate_blue', -1.3, (0.10, 0.28, 0.58)); em('crate_white', -1.3, (0.88, 0.88, 0.86))
em('fish_silver', -1.8, (0.70, 0.72, 0.74)); em('fish_red', -1.6, (0.78, 0.30, 0.24)); em('fish_dark', -1.5, (0.24, 0.26, 0.28))
em('lamp', -0.5, (1.0, 0.82, 0.55)); em('sign', -1.2, (0.94, 0.92, 0.86)); em('sign_txt', -1.2, (0.10, 0.12, 0.16))
em('awn_green', -1.15, (0.14, 0.40, 0.22)); em('awn_white', -1.15, (0.90, 0.89, 0.84)); em('awn_red', -1.15, (0.66, 0.14, 0.12)); em('awn_cream', -1.15, (0.92, 0.86, 0.70))
em('wood', 27, (1.0, 1.0, 1.0)); em('veg_red', -1.4, (0.75, 0.12, 0.08)); em('veg_orange', -1.4, (0.95, 0.52, 0.10)); em('veg_green', -1.3, (0.30, 0.55, 0.16))
em('veg_yellow', -1.4, (0.94, 0.80, 0.20)); em('veg_purple', -1.4, (0.36, 0.12, 0.30)); em('cart', -1.4, (0.20, 0.24, 0.22)); em('chrome', -1.85, (0.78, 0.8, 0.82))
em('table', -1.5, (0.88, 0.86, 0.80)); em('chair', -1.3, (0.20, 0.20, 0.22)); em('plant', -1.1, (0.16, 0.36, 0.14)); em('pot', -1.1, (0.62, 0.30, 0.18))
em('stripe_red', -1.3, (0.70, 0.10, 0.08)); em('stripe_white', -1.3, (0.92, 0.92, 0.90)); em('stripe_blue', -1.3, (0.10, 0.20, 0.55)); em('gold', -1.8, (0.85, 0.66, 0.24))
em('rope', -1.05, (0.78, 0.68, 0.48)); em('rubber', -1.15, (0.06, 0.06, 0.06))

R = random.Random(11)
def ru(a, b): return a + (b - a) * R.random()
DET = [True]
QUAY = 1.1

# ------------------------------------------------------------------ the pointed arch, as quads (no booleans)
def arch_pts(xa, xb, z0, rise, n, k=0.8):
    """a pointed Gothic arch from xa to xb springing at z0 (two circle arcs of radius k * span meeting at the apex;
    k 0.5 is a round arch, 1 an equilateral one); [rise] is only a cap on the height. Points left to right"""
    w = xb - xa; r = max(0.5, k) * w
    ca = xa + r; cb = xb - r                      # the arcs' centres, on the springing line
    th0 = math.acos(max(-1.0, min(1.0, (xa + w / 2 - ca) / r)))     # the apex angle on the left arc
    pts = []
    for q in range(n + 1):
        t = q / n
        if t <= 0.5:
            th = math.pi - (math.pi - th0) * (t / 0.5); x = ca + r * math.cos(th); z = z0 + r * math.sin(th)
        else:
            th = th0 + (math.pi - th0) * ((t - 0.5) / 0.5); x = cb - r * math.cos(th); z = z0 + r * math.sin(th)
        pts.append((x, min(z, z0 + max(rise, 0.01) * 10)))
    return pts

def arch_bay(m, xa, xb, z0, rise, ztop, y0, y1, n):
    """the wall above one pointed arch between two piers: front (y0) and back (y1) spandrels and the soffit"""
    pts = arch_pts(xa, xb, z0, rise, n)
    for (x0, za), (x1, zb) in zip(pts, pts[1:]):
        quad(m, (x0, y0, za), (x1, y0, zb), (x1, y0, ztop), (x0, y0, ztop))          # front face (normal -y)
        quad(m, (x1, y1, zb), (x0, y1, za), (x0, y1, ztop), (x1, y1, ztop))          # back face
        quad(m, (x0, y0, za), (x0, y1, za), (x1, y1, zb), (x1, y0, zb))              # soffit (down)

def column(x, y, z0, h, r, m='istria'):
    if DET[0]:
        boxp(m, x - r * 1.35, y - r * 1.35, z0, x + r * 1.35, y + r * 1.35, z0 + 0.28)            # plinth
        cyl(m, (x, y, z0 + 0.28), (x, y, z0 + h - 0.45), r, segs=12)
        cyl(m, (x, y, z0 + h - 0.45), (x, y, z0 + h - 0.12), r * 1.05, segs=12, r1=r * 1.45)    # the bell of the capital
        boxp(m, x - r * 1.6, y - r * 1.6, z0 + h - 0.12, x + r * 1.6, y + r * 1.6, z0 + h)         # abacus
    else:
        boxp(m, x - r, y - r, z0, x + r, y + r, z0 + h)

def lancet(x, y, z0, w, h, frame='istria', glass='glass', depth=0.25):
    """a pointed window: glass recessed, a stone frame round it (in front of the wall at y, facing -y)"""
    pts = arch_pts(x - w / 2, x + w / 2, z0 + h - w * 0.75, w * 0.75, 6 if DET[0] else 2, k=0.85)
    outline = [(x - w / 2, z0)] + pts + [(x + w / 2, z0)]
    poly(glass, [(px, y - 0.02, pz) for (px, pz) in outline][::-1])
    if DET[0]:
        for (x0, za), (x1, zb) in zip(outline, outline[1:]):
            # a frame strip outside the opening
            dx = x1 - x0; dz = zb - za; L = math.hypot(dx, dz) or 1; nx = -dz / L * 0.12; nz = dx / L * 0.12
            quad(frame, (x0 + nx, y - 0.06, za + nz), (x1 + nx, y - 0.06, zb + nz), (x1, y - 0.06, zb), (x0, y - 0.06, za))
        boxp(frame, x - w / 2 - 0.15, y - 0.18, z0 - 0.16, x + w / 2 + 0.15, y + 0.02, z0)        # sill

# ------------------------------------------------------------------ the Pescheria
def pescheria():
    """1907, Domenico Rupolo and Cesare Laurenti: a two-storey neo-Gothic hall on the Canal Grande; an open loggia of
    pointed arches on Istrian-stone columns below, the upper storey in brick with Gothic windows, a tiled roof.
    Here 34 m along the canal, 12 m deep, set back 2 m behind the riva; the fish counters under the arches."""
    X0, X1 = -17.0, 17.0; Y0, Y1 = 2.0, 14.0
    Z0 = QUAY; ZS = Z0 + 3.3; RISE = 2.2; ZF = Z0 + 7.6; ZC = Z0 + 11.8; ZR = Z0 + 15.6
    bays = 6; bw = (X1 - X0) / bays
    nseg = 8 if DET[0] else 3
    # floor: the masegni of the loggia
    boxp('masegni', X0, Y0, Z0 - 0.3, X1, Y1, Z0)
    # columns and arches: the canal front and the back, the two ends (3 bays each)
    for yy in (Y0, Y1):
        for i in range(bays + 1):
            column(X0 + i * bw, yy, Z0, ZS - Z0, 0.34)
        for i in range(bays):
            xa = X0 + i * bw + 0.42; xb = X0 + (i + 1) * bw - 0.42
            arch_bay('istria', xa, xb, ZS, RISE, ZF - 0.5, yy - 0.35, yy + 0.35, nseg)
            # the bit of wall over the column between two arches
            boxp('istria', xb, yy - 0.35, ZS, xb + 0.84, yy + 0.35, ZF - 0.5)
        boxp('istria', X0 - 0.42, yy - 0.35, ZS, X0 + 0.42, yy + 0.35, ZF - 0.5)
    ends = 3; ew = (Y1 - Y0) / ends
    for xx in (X0, X1):
        for i in range(1, ends):
            column(xx, Y0 + i * ew, Z0, ZS - Z0, 0.34)
        # the ends' arches, built along y: in a local frame turned 90 degrees
        for i in range(ends):
            ya = Y0 + i * ew + 0.42; yb = Y0 + (i + 1) * ew - 0.42
            pts = arch_pts(ya, yb, ZS, RISE * 0.8, nseg)
            for (y0_, za), (y1_, zb) in zip(pts, pts[1:]):
                xo = xx + (0.35 if xx > 0 else -0.35); xi = xx - (0.35 if xx > 0 else -0.35)
                quad('istria', (xo, y0_, za), (xo, y1_, zb), (xo, y1_, ZF - 0.5), (xo, y0_, ZF - 0.5))
                quad('istria', (xi, y1_, zb), (xi, y0_, za), (xi, y0_, ZF - 0.5), (xi, y1_, ZF - 0.5))
                quad('istria', (xo, y0_, za), (xi, y0_, za), (xi, y1_, zb), (xo, y1_, zb))
            boxp('istria', xx - 0.35, yb, ZS, xx + 0.35, yb + 0.84, ZF - 0.5)
    # the string course between the storeys and the first floor's slab
    boxp('istria_worn', X0 - 0.6, Y0 - 0.6, ZF - 0.5, X1 + 0.6, Y1 + 0.6, ZF)
    boxp('planks_old', X0, Y0, ZF - 0.75, X1, Y1, ZF - 0.5)                   # the loggia's timber ceiling
    # the upper storey: brick walls, Gothic windows in pairs (bifore) over each arch
    boxp('brick', X0, Y0 - 0.2, ZF, X1, Y0 + 0.4, ZC, grid=False)
    boxp('brick', X0, Y1 - 0.4, ZF, X1, Y1 + 0.2, ZC)
    boxp('brick', X0 - 0.2, Y0, ZF, X0 + 0.4, Y1, ZC)
    boxp('brick', X1 - 0.4, Y0, ZF, X1 + 0.2, Y1, ZC)
    for i in range(bays):
        cx = X0 + (i + 0.5) * bw
        for dx in (-0.75, 0.75):
            lancet(cx + dx, Y0 - 0.2, ZF + 0.9, 1.0, 2.6)
        if DET[0]:
            # the little quatrefoil over the pair and the column between them
            cyl('istria', (cx, Y0 - 0.3, ZF + 0.9), (cx, Y0 - 0.3, ZF + 3.0), 0.1, segs=6)
            sphere('istria', (cx, Y0 - 0.28, ZF + 3.55), 0.34, segs=8, rings=4, squash=0.25)
    for xx, sgn in ((X0, -1), (X1, 1)):
        for j in range(ends):
            cy = Y0 + (j + 0.5) * ew
            # end windows, facing out along x: a dark glass panel and its frame
            boxp('glass', xx + sgn * 0.22, cy - 0.5, ZF + 0.9, xx + sgn * 0.24, cy + 0.5, ZF + 3.2)
            boxp('istria', xx + sgn * 0.2, cy - 0.65, ZF + 0.75, xx + sgn * 0.3, cy + 0.65, ZF + 0.9)
    # the cornice: a band of little hanging arches in stone (Gothic "archetti"), then the eaves
    boxp('istria_worn', X0 - 0.35, Y0 - 0.55, ZC - 0.35, X1 + 0.35, Y1 + 0.55, ZC)
    if DET[0]:
        n = int((X1 - X0) / 0.7)
        for k in range(n):
            x = X0 + (k + 0.5) * (X1 - X0) / n
            for yy, s in ((Y0 - 0.4, -1), (Y1 + 0.4, 1)):
                pts = arch_pts(x - 0.3, x + 0.3, ZC - 0.85, 0.3, 4)
                for (x0, za), (x1, zb) in zip(pts, pts[1:]):
                    quad('istria', (x0, yy, za), (x1, yy, zb), (x1, yy, ZC - 0.35), (x0, yy, ZC - 0.35)) if s < 0 else \
                        quad('istria', (x1, yy, zb), (x0, yy, za), (x0, yy, ZC - 0.35), (x1, yy, ZC - 0.35))
    # the roof: hipped, coppi, a lead ridge; a little crenellation of stone on the canal gable
    E = 0.7
    a = (X0 - E, Y0 - E, ZC); b = (X1 + E, Y0 - E, ZC); c = (X1 + E, Y1 + E, ZC); d = (X0 - E, Y1 + E, ZC)
    r0 = (X0 + 4.5, (Y0 + Y1) / 2, ZR); r1 = (X1 - 4.5, (Y0 + Y1) / 2, ZR)
    quad('roof', a, b, r1, r0); quad('roof', c, d, r0, r1); poly('roof', [b, c, r1]); poly('roof', [d, a, r0])
    boxp('lead', r0[0], r0[1] - 0.12, ZR - 0.05, r1[0], r1[1] + 0.12, ZR + 0.12)
    # eaves' underside
    quad('planks_old', (X0 - E, Y0 - E, ZC - 0.02), (X0 - E, Y1 + E, ZC - 0.02), (X1 + E, Y1 + E, ZC - 0.02), (X1 + E, Y0 - E, ZC - 0.02))
    if DET[0]:
        # chimneys / little bell-gable of the 1907 design: two stone pinnacles on the canal corners
        for xx in (X0, X1):
            boxp('istria', xx - 0.45, Y0 - 0.45, ZC, xx + 0.45, Y0 + 0.45, ZC + 2.0)
            poly('istria', [(xx - 0.45, Y0 - 0.45, ZC + 2.0), (xx + 0.45, Y0 - 0.45, ZC + 2.0), (xx, Y0, ZC + 3.0)])
            poly('istria', [(xx + 0.45, Y0 - 0.45, ZC + 2.0), (xx + 0.45, Y0 + 0.45, ZC + 2.0), (xx, Y0, ZC + 3.0)])
            poly('istria', [(xx + 0.45, Y0 + 0.45, ZC + 2.0), (xx - 0.45, Y0 + 0.45, ZC + 2.0), (xx, Y0, ZC + 3.0)])
            poly('istria', [(xx - 0.45, Y0 + 0.45, ZC + 2.0), (xx - 0.45, Y0 - 0.45, ZC + 2.0), (xx, Y0, ZC + 3.0)])
        # the sign over the middle arch
        boxp('sign', -3.0, Y0 - 0.45, ZS + RISE + 0.15, 3.0, Y0 - 0.38, ZS + RISE + 0.85)
        text('PESCHERIA', (0, Y0 - 0.47, ZS + RISE + 0.5), '-y', 0.55, 'sign_txt')
        # under the loggia: the fishmongers' counters (marble on iron legs), ice, crates and fish, hanging lamps
        for i in range(bays):
            cx = X0 + (i + 0.5) * bw
            for cy in (Y0 + 3.2, Y1 - 3.2):
                boxp('iron', cx - 1.9, cy - 0.55, Z0, cx + 1.9, cy + 0.55, Z0 + 0.82)
                boxp('marble', cx - 2.0, cy - 0.65, Z0 + 0.82, cx + 2.0, cy + 0.65, Z0 + 0.9)
                boxp('ice', cx - 1.85, cy - 0.5, Z0 + 0.9, cx + 1.85, cy + 0.5, Z0 + 0.98)
                for k in range(7):
                    fx = cx - 1.6 + k * 0.53; fy = cy + ru(-0.3, 0.3)
                    mm = ('fish_silver', 'fish_red', 'fish_dark')[k % 3]
                    sphere(mm, (fx, fy, Z0 + 1.02), 0.2, segs=6, rings=3, squash=0.28)
                for k in range(3):
                    bx = cx + ru(-1.6, 1.6); by = cy + (0.9 if cy < (Y0 + Y1) / 2 else -0.9)
                    boxp('crate_blue' if k % 2 else 'crate_white', bx - 0.3, by - 0.2, Z0, bx + 0.3, by + 0.2, Z0 + 0.3)
                # price cards on sticks
                cyl('iron', (cx, cy - 0.66, Z0 + 0.9), (cx, cy - 0.66, Z0 + 1.15), 0.01, segs=4)
                boxp('sign', cx - 0.12, cy - 0.68, Z0 + 1.15, cx + 0.12, cy - 0.66, Z0 + 1.3)
            cyl('iron', (cx, (Y0 + Y1) / 2, ZF - 0.75), (cx, (Y0 + Y1) / 2, ZF - 1.6), 0.015, segs=4)
            sphere('lamp', (cx, (Y0 + Y1) / 2, ZF - 1.75), 0.22, segs=8, rings=4)
    # ---- the selling dock in front: a timber pontoon on piles, bollards, fenders, steps up to the riva
    DX0, DX1 = 4.0, 14.0; DY0, DY1 = -3.8, -0.25; DZ = 0.85
    boxp('planks', DX0, DY0, DZ - 0.18, DX1, DY1, DZ)
    if DET[0]:
        for x in (DX0 + 0.3, (DX0 + DX1) / 2, DX1 - 0.3):
            for y in (DY0 + 0.25, DY1 - 0.2):
                cyl('pole', (x, y, -1.5), (x, y, DZ + 0.15), 0.16, segs=8)
        for x in (DX0 + 1.2, DX1 - 1.2):
            cyl('iron', (x, DY0 + 0.4, DZ), (x, DY0 + 0.4, DZ + 0.45), 0.12, segs=10)
            sphere('iron', (x, DY0 + 0.4, DZ + 0.48), 0.14, segs=8, rings=4)
        for x in (DX0 + 2.5, DX0 + 5.0, DX0 + 7.5):
            boxp('rubber', x - 0.15, DY0 - 0.12, DZ - 0.8, x + 0.15, DY0, DZ - 0.1)
        # the steps up to the quay
        for k in range(3):
            boxp('istria_worn', DX0 + 3.5, DY1 + k * 0.08, DZ + k * 0.085, DX0 + 6.5, DY1 + 0.3, DZ + (k + 1) * 0.085)
        # two mooring poles (bricole style) at the ends, and a rope coil
        for x in (DX0 - 1.2, DX1 + 1.2):
            cyl('pole', (x, DY0 + 1.2, -1.5), (x, DY0 + 1.2, 3.2), 0.18, segs=8)
            cyl('stripe_white', (x, DY0 + 1.2, 2.6), (x, DY0 + 1.2, 3.0), 0.185, segs=8, caps=False)
        cyl('rope', (DX0 + 2.0, DY0 + 0.7, DZ), (DX0 + 2.0, DY0 + 0.7, DZ + 0.12), 0.3, segs=10)
    return X1 + 1.5, max(abs(DY0), Y1) + 0.5

# ------------------------------------------------------------------ the Erbaria's stalls
def stall(x, y, colours, rot=0.0):
    w, d = 2.6, 1.4
    def P(lx, ly, lz):
        c = math.cos(rot); s = math.sin(rot)
        return (x + lx * c - ly * s, y + lx * s + ly * c, lz)
    def B(m, x0, y0, z0, x1, y1, z1):
        if rot == 0.0: boxp(m, x + x0, y + y0, z0, x + x1, y + y1, z1); return
        box(m, P((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2), (abs(x1 - x0) / 2, abs(y1 - y0) / 2, abs(z1 - z0) / 2), rz=rot)
    Z = QUAY
    B('wood', -w / 2, -d / 2, Z + 0.75, w / 2, d / 2, Z + 0.82)                       # the table top
    for lx in (-w / 2 + 0.1, w / 2 - 0.1):
        for ly in (-d / 2 + 0.1, d / 2 - 0.1):
            B('iron', lx - 0.03, ly - 0.03, Z, lx + 0.03, ly + 0.03, Z + 0.75)
    # crates of produce on the table, sloping to the customer
    if DET[0]:
        for k in range(5):
            lx = -w / 2 + 0.3 + k * 0.5
            B('wood', lx - 0.22, -0.55, Z + 0.82, lx + 0.22, -0.05, Z + 0.98)
            B(colours[k % len(colours)], lx - 0.2, -0.53, Z + 0.98, lx + 0.2, -0.07, Z + 1.06)
            B('wood', lx - 0.22, 0.05, Z + 0.82, lx + 0.22, 0.55, Z + 1.08)
            B(colours[(k + 2) % len(colours)], lx - 0.2, 0.07, Z + 1.08, lx + 0.2, 0.53, Z + 1.16)
        B('crate_white', -w / 2 - 0.3, d / 2 + 0.1, Z, -w / 2 + 0.3, d / 2 + 0.5, Z + 0.35)
    # the awning: green and white stripes, on four poles, sloping down to the front
    for lx in (-w / 2 - 0.1, w / 2 + 0.1):
        for ly, h in ((-d / 2 - 0.5, 2.05), (d / 2 + 0.3, 2.45)):
            B('iron', lx - 0.03, ly - 0.03, Z, lx + 0.03, ly + 0.03, Z + h)
    n = 8
    for k in range(n):
        x0 = -w / 2 - 0.3 + k * (w + 0.6) / n; x1 = x0 + (w + 0.6) / n
        m = 'awn_green' if k % 2 == 0 else 'awn_white'
        a = P(x0, -d / 2 - 0.7, Z + 2.0); b = P(x1, -d / 2 - 0.7, Z + 2.0); c = P(x1, d / 2 + 0.4, Z + 2.5); dd = P(x0, d / 2 + 0.4, Z + 2.5)
        quad(m, a, b, c, dd); quad(m, dd, c, b, a)
        if DET[0]:   # the valance hanging at the front
            quad(m, P(x0, -d / 2 - 0.7, Z + 1.75), P(x1, -d / 2 - 0.7, Z + 1.75), b, a)

def erbaria():
    cols = [['veg_red', 'veg_green', 'veg_orange'], ['veg_yellow', 'veg_green', 'veg_purple'], ['veg_orange', 'veg_red', 'veg_yellow']]
    # a little building stands in the middle of the quay (the map's footprint, x -3..1): the stalls leave it room
    for i, x in enumerate((-15.0, -10.6, -6.4, 5.2, 9.6, 14.0)):
        stall(x, 4.0 + (0.4 if i % 2 else 0.0), cols[i % 3])
    if DET[0]:
        # handcarts and a stack of empty crates by the water, two lamp posts
        for x in (-16.0, 15.5):
            boxp('cart', x - 0.6, 2.0, QUAY + 0.35, x + 0.6, 3.0, QUAY + 0.75)
            for yy in (2.0, 3.0): cyl('rubber', (x - 0.3, yy, QUAY + 0.22), (x - 0.3, yy + 0.02, QUAY + 0.22), 0.22, segs=10)
        for k in range(6):
            boxp('crate_white', 2.2 + (k % 3) * 0.62, 2.2, QUAY + (k // 3) * 0.32, 2.5 + (k % 3) * 0.62 + 0.58, 2.6, QUAY + (k // 3) * 0.32 + 0.3)
    for x in (-9.0, 9.0): lamp_post(x, 1.4)
    return 19.0, 8.0

def lamp_post(x, y, h=3.8):
    cyl('iron', (x, y, QUAY), (x, y, QUAY + h), 0.07, segs=8)
    if DET[0]:
        cyl('iron', (x, y, QUAY), (x, y, QUAY + 0.5), 0.14, segs=8, r1=0.09)
        boxp('iron', x - 0.2, y - 0.2, QUAY + h, x + 0.2, y + 0.2, QUAY + h + 0.06)
        boxp('glass', x - 0.17, y - 0.17, QUAY + h + 0.06, x + 0.17, y + 0.17, QUAY + h + 0.5)
        sphere('lamp', (x, y, QUAY + h + 0.28), 0.12, segs=6, rings=3)
        poly('iron', [(x - 0.25, y - 0.25, QUAY + h + 0.5), (x + 0.25, y - 0.25, QUAY + h + 0.5), (x, y, QUAY + h + 0.8)])
        poly('iron', [(x + 0.25, y - 0.25, QUAY + h + 0.5), (x + 0.25, y + 0.25, QUAY + h + 0.5), (x, y, QUAY + h + 0.8)])
        poly('iron', [(x + 0.25, y + 0.25, QUAY + h + 0.5), (x - 0.25, y + 0.25, QUAY + h + 0.5), (x, y, QUAY + h + 0.8)])
        poly('iron', [(x - 0.25, y + 0.25, QUAY + h + 0.5), (x - 0.25, y - 0.25, QUAY + h + 0.5), (x, y, QUAY + h + 0.8)])
    else:
        sphere('lamp', (x, y, QUAY + h + 0.2), 0.18, segs=4, rings=2)

# ------------------------------------------------------------------ the rive south of the bridge
def cafe_table(x, y):
    cyl('iron', (x, y, QUAY), (x, y, QUAY + 0.72), 0.03, segs=6)
    cyl('table', (x, y, QUAY + 0.72), (x, y, QUAY + 0.75), 0.38, segs=12)
    if DET[0]:
        for a in (0.3, 2.4, 4.4):
            cx = x + math.cos(a) * 0.6; cy = y + math.sin(a) * 0.6
            boxp('chair', cx - 0.2, cy - 0.2, QUAY + 0.42, cx + 0.2, cy + 0.2, QUAY + 0.46)
            for dx in (-0.17, 0.17):
                for dy in (-0.17, 0.17): cyl('chair', (cx + dx, cy + dy, QUAY), (cx + dx, cy + dy, QUAY + 0.42), 0.015, segs=4)

def umbrella(x, y, m, r=1.6):
    cyl('wood', (x, y, QUAY), (x, y, QUAY + 2.4), 0.03, segs=6)
    n = 8 if DET[0] else 4
    for k in range(n):
        a0 = 2 * math.pi * k / n; a1 = 2 * math.pi * (k + 1) / n
        p0 = (x + math.cos(a0) * r, y + math.sin(a0) * r, QUAY + 2.05); p1 = (x + math.cos(a1) * r, y + math.sin(a1) * r, QUAY + 2.05)
        poly(m, [p0, p1, (x, y, QUAY + 2.45)]); poly(m, [p1, p0, (x, y, QUAY + 2.45)])

def riva_vin():
    # cafe tables under cream umbrellas along the quay, planters between them, lamps
    for i in range(6):
        x = -26.0 + i * 10.0
        cafe_table(x - 1.2, 3.2); cafe_table(x + 1.2, 3.4)
        umbrella(x, 3.3, 'awn_cream' if i % 2 else 'awn_white')
        if DET[0]:
            boxp('pot', x + 4.0, 2.4, QUAY, x + 5.2, 2.9, QUAY + 0.5)
            sphere('plant', (x + 4.6, 2.65, QUAY + 0.6), 0.45, segs=8, rings=4, squash=0.6)
    for x in (-28.0, -8.0, 12.0, 28.0): lamp_post(x, 1.3)
    if DET[0]:
        # the gondolas' mooring poles along the riva (paline), red and white
        for i in range(5):
            x = -20.0 + i * 9.0
            cyl('pole', (x, -2.2, -1.5), (x, -2.2, 3.2), 0.13, segs=8)
            for k in range(4):
                cyl('stripe_red' if k % 2 == 0 else 'stripe_white', (x, -2.2, 1.6 + k * 0.4), (x, -2.2, 2.0 + k * 0.4), 0.135, segs=8, caps=False)
    return 31.0, 6.0

def riva_ferro():
    # the gondola station at Riva del Ferro: striped paline, a little cabin for the gondolieri, benches, lamps
    if DET[0]:
        for i in range(8):
            x = -18.0 + i * 5.0
            cyl('pole', (x, -2.5, -1.5), (x, -2.5, 3.6), 0.14, segs=8)
            for k in range(5):
                cyl('stripe_blue' if k % 2 == 0 else 'stripe_white', (x, -2.5, 1.4 + k * 0.38), (x, -2.5, 1.78 + k * 0.38), 0.145, segs=8, caps=False)
            sphere('gold', (x, -2.5, 3.7), 0.16, segs=6, rings=3)
    # the gondolieri's kiosk
    boxp('planks_old', 8.0, 2.0, QUAY, 11.0, 4.2, QUAY + 2.4)
    boxp('lead', 7.8, 1.8, QUAY + 2.4, 11.2, 4.4, QUAY + 2.55)
    if DET[0]:
        boxp('glass', 8.6, 1.98, QUAY + 1.0, 10.4, 2.0, QUAY + 2.0)
        boxp('sign', 8.3, 1.95, QUAY + 2.05, 10.7, 1.97, QUAY + 2.35)
        text('GONDOLE', (9.5, 1.94, QUAY + 2.2), '-y', 0.22, 'sign_txt')
        for x in (-10.0, -4.0, 2.0):
            boxp('wood', x - 0.9, 3.0, QUAY + 0.42, x + 0.9, 3.4, QUAY + 0.47)
            for dx in (-0.8, 0.8): boxp('iron', x + dx - 0.03, 3.05, QUAY, x + dx + 0.03, 3.35, QUAY + 0.42)
            boxp('wood', x - 0.9, 3.35, QUAY + 0.47, x + 0.9, 3.42, QUAY + 0.9)
    for x in (-16.0, 0.0, 16.0): lamp_post(x, 1.2)
    return 21.0, 5.0

# ------------------------------------------------------------------ export
def write_ext(path, objs):
    bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get()
    chunks = []
    for ob in objs:
        mname = ob['mat']
        code, rgb = EXT[mname] if mname in EXT else (-1.0 - min(0.9, lib.MAT[mname]['gloss']), lib.MAT[mname]['srgb'])
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg), depsgraph=dg); me.transform(ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles(); n = len(me.loop_triangles)
        if n == 0: continue
        arr = np.zeros((n * 3, 12), np.float32); k = 0
        for t in me.loop_triangles:
            nr = t.normal
            for vi in t.vertices:
                co = me.vertices[vi].co
                arr[k, 0:3] = co; arr[k, 3:6] = nr
                # texture coordinates for the city layers: metres, on the face's dominant plane
                ax = abs(nr.x); ay = abs(nr.y)
                arr[k, 6:8] = ((co.y, co.z) if ax > max(ay, abs(nr.z)) else ((co.x, co.z) if ay > abs(nr.z) else (co.x, co.y)))
                arr[k, 8] = code; arr[k, 9:12] = rgb; k += 1
        chunks.append(arr)
    a = np.concatenate(chunks)
    a = zfight.fix_all(a)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    print('EXPORT', os.path.basename(path), len(a) // 3, 'tris', flush=True)
    return len(a) // 3

# where each piece goes (the canal edge, from the map's land mask; see docs/rialto.md): name, builder, x, y, rot deg
PIECES = [('rialto_pescheria', pescheria, -349.15, 644.96, 140.3),
          ('rialto_erbaria', erbaria, -253.0, 540.0, 112.0),
          ('rialto_rivavin', riva_vin, -305.0, 420.0, 42.3),
          ('rialto_rivaferro', riva_ferro, -241.0, 420.0, 233.0)]
lines = []; stats = []
for name, fn, x, y, rot in PIECES:
    tri = []
    for detail in (True, False):
        lib.ACC.clear(); lib.TEXTS.clear(); lib.OBJS.clear()
        coll = bpy.data.collections.new(name + ('' if detail else '_lod')); bpy.context.scene.collection.children.link(coll)
        lib.GAME[0] = coll; DET[0] = detail; R.seed(hash(name) % 1000)
        hl, hw = fn()
        build_objects(coll)
        tri.append(write_ext(os.path.join(OUT, name + ('' if detail else '_lod') + '.mesh'), lib.OBJS))
        for o in list(coll.objects): bpy.data.objects.remove(o)
    # no exclusion zone: nothing of the city's is replaced, the pieces stand on open quays and water
    lines.append('%s %.2f %.2f %.2f' % (name, x, y, rot))
    stats.append('%s full %d tris, lod %d tris' % (name, tri[0], tri[1]))
open(os.path.join(OUT, 'landmark_lines.txt'), 'w').write('\n'.join(lines) + '\n')
open(os.path.join(OUT, 'stats.txt'), 'w').write('\n'.join(stats) + '\n')
print('\n'.join(lines)); print('\n'.join(stats))
