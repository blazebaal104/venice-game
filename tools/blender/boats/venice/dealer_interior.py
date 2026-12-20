"""The boat dealership's interior ("Marina di Sant'Elena - Concessionario nautico"): a Venetian boat hall turned into a
luxury showroom. Modelled here in full, lit in Cycles and the light BAKED into the vertex colours (diffuse direct +
indirect x albedo), so the phone only has to add the speculars and the water.

Layout (metres, x along the hall: the water gate at +x, the back wall at -x; y across; z up; water at z = 0, the
showroom floor at FLOOR):
  - a basin down the middle from the gate (your boat glides in and turns into the check-in berth by the gate), the barchino, the topa,
    the topetta and the cofano moored along its sides on floating pontoons with LED-lit edges
  - the floor either side: six boats on padded cradles and lit podiums with an info totem each
  - at the back: the Albatro 28 Race on a raised turntable under the spotlights (the turntable is its own mesh: it turns)
  - reception desk with computers, brochures and a model boat in a glass case; a wall of framed photos; posters and the
    brand wall; the engine wall with outboards on stands and the price board; glass cabinets of accessories; a lounge
    with leather chairs, the coffee machine and magazines; plants; track lights, pendants and sconces; a glazed office
    on a steel mezzanine with its stair; model boats hanging from the trusses; signs in Italian and English; clutter
  - brick walls over a plaster dado, terrazzo floor with green-marble bands, timber roof trusses and boarded ceiling
    with a glazed ridge, tall arched windows and the gate open onto a dusk lagoon
Outputs (OUT): interior_hi.mesh / interior_lo.mesh (+ _glass), turntable.mesh, shafts.mesh (fake light shafts, drawn
additively), layout.txt (where each boat stands), photos.
Material codes in the game mesh attr.x: -1-gloss as usual; 11 terrazzo, 12 brick, 13 wood, 14 marble, 15 emissive
(unlit: windows, screens, LEDs, lamps) - the game shader adds its own procedural detail on 11..14.
  python3 dealer_interior.py OUTDIR BOATMESHDIR [--norender] [--nobake]"""
import math, os, sys, struct, zlib, random
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import bpy, bmesh
import numpy as np
from mathutils import Vector, Matrix

args = [a for a in sys.argv[1:] if not a.startswith('-')]
OUT = os.path.abspath(args[0] if args else 'out'); BOATS = os.path.abspath(args[1] if len(args) > 1 else OUT)
os.makedirs(OUT, exist_ok=True)
BAKE = '--nobake' not in sys.argv
rnd = random.Random(11)

HL, HW = 36.0, 19.0              # half length / half width of the hall (inside the walls; bigger than the outside:
                                 # the two are never seen together)
FLOOR = 0.90
EAVE, RIDGE = 10.5, 15.0
BX0, BX1, BHW = -8.0, HL, 9.0    # the basin: x from BX0 to the gate, half width
BERTH = (24.0, -6.3, math.pi)    # your boat's berth: alongside the check-in pontoon by the gate, bow to the back
GATE_W, GATE_H = 13.0, 7.6
CELL = 0.9                       # bake density of the big surfaces (metres per vertex)

bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene

# ------------------------------------------------------------------ materials: (name) -> (srgb, rough, metal, code, gloss, emit)
MAT = {}
def lin(c): return tuple(x ** 2.2 for x in c)
def mat(name, srgb, rough=0.5, metal=0.0, code=0, gloss=None, emit=0.0, alpha=1.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    p = m.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin(srgb), 1)
    p.inputs['Roughness'].default_value = rough; p.inputs['Metallic'].default_value = metal
    if emit:
        p.inputs['Emission Color'].default_value = (*lin(srgb), 1); p.inputs['Emission Strength'].default_value = emit
    if alpha < 1.0:
        p.inputs['Alpha'].default_value = alpha; p.inputs['Transmission Weight'].default_value = 0.8
    g = gloss if gloss is not None else max(0.0, 1.0 - rough)
    MAT[name] = dict(mat=m, srgb=srgb, gloss=min(0.95, g), code=code, emit=emit > 0, emitk=emit, glass=alpha < 1.0)
    return m
mat('terrazzo', (0.74, 0.70, 0.64), rough=0.25, code=11, gloss=0.55)
mat('marble_green', (0.10, 0.24, 0.19), rough=0.15, code=14, gloss=0.7)
mat('marble_white', (0.90, 0.89, 0.86), rough=0.15, code=14, gloss=0.7)
mat('istria', (0.88, 0.86, 0.80), rough=0.5)
mat('brick', (0.60, 0.29, 0.19), rough=0.85, code=12, gloss=0.08)
mat('plaster', (0.90, 0.85, 0.74), rough=0.8)
mat('plaster_dark', (0.30, 0.20, 0.15), rough=0.7)
mat('timber', (0.42, 0.27, 0.15), rough=0.55, code=13, gloss=0.3)
mat('boards', (0.55, 0.38, 0.22), rough=0.6, code=13, gloss=0.25)
mat('walnut', (0.30, 0.17, 0.09), rough=0.3, code=13, gloss=0.6)
mat('teak', (0.58, 0.40, 0.21), rough=0.5, code=13, gloss=0.35)
mat('steel', (0.62, 0.64, 0.66), rough=0.3, metal=1.0, gloss=0.7)
mat('chrome', (0.92, 0.93, 0.95), rough=0.06, metal=1.0, gloss=0.95)
mat('black_steel', (0.06, 0.06, 0.07), rough=0.4, metal=0.8, gloss=0.5)
mat('matte_black', (0.04, 0.04, 0.045), rough=0.8)
mat('gloss_black', (0.03, 0.03, 0.035), rough=0.1, gloss=0.85)
mat('white_gloss', (0.94, 0.94, 0.93), rough=0.12, gloss=0.8)
mat('carpet', (0.10, 0.12, 0.16), rough=0.95)
mat('leather', (0.36, 0.18, 0.09), rough=0.4, gloss=0.4)
mat('leather_cream', (0.88, 0.82, 0.70), rough=0.45, gloss=0.35)
mat('fabric_blue', (0.08, 0.16, 0.30), rough=0.9)
mat('basin_wall', (0.38, 0.36, 0.33), rough=0.8)
mat('basin_floor', (0.05, 0.07, 0.07), rough=0.9)
mat('pontoon_deck', (0.50, 0.36, 0.22), rough=0.6, code=13, gloss=0.3)
mat('pontoon_float', (0.14, 0.15, 0.16), rough=0.6)
mat('rubber', (0.05, 0.05, 0.05), rough=0.8)
mat('orange', (0.95, 0.42, 0.06), rough=0.6)
mat('red', (0.75, 0.08, 0.07), rough=0.5)
mat('yellow', (0.95, 0.75, 0.10), rough=0.5)
mat('blue_paint', (0.08, 0.20, 0.45), rough=0.4)
mat('green_leaf', (0.13, 0.32, 0.12), rough=0.7)
mat('green_leaf2', (0.20, 0.42, 0.16), rough=0.7)
mat('terracotta', (0.62, 0.30, 0.18), rough=0.8)
mat('paper', (0.95, 0.94, 0.90), rough=0.8)
mat('rope', (0.85, 0.80, 0.66), rough=0.95)
mat('gold', (0.85, 0.66, 0.30), rough=0.25, metal=1.0, gloss=0.8)
mat('navy', (0.06, 0.10, 0.22), rough=0.4, gloss=0.5)
# emissive (code 15: drawn as they are)
mat('dusk', (1.0, 0.62, 0.38), rough=1.0, code=15, emit=3.0)
mat('dusk_high', (0.40, 0.42, 0.66), rough=1.0, code=15, emit=2.2)
mat('dusk_water', (0.30, 0.26, 0.36), rough=1.0, code=15, emit=1.0)
mat('lamp_warm', (1.0, 0.86, 0.62), rough=1.0, code=15, emit=12.0)
mat('led_cool', (0.75, 0.92, 1.0), rough=1.0, code=15, emit=10.0)
mat('led_gold', (1.0, 0.78, 0.40), rough=1.0, code=15, emit=8.0)
mat('screen', (0.10, 0.45, 0.80), rough=1.0, code=15, emit=3.0)
mat('screen_warm', (0.95, 0.55, 0.25), rough=1.0, code=15, emit=3.0)
mat('sign_glow', (1.0, 0.95, 0.85), rough=1.0, code=15, emit=6.0)
mat('exit_green', (0.10, 0.85, 0.35), rough=1.0, code=15, emit=6.0)
mat('photo_a', (0.20, 0.45, 0.62), rough=0.4, code=15, emit=0.6)
mat('photo_b', (0.70, 0.45, 0.30), rough=0.4, code=15, emit=0.6)
mat('photo_c', (0.25, 0.55, 0.40), rough=0.4, code=15, emit=0.6)
mat('poster_a', (0.10, 0.62, 0.30), rough=0.4, code=15, emit=0.8)
mat('poster_b', (0.08, 0.22, 0.55), rough=0.4, code=15, emit=0.8)
mat('glass', (0.62, 0.70, 0.72), rough=0.02, gloss=0.95, alpha=0.18)

# ------------------------------------------------------------------ geometry accumulators: one object per material and tier
class Acc:
    def __init__(self): self.v = []; self.f = []
ACC = {}            # (material, tier) -> Acc ; tier 'core' (both tiers) or 'detail' (hi only)
TIER = ['core']
def acc(m): return ACC.setdefault((m, TIER[0]), Acc())
def poly(m, pts):
    a = acc(m); b = len(a.v); a.v.extend([tuple(p) for p in pts]); a.f.append(tuple(range(b, b + len(pts))))
def quad_grid(m, p0, du, dv, nu, nv):
    """a flat patch p0 + u*du + v*dv, subdivided nu x nv (density for the light bake)"""
    a = acc(m); b = len(a.v)
    p0 = Vector(p0); du = Vector(du); dv = Vector(dv)
    for j in range(nv + 1):
        for i in range(nu + 1):
            a.v.append(tuple(p0 + du * (i / nu) + dv * (j / nv)))
    for j in range(nv):
        for i in range(nu):
            q = b + j * (nu + 1) + i
            a.f.append((q, q + 1, q + nu + 2, q + nu + 1))
def box(m, c, h, rz=0.0, rx=0.0, ry=0.0, sub=1):
    R = (Matrix.Rotation(rz, 3, 'Z') @ Matrix.Rotation(ry, 3, 'Y') @ Matrix.Rotation(rx, 3, 'X'))
    c = Vector(c); hx, hy, hz = h
    P = lambda x, y, z: tuple(c + R @ Vector((x, y, z)))
    if sub <= 1:
        a = acc(m); b = len(a.v)
        a.v.extend([P(-hx, -hy, -hz), P(hx, -hy, -hz), P(hx, hy, -hz), P(-hx, hy, -hz), P(-hx, -hy, hz), P(hx, -hy, hz), P(hx, hy, hz), P(-hx, hy, hz)])
        for f in ((0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)):
            a.f.append(tuple(b + i for i in f))
    else:
        for (o, du, dv) in (((-hx, -hy, -hz), (0, 2 * hy, 0), (2 * hx, 0, 0)), ((-hx, -hy, hz), (2 * hx, 0, 0), (0, 2 * hy, 0)),
                            ((-hx, -hy, -hz), (2 * hx, 0, 0), (0, 0, 2 * hz)), ((hx, -hy, -hz), (0, 2 * hy, 0), (0, 0, 2 * hz)),
                            ((hx, hy, -hz), (-2 * hx, 0, 0), (0, 0, 2 * hz)), ((-hx, hy, -hz), (0, -2 * hy, 0), (0, 0, 2 * hz))):
            du_ = R @ Vector(du); dv_ = R @ Vector(dv)
            nu = max(1, int(du_.length / 0.6)); nv = max(1, int(dv_.length / 0.6))
            quad_grid(m, c + R @ Vector(o), du_, dv_, nu, nv)
