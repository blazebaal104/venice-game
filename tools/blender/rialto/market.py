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
em('istria', 15, (1.0, 1.0, 0.98)); em('istria_worn', 16, (1.0, 1.0, 1.0)); em('brick', 14, (0.96, 0.86, 0.78)); em('brick_old', 11, (1.0, 1.0, 1.0))
em('plaster_red', 2, (0.86, 0.52, 0.42)); em('plaster_ochre', 2, (0.96, 0.80, 0.58)); em('roof', 19, (2.10, 1.12, 0.66)); em('masegni', 22, (1.0, 1.0, 1.0))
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

def ringed_bay(xa, xb, z0, rise, ztop, y0, y1, n, side=0.42):
    """as arch_bay, in brick with a moulded ring of Istrian stone round the arch, a hand proud of the wall (Rupolo's hall)"""
    pts = arch_pts(xa, xb, z0, rise, n); cx = (xa + xb) / 2; w = .30
    def out(i, d):
        a = pts[max(0, i - 1)]; b = pts[min(len(pts) - 1, i + 1)]; tx, tz = b[0] - a[0], b[1] - a[1]
        if i in (0, len(pts) - 1): return (pts[i][0] + (-d if i == 0 else d), z0)
        L = math.hypot(tx, tz) or 1; return (pts[i][0] - tz / L * d, pts[i][1] + tx / L * d)
    arch = [out(i, w) for i in range(len(pts))]
    apex = max(q[1] for q in pts) + w * 1.45; k = len(arch) // 2; arch[k] = (cx, apex)
    for face, yy, sg in ((0, y0, -1), (1, y1, 1)):
        f = lambda *v: quad(*v) if sg < 0 else quad(v[0], *v[1:][::-1])
        for i in range(len(pts) - 1):
            (x0, za), (x1, zb) = pts[i], pts[i + 1]; (u0, wa), (u1, wb) = arch[i], arch[i + 1]; yp = yy + sg * .07
            f('istria', (x0, yp, za), (x1, yp, zb), (u1, yp, wb), (u0, yp, wa))
            if DET[0]:
                f('istria', (u0, yp, wa), (u1, yp, wb), (u1, yy, wb), (u0, yy, wa)); ym = yy + sg * .115; g = lambda i, d: out(i, d) if i != k else (cx, max(q[1] for q in pts) + d * 1.45)
                a, b, c, d = g(i, .20), g(i + 1, .20), g(i + 1, .29), g(i, .29); f('istria', (a[0], ym, a[1]), (b[0], ym, b[1]), (c[0], ym, c[1]), (d[0], ym, d[1])); f('istria', (a[0], yp, a[1]), (b[0], yp, b[1]), (b[0], ym, b[1]), (a[0], ym, a[1])); f('istria', (d[0], ym, d[1]), (c[0], ym, c[1]), (c[0], yp, c[1]), (d[0], yp, d[1]))
            f('brick', (u0, yy, wa), (u1, yy, wb), (u1, yy, ztop), (u0, yy, ztop))
        for q, e in ((xa - w, xa - side), (xb + side, xb + w)): f('brick', (min(q, e), yy, z0), (max(q, e), yy, z0), (max(q, e), yy, ztop), (min(q, e), yy, ztop))
    for (x0, za), (x1, zb) in zip(pts, pts[1:]): quad('istria', (x0, y0 - .07, za), (x0, y1 + .07, za), (x1, y1 + .07, zb), (x1, y0 - .07, zb))