def cyl(m, p0, p1, r, segs=12, caps=True, r1=None):
    p0 = Vector(p0); p1 = Vector(p1); d = (p1 - p0); L = d.length
    if L < 1e-6: return
    t = d / L; ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0))
    nn = t.cross(ref).normalized(); bb = t.cross(nn)
    r1 = r if r1 is None else r1
    a = acc(m); b = len(a.v)
    for (c, rr) in ((p0, r), (p1, r1)):
        for k in range(segs):
            an = 2 * math.pi * k / segs
            a.v.append(tuple(c + rr * (math.cos(an) * nn + math.sin(an) * bb)))
    for k in range(segs):
        k2 = (k + 1) % segs; a.f.append((b + k, b + k2, b + segs + k2, b + segs + k))
    if caps:
        a.f.append(tuple(b + k for k in range(segs))[::-1]); a.f.append(tuple(b + segs + k for k in range(segs)))
def tube(m, pts, r, segs=8, closed=False):
    for i in range(len(pts) - 1 + (1 if closed else 0)):
        cyl(m, pts[i], pts[(i + 1) % len(pts)], r, segs, caps=False)
def torus(m, c, R, r, axis='z', segs=(20, 8)):
    a = acc(m); b = len(a.v)
    for i in range(segs[0]):
        u = 2 * math.pi * i / segs[0]
        for j in range(segs[1]):
            v = 2 * math.pi * j / segs[1]
            x = (R + r * math.cos(v)) * math.cos(u); y = (R + r * math.cos(v)) * math.sin(u); z = r * math.sin(v)
            p = (x, y, z) if axis == 'z' else ((z, x, y) if axis == 'x' else (x, z, y))
            a.v.append((c[0] + p[0], c[1] + p[1], c[2] + p[2]))
    for i in range(segs[0]):
        for j in range(segs[1]):
            i2 = (i + 1) % segs[0]; j2 = (j + 1) % segs[1]
            a.f.append((b + i * segs[1] + j, b + i2 * segs[1] + j, b + i2 * segs[1] + j2, b + i * segs[1] + j2))
def disc(m, c, r, z, segs=48, rings=6):
    a = acc(m); b = len(a.v)
    a.v.append((c[0], c[1], z))
    for q in range(1, rings + 1):
        rr = r * q / rings
        for k in range(segs): a.v.append((c[0] + rr * math.cos(2 * math.pi * k / segs), c[1] + rr * math.sin(2 * math.pi * k / segs), z))
    for k in range(segs): a.f.append((b, b + 1 + k, b + 1 + (k + 1) % segs))
    for q in range(1, rings):
        o0 = b + 1 + (q - 1) * segs; o1 = b + 1 + q * segs
        for k in range(segs): a.f.append((o0 + k, o1 + k, o1 + (k + 1) % segs, o0 + (k + 1) % segs))
TEXTS = []          # (text, matrix, size, material, tier)
def text(s, loc, facing, size, m, depth=0.01, align='CENTER'):
    """facing: the direction the text faces (its normal), one of +x -x +y -y"""
    rots = {'+x': Matrix(((0, 0, 1), (1, 0, 0), (0, 1, 0))), '-x': Matrix(((0, 0, -1), (-1, 0, 0), (0, 1, 0))),
            '-y': Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0))), '+y': Matrix(((-1, 0, 0), (0, 0, 1), (0, 1, 0))), '+z': Matrix.Identity(3)}
    TEXTS.append((s, Matrix.Translation(loc) @ rots[facing].to_4x4(), size, m, TIER[0], depth, align))

# ================================================================== the building
TIER[0] = 'core'
# --- floor: terrazzo field in panels separated by green marble bands, around the basin
def floor_rect(x0, x1, y0, y1, m='terrazzo'):
    nu = max(1, int((x1 - x0) / CELL)); nv = max(1, int((y1 - y0) / CELL))
    quad_grid(m, (x0, y0, FLOOR), (x1 - x0, 0, 0), (0, y1 - y0, 0), nu, nv)
BAND = 0.28
floor_rect(-HL, BX0 - BAND, -HW, HW)                                      # back area
quad_grid('marble_green', (BX0 - BAND, -HW, FLOOR + 0.005), (BAND, 0, 0), (0, 2 * HW, 0), 1, 40)
for s in (1, -1):
    y0, y1 = (BHW + 0.40 + BAND, HW) if s > 0 else (-HW, -BHW - 0.40 - BAND)
    floor_rect(BX0, HL, y0, y1)
    yb = BHW + 0.40 if s > 0 else -BHW - 0.40 - BAND
    quad_grid('marble_green', (BX0, yb, FLOOR + 0.005), (HL - BX0, 0, 0), (0, BAND, 0), 40, 1)
for k in range(1, int(2 * HL / 4.4) + 1):                                # cross bands making panels
    x = -HL + k * 4.4
    if x > HL - 0.5: break
    if x < BX0 - BAND:
        quad_grid('marble_green', (x, -HW, FLOOR + 0.008), (0.10, 0, 0), (0, 2 * HW, 0), 1, 30)
    else:
        for s in (1, -1):
            y0 = BHW + 0.40 + BAND if s > 0 else -HW
            quad_grid('marble_green', (x, y0, FLOOR + 0.008), (0.10, 0, 0), (0, HW - BHW - 0.40 - BAND, 0), 1, 8)
# --- the basin: Istrian-stone coping, stone walls down into the water, a dark bottom
for s in (1, -1):
    box('istria', ((BX0 + HL) / 2, s * (BHW + 0.20), FLOOR - 0.06), ((HL - BX0) / 2, 0.20, 0.08), sub=2)
    quad_grid('basin_wall', (BX0, s * BHW, -2.0), (HL - BX0, 0, 0), (0, 0, FLOOR - 0.15 + 2.0), 30, 3)
box('istria', (BX0 - 0.20, 0, FLOOR - 0.06), (0.20, BHW + 0.40, 0.08), sub=2)
quad_grid('basin_wall', (BX0, -BHW, -2.0), (0, 2 * BHW, 0), (0, 0, FLOOR - 0.15 + 2.0), 12, 3)
quad_grid('basin_floor', (BX0, -BHW, -2.0), (HL - BX0 + 6, 0, 0), (0, 2 * BHW, 0), 12, 6)
# --- walls: brick over a plaster dado with a stone string course; tall arched windows on both long walls
def arched_window_holes(xs, half_w, sill, top):
    return [(x - half_w, x + half_w, sill, top) for x in xs]
WINX = [-28.0, -19.0, -10.0, -1.0, 8.0, 17.0, 26.0]
WIN_HW, WIN_SILL, WIN_TOP = 1.6, FLOOR + 2.2, FLOOR + 8.4
def wall_with_windows(side):
    y = side * HW
    # wall as columns between the windows (+ above them), in 0.6 m cells for the bake
    edges = [-HL] + sum([[x - WIN_HW, x + WIN_HW] for x in WINX], []) + [HL]
    for i in range(0, len(edges) - 1):
        xa, xb = edges[i], edges[i + 1]
        in_win = i % 2 == 1
        z0 = FLOOR - 0.05
        segs = [(z0, FLOOR + 1.25, 'plaster'), (FLOOR + 1.25, FLOOR + 1.40, 'istria'), (FLOOR + 1.40, EAVE, 'brick')]
        for (za, zb, m) in segs:
            if in_win:
                # under the sill, and above the arch's springing (the arch itself is cut below)
                for (wa, wb) in ((za, min(zb, WIN_SILL)), (max(za, WIN_TOP), zb)):
                    if wb - wa > 0.01:
                        p0 = (xa, y, wa) if side < 0 else (xb, y, wa)
                        du = (xb - xa, 0, 0) if side < 0 else (xa - xb, 0, 0)
                        quad_grid(m, p0, du, (0, 0, wb - wa), max(1, int((xb - xa) / CELL)), max(1, int((wb - wa) / CELL)))
            else:
                p0 = (xa, y, za) if side < 0 else (xb, y, za)
                du = (xb - xa, 0, 0) if side < 0 else (xa - xb, 0, 0)
                quad_grid(m, p0, du, (0, 0, zb - za), max(1, int((xb - xa) / CELL)), max(1, int((zb - za) / CELL)))
    for x in WINX:
        # the round head of the window: brick spandrels between the arch and a square frame, stone archivolt
        r = WIN_HW; zc = WIN_TOP - r
        for k in range(16):
            a0 = math.pi * k / 16; a1 = math.pi * (k + 1) / 16
            pa = (x + r * math.cos(a0), zc + r * math.sin(a0)); pb = (x + r * math.cos(a1), zc + r * math.sin(a1))
            qa = (x + r * (1 if math.cos(a0) > 0 else -1) if k < 8 else x - r, WIN_TOP)
            corner_a = (x + (r if a0 < math.pi / 2 else -r), WIN_TOP)
            pts = [(pa[0], y, pa[1]), (pb[0], y, pb[1]), (corner_a[0], y, WIN_TOP)] if k != 7 else [(pa[0], y, pa[1]), (pb[0], y, pb[1]), (x, y, WIN_TOP), (x + r, y, WIN_TOP)]
            if k == 8: pts = [(pa[0], y, pa[1]), (pb[0], y, pb[1]), (x - r, y, WIN_TOP), (x, y, WIN_TOP)]
            poly('brick', pts if side > 0 else pts[::-1])
            # archivolt ring
            ra = r + 0.16
            ring = [(x + r * math.cos(a0), y - side * 0.02, zc + r * math.sin(a0)), (x + ra * math.cos(a0), y - side * 0.02, zc + ra * math.sin(a0)),
                    (x + ra * math.cos(a1), y - side * 0.02, zc + ra * math.sin(a1)), (x + r * math.cos(a1), y - side * 0.02, zc + r * math.sin(a1))]
            poly('istria', ring if side < 0 else ring[::-1])
        # the window reveal (depth), the sill, the glazing bars, the dusk sky behind
        box('istria', (x, y - side * 0.10, WIN_SILL - 0.06), (WIN_HW + 0.12, 0.16, 0.06))
        TIER[0] = 'detail'
        for k in range(1, 4):
            cyl('black_steel', (x - WIN_HW + k * WIN_HW / 2, y + side * 0.15, WIN_SILL), (x - WIN_HW + k * WIN_HW / 2, y + side * 0.15, WIN_TOP - WIN_HW + WIN_HW * math.sin(math.acos(abs(k - 2) / 2)) - 0.05), 0.025, 6)
        for zz in (WIN_SILL + 1.4, WIN_SILL + 2.8, WIN_SILL + 4.2):
            cyl('black_steel', (x - WIN_HW, y + side * 0.15, zz), (x + WIN_HW, y + side * 0.15, zz), 0.025, 6)
        TIER[0] = 'core'
        poly('glass', [(x - WIN_HW, y + side * 0.15, WIN_SILL), (x + WIN_HW, y + side * 0.15, WIN_SILL), (x + WIN_HW, y + side * 0.15, zc)] +
             [(x + r * math.cos(math.pi * q / 12), y + side * 0.15, zc + r * math.sin(math.pi * q / 12)) for q in range(1, 12)] + [(x - WIN_HW, y + side * 0.15, zc)])
        # side reveals
        for sx in (-1, 1):
            quad_grid('brick', (x + sx * WIN_HW, y, WIN_SILL), (0, side * 0.6, 0), (0, 0, WIN_TOP - WIN_HW - WIN_SILL), 1, 6)
wall_with_windows(1); wall_with_windows(-1)
# back wall (x = -HL): plaster below, brick above
quad_grid('plaster', (-HL, HW, FLOOR - 0.05), (0, -2 * HW, 0), (0, 0, 1.30), int(2 * HW / CELL), 2)
quad_grid('istria', (-HL + 0.01, HW, FLOOR + 1.25), (0, -2 * HW, 0), (0, 0, 0.15), int(2 * HW / CELL), 1)
quad_grid('brick', (-HL, HW, FLOOR + 1.40), (0, -2 * HW, 0), (0, 0, EAVE - FLOOR - 1.40), int(2 * HW / CELL), int((EAVE - FLOOR) / CELL))
for (xw, s) in ((-HL, 1), (HL, -1)):            # the gables up to the ridge
    nb = 20
    for k in range(nb):
        y0 = -HW + 2 * HW * k / nb; y1 = -HW + 2 * HW * (k + 1) / nb
        z0 = EAVE + (RIDGE - EAVE) * (1 - abs(y0) / HW); z1 = EAVE + (RIDGE - EAVE) * (1 - abs(y1) / HW)
        pts = [(xw, y0, EAVE), (xw, y1, EAVE), (xw, y1, z1), (xw, y0, z0)]
        poly('brick', pts if s > 0 else pts[::-1])
# gate wall (x = +HL): the great water gate over the basin, brick either side, a stone archivolt
r = GATE_W / 2; zc = FLOOR + GATE_H - r
for s in (1, -1):
    ya, yb = s * (GATE_W / 2), s * HW
    for (za, zb, m) in ((FLOOR - 0.05 - 2.0, FLOOR + 1.25, 'plaster'), (FLOOR + 1.25, FLOOR + 1.40, 'istria'), (FLOOR + 1.40, EAVE, 'brick')):
        p0 = (HL, ya, za) if s < 0 else (HL, yb, za)
        quad_grid(m, p0, (0, (yb - ya) if s < 0 else (ya - yb), 0), (0, 0, zb - za), 12, max(1, int((zb - za) / CELL)))
for k in range(24):              # above the arch: brick spandrels to the eave
    a0 = math.pi * k / 24; a1 = math.pi * (k + 1) / 24
    p0 = (HL, r * math.cos(a0), zc + r * math.sin(a0)); p1 = (HL, r * math.cos(a1), zc + r * math.sin(a1))
    poly('brick', [p1, p0, (HL, p0[1], EAVE), (HL, p1[1], EAVE)])
    ra = r + 0.35
    poly('istria', [(HL - 0.03, r * math.cos(a1), zc + r * math.sin(a1)), (HL - 0.03, r * math.cos(a0), zc + r * math.sin(a0)),
                     (HL - 0.03, ra * math.cos(a0), zc + ra * math.sin(a0)), (HL - 0.03, ra * math.cos(a1), zc + ra * math.sin(a1))])
for s in (1, -1):
    box('istria', (HL - 0.15, s * (GATE_W / 2 + 0.18), (FLOOR + zc) / 2 - 0.9), (0.18, 0.18, (zc - FLOOR) / 2 + 1.0), sub=2)
box('istria', (HL - 0.2, 0, zc + r + 0.25), (0.22, 0.35, 0.45))                # keystone
# --- the roof: boarded ceiling on both slopes, a glazed strip at the ridge, timber trusses every 4 m
for s in (1, -1):
    p0 = Vector((-HL, s * HW, EAVE)); p1 = Vector((-HL, s * 1.4, RIDGE - (RIDGE - EAVE) * 1.4 / HW))
    nb_ = int(2 * HL / CELL); nr_ = int((p1 - p0).length / CELL)
    if s > 0: quad_grid('boards', tuple(p0), (2 * HL, 0, 0), tuple(p1 - p0), nb_, nr_)
    else: quad_grid('boards', tuple(p1), (2 * HL, 0, 0), tuple(p0 - p1), nb_, nr_)
    zr = RIDGE - (RIDGE - EAVE) * 1.4 / HW
    poly('glass', [(-HL, s * 1.4, zr), (HL, s * 1.4, zr), (HL, 0, RIDGE), (-HL, 0, RIDGE)])
for k in range(int(2 * HL / 4.0)):
    x = -HL + 2.0 + k * 4.0
    box('timber', (x, 0, EAVE - 0.25), (0.16, HW - 0.05, 0.24), sub=2)                     # tie beam
    box('timber', (x, 0, (EAVE + RIDGE) / 2 - 0.2), (0.13, 0.13, (RIDGE - EAVE) / 2 - 0.1))   # king post
    for s in (1, -1):
        a = Vector((x, s * (HW - 0.2), EAVE - 0.05)); b = Vector((x, 0, RIDGE - 0.35))
        cyl('timber', a, b, 0.16, 4)                                                       # principal rafter (square-ish)
        m_ = (a + b) / 2
        cyl('timber', (x, 0, EAVE - 0.05), tuple(m_), 0.10, 4)                              # strut
        TIER[0] = 'detail'
        for q in range(3):
            pa = a.lerp(b, 0.15 + q * 0.3)
            box('black_steel', tuple(pa), (0.16, 0.05, 0.05))                              # iron straps
        TIER[0] = 'core'
for s in (1, -1):        # purlins
    for q in range(1, 4):
        yq = s * HW * (1 - q / 4); zq = EAVE + (RIDGE - EAVE) * q / 4 - 0.25
        box('timber', (0, yq, zq), (HL, 0.10, 0.12))

# ================================================================== showroom furniture and displays
DISP = []      # (boat mesh, x, y, z, heading, kind)
# --- the basin: two floating pontoons along the sides with LED edges, cleats, fenders; four boats moored
for s in (1, -1):
    yc = s * (BHW - 0.9)
    box('pontoon_deck', ((BX0 + 0.5 + HL - 1) / 2, yc, 0.42), ((HL - 1 - BX0 - 0.5) / 2, 0.8, 0.05), sub=2)
    box('pontoon_float', ((BX0 + 0.5 + HL - 1) / 2, yc, 0.22), ((HL - 1 - BX0 - 0.5) / 2 - 0.05, 0.75, 0.16))
    box('led_cool', ((BX0 + 0.5 + HL - 1) / 2, yc - s * 0.81, 0.36), ((HL - 1 - BX0 - 0.5) / 2, 0.012, 0.012))
    for k in range(int((HL - 1 - BX0) / 2.6) - 1):
        x = BX0 + 1.5 + k * 2.6
        TIER[0] = 'detail'
        box('chrome', (x, yc - s * 0.6, 0.50), (0.11, 0.025, 0.025))
        if k % 2 == 0: cyl('blue_paint', (x + 1.3, yc - s * 0.84, 0.15), (x + 1.3, yc - s * 0.84, 0.42), 0.09, 10)   # fenders on the pontoon edge
        cyl('steel', (x, yc + s * 0.82, -0.5), (x, yc + s * 0.82, FLOOR - 0.12), 0.10, 10)           # guide piles
        TIER[0] = 'core'
    # gangways from the floor down to each pontoon
    for gx in (6.0, 28.0):
      box('teak', (gx, s * (BHW + 0.05), (FLOOR + 0.47) / 2 + 0.02), (0.6, 0.45, 0.03), rx=-s * 0.6)
      TIER[0] = 'detail'
      for e in (-0.6, 0.6):
          cyl('chrome', (gx + e, s * (BHW + 0.4), FLOOR + 0.9), (gx + e, s * (BHW - 0.4), 0.47 + 0.9), 0.02, 6)
      TIER[0] = 'core'
    gx = -100.0
# the boats on the water: along the pontoons, well clear of the channel up the middle (your boat comes in there and
# turns into the check-in berth by the gate, on the south side)
DISP += [('barchino', 15.0, 6.3, 0.0, math.pi, 'water'), ('topa', 3.0, 6.3, 0.0, math.pi, 'water'),
         ('cofano520', 9.5, -6.3, 0.0, math.pi, 'water'), ('topetta', -1.5, -6.5, 0.0, math.pi, 'water')]
# the check-in berth: a raised kiosk on the pontoon with its sign, a lit frame on the water where your boat lies
BX_, BY_ = BERTH[0], BERTH[1]
box('walnut', (BX_ + 1.0, -(BHW - 0.9), 0.95), (0.7, 0.35, 0.50))
box('white_gloss', (BX_ + 1.0, -(BHW - 0.9), 1.46), (0.75, 0.40, 0.02))
box('gloss_black', (BX_ - 2.5, -(BHW - 0.6), 1.6), (0.06, 0.06, 1.15))
box('navy', (BX_ - 2.5, -(BHW - 0.66), 2.6), (1.25, 0.03, 0.32))
text('ACCETTAZIONE · CHECK-IN', (BX_ - 2.5, -(BHW - 0.70), 2.66), '+y', 0.15, 'sign_glow')
text('LA TUA BARCA · YOUR BOAT', (BX_ - 2.5, -(BHW - 0.70), 2.45), '+y', 0.09, 'gold')
for e in (-3.6, 3.6):
    box('led_gold', (BX_ + e, -(BHW - 1.72), 0.40), (0.02, 0.02, 0.03))
for x_ in (BX_ - 3.8, BX_ + 3.8):
    cyl('chrome', (x_, -(BHW - 1.5), 0.47), (x_, -(BHW - 1.5), 0.75), 0.05, 10)          # bollards for your lines
# --- the floor displays: lit podiums with carpet tops, padded cradles, an info totem with a screen and the name
FLOORB = [('montauk170', -3.0, 14.4, 0.30), ('selemar570', 10.0, 14.4, 0.30), ('adriatic195', 23.0, 14.3, 0.30),
          ('shadow19', -3.0, -14.4, -0.30), ('asmarine580', 10.0, -14.4, -0.30), ('keylargo27', 23.5, -14.0, -0.22)]
SHORT = {'montauk170': 'MONTAUK 170', 'selemar570': 'SELEMAR 570', 'adriatic195': 'ADRIATIC 19.5', 'shadow19': 'SHADOW 19',
         'asmarine580': 'AS MARINE 580', 'keylargo27': 'KEY LARGO 27'}
NAMES = {'montauk170': 'BOSTON WHALER MONTAUK 170', 'selemar570': 'SELEMAR 570 OPEN', 'adriatic195': 'ADRIATIC 19.5',
         'shadow19': 'RANIERI SHADOW 19', 'asmarine580': 'AS MARINE 580', 'keylargo27': 'SESSA KEY LARGO 27',
         'albatro28race': 'ALBATRO 28 RACE', 'barchino': 'BARCHINO VENEZIANO', 'topa': 'TOPA', 'topetta': 'TOPETTA', 'cofano520': 'COFANO SPAZIO 520'}