def capital(x, y, z0, r):
    """a Gothic capital: a ring, a bell with two rows of leaves turned over at the tips, a moulded abacus"""
    cyl('istria', (x, y, z0), (x, y, z0 + .06), r * 1.14, segs=14); cyl('istria', (x, y, z0 + .06), (x, y, z0 + .46), r * 1.0, segs=14, r1=r * 1.34)
    for row, (zb, zt, rb, rt, n) in enumerate(((.06, .27, 1.02, 1.36, 8), (.20, .45, 1.12, 1.60, 8))):
        for k in range(n):
            a = 2 * math.pi * (k + .5 * row) / n; c, s_ = math.cos(a), math.sin(a); hw = r * .34
            P = lambda rr, w, z: (x + c * rr * r - s_ * w, y + s_ * rr * r + c * w, z0 + z)
            quad('istria', P(rb, -hw * .8, zb), P(rb, hw * .8, zb), P(rb * 1.12, hw, (zb + zt) / 2), P(rb * 1.12, -hw, (zb + zt) / 2))
            quad('istria', P(rb * 1.12, -hw, (zb + zt) / 2), P(rb * 1.12, hw, (zb + zt) / 2), P(rt, hw * .55, zt), P(rt, -hw * .55, zt)); quad('istria', P(rt, -hw * .55, zt), P(rt, hw * .55, zt), P(rt * 1.02, hw * .3, zt - .07), P(rt * 1.02, -hw * .3, zt - .07))
    boxp('istria', x - r * 1.45, y - r * 1.45, z0 + .46, x + r * 1.45, y + r * 1.45, z0 + .53); boxp('istria', x - r * 1.62, y - r * 1.62, z0 + .53, x + r * 1.62, y + r * 1.62, z0 + .64)

def column(x, y, z0, h, r, m='istria'):
    if DET[0]:
        boxp(m, x - r * 1.35, y - r * 1.35, z0, x + r * 1.35, y + r * 1.35, z0 + 0.28)            # plinth
        cyl(m, (x, y, z0 + 0.28), (x, y, z0 + 0.36), r * 1.26, segs=14); cyl(m, (x, y, z0 + 0.36), (x, y, z0 + 0.44), r * 1.12, segs=14)      # the base's two rings
        cyl(m, (x, y, z0 + 0.44), (x, y, z0 + h - 0.64), r, segs=14, r1=r * .93); capital(x, y, z0 + h - 0.64, r * .93)
    else:
        boxp(m, x - r, y - r, z0, x + r, y + r, z0 + h)

def lancet(x, y, z0, w, h, frame='istria', glass='glass', depth=0.25):
    """a pointed window: glass recessed, a stone frame round it (in front of the wall at y, facing -y)"""
    pts = arch_pts(x - w / 2, x + w / 2, z0 + h - w * 0.75, w * 0.75, 6 if DET[0] else 2, k=0.85)
    outline = [(x - w / 2, z0)] + pts + [(x + w / 2, z0)]
    poly(glass, [(px, y - 0.02, pz) for (px, pz) in outline][::-1])
    if DET[0] and frame == 'istria':      # leaded casements: a post, three bars
        boxp('wood', x - .035, y - .055, z0, x + .035, y - .021, z0 + h - .10); [boxp('wood', x - w / 2, y - .05, z0 + q * h - .022, x + w / 2, y - .021, z0 + q * h + .022) for q in (.26, .50, .70)]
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
            ringed_bay(xa, xb, ZS, RISE, ZF - 0.5, yy - 0.35, yy + 0.35, nseg)
            # the bit of wall over the column between two arches
        boxp('brick', X0 - 0.42, yy - 0.35, ZS, X0, yy + 0.35, ZF - 0.5); boxp('brick', X1, yy - 0.35, ZS, X1 + 0.42, yy + 0.35, ZF - 0.5)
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
                quad('brick', (xo, y0_, za), (xo, y1_, zb), (xo, y1_, ZF - 0.5), (xo, y0_, ZF - 0.5))
                quad('brick', (xi, y1_, zb), (xi, y0_, za), (xi, y0_, ZF - 0.5), (xi, y1_, ZF - 0.5))
                quad('istria', (xo, y0_, za), (xi, y0_, za), (xi, y1_, zb), (xo, y1_, zb))
            boxp('brick', xx - 0.35, yb, ZS, xx + 0.35, yb + 0.84, ZF - 0.5)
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
        text('PESCHERIA', (0, Y0 - 0.612, ZF - 0.25), '-y', 0.34, 'sign_txt')      # cut in the string course and painted, no board
        # (the fishmongers' counters are the town's: tools/town/place.py) hanging lamps
        for i in range(bays):
            cx = X0 + (i + 0.5) * bw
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
    # the stalls themselves are the town's (tools/town/place.py): only the lamps are left here
    boxp('istria', -0.2, 1.2, QUAY - 0.3, 0.2, 1.6, QUAY - 0.1)        # (under the paving: the piece only marks the place now)
    if DET[0]: [boxp('istria', x - 0.2, 1.2, QUAY - 0.3, x + 0.2, 1.6, QUAY - 0.1) for x in (-2.0, -1.0, 1.0, 2.0)]
    for x in (-9.0, 9.0): lamp_post(x, 1.4)
    return 19.0, 8.0