PODIUM_Z = FLOOR + 0.12
for (b, x, y, rot) in FLOORB:
    h = math.pi + rot                      # bows towards the back, turned a little to face the aisle
    ca, sa = math.cos(h), math.sin(h)
    # an elongated octagon podium
    pts = []
    for k in range(16):
        a = 2 * math.pi * k / 16
        pts.append((x + 4.2 * math.cos(a) * ca - 1.9 * math.sin(a) * sa, y + 4.2 * math.cos(a) * sa + 1.9 * math.sin(a) * ca))
    for k in range(16):
        p, q = pts[k], pts[(k + 1) % 16]
        poly('gloss_black', [(p[0], p[1], FLOOR), (q[0], q[1], FLOOR), (q[0], q[1], PODIUM_Z), (p[0], p[1], PODIUM_Z)])
        pp_ = ((p[0] - x) * 1.008 + x, (p[1] - y) * 1.008 + y); qq_ = ((q[0] - x) * 1.008 + x, (q[1] - y) * 1.008 + y)
        poly('led_gold', [(pp_[0], pp_[1], FLOOR + 0.01), (qq_[0], qq_[1], FLOOR + 0.01), (qq_[0], qq_[1], FLOOR + 0.035), (pp_[0], pp_[1], FLOOR + 0.035)])
    a = acc('carpet'); base = len(a.v); a.v.append((x, y, PODIUM_Z))
    for p in pts: a.v.append((p[0], p[1], PODIUM_Z))
    for k in range(16): a.f.append((base, base + 1 + k, base + 1 + (k + 1) % 16))
    # cradles: two padded V-supports
    for e in (-1.4, 1.4):
        cx_, cy_ = x + e * ca, y + e * sa
        box('black_steel', (cx_, cy_, PODIUM_Z + 0.18), (0.10, 0.9, 0.18), rz=h)
        for sd in (-1, 1):
            box('leather', (cx_ - sd * 0.55 * sa, cy_ + sd * 0.55 * ca, PODIUM_Z + 0.40), (0.10, 0.28, 0.06), rz=h, rx=sd * 0.6)
    DISP.append((b, x, y, PODIUM_Z + 0.30, h, 'floor'))
    # chrome stanchions and a red rope round the podium (a gap on the aisle side)
    TIER[0] = 'detail'
    ring = [(x + 4.9 * math.cos(2 * math.pi * k / 10) * ca - 2.6 * math.sin(2 * math.pi * k / 10) * sa,
             y + 4.9 * math.cos(2 * math.pi * k / 10) * sa + 2.6 * math.sin(2 * math.pi * k / 10) * ca) for k in range(10)]
    for k, (qx, qy) in enumerate(ring):
        if abs(qy) < abs(y) - 1.8 and k in (2, 3, 7, 8) and False: continue
        cyl('chrome', (qx, qy, FLOOR), (qx, qy, FLOOR + 0.95), 0.03, 8); disc('chrome', (qx, qy), 0.16, FLOOR + 0.01, segs=12, rings=1)
        nx_, ny_ = ring[(k + 1) % 10]
        if (abs(qy) < abs(y)) and (abs(ny_) < abs(y)): continue
        for t_ in range(6):
            u0 = t_ / 6; u1 = (t_ + 1) / 6
            sag = lambda u: FLOOR + 0.9 - 0.18 * math.sin(math.pi * u)
            cyl('red', (qx + (nx_ - qx) * u0, qy + (ny_ - qy) * u0, sag(u0)), (qx + (nx_ - qx) * u1, qy + (ny_ - qy) * u1, sag(u1)), 0.022, 6, caps=False)
    TIER[0] = 'core'
    # the totem: a slim black column with a screen and the boat's name, at the aisle side
    ty = y - (3.4 if y > 0 else -3.4)
    tx = x + 3.2 * ca * 0.6
    box('gloss_black', (tx, ty, FLOOR + 0.8), (0.18, 0.30, 0.80))
    face = '-y' if y > 0 else '+y'
    box('screen', (tx, ty - (0.305 if y > 0 else -0.305), FLOOR + 1.05), (0.13, 0.004, 0.42))
    text(SHORT[b], (tx, ty - (0.31 if y > 0 else -0.31), FLOOR + 1.55), face, 0.06, 'sign_glow')
# --- the hero: a raised round stage with steps and an LED ring, the turntable (own mesh), a curved LED wall behind
HX, HY, HR = -22.5, 0.0, 6.0
STAGE = FLOOR + 0.45
a = acc('gloss_black'); base = len(a.v)
for k in range(64):
    an = 2 * math.pi * k / 64
    a.v += [(HX + (HR + 0.9) * math.cos(an), HY + (HR + 0.9) * math.sin(an), FLOOR), (HX + (HR + 0.9) * math.cos(an), HY + (HR + 0.9) * math.sin(an), FLOOR + 0.22),
            (HX + (HR + 0.55) * math.cos(an), HY + (HR + 0.55) * math.sin(an), FLOOR + 0.22), (HX + (HR + 0.55) * math.cos(an), HY + (HR + 0.55) * math.sin(an), STAGE),
            (HX + HR * math.cos(an), HY + HR * math.sin(an), STAGE)]
for k in range(64):
    o = base + 5 * k; o2 = base + 5 * ((k + 1) % 64)
    for j in range(4): a.f.append((o + j, o2 + j, o2 + j + 1, o + j + 1))
for k in range(64):
    an0 = 2 * math.pi * k / 64; an1 = 2 * math.pi * (k + 1) / 64
    for (rr, zz, m) in ((HR + 0.9, FLOOR + 0.215, 'led_cool'), (HR + 0.55, STAGE - 0.005, 'led_cool')):
        rr = rr + 0.012
        poly(m, [(HX + rr * math.cos(an0), HY + rr * math.sin(an0), zz - 0.04), (HX + rr * math.cos(an1), HY + rr * math.sin(an1), zz - 0.04),
                 (HX + rr * math.cos(an1), HY + rr * math.sin(an1), zz), (HX + rr * math.cos(an0), HY + rr * math.sin(an0), zz)])
text('ALBATRO 28 RACE', (HX + HR + 0.93, 0.0, FLOOR + 0.11), '+x', 0.13, 'sign_glow')
# the curved LED wall behind the hero: a screen showing a sunset over the lagoon
for k in range(24):
    a0 = math.pi * (0.76 + 0.48 * k / 24); a1 = math.pi * (0.76 + 0.48 * (k + 1) / 24)
    R_ = HR + 1.7
    for (z0, z1, m) in ((STAGE + 0.2, STAGE + 1.3, 'screen_warm'), (STAGE + 1.3, STAGE + 3.0, 'screen')):
        poly(m, [(HX + R_ * math.cos(a1), HY + R_ * math.sin(a1), z0), (HX + R_ * math.cos(a0), HY + R_ * math.sin(a0), z0),
                 (HX + R_ * math.cos(a0), HY + R_ * math.sin(a0), z1), (HX + R_ * math.cos(a1), HY + R_ * math.sin(a1), z1)])
    # the city on the horizon of the sunset on screen: campanili and roofs in silhouette, the sun going down
    hb = STAGE + 1.3 - 0.05
    hh = 0.12 + 0.35 * rnd.random() + (0.55 if k in (7, 15) else 0.0)
    poly('matte_black', [(HX + (R_ - 0.03) * math.cos(a1), HY + (R_ - 0.03) * math.sin(a1), hb), (HX + (R_ - 0.03) * math.cos(a0), HY + (R_ - 0.03) * math.sin(a0), hb),
                         (HX + (R_ - 0.03) * math.cos(a0), HY + (R_ - 0.03) * math.sin(a0), hb + hh), (HX + (R_ - 0.03) * math.cos(a1), HY + (R_ - 0.03) * math.sin(a1), hb + hh)])
    poly('black_steel', [(HX + (R_ + 0.15) * math.cos(a0), HY + (R_ + 0.15) * math.sin(a0), FLOOR), (HX + (R_ + 0.15) * math.cos(a1), HY + (R_ + 0.15) * math.sin(a1), FLOOR),
                         (HX + (R_ + 0.15) * math.cos(a1), HY + (R_ + 0.15) * math.sin(a1), STAGE + 3.2), (HX + (R_ + 0.15) * math.cos(a0), HY + (R_ + 0.15) * math.sin(a0), STAGE + 3.2)])
for q in range(16):      # the sun on the LED wall, half set behind the skyline
    an = math.pi * q / 15; R_ = HR + 1.66
    sx = HX - R_; sy = HY + 1.2
    if q < 15:
        an1 = math.pi * (q + 1) / 15
        poly('lamp_warm', [(sx, sy, STAGE + 1.25), (sx, sy + 0.55 * math.cos(an), STAGE + 1.25 + 0.55 * math.sin(an)), (sx, sy + 0.55 * math.cos(an1), STAGE + 1.25 + 0.55 * math.sin(an1))])
DISP.append(('albatro28race', HX, HY, STAGE + 0.55, 0.35, 'stage'))
# the turntable top: its own mesh (it turns under the hero)
TT = Acc()

# --- reception at the back left: a curved walnut desk with a white top, two monitors, brochures, the model boat case
RX, RY = -32.5, -13.5
for k in range(20):
    a0 = math.pi * (0.05 + 0.6 * k / 20); a1 = math.pi * (0.05 + 0.6 * (k + 1) / 20)
    R_ = 2.4
    p = lambda a, rr, z: (RX + rr * math.cos(a), RY + rr * math.sin(a), z)
    poly('walnut', [p(a1, R_, FLOOR), p(a0, R_, FLOOR), p(a0, R_, FLOOR + 1.08), p(a1, R_, FLOOR + 1.08)])
    poly('led_gold', [p(a1, R_ + 0.012, FLOOR + 0.06), p(a0, R_ + 0.012, FLOOR + 0.06), p(a0, R_ + 0.012, FLOOR + 0.08), p(a1, R_ + 0.012, FLOOR + 0.08)])
    poly('white_gloss', [p(a0, R_ - 0.6, FLOOR + 1.10), p(a1, R_ - 0.6, FLOOR + 1.10), p(a1, R_ + 0.08, FLOOR + 1.10), p(a0, R_ + 0.08, FLOOR + 1.10)])
for (dx, dy) in ((0.8, 1.3), (1.7, 0.4)):
    mx, my = RX + dx, RY + dy
    box('matte_black', (mx, my, FLOOR + 1.38), (0.03, 0.30, 0.20), rz=0.6)
    box('screen', (mx + 0.035 * math.cos(0.6 + math.pi), my + 0.035 * math.sin(0.6 + math.pi), FLOOR + 1.38), (0.004, 0.27, 0.17), rz=0.6)
    box('matte_black', (mx, my, FLOOR + 1.15), (0.08, 0.08, 0.05))
    TIER[0] = 'detail'
    box('matte_black', (mx + 0.25, my - 0.25, FLOOR + 1.115), (0.10, 0.22, 0.006), rz=0.6)          # keyboard
    TIER[0] = 'core'
TIER[0] = 'detail'
for q in range(4):                                     # brochure stacks
    for k in range(5):
        box(['poster_a', 'poster_b', 'paper', 'photo_b'][q], (RX + 2.1 - q * 0.28, RY + 1.3 + q * 0.1, FLOOR + 1.115 + k * 0.006), (0.10, 0.14, 0.003), rz=0.3 + q * 0.2)
cyl('gold', (RX + 1.2, RY + 1.9, FLOOR + 1.11), (RX + 1.2, RY + 1.9, FLOOR + 1.14), 0.04, 12)      # bell
TIER[0] = 'core'
# the model boat in a glass case on a plinth
box('walnut', (RX + 0.2, RY + 3.2, FLOOR + 0.5), (0.35, 0.6, 0.5))
poly('glass', [(RX - 0.15, RY + 2.6, FLOOR + 1.0), (RX + 0.55, RY + 2.6, FLOOR + 1.0), (RX + 0.55, RY + 2.6, FLOOR + 1.6), (RX - 0.15, RY + 2.6, FLOOR + 1.6)])
poly('glass', [(RX + 0.55, RY + 2.6, FLOOR + 1.0), (RX + 0.55, RY + 3.8, FLOOR + 1.0), (RX + 0.55, RY + 3.8, FLOOR + 1.6), (RX + 0.55, RY + 2.6, FLOOR + 1.6)])
MODEL_CASE = ('albatro28race', RX + 0.2, RY + 3.2, FLOOR + 1.08, math.pi / 2, 0.11)
# the brand wall behind reception
box('navy', (-HL + 0.08, RY + 0.8, FLOOR + 3.2), (0.05, 4.6, 1.2))
text('MARINA DI SANT\'ELENA', (-HL + 0.15, RY + 0.8, FLOOR + 3.5), '+x', 0.34, 'sign_glow')
text('CONCESSIONARIO NAUTICO  ·  BOAT DEALER', (-HL + 0.15, RY + 0.8, FLOOR + 2.85), '+x', 0.18, 'gold')
text('RECEPTION', (RX + 2.45, RY + 0.4, FLOOR + 0.6), '+x', 0.12, 'gold')
# --- the engine wall (back wall, right of centre): outboards on stands, a price board
ENG = []
for k, (y, s_) in enumerate(((7.4, 0.62), (9.2, 0.78), (11.0, 0.92), (12.8, 1.0), (14.6, 1.06))):
    box('black_steel', (-HL + 0.9, y, FLOOR + 0.5), (0.25, 0.30, 0.5))
    box('chrome', (-HL + 0.9, y, FLOOR + 1.02), (0.26, 0.31, 0.02))
    ENG.append((-HL + 1.05, y, FLOOR + 1.05 + 0.84 * s_, s_))
    TIER[0] = 'detail'
    box('paper', (-HL + 1.16, y, FLOOR + 0.75), (0.004, 0.18, 0.10))
    TIER[0] = 'core'
box('gloss_black', (-HL + 0.08, 11.0, FLOOR + 3.0), (0.04, 4.2, 1.15))
text('MOTORI  ·  ENGINES', (-HL + 0.13, 11.0, FLOOR + 3.75), '+x', 0.32, 'sign_glow')
for k, ln in enumerate(['YAMAHA F20      20 cv      € 4.200', 'YAMAHA F40      40 cv      € 6.900', 'YAMAHA F70      70 cv     € 9.800',
                        'YAMAHA F115    115 cv    € 13.500', 'YAMAHA F150    150 cv    € 17.900']):
    text(ln, (-HL + 0.13, 11.0, FLOOR + 3.25 - k * 0.3), '+x', 0.17, 'gold')
# --- the mezzanine office over the back right, above the engine wall: steel columns, a deck, glass balustrade and
# office wall, a stair down along the side wall
MZ = FLOOR + 5.0
MX0, MX1, MY0, MY1 = -HL, -HL + 5.6, 5.8, HW
for (x, y) in ((MX1 - 0.2, MY0 + 0.2), (MX1 - 0.2, MY1 - 0.3), (MX0 + 0.4, MY0 + 0.2), (MX1 - 0.2, (MY0 + MY1) / 2)):
    box('black_steel', (x, y, (FLOOR + MZ) / 2), (0.12, 0.12, (MZ - FLOOR) / 2))
box('black_steel', ((MX0 + MX1) / 2, (MY0 + MY1) / 2, MZ - 0.15), ((MX1 - MX0) / 2, (MY1 - MY0) / 2, 0.15), sub=2)
box('boards', ((MX0 + MX1) / 2, (MY0 + MY1) / 2, MZ + 0.01), ((MX1 - MX0) / 2 - 0.05, (MY1 - MY0) / 2 - 0.05, 0.02), sub=2)
poly('glass', [(MX1 + 0.05, MY0, MZ), (MX1 + 0.05, MY1, MZ), (MX1 + 0.05, MY1, MZ + 1.05), (MX1 + 0.05, MY0, MZ + 1.05)])
poly('glass', [(MX0, MY0 - 0.05, MZ), (MX1, MY0 - 0.05, MZ), (MX1, MY0 - 0.05, MZ + 1.05), (MX0, MY0 - 0.05, MZ + 1.05)])
cyl('chrome', (MX1 + 0.05, MY0, MZ + 1.08), (MX1 + 0.05, MY1, MZ + 1.08), 0.03, 8)
cyl('chrome', (MX0, MY0 - 0.05, MZ + 1.08), (MX1, MY0 - 0.05, MZ + 1.08), 0.03, 8)
poly('glass', [(MX1 - 1.6, MY0 + 0.4, MZ), (MX1 - 1.6, MY1, MZ), (MX1 - 1.6, MY1, MZ + 2.9), (MX1 - 1.6, MY0 + 0.4, MZ + 2.9)])
TIER[0] = 'detail'
for k in range(7): box('black_steel', (MX1 - 1.6, MY0 + 0.4 + k * (MY1 - MY0 - 0.4) / 6, MZ + 1.45), (0.03, 0.03, 1.45))
box('walnut', (MX0 + 1.4, 11.5, MZ + 0.75), (0.6, 1.1, 0.04)); box('screen', (MX0 + 1.2, 11.5, MZ + 1.05), (0.02, 0.35, 0.22))
box('leather', (MX0 + 0.6, 11.5, MZ + 0.5), (0.3, 0.3, 0.3))
TIER[0] = 'core'
text('UFFICIO  ·  OFFICE', (MX1 + 0.08, (MY0 + MY1) / 2, MZ + 1.6), '+x', 0.2, 'gold')
NST = 18
for k in range(NST):        # the stair: down along the side wall
    z = FLOOR + (MZ - FLOOR) * (k + 1) / NST
    x = MX1 + 0.05 + (NST - k) * 0.30
    box('teak', (x, HW - 0.75, z - 0.02), (0.15, 0.55, 0.03))
for e in (HW - 1.33, HW - 0.17):
    cyl('black_steel', (MX1 + 0.05, e, MZ), (MX1 + 0.05 + NST * 0.30, e, FLOOR), 0.05, 6)
    cyl('chrome', (MX1 + 0.05, e, MZ + 0.95), (MX1 + 0.05 + NST * 0.30, e, FLOOR + 0.95), 0.025, 6)
# --- the lounge (back right, under the mezzanine edge): leather chairs, a sofa, a coffee table with magazines, a rug
LX, LY = -21.0, 14.0
box('carpet', (LX, LY, FLOOR + 0.008), (2.4, 1.8, 0.008), sub=2)
for (dx, dy, rz) in ((-1.4, -0.9, 0.7), (-1.4, 0.9, -0.7), (1.4, -0.9, 2.4), (1.4, 0.9, -2.4)):
    cx_, cy_ = LX + dx, LY + dy
    box('leather', (cx_, cy_, FLOOR + 0.25), (0.42, 0.42, 0.20), rz=rz)
    box('leather', (cx_ - 0.36 * math.cos(rz), cy_ - 0.36 * math.sin(rz), FLOOR + 0.62), (0.08, 0.42, 0.28), rz=rz)
    for sd in (-1, 1):
        box('leather', (cx_ - sd * 0.38 * math.sin(rz), cy_ + sd * 0.38 * math.cos(rz), FLOOR + 0.48), (0.38, 0.06, 0.12), rz=rz)
box('walnut', (LX, LY, FLOOR + 0.40), (0.55, 0.55, 0.03)); box('chrome', (LX, LY, FLOOR + 0.2), (0.04, 0.04, 0.2))
TIER[0] = 'detail'
for k in range(4): box(['poster_a', 'poster_b', 'photo_a', 'paper'][k], (LX - 0.2 + k * 0.12, LY + 0.05 * k, FLOOR + 0.435 + k * 0.004), (0.11, 0.15, 0.002), rz=0.4 * k)
TIER[0] = 'core'
# the coffee corner: a sideboard with the espresso machine, cups, a water dispenser
box('walnut', (-16.0, HW - 0.35, FLOOR + 0.45), (1.2, 0.30, 0.45))
box('white_gloss', (-16.0, HW - 0.35, FLOOR + 0.91), (1.25, 0.32, 0.015))
box('chrome', (-16.4, HW - 0.35, FLOOR + 1.12), (0.22, 0.18, 0.20))
box('matte_black', (-16.4, HW - 0.52, FLOOR + 1.18), (0.18, 0.01, 0.08))
TIER[0] = 'detail'
for k in range(5): cyl('white_gloss', (-10.0 + k * 0.12, HW - 0.35, FLOOR + 0.93), (-10.0 + k * 0.12, HW - 0.35, FLOOR + 1.0), 0.035, 10)
cyl('led_cool', (-9.3, HW - 0.35, FLOOR + 0.93), (-9.3, HW - 0.35, FLOOR + 1.35), 0.12, 12)
TIER[0] = 'core'
text('CAFFÈ', (-10.2, HW - 0.04, FLOOR + 1.9), '-y', 0.22, 'gold')
# --- glass cabinets of accessories along the south wall at the back
def cabinet(x, y, side):
    box('walnut', (x, y, FLOOR + 0.25), (0.9, 0.32, 0.25))
    box('walnut', (x, y, FLOOR + 2.35), (0.9, 0.32, 0.05))
    for e in (-0.88, 0.88): box('black_steel', (x + e, y, FLOOR + 1.3), (0.02, 0.32, 1.05))
    box('walnut', (x, y + side * 0.30, FLOOR + 1.3), (0.9, 0.02, 1.05))
    poly('glass', [(x - 0.88, y - side * 0.32, FLOOR + 0.5), (x + 0.88, y - side * 0.32, FLOOR + 0.5), (x + 0.88, y - side * 0.32, FLOOR + 2.3), (x - 0.88, y - side * 0.32, FLOOR + 2.3)])
    for k in range(3):
        z = FLOOR + 0.55 + k * 0.6
        box('glass', (x, y, z), (0.86, 0.30, 0.008))
        box('led_gold', (x, y - side * 0.28, z + 0.53), (0.84, 0.005, 0.005))
    TIER[0] = 'detail'
    items = rnd.sample(range(7), 3)
    for k, it in enumerate(items):
        z = FLOOR + 0.57 + k * 0.6
        for q in range(3):
            px = x - 0.55 + q * 0.55
            if it == 0:     # lifejacket
                box('orange', (px, y, z + 0.16), (0.16, 0.06, 0.16)); box('yellow', (px, y - side * 0.065, z + 0.2), (0.04, 0.005, 0.10))
            elif it == 1:   # coiled rope
                for t_ in range(4): torus('rope', (px, y, z + 0.02 + t_ * 0.025), 0.16 - t_ * 0.015, 0.012, segs=(16, 5))
            elif it == 2:   # cleats
                box('chrome', (px, y, z + 0.03), (0.12, 0.025, 0.02)); box('chrome', (px, y, z + 0.01), (0.04, 0.03, 0.02))
            elif it == 3:   # steering wheel on a stand
                torus('matte_black', (px, y, z + 0.22), 0.17, 0.015, axis='y', segs=(20, 6))
                for sp in range(3):
                    an = 2 * math.pi * sp / 3
                    cyl('chrome', (px, y, z + 0.22), (px + 0.17 * math.cos(an), y, z + 0.22 + 0.17 * math.sin(an)), 0.008, 5)
            elif it == 4:   # GPS units
                box('matte_black', (px, y, z + 0.10), (0.12, 0.04, 0.09)); box('screen', (px, y - side * 0.041, z + 0.11), (0.10, 0.002, 0.07))
            elif it == 5:   # sunglasses
                box('matte_black', (px, y, z + 0.03), (0.08, 0.03, 0.012)); box('gloss_black', (px - 0.04, y - side * 0.03, z + 0.05), (0.035, 0.004, 0.02)); box('gloss_black', (px + 0.04, y - side * 0.03, z + 0.05), (0.035, 0.004, 0.02))
            else:           # folded flags
                for t_ in range(3): box(['red', 'paper', 'poster_a'][t_], (px, y, z + 0.012 + t_ * 0.02), (0.14, 0.10, 0.009))
    TIER[0] = 'core'