def lamp_post(x, y, h=3.8):
    return        # the town's (tools/town/place.py)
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
    boxp('istria', -0.2, 1.2, QUAY - 0.3, 0.2, 1.6, QUAY - 0.1)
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
    boxp('istria', -0.2, 1.2, QUAY - 0.3, 0.2, 1.6, QUAY - 0.1)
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
        for p_ in me.polygons: p_.use_smooth = True
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=.0005); bm.to_mesh(me); bm.free(); me.set_sharp_from_angle(angle=math.radians(34))      # round things are round
        me.calc_loop_triangles(); n = len(me.loop_triangles)
        if n == 0: continue
        arr = np.zeros((n * 3, 12), np.float32); k = 0
        for t in me.loop_triangles:
            nr = t.normal
            for vi, li in zip(t.vertices, t.loops):
                co = me.vertices[vi].co
                arr[k, 0:3] = co; arr[k, 3:6] = me.corner_normals[li].vector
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

def libreria_end():
    """the water end of Sansovino's Libreria on the Molo, that the Piazza's model leaves blank: three bays as along the Piazzetta - a Doric arcade, an Ionic storey of windows
    between little columns, the garlanded frieze, the balustrade. Local x along the wall towards the Piazzetta, y into it, half a metre proud of it"""
    W = 15.2; n = 3; b = W / n; G = QUAY; D = DET[0]; seg = 14 if D else 4; T = .55; St = 'istria'
    def half(x, z0, h, r, kind):          # an engaged column: base, shaft, capital
        if not D: boxp(St, x - r, -r, z0, x + r, 0, z0 + h); return
        boxp(St, x - r * 1.4, -r * 1.4, z0, x + r * 1.4, 0, z0 + r * .5); cyl(St, (x, 0, z0 + r * .5), (x, 0, z0 + r * .95), r * 1.22, segs=16); cyl(St, (x, 0, z0 + r * .95), (x, 0, z0 + h - r * 1.1), r, segs=16, r1=r * .86)
        cyl(St, (x, 0, z0 + h - r * 1.1), (x, 0, z0 + h - r * .95), r * 1.0, segs=16); cyl(St, (x, 0, z0 + h - r * .8), (x, 0, z0 + h - r * .4), r * .9, segs=16, r1=r * 1.25); boxp(St, x - r * 1.35, -r * 1.35, z0 + h - r * .4, x + r * 1.35, 0, z0 + h)
        if kind == 'ion':
            for sg in (-1, 1): cyl(St, (x + sg * r * 1.12, -r * 1.3, z0 + h - r * .62), (x + sg * r * 1.12, 0, z0 + h - r * .62), r * .36, segs=10)
    def arch_wall(x0, x1, z0, z1, xa, xb, zs, open_):       # a wall with a round arch in it, moulded; imposts, keystone; the reveal and what is behind
        pts = arch_pts(xa, xb, zs, 9, seg, k=.5); quad(St, (x0, 0, z0), (xa, 0, z0), (xa, 0, z1), (x0, 0, z1)); quad(St, (xb, 0, z0), (x1, 0, z0), (x1, 0, z1), (xb, 0, z1))
        for (u, a), (v, c) in zip(pts, pts[1:]): quad(St, (u, 0, a), (v, 0, c), (v, 0, z1), (u, 0, z1)); quad(St, (u, 0, a), (u, T, a), (v, T, c), (v, 0, c))
        quad(St, (xa, 0, z0), (xa, 0, zs), (xa, T, zs), (xa, T, z0)); quad(St, (xb, 0, z0), (xb, T, z0), (xb, T, zs), (xb, 0, zs)); cx = (xa + xb) / 2; rr = (xb - xa) / 2
        if D:
            for r0, r1, y in ((1.0, 1.10, -.05), (1.10, 1.19, -.09)):
                for (u, a), (v, c) in zip(pts, pts[1:]):
                    P = lambda q, w, k, yy: (cx + (q - cx) * k, yy, zs + (w - zs) * k); quad(St, P(u, a, r0, y), P(v, c, r0, y), P(v, c, r1, y), P(u, a, r1, y)); quad(St, P(u, a, r1, y), P(v, c, r1, y), P(v, c, r1, 0), P(u, a, r1, 0))
            boxp(St, cx - .17, -.17, zs + rr * .97, cx + .17, 0, zs + rr * 1.27); sphere(St, (cx, -.19, zs + rr * 1.13), .13, segs=8, rings=5)
            for x, sg in ((xa, -1), (xb, 1)): boxp(St, min(x, x + sg * .5) - .0, -.08, zs - .22, max(x, x + sg * .5), T, zs)
            for sg in (-1, 1): sphere(St, (cx + sg * rr * .98, -.02, zs + rr * .88), .24, segs=8, rings=4, squash=.45)      # a figure lying in each spandrel, as far as one sees from the water
        if not open_: poly('dark', [(xa, T, z0), (xb, T, z0)] + [(x, T, z) for x, z in pts[::-1]])
    z1 = G + 5.55; z2 = G + 7.8; z3 = z2 + 5.0; z4 = z2 + 6.6
    for i in range(n):
        x0 = i * b; x1 = x0 + b; cx = x0 + b / 2; w = 1.42
        arch_wall(x0, x1, G, z1, cx - w, cx + w, G + 3.5, i == n - 1)
        if D and i < n - 1:       # a gate of iron and glass in the closed arches
            for k in range(-3, 4): boxp('iron', cx + k * w / 3.5 - .02, T - .08, G, cx + k * w / 3.5 + .02, T - .04, G + 3.5)
            for z in (G + .9, G + 2.2, G + 3.5): boxp('iron', cx - w, T - .09, z - .03, cx + w, T - .03, z + .03)
        # above: the great window between small columns, its balustrade
        w2 = 1.12; arch_wall(x0, x1, z2, z3, cx - w2, cx + w2, z2 + 3.05, False)
        if D:
            for sg in (-1, 1): half(cx + sg * (w2 + .20), z2 + 1.0, 2.05, .13, 'ion'); boxp(St, cx + sg * (w2 + .2) - .2, -.2, z2, cx + sg * (w2 + .2) + .2, 0, z2 + 1.0)
            boxp(St, cx - w2, -.14, z2 + .86, cx + w2, .12, z2 + 1.0); boxp(St, cx - w2, -.12, z2, cx + w2, .1, z2 + .12)
            for k in range(9): x = cx - w2 + (k + .5) * 2 * w2 / 9; cyl(St, (x, -.01, z2 + .12), (x, -.01, z2 + .46), .05, segs=6, r1=.085); cyl(St, (x, -.01, z2 + .46), (x, -.01, z2 + .86), .085, segs=6, r1=.045)
            for k in (-1, 0, 1): boxp('wood', cx + k * w2 * .5 - .035, T - .1, z2 + 1.0, cx + k * w2 * .5 + .035, T - .04, z2 + 3.1 + (1.05 if k == 0 else .85))
            for z in (z2 + 2.1, z2 + 3.05): boxp('wood', cx - w2, T - .1, z - .035, cx + w2, T - .04, z + .035)
    for i in range(n + 1): x = min(max(i * b, .34), W - .34); half(x, G, 5.55, .36, 'dor'); half(x, z2, 5.0, .31, 'ion')
    # the Doric entablature with its triglyphs and roundels; the Ionic one with garlands held by children, oval windows between; the balustrade
    boxp(St, -.05, -.40, z1, W + .05, T, z1 + .5); boxp(St, -.02, -.36, z1 + .5, W + .02, T, z1 + 1.45); boxp(St, -.2, -.62, z1 + 1.45, W + .2, T, z1 + 1.62); boxp(St, -.35, -.88, z1 + 1.62, W + .35, T, z1 + 1.85); boxp(St, -.1, -.42, z1 + 1.85, W + .1, T, z2)
    boxp(St, -.05, -.34, z3, W + .05, T, z3 + .32); boxp(St, -.02, -.30, z3 + .32, W + .02, T, z3 + 1.25); boxp(St, -.2, -.58, z3 + 1.25, W + .2, T, z3 + 1.40); boxp(St, -.35, -.92, z3 + 1.40, W + .35, T, z4)
    if D:
        m = 21
        for k in range(m):
            x = (k + .5) * W / m
            if k % 2 == 0: [boxp(St, x + q - .055, -.42, z1 + .52, x + q + .055, -.36, z1 + 1.43) for q in (-.16, 0, .16)]
            else: cyl(St, (x, -.36, z1 + .98), (x, -.41, z1 + .98), .27, segs=14); cyl(St, (x, -.41, z1 + .98), (x, -.45, z1 + .98), .13, segs=10)
        for k in range(int(W / .34)): x = (k + .5) * .34 + .1; boxp(St, x - .07, -.74, z1 + 1.50, x + .07, -.62, z1 + 1.62); boxp(St, x - .07, -.74, z3 + 1.28, x + .07, -.58, z3 + 1.40)
        for i in range(n):
            cx = (i + .5) * b; N = 14; pts = [(cx + .36 * math.cos(2 * math.pi * q / N), z3 + .79 + .27 * math.sin(2 * math.pi * q / N)) for q in range(N)]; poly('dark', [(x, -.305, z) for x, z in pts])
            for (u, a), (v, c) in zip(pts, pts[1:] + pts[:1]): k = 1.25; quad(St, (u, -.36, a), (v, -.36, c), (cx + (v - cx) * k, -.36, z3 + .79 + (c - z3 - .79) * k), (cx + (u - cx) * k, -.36, z3 + .79 + (a - z3 - .79) * k))
            for sg in (-1, 1):
                for q in range(9): t = q / 8; sphere(St, (cx + sg * (.72 + 1.45 * t), -.33, z3 + 1.02 - .46 * math.sin(math.pi * t)), .105 + .04 * math.sin(math.pi * t), segs=6, rings=4)
                boxp(St, cx + sg * 2.3 - .09, -.42, z3 + .45, cx + sg * 2.3 + .09, -.3, z3 + .95); sphere(St, (cx + sg * 2.3, -.40, z3 + 1.06), .11, segs=8, rings=5)
        boxp(St, 0, -.45, z4, W, -.2, z4 + .14); boxp(St, 0, -.47, z4 + .92, W, -.18, z4 + 1.06)
        for k in range(int(W / .30)):
            x = (k + .5) * .30 + .05
            if min(abs(x - j * b) for j in range(n + 1)) > .3: cyl(St, (x, -.32, z4 + .14), (x, -.32, z4 + .48), .05, segs=6, r1=.095); cyl(St, (x, -.32, z4 + .48), (x, -.32, z4 + .92), .095, segs=6, r1=.045)
        for i in range(n + 1): x = min(max(i * b, .3), W - .3); boxp(St, x - .3, -.55, z4, x + .3, -.05, z4 + 1.14)
    else: boxp(St, 0, -.45, z4, W, -.2, z4 + 1.06)
    return W / 2, 1

# where each piece goes (the canal edge, from the map's land mask; see docs/rialto.md): name, builder, x, y, rot deg
PIECES = [('rialto_pescheria', pescheria, -349.15, 644.96, 140.3),
          ('rialto_erbaria', erbaria, -253.0, 540.0, 112.0),
          ('rialto_rivavin', riva_vin, -305.0, 420.0, 42.3),
          ('rialto_rivaferro', riva_ferro, -241.0, 420.0, 233.0),
          ('libreria_molo', libreria_end, 31.75, -89.09, 23.3)]
if len(sys.argv) > 2: PIECES = [q for q in PIECES if q[0] in sys.argv[1:-1]]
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