for k, x in enumerate((-21.0, -18.8, -16.6)):
    cabinet(x, -HW + 0.35, -1)
text('ACCESSORI  ·  ACCESSORIES', (-18.8, -HW + 0.06, FLOOR + 2.85), '+y', 0.22, 'gold')
# --- the photo wall: framed boat photos on the north wall between the windows, posters near the gate
for (x0, x1) in ((-24.2, -20.6), (-17.4, -11.6), (-8.4, -2.6)):
    for row in range(2):
        for q in range(3):
            fx = x0 + 0.4 + q * (x1 - x0 - 0.8) / 2.5
            fz = FLOOR + 2.1 + row * 1.05
            if fx > x1 - 0.5: continue
            box('gold' if (q + row) % 2 else 'walnut', (fx, HW - 0.03, fz), (0.48, 0.025, 0.36))
            box(['photo_a', 'photo_b', 'photo_c'][(q + 2 * row) % 3], (fx, HW - 0.06, fz), (0.40, 0.004, 0.28))
for (x, m, t1, t2) in ((21.5, 'poster_a', 'NUOVA ALBATRO 28 RACE', 'THE FASTEST IN THE LAGOON'), (12.5, 'poster_b', 'BARCHINO VENEZIANO', 'IL RAZZO DELLA LAGUNA'), (3.5, 'poster_a', 'SALONE NAUTICO', 'VENEZIA · ARSENALE')):
    for s in (1, -1):
        if s < 0 and x != 21.5: continue
        yy = s * (HW - 0.04)
        box('black_steel', (x, yy, FLOOR + 3.9), (1.25, 0.02, 1.7))
        box(m, (x, yy - s * 0.025, FLOOR + 3.9), (1.15, 0.004, 1.6))
        text(t1, (x, yy - s * 0.035, FLOOR + 4.9), '-y' if s > 0 else '+y', 0.17, 'paper')
        text(t2, (x, yy - s * 0.035, FLOOR + 2.65), '-y' if s > 0 else '+y', 0.10, 'gold')
# --- signs: welcome over the gate (inside), exit, lounge
text('BENVENUTI  ·  WELCOME', (HL - 0.08, 0.0, zc + r + 1.0), '-x', 0.36, 'sign_glow')
text('USCITA  ·  EXIT', (HL - 0.10, 0.0, FLOOR + GATE_H + 0.45), '-x', 0.0001, 'exit_green')
box('exit_green', (HL - 0.10, GATE_W / 2 + 1.0, FLOOR + 3.2), (0.02, 0.35, 0.12))
text('USCITA · EXIT', (HL - 0.13, GATE_W / 2 + 1.0, FLOOR + 3.2), '-x', 0.10, 'matte_black')
text('SALOTTO  ·  LOUNGE', (LX, HW - 0.04, FLOOR + 2.9), '-y', 0.2, 'gold')
# --- lighting fixtures: track rails with spot heads, pendants over the lounge and reception, sconces, basin LEDs
for yt in (14.2, 5.2, -5.2, -14.2):
    s = 1 if yt > 0 else -1
    box('black_steel', (0, yt, EAVE - 0.6), (HL - 1, 0.04, 0.03))
    for k in range(int(2 * HL / 4.0)):
        x = -HL + 2.0 + k * 4.0
        cyl('black_steel', (x, yt, EAVE - 0.6), (x, yt, EAVE - 0.45), 0.012, 4)
    for k in range(int((2 * HL - 3) / 2.6)):
        x = -HL + 2.0 + k * 2.6
        cyl('black_steel', (x, yt, EAVE - 0.63), (x + 0.1, yt - s * 0.12, EAVE - 0.85), 0.05, 10, r1=0.07)
        disc('lamp_warm', (x + 0.1 + 0.05, yt - s * 0.17), 0.06, EAVE - 0.88, segs=10, rings=1)
for (px, py) in ((LX - 1.0, LY), (LX + 1.0, LY), (RX + 1.0, RY + 1.0), (RX + 1.8, RY - 0.2), (HX, 0.0)):
    if (px, py) == (HX, 0.0): continue
    cyl('black_steel', (px, py, EAVE - 0.3), (px, py, FLOOR + 3.3), 0.006, 4)
    a = acc('black_steel'); base = len(a.v)
    for q, (rr, zz) in enumerate(((0.05, FLOOR + 3.3), (0.25, FLOOR + 3.12), (0.36, FLOOR + 2.95))):
        for k in range(16): a.v.append((px + rr * math.cos(2 * math.pi * k / 16), py + rr * math.sin(2 * math.pi * k / 16), zz))
    for q in range(2):
        for k in range(16): a.f.append((base + q * 16 + k, base + q * 16 + (k + 1) % 16, base + (q + 1) * 16 + (k + 1) % 16, base + (q + 1) * 16 + k))
    disc('lamp_warm', (px, py), 0.30, FLOOR + 2.97, segs=16, rings=1)
for s in (1, -1):
    for x in [(WINX[i] + WINX[i + 1]) / 2 for i in range(len(WINX) - 1)]:
        box('gold', (x, s * (HW - 0.06), FLOOR + 2.4), (0.10, 0.05, 0.18))
        box('lamp_warm', (x, s * (HW - 0.12), FLOOR + 2.5), (0.06, 0.03, 0.10))
for s in (1, -1):
    box('led_cool', ((BX0 + HL) / 2, s * (BHW + 0.005), FLOOR - 0.16), ((HL - BX0) / 2, 0.006, 0.02))
# --- plants: palms and ficus in terracotta and black pots
def plant(x, y, big=1.0):
    cyl('terracotta' if big > 1.0 else 'gloss_black', (x, y, FLOOR), (x, y, FLOOR + 0.55 * big), 0.28 * big, 14, r1=0.34 * big)
    disc('plaster_dark', (x, y), 0.32 * big, FLOOR + 0.54 * big, segs=14, rings=1)
    TIER[0] = 'detail'
    cyl('timber', (x, y, FLOOR + 0.5 * big), (x + 0.05, y, FLOOR + 1.9 * big), 0.04 * big, 6)
    for k in range(14):
        an = 2 * math.pi * k / 14 + rnd.random() * 0.3; el = 0.3 + rnd.random() * 0.6
        L_ = (0.7 + rnd.random() * 0.5) * big
        c = Vector((x + 0.05, y, FLOOR + (1.5 + rnd.random() * 0.45) * big))
        d = Vector((math.cos(an) * math.cos(el), math.sin(an) * math.cos(el), math.sin(el) - 0.6))
        sideways = Vector((-math.sin(an), math.cos(an), 0)) * 0.10 * big
        tip = c + d * L_; mid = c + d * L_ * 0.5 + Vector((0, 0, 0.12 * big))
        poly('green_leaf' if k % 2 else 'green_leaf2', [tuple(c), tuple(mid + sideways), tuple(tip), tuple(mid - sideways)])
        poly('green_leaf' if k % 2 else 'green_leaf2', [tuple(c), tuple(mid - sideways), tuple(tip), tuple(mid + sideways)])
    TIER[0] = 'core'
for (x, y, b) in ((-35.0, -18.2, 1.3), (-27.4, -18.2, 1.1), (35.0, 18.2, 1.3), (35.0, -18.2, 1.3), (-9.0, 18.3, 1.0),
                  (-9.0, -18.3, 1.0), (-13.8, -18.2, 0.9), (4.0, 18.3, 0.8), (16.0, -18.3, 0.8), (30.0, 18.3, 1.1), (30.0, -18.3, 1.1),
                  (-0.5, 18.3, 1.1), (-24.5, 16.5, 1.2), (-9.5, 9.9, 0.8), (-9.5, -9.9, 0.8)):
    plant(x, y, b)
# --- clutter that makes it lived in: fenders, coiled lines, lifebuoys on the wall, cones, a mop bucket, bins, an extinguisher
TIER[0] = 'detail'
for k in range(5): cyl('blue_paint', (34.0 - k * 0.32, 17.6, FLOOR + 0.14), (34.0 - k * 0.32, 17.6, FLOOR + 0.74), 0.12, 12)
for k in range(3): torus('rope', (33.4, -17.6, FLOOR + 0.04 + 0.03 * k), 0.3 - 0.04 * k, 0.02, segs=(20, 6))
for yy in (11.0, -11.0): torus('orange', (HL - 0.12, yy, FLOOR + 2.0), 0.32, 0.07, axis='x', segs=(20, 8))
cyl('red', (HL - 0.25, -12.5, FLOOR), (HL - 0.25, -12.5, FLOOR + 0.55), 0.08, 12); box('matte_black', (HL - 0.25, -12.5, FLOOR + 0.62), (0.04, 0.04, 0.06))
cyl('red', (-HL + 0.25, -4.0, FLOOR), (-HL + 0.25, -4.0, FLOOR + 0.55), 0.08, 12)
for k in range(2): cyl('orange', (HL - 1.0 - k * 0.6, 12.6, FLOOR), (HL - 1.0 - k * 0.6, 12.6, FLOOR + 0.45), 0.16, 10, r1=0.02)
box('yellow', (-24.0, -18.0, FLOOR + 0.2), (0.25, 0.2, 0.2)); cyl('steel', (-24.0, -18.0, FLOOR + 0.4), (-24.2, -18.0, FLOOR + 1.3), 0.015, 6)
for (x, y) in ((-9.0, 17.4), (-9.0, -17.4), (33.5, 10.5)): cyl('black_steel', (x, y, FLOOR), (x, y, FLOOR + 0.6), 0.18, 12)
box('walnut', (-6.0, -18.4, FLOOR + 0.6), (0.4, 0.15, 0.6))          # brochure rack
for k in range(6): box(['poster_a', 'poster_b', 'photo_c'][k % 3], (-6.0, -18.25, FLOOR + 0.4 + (k // 2) * 0.35), (0.1, 0.01, 0.14))
TIER[0] = 'core'
# --- over the basin: a long banner hung from two trusses, and strings of flags (Italian and St Mark's) along the hall
box('navy', (8.0, 0.0, EAVE - 1.6), (6.0, 0.03, 0.7))
text('SALONE NAUTICO  ·  MARINA DI SANT\'ELENA', (8.0, -0.04, EAVE - 1.55), '-y', 0.38, 'sign_glow')
text('SALONE NAUTICO  ·  MARINA DI SANT\'ELENA', (8.0, 0.04, EAVE - 1.55), '+y', 0.38, 'sign_glow')
for e in (-5.8, 5.8): cyl('steel', (8.0 + e, 0, EAVE - 0.9), (8.0 + e, 0, EAVE - 0.3), 0.006, 4)
TIER[0] = 'detail'
for yy in (-9.6, 9.6):
    for k in range(int(2 * HL / 0.9) - 2):
        x = -HL + 1.5 + k * 0.9
        zf = EAVE - 0.9 - 0.5 * math.sin(math.pi * ((x + HL) % 8.0) / 8.0)
        col = ['green_leaf2', 'paper', 'red', 'yellow'][k % 4]
        poly(col, [(x, yy, zf), (x + 0.4, yy, zf), (x + 0.2, yy, zf - 0.45)])
        poly(col, [(x + 0.4, yy, zf), (x, yy, zf), (x + 0.2, yy, zf - 0.45)])
TIER[0] = 'core'
# the clock over the brand wall
for k in range(40):
    a0 = 2 * math.pi * k / 40; a1 = 2 * math.pi * (k + 1) / 40
    cy_, cz_ = RY + 0.8, FLOOR + 5.0
    poly('white_gloss', [(-HL + 0.09, cy_, cz_), (-HL + 0.09, cy_ + 0.55 * math.cos(a0), cz_ + 0.55 * math.sin(a0)), (-HL + 0.09, cy_ + 0.55 * math.cos(a1), cz_ + 0.55 * math.sin(a1))][::-1])
    poly('gold', [(-HL + 0.08, cy_ + 0.55 * math.cos(a0), cz_ + 0.55 * math.sin(a0)), (-HL + 0.08, cy_ + 0.62 * math.cos(a0), cz_ + 0.62 * math.sin(a0)),
                  (-HL + 0.08, cy_ + 0.62 * math.cos(a1), cz_ + 0.62 * math.sin(a1)), (-HL + 0.08, cy_ + 0.55 * math.cos(a1), cz_ + 0.55 * math.sin(a1))][::-1])
box('matte_black', (-HL + 0.11, RY + 0.8, FLOOR + 5.15), (0.01, 0.02, 0.17))
box('matte_black', (-HL + 0.11, RY + 0.95, FLOOR + 5.0), (0.01, 0.15, 0.015))

# ================================================================== objects, bake, export
COLL = bpy.data.collections.new('interior'); sc.collection.children.link(COLL)
OBJS = []
for (m, tier), a in ACC.items():
    if not a.f: continue
    me = bpy.data.meshes.new(f'{m}_{tier}')
    me.from_pydata(a.v, [], a.f)
    me.materials.append(MAT[m]['mat'])
    bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces[:]) if m in () else None
    bm.to_mesh(me); bm.free()
    me.shade_flat() if MAT[m]['code'] in (11, 12, 14) or m in ('istria', 'plaster', 'boards', 'brick') else me.shade_smooth()
    try: me.set_sharp_from_angle(angle=math.radians(35))
    except Exception: pass
    ob = bpy.data.objects.new(f'{m}_{tier}', me); COLL.objects.link(ob)
    ob['mat'] = m; ob['tier'] = tier
    OBJS.append(ob)
for (s, mw, size, m, tier, depth, align) in TEXTS:
    if size < 0.001: continue
    cu = bpy.data.curves.new('t', 'FONT'); cu.body = s; cu.size = size; cu.extrude = depth; cu.align_x = align; cu.align_y = 'CENTER'
    cu.materials.append(MAT[m]['mat'])
    ob = bpy.data.objects.new('text', cu); COLL.objects.link(ob); ob.matrix_world = mw
    bpy.context.view_layer.objects.active = ob
    ob.select_set(True)
    bpy.ops.object.convert(target='MESH')
    ob = bpy.context.view_layer.objects.active; ob.select_set(False)
    ob['mat'] = m; ob['tier'] = tier
    OBJS.append(ob)

def load_mesh(path, name, coll, mtx):
    raw = zlib.decompress(open(path, 'rb').read()); n = struct.unpack('>i', raw[:4])[0]
    a = np.frombuffer(raw[4:4 + n * 48], dtype='>f4').reshape(n, 12).astype(np.float32)
    me = bpy.data.meshes.new(name)
    me.vertices.add(n); me.vertices.foreach_set('co', a[:, 0:3].ravel())
    nt = n // 3
    me.loops.add(n); me.loops.foreach_set('vertex_index', np.arange(n, dtype=np.int32))
    me.polygons.add(nt); me.polygons.foreach_set('loop_start', np.arange(0, n, 3, dtype=np.int32)); me.polygons.foreach_set('loop_total', np.full(nt, 3, dtype=np.int32))
    me.update(); me.validate()
    col = me.color_attributes.new('col', 'FLOAT_COLOR', 'CORNER')
    rgb = np.ones((n, 4), np.float32); rgb[:, 0:3] = np.clip(a[:, 9:12], 0, 1) ** 2.2
    col.data.foreach_set('color', rgb.ravel())
    m = bpy.data.materials.new(name + '_m'); m.use_nodes = True
    ntree = m.node_tree; p = ntree.nodes['Principled BSDF']
    at = ntree.nodes.new('ShaderNodeVertexColor'); at.layer_name = 'col'
    ntree.links.new(at.outputs['Color'], p.inputs['Base Color'])
    p.inputs['Roughness'].default_value = 0.3; p.inputs['Coat Weight'].default_value = 0.4
    me.materials.append(m); me.shade_smooth()
    ob = bpy.data.objects.new(name, me); coll.objects.link(ob); ob.matrix_world = mtx
    return ob
BOATC = bpy.data.collections.new('boats'); sc.collection.children.link(BOATC)
def place(mesh, x, y, z, h, s=1.0):
    p = os.path.join(BOATS, mesh + '.mesh')
    if not os.path.exists(p): print('missing', p); return None
    return load_mesh(p, mesh, BOATC, Matrix.Translation((x, y, z)) @ Matrix.Rotation(h, 4, 'Z') @ Matrix.Scale(s, 4))
for (b, x, y, z, h, kind) in DISP: place(b, x, y, z, h)
place(*MODEL_CASE[:5], s=MODEL_CASE[5])
# hanging model boats from the trusses (1:5), on wires
HANG = [('shadow19', -4.0, 4.6, EAVE - 2.0, 0.4), ('barchino', 20.0, -4.6, EAVE - 1.9, -0.3), ('topa', 28.0, 4.2, EAVE - 2.2, 0.2), ('montauk170', -13.0, 0.0, EAVE - 2.1, 1.2), ('adriatic195', 2.0, 10.0, EAVE - 2.0, -0.6)]
for (b, x, y, z, h) in HANG:
    place(b, x, y, z, h, s=0.2)
    TIER[0] = 'detail'
    for e in (-0.4, 0.4): cyl('steel', (x + e * math.cos(h), y + e * math.sin(h), z + 0.25), (x + e * math.cos(h), y + e * math.sin(h), EAVE - 0.45), 0.004, 4)
    TIER[0] = 'core'
# engines on the stands: the Blender outboard, scaled for its power
OB = os.path.join(HERE, '..', 'meshes', 'outboard115_hi.mesh')
for (x, y, z, s_) in ENG:
    if os.path.exists(OB): load_mesh(OB, 'outboard', BOATC, Matrix.Translation((x, y, z)) @ Matrix.Rotation(math.pi, 4, 'Z') @ Matrix.Scale(s_, 4))
# the wires for the hanging models (added after the objects were built: make their object now)
a = ACC.get(('steel', 'detail'))

# ---- lights for the bake (and the photos): warm area lights under the trusses, spots on the displays, the hero rig,
# the dusk through the windows (sun low and warm), pendants
def add_light(kind, loc, energy, size=0.5, color=(1, 0.88, 0.7), aim=None, spot=50):
    L_ = bpy.data.lights.new('l', kind); L_.energy = energy; L_.color = color
    if kind == 'AREA': L_.size = size
    if kind == 'SPOT': L_.spot_size = math.radians(spot); L_.spot_blend = 0.6
    if kind in ('POINT', 'SPOT'): L_.shadow_soft_size = size
    o = bpy.data.objects.new('l', L_); sc.collection.objects.link(o); o.location = loc
    if aim is not None: o.rotation_euler = (Vector(aim) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
    return o
for k in range(int(2 * HL / 8.0)):
    for yy in (-12.0, 0.0, 12.0):
        add_light('AREA', (-HL + 4 + k * 8.0, yy, EAVE - 1.0), 800, size=4.0, color=(1.0, 0.86, 0.68), aim=(-HL + 4 + k * 8.0, yy, 0))
for (b, x, y, z, h, kind) in DISP:
    add_light('SPOT', (x, y * 0.85, EAVE - 0.9), 2600 if kind != 'stage' else 0, size=0.3, color=(1.0, 0.92, 0.80), aim=(x, y, z), spot=38)
for an in (0.0, 2.1, 4.2):
    add_light('SPOT', (HX + 5.5 * math.cos(an), HY + 5.5 * math.sin(an), EAVE - 0.8), 4500, size=0.3, color=(1.0, 0.95, 0.88), aim=(HX, HY, STAGE + 1.0), spot=34)
for (px, py) in ((LX - 1.0, LY), (LX + 1.0, LY), (RX + 1.0, RY + 1.0), (RX + 1.8, RY - 0.2)):
    add_light('POINT', (px, py, FLOOR + 2.9), 220, size=0.25, color=(1.0, 0.80, 0.55))
sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN')); sc.collection.objects.link(sun)
sun.data.energy = 2.0; sun.data.color = (1.0, 0.62, 0.40); sun.data.angle = math.radians(3)
sun.rotation_euler = (Vector((0, 0, 0)) - Vector((-30, 40, 8))).to_track_quat('-Z', 'Y').to_euler()
w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True
w.node_tree.nodes['Background'].inputs['Color'].default_value = (0.20, 0.16, 0.26, 1); w.node_tree.nodes['Background'].inputs['Strength'].default_value = 0.6
sc.render.engine = 'CYCLES'; sc.cycles.device = 'CPU'

# ---- the bake: diffuse light x albedo into a colour attribute on every static object (emissive and glass left as they are)
def obj_bakeable(ob): return ob.type == 'MESH' and ob.get('mat') is not None and not MAT[ob['mat']]['emit'] and not MAT[ob['mat']]['glass']
if BAKE:
    sc.cycles.samples = int(os.environ.get('BAKE_SAMPLES', '48'))
    sc.cycles.bake_type = 'DIFFUSE'
    sc.render.bake.use_pass_direct = True; sc.render.bake.use_pass_indirect = True; sc.render.bake.use_pass_color = True
    sc.render.bake.target = 'VERTEX_COLORS'
    bpy.ops.object.select_all(action='DESELECT')
    targets = [ob for ob in OBJS if obj_bakeable(ob)]
    for ob in targets:
        ca = ob.data.color_attributes.new('bake', 'FLOAT_COLOR', 'CORNER')
        ob.data.color_attributes.active_color = ca
        ob.select_set(True)
    bpy.context.view_layer.objects.active = targets[0]
    print('BAKING', len(targets), 'objects', sum(len(o.data.loops) for o in targets), 'corners', flush=True)
    bpy.ops.object.bake(type='DIFFUSE', target='VERTEX_COLORS')
    print('BAKED', flush=True)

# ---- export: per corner (baked colour or the material's own), material code and gloss in attr.x
def write(path, objs, glass):
    bpy.context.view_layer.update()
    dg = bpy.context.evaluated_depsgraph_get()
    chunks = []
    for ob in objs:
        m = MAT[ob['mat']]
        if m['glass'] != glass: continue
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg), preserve_all_data_layers=True, depsgraph=dg)
        me.transform(ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles(); n = len(me.loop_triangles)
        if n == 0: bpy.data.meshes.remove(me); continue
        tl = np.empty(n * 3, np.int32); me.loop_triangles.foreach_get('loops', tl)
        lv = np.empty(len(me.loops), np.int32); me.loops.foreach_get('vertex_index', lv)
        co = np.empty(len(me.vertices) * 3, np.float32); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3)
        cn = np.empty(len(me.loops) * 3, np.float32); me.corner_normals.foreach_get('vector', cn); cn = cn.reshape(-1, 3)
        # lamps and LEDs full, signs a little less, the backlit posters and photos only glowing softly
        ek = min(1.0, max(0.45, m['emitk'] / 4.0)) if m['emit'] else 1.0
        rgb = np.tile(np.array(m['srgb'], np.float32) * ek, (len(me.loops), 1))
        if 'bake' in me.color_attributes:
            ca = me.color_attributes['bake']
            col = np.empty(len(ca.data) * 4, np.float32); ca.data.foreach_get('color', col); col = col.reshape(-1, 4)[:, :3]
            if len(col) == len(me.loops):
                rgb = np.clip(col, 0, 4) ** (1 / 2.2)            # linear light -> the game's sRGB-ish vertex colour
        code = m['code']
        a0 = (float(code) + min(0.95, m['gloss']) * 0.5) if code else (-1.0 - m['gloss'])
        arr = np.zeros((n * 3, 12), np.float32)
        arr[:, 0:3] = co[lv[tl]]; arr[:, 3:6] = cn[tl]
        arr[:, 8] = a0; arr[:, 9:12] = rgb[tl]
        chunks.append(arr)
        bpy.data.meshes.remove(me)
    a = np.concatenate(chunks) if chunks else np.zeros((0, 12), np.float32)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    print('EXPORT', os.path.basename(path), len(a), 'verts', flush=True)
hi = OBJS; lo = [o for o in OBJS if o.get('tier') == 'core']
write(os.path.join(OUT, 'interior_hi.mesh'), hi, False); write(os.path.join(OUT, 'interior_hi_glass.mesh'), hi, True)
write(os.path.join(OUT, 'interior_lo.mesh'), lo, False); write(os.path.join(OUT, 'interior_lo_glass.mesh'), lo, True)
# the turntable top (not baked: it turns; a gloss black disc with a brushed rim and a ring of LEDs)
TIER[0] = 'tt'
ACC.clear()
disc('gloss_black', (0, 0), HR - 0.02, 0.0, segs=64, rings=8)
for k in range(64):
    a0 = 2 * math.pi * k / 64; a1 = 2 * math.pi * (k + 1) / 64
    poly('chrome', [((HR - 0.02) * math.cos(a0), (HR - 0.02) * math.sin(a0), 0.0), ((HR - 0.02) * math.cos(a1), (HR - 0.02) * math.sin(a1), 0.0),
                    ((HR - 0.02) * math.cos(a1), (HR - 0.02) * math.sin(a1), -0.08), ((HR - 0.02) * math.cos(a0), (HR - 0.02) * math.sin(a0), -0.08)])
    poly('led_cool', [((HR - 0.35) * math.cos(a0), (HR - 0.35) * math.sin(a0), 0.004), ((HR - 0.35) * math.cos(a1), (HR - 0.35) * math.sin(a1), 0.004),
                      ((HR - 0.30) * math.cos(a1), (HR - 0.30) * math.sin(a1), 0.004), ((HR - 0.30) * math.cos(a0), (HR - 0.30) * math.sin(a0), 0.004)])
for e in (-1.6, 1.6):
    box('black_steel', (e, 0, 0.15), (0.12, 0.9, 0.15))
    for sd in (-1, 1): box('leather', (e, sd * 0.5, 0.35), (0.12, 0.26, 0.06), rx=sd * 0.6)
tt = []
for (m, tier), a in ACC.items():
    arr = []
    mm = MAT[m]; code = mm['code']
    a0 = (float(code) + mm['gloss'] * 0.5) if code else (-1.0 - mm['gloss'])
    for f in a.f:
        pts = [Vector(a.v[i]) for i in f]
        nrm = (pts[1] - pts[0]).cross(pts[2] - pts[0]).normalized() if len(pts) >= 3 else Vector((0, 0, 1))
        for k in range(1, len(pts) - 1):
            for p in (pts[0], pts[k], pts[k + 1]):
                arr.append([p.x, p.y, p.z, nrm.x, nrm.y, nrm.z, 0, 0, a0, *mm['srgb']])
    tt.extend(arr)
tt = np.array(tt, np.float32)
open(os.path.join(OUT, 'turntable.mesh'), 'wb').write(zlib.compress(struct.pack('>i', len(tt)) + tt.astype('>f4').tobytes(), 9))
print('EXPORT turntable.mesh', len(tt), flush=True)
# fake light shafts: tall thin cones under the track spots aimed at the displays and from the skylight, drawn additively
sh = []
def cone(apex, base, r, a_top=0.0):
    apex = Vector(apex); base = Vector(base); d = (base - apex).normalized()
    ref = Vector((0, 0, 1)) if abs(d.z) < 0.9 else Vector((1, 0, 0)); nn = d.cross(ref).normalized(); bb = d.cross(nn)
    for k in range(12):
        a0 = 2 * math.pi * k / 12; a1 = 2 * math.pi * (k + 1) / 12
        p0 = base + r * (math.cos(a0) * nn + math.sin(a0) * bb); p1 = base + r * (math.cos(a1) * nn + math.sin(a1) * bb)
        for (p, t_) in ((apex, 1.0), (p0, 0.0), (p1, 0.0)):
            sh.append([p.x, p.y, p.z, 0, 0, 1, 0, t_, 15.0, 1.0, 0.86, 0.62])
for (b, x, y, z, h, kind) in DISP:
    cone((x, y * 0.85, EAVE - 0.9), (x, y, z + 0.2), 1.6)
for an in (0.0, 2.1, 4.2):
    cone((HX + 5.5 * math.cos(an), HY + 5.5 * math.sin(an), EAVE - 0.8), (HX, HY, STAGE), 2.2)
sh = np.array(sh, np.float32)
open(os.path.join(OUT, 'shafts.mesh'), 'wb').write(zlib.compress(struct.pack('>i', len(sh)) + sh.astype('>f4').tobytes(), 9))
# layout: where each boat stands (and the model case, the hanging models and the engines)
with open(os.path.join(OUT, 'layout.txt'), 'w') as f:
    f.write('# kind mesh x y z headingRad scale\n')
    # the hall (camera bounds, the height of the spots), the basin, your berth and the paths in and out of it
    f.write('hall - %.2f %.2f %.2f 0 1\n' % (HL, HW, EAVE))
    f.write('basin - %.2f %.2f %.2f 0 1\n' % (BX0, HL, BHW))
    f.write('berth - %.3f %.3f 0 %.4f 1\n' % BERTH)
    P_IN = [(HL + 9, 0), (HL - 4, 0), (30.5, -2.4), (27.5, -5.6), (BERTH[0], BERTH[1])]
    P_OUT = [(BERTH[0], BERTH[1]), (19.0, -5.6), (16.4, -3.4), (16.0, 0.0), (17.6, 3.0), (21.0, 3.6), (27.0, 2.0), (HL - 2, 0.0), (HL + 9, 0.0)]
    f.write('path_in - ' + ' '.join('%.2f %.2f' % p for p in P_IN) + '\n')
    f.write('path_out - ' + ' '.join('%.2f %.2f' % p for p in P_OUT) + '\n')
    for (b, x, y, z, h, kind) in DISP: f.write('%s %s %.3f %.3f %.3f %.4f 1\n' % (kind, b, x, y, z, h))
    f.write('case %s %.3f %.3f %.3f %.4f %.3f\n' % MODEL_CASE)
    for (b, x, y, z, h) in HANG: f.write('hang %s %.3f %.3f %.3f %.4f 0.2\n' % (b, x, y, z, h))
    for (x, y, z, s_) in ENG: f.write('engine outboard115 %.3f %.3f %.3f %.4f %.3f\n' % (x, y, z, math.pi, s_))
    f.write('turntable - %.3f %.3f %.3f 0 1\n' % (HX, HY, STAGE + 0.02))
print('LAYOUT done', flush=True)
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(OUT, 'dealer_interior.blend'), compress=True)

if '--norender' not in sys.argv:
    cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); sc.collection.objects.link(cam); sc.camera = cam
    sc.cycles.samples = int(os.environ.get('SAMPLES', '32')); sc.cycles.use_denoising = True
    sc.render.resolution_x, sc.render.resolution_y = 1280, 800
    sc.render.image_settings.file_format = 'JPEG'
    # a water plane for the photos (the game draws its own)
    wm = bpy.data.materials.new('water'); wm.use_nodes = True; p = wm.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (0.01, 0.03, 0.035, 1); p.inputs['Roughness'].default_value = 0.03
    me = bpy.data.meshes.new('water'); me.from_pydata([(BX0, -BHW, 0), (HL + 60, -BHW * 6, 0), (HL + 60, BHW * 6, 0), (BX0, BHW, 0)], [], [(0, 1, 2, 3)])
    me.materials.append(wm); wo = bpy.data.objects.new('water', me); sc.collection.objects.link(wo)
    views = [('gate', (HL - 2.0, 0.0, FLOOR + 4.0), (-12, 0, FLOOR + 1.0), 18),
             ('hero', (-4.5, -6.5, FLOOR + 2.4), (-12.5, 0, STAGE + 1.0), 24),
             ('reception', (-9.0, -3.0, FLOOR + 2.0), (-20, -8.0, FLOOR + 1.5), 22),
             ('lounge', (-6.0, 4.0, FLOOR + 2.2), (-17.5, 10.0, FLOOR + 1.5), 22),
             ('floor', (-3.0, 2.0, FLOOR + 3.5), (12, 10, FLOOR + 0.8), 20),
             ('engines', (-14.0, 4.0, FLOOR + 1.8), (-22, 6.5, FLOOR + 2.0), 24)]
    only = os.environ.get('VIEWS')
    for (tag, loc, tgt, lens) in views:
        if only and tag not in only.split(','): continue
        cam.location = loc; cam.data.lens = lens
        cam.rotation_euler = (Vector(tgt) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
        sc.render.filepath = os.path.join(OUT, f'interior_{tag}.jpg')
        bpy.ops.render.render(write_still=True); print('PHOTO', tag, flush=True)
