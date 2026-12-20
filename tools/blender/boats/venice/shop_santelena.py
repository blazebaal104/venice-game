"""Marina di Sant'Elena - the boat dealer (sporty and luxury boats), as a Venetian "cavana": a long brick boat shed
standing in the water, Istrian-stone trim, two great arched water gates on the canal, a covered dock inside under a
timber-trussed roof with a glazed ridge, two walkways along the walls and a floating pontoon down the middle, the boats
for sale moored either side (the real models: tools/blender/boats/venice/*.py exported to .mesh), a glass office with
the counter at the back, the lit sign over the gates, bricole and a waiting pontoon in front.
Coordinates: metres, x along the shed (the gates at +x, facing the canal), y across, z up, water at z = 0.
  python3 shop_santelena.py OUTDIR MESHDIR      (MESHDIR holds shadow19.mesh, asmarine580.mesh, keylargo27.mesh, albatro28race.mesh)"""
import math, os, sys, struct, zlib
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
import bpy, bmesh
from mathutils import Vector, Matrix

args = [a for a in sys.argv[1:] if not a.startswith('-')]
OUT = os.path.abspath(args[0] if args else 'out'); MESHES = os.path.abspath(args[1] if len(args) > 1 else OUT)
os.makedirs(OUT, exist_ok=True)

LEN, WID = 36.0, 19.0           # outside of the walls
WALL = 0.55
EAVE, RIDGE = 7.2, 10.6
WALK = 0.85                     # walkway height above the water
X0, X1 = -LEN / 2, LEN / 2

S.reset()
M = S.mat
M('brick', (0.58, 0.27, 0.18), rough=0.85, grain=((0.46, 0.19, 0.12), (0.66, 0.33, 0.22), (8, 8, 8)))
M('brick_dark', (0.40, 0.17, 0.11), rough=0.9)
M('stone', (0.90, 0.88, 0.82), rough=0.6)
M('tile', (0.62, 0.26, 0.16), rough=0.8)
M('timber', (0.40, 0.26, 0.15), rough=0.6, grain=((0.30, 0.19, 0.10), (0.50, 0.34, 0.19), (0.3, 30, 30)))
M('deck', (0.56, 0.40, 0.24), rough=0.65, grain=((0.44, 0.30, 0.17), (0.66, 0.50, 0.32), (0.25, 50, 50)))
M('steel_dark', (0.12, 0.13, 0.14), rough=0.4, metal=0.8)
M('chrome', (0.90, 0.91, 0.93), rough=0.1, metal=1.0, gloss=0.9)
M('glass', (0.55, 0.65, 0.68), rough=0.03, alpha=0.25, gloss=0.95, glass=True)
M('sign', (0.05, 0.10, 0.22), rough=0.3, coat=0.6)
M('sign_text', (1.0, 0.92, 0.70), rough=0.2, emit=3.0, gloss=0.8)
M('lamp', (1.0, 0.86, 0.62), rough=0.2, emit=8.0, gloss=0.8)
M('pile_blue', (0.10, 0.25, 0.55), rough=0.5, coat=0.3)
M('pile_white', (0.92, 0.92, 0.90), rough=0.5, coat=0.3)
M('pile_wood', (0.36, 0.28, 0.20), rough=0.9)
M('fender', (0.08, 0.08, 0.09), rough=0.7)
M('office', (0.94, 0.93, 0.90), rough=0.4)
M('counter', (0.15, 0.16, 0.18), rough=0.3, coat=0.5)
M('flag_g', (0.0, 0.55, 0.27), rough=0.9, gloss=0.1); M('flag_w', (0.96, 0.96, 0.95), rough=0.9, gloss=0.1); M('flag_r', (0.80, 0.07, 0.10), rough=0.9, gloss=0.1)
C = S.collection('shop_santelena')

def box(name, c, h, mt, bev=0.0, coll=C):
    x, y, z = c; a, b, d = h
    v = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, coll, smooth=False, bevel=bev)

def arch_cutter(name, x, y, z0, w, h, depth, axis='x'):
    """a round-headed opening as a prism, to subtract from a wall"""
    pts = [(-w / 2, 0.0), (w / 2, 0.0)]
    r = w / 2
    for k in range(17):
        a = math.pi * k / 16
        pts.insert(-1 if False else len(pts) - 1, None) if False else None
    prof = [(-w / 2, 0.0), (w / 2, 0.0), (w / 2, h - r)] + [(r * math.cos(math.pi * k / 16), h - r + r * math.sin(math.pi * k / 16)) for k in range(1, 16)] + [(-w / 2, h - r)]
    v, f = [], []
    for s in (-1, 1):
        for (u, zz) in prof:
            if axis == 'x': v.append((x + s * depth / 2, y + u, z0 + zz))
            else: v.append((x + u, y + s * depth / 2, z0 + zz))
    n = len(prof)
    f.append(tuple(range(n))[::-1]); f.append(tuple(range(n, 2 * n)))
    for i in range(n):
        j = (i + 1) % n
        f.append((i, j, n + j, n + i))
    ob = S.obj(name, v, f, 'stone', C, smooth=False, weld=False)
    ob.hide_render = True; ob.hide_viewport = True
    return ob, prof

def cut(target, cutter):
    m = target.modifiers.new('cut', 'BOOLEAN'); m.operation = 'DIFFERENCE'; m.solver = 'EXACT'; m.object = cutter

# ---------------------------------------------------------------- the walls (standing in the water on a stone base)
walls = []
walls.append(box('wall_n', (0, WID / 2 - WALL / 2, EAVE / 2 - 0.4), (LEN / 2, WALL / 2, EAVE / 2 + 0.4), 'brick'))
walls.append(box('wall_s', (0, -WID / 2 + WALL / 2, EAVE / 2 - 0.4), (LEN / 2, WALL / 2, EAVE / 2 + 0.4), 'brick'))
walls.append(box('wall_back', (X0 + WALL / 2, 0, EAVE / 2 - 0.4), (WALL / 2, WID / 2 - WALL, EAVE / 2 + 0.4), 'brick'))
front = box('wall_front', (X1 - WALL / 2, 0, EAVE / 2 - 0.4), (WALL / 2, WID / 2 - WALL, EAVE / 2 + 0.4), 'brick')
# the gable ends up to the ridge
for xg, nm in ((X1 - WALL / 2, 'gable_front'), (X0 + WALL / 2, 'gable_back')):
    v = [(xg - WALL / 2, -WID / 2, EAVE), (xg - WALL / 2, WID / 2, EAVE), (xg - WALL / 2, 0, RIDGE), (xg + WALL / 2, -WID / 2, EAVE), (xg + WALL / 2, WID / 2, EAVE), (xg + WALL / 2, 0, RIDGE)]
    f = [(0, 2, 1), (3, 4, 5), (0, 1, 4, 3), (1, 2, 5, 4), (2, 0, 3, 5)]
    S.obj(nm, v, f, 'brick', C, smooth=False)
# the two great water gates in the front wall, and a round oculus in the gable
GW, GH = 6.4, 5.0
gates_y = (-4.4, 4.4)
for i, gy in enumerate(gates_y):
    c, prof = arch_cutter('gate_cut%d' % i, X1 - WALL / 2, gy, -0.6, GW, GH + 0.6, WALL * 3)
    cut(front, c)
    # Istrian-stone archivolt round each gate, and the keystone
    r = GW / 2
    arc = [(X1 + 0.02, gy + (r + 0.18) * math.cos(math.pi * k / 24), GH - r + (r + 0.18) * math.sin(math.pi * k / 24)) for k in range(25)]
    arc_in = [(X1 + 0.02, gy + (r - 0.0) * math.cos(math.pi * k / 24), GH - r + (r - 0.0) * math.sin(math.pi * k / 24)) for k in range(25)]
    v = []; f = []
    for a, b in zip(arc, arc_in): v += [a, b, (a[0] + 0.14, a[1], a[2]), (b[0] + 0.14, b[1], b[2])]
    for k in range(24):
        o = 4 * k
        f += [(o, o + 4, o + 6, o + 2), (o + 1, o + 3, o + 7, o + 5), (o + 2, o + 6, o + 7, o + 3), (o, o + 1, o + 5, o + 4)]
    S.obj('archivolt', v, f, 'stone', C, smooth=False)
    box('keystone', (X1 + 0.12, gy, GH + 0.10), (0.12, 0.22, 0.32), 'stone', 0.02)
    for s in (-1, 1):
        box('jamb', (X1 + 0.06, gy + s * (GW / 2 + 0.12), (GH - r) / 2 - 0.3), (0.08, 0.14, (GH - r) / 2 + 0.3), 'stone')
# long sides: a row of tall arched windows, lit from inside
for side in (1, -1):
    wall = walls[0] if side > 0 else walls[1]
    for k in range(7):
        x = X0 + 4.0 + k * 4.6
        c, _ = arch_cutter('win_cut', x, side * (WID / 2 - WALL / 2), WALK + 2.2, 1.5, 3.0, WALL * 3, axis='y')
        cut(wall, c)
        box('sill', (x, side * (WID / 2 + 0.06), WALK + 2.15), (0.95, 0.12, 0.06), 'stone')
        r = 0.75
        arc = [(x + (r + 0.12) * math.cos(math.pi * q / 12), side * (WID / 2 + 0.03), WALK + 2.2 + 3.0 - r + (r + 0.12) * math.sin(math.pi * q / 12)) for q in range(13)]
        v = []; f = []
        for p in arc: v += [p, (p[0], p[1] + side * 0.08, p[2]), (p[0] - (p[0] - x) * 0.14, p[1] + side * 0.08, p[2] - (p[2] - (WALK + 2.2 + 3.0 - r)) * 0.14)]
        for q in range(12):
            o = 3 * q
            f += [(o, o + 3, o + 4, o + 1), (o + 1, o + 4, o + 5, o + 2)]
        S.obj('win_arch', v, f, 'stone', C, smooth=False)
        # the glazing with an iron frame
        g = [(x - 0.75, side * (WID / 2 - WALL / 2), WALK + 2.2), (x + 0.75, side * (WID / 2 - WALL / 2), WALK + 2.2),
             (x + 0.75, side * (WID / 2 - WALL / 2), WALK + 4.45), (x - 0.75, side * (WID / 2 - WALL / 2), WALK + 4.45)]
        S.obj('window', g, [(0, 1, 2, 3)], 'glass', C, smooth=False, solidify=0.01)
# stone base course and a stone cornice under the eaves, quoins at the corners
for (c, h) in (((0, WID / 2 + 0.05, 0.25), (LEN / 2 + 0.05, 0.10, 0.65)), ((0, -WID / 2 - 0.05, 0.25), (LEN / 2 + 0.05, 0.10, 0.65)),
               ((X0 - 0.05, 0, 0.25), (0.10, WID / 2 + 0.05, 0.65)),
               ((0, WID / 2 + 0.06, EAVE - 0.1), (LEN / 2 + 0.1, 0.12, 0.12)), ((0, -WID / 2 - 0.06, EAVE - 0.1), (LEN / 2 + 0.1, 0.12, 0.12))):
    box('stone_band', c, h, 'stone')
for sx in (X0, X1):
    for sy in (-WID / 2, WID / 2):
        for q in range(9):
            zq = 1.0 + q * 0.7
            box('quoin', (sx + (0.05 if sx > 0 else -0.05), sy + (0.05 if sy > 0 else -0.05), zq), (0.30 if q % 2 else 0.18, 0.30 if q % 2 == 0 else 0.18, 0.15), 'stone')
# the roof: two tiled slopes with a glazed strip along the ridge; timber trusses inside
OV = 0.6
for side in (1, -1):
    v = [(X0 - OV, side * (WID / 2 + OV), EAVE - 0.35), (X1 + OV, side * (WID / 2 + OV), EAVE - 0.35),
         (X1 + OV, side * 1.6, RIDGE - 0.75), (X0 - OV, side * 1.6, RIDGE - 0.75)]
    S.obj('roof', v, [(0, 1, 2, 3) if side < 0 else (3, 2, 1, 0)], 'tile', C, smooth=False, solidify=0.18)
    # tile courses as ribs
    for k in range(60):
        x = X0 - OV + 0.2 + k * (LEN + 2 * OV - 0.4) / 59
        a = Vector((x, side * (WID / 2 + OV), EAVE - 0.25)); b = Vector((x, side * 1.6, RIDGE - 0.65))
        S.obj('tile_rib', [tuple(a + Vector((-0.06, 0, 0))), tuple(a + Vector((0.06, 0, 0))), tuple(b + Vector((0.06, 0, 0))), tuple(b + Vector((-0.06, 0, 0)))],
              [(0, 1, 2, 3)], 'tile', C, smooth=False, solidify=0.06)
    g = [(X0 + 1, side * 1.6, RIDGE - 0.75), (X1 - 1, side * 1.6, RIDGE - 0.75), (X1 - 1, 0, RIDGE), (X0 + 1, 0, RIDGE)]
    S.obj('skylight', g, [(0, 1, 2, 3)], 'glass', C, smooth=False, solidify=0.02)
box('ridge', (0, 0, RIDGE + 0.02), (LEN / 2 + OV, 0.12, 0.08), 'tile')
for k in range(8):
    x = X0 + 2.2 + k * 4.5
    box('tie_beam', (x, 0, EAVE - 0.3), (0.15, WID / 2 - WALL, 0.18), 'timber')
    for side in (1, -1):
        a = Vector((x, side * (WID / 2 - WALL), EAVE - 0.2)); b = Vector((x, 0, RIDGE - 0.4))
        d = (b - a); L_ = d.length; mid = (a + b) / 2
        ob = box('rafter', (0, 0, 0), (0.12, L_ / 2, 0.15), 'timber')
        ob.matrix_world = Matrix.Translation(mid) @ Matrix.Rotation(math.atan2(d.z, -side * d.y) * -side, 4, 'X')
    box('king_post', (x, 0, (EAVE + RIDGE) / 2 - 0.3), (0.12, 0.12, (RIDGE - EAVE) / 2 - 0.1), 'timber')

# ---------------------------------------------------------------- inside: walkways along the walls, the central floating pontoon, the office
WW = 2.0
for side in (1, -1):
    box('walkway', (0, side * (WID / 2 - WALL - WW / 2), WALK - 0.1), (LEN / 2 - WALL - 0.02, WW / 2, 0.1), 'deck')
    for k in range(34):
        x = X0 + 1.2 + k * 1.0
        box('walk_post', (x, side * (WID / 2 - WALL - WW + 0.12), WALK / 2 - 0.3), (0.10, 0.10, WALK / 2 + 0.3), 'pile_wood')
    # bollards and lights along the walkway edge
    for k in range(6):
        x = X0 + 4 + k * 5.4
        S.obj('bollard', *(lambda r=0.11, h=0.35, cx=x, cy=side * (WID / 2 - WALL - WW + 0.3): (
            [(cx + r * math.cos(2 * math.pi * q / 12), cy + r * math.sin(2 * math.pi * q / 12), WALK + zz) for zz in (0.0, h) for q in range(12)],
            [tuple(range(12))[::-1], tuple(range(12, 24))] + [(q, (q + 1) % 12, 12 + (q + 1) % 12, 12 + q) for q in range(12)]))(), 'steel_dark', C, smooth=True)
box('back_walk', (X0 + WALL + 2.0, 0, WALK - 0.1), (2.0, WID / 2 - WALL - 0.02, 0.1), 'deck')
PON_W = 2.4
box('pontoon', (2.2, 0, 0.32), (12.6, PON_W / 2, 0.12), 'deck', 0.02)
box('pontoon_float', (2.2, 0, 0.12), (12.5, PON_W / 2 - 0.1, 0.12), 'steel_dark')
for k in range(24):
    x = -10.0 + k * 1.05
    for s in (1, -1):
        box('cleat', (x + 0.5, s * (PON_W / 2 - 0.12), 0.47), (0.10, 0.025, 0.025), 'chrome', 0.01) if k % 4 == 0 else None
for k in range(10):          # the pontoon's lamp posts
    if k % 3: continue
    x = -9.5 + k * 2.6
    for s in (1, -1):
        c0 = (x, s * (PON_W / 2 - 0.2), 0.44)
        S.obj('lamp_post', [(c0[0] + 0.04 * math.cos(2 * math.pi * q / 8), c0[1] + 0.04 * math.sin(2 * math.pi * q / 8), c0[2] + zz) for zz in (0, 1.0) for q in range(8)],
              [(q, (q + 1) % 8, 8 + (q + 1) % 8, 8 + q) for q in range(8)], 'steel_dark', C)
        box('lamp_head', (x, s * (PON_W / 2 - 0.2), 1.48), (0.09, 0.09, 0.06), 'lamp', 0.02)
# the office at the back: glass box on the back walkway with a counter, a sofa, a big screen with the catalogue
OX = X0 + WALL + 2.0
box('office_floor', (OX, 0, WALK + 0.02), (1.9, 4.5, 0.02), 'office')
for s in (1, -1):
    box('office_post', (OX + 1.85, s * 4.45, WALK + 1.4), (0.05, 0.05, 1.4), 'steel_dark')
g = [(OX + 1.88, -4.4, WALK), (OX + 1.88, 4.4, WALK), (OX + 1.88, 4.4, WALK + 2.8), (OX + 1.88, -4.4, WALK + 2.8)]
S.obj('office_glass', g, [(0, 1, 2, 3)], 'glass', C, smooth=False, solidify=0.02)
box('office_roof', (OX, 0, WALK + 2.85), (1.95, 4.5, 0.06), 'office')
box('counter', (OX + 0.6, -1.5, WALK + 0.55), (0.35, 1.4, 0.55), 'counter', 0.03)
box('counter_top', (OX + 0.6, -1.5, WALK + 1.12), (0.42, 1.48, 0.03), 'office', 0.01)
box('screen_cat', (OX - 1.6, 1.8, WALK + 1.7), (0.04, 1.3, 0.75), 'counter', 0.02)
box('sofa', (OX - 0.9, 3.0, WALK + 0.25), (0.45, 1.1, 0.25), 'sign', 0.08)
box('back_sign', (X0 + WALL + 0.04, 0, WALK + 4.0), (0.03, 3.5, 0.5), 'sign', 0.02)

# ---------------------------------------------------------------- outside: the sign over the gates, flags, bricole, the waiting pontoon
box('sign_board', (X1 + 0.18, 0, GH + 1.0), (0.08, 7.5, 0.5), 'sign', 0.04)
cu = bpy.data.curves.new('sign', 'FONT'); cu.body = 'MARINA DI SANT\'ELENA'; cu.size = 0.62; cu.extrude = 0.03; cu.align_x = 'CENTER'; cu.align_y = 'CENTER'
cu.materials.append(S.MATS['sign_text']['mat'])
t_ = bpy.data.objects.new('sign_text', cu); C.objects.link(t_)
t_.matrix_world = Matrix.Translation((X1 + 0.28, 0, GH + 1.0)) @ Matrix(((0, 0, 1), (1, 0, 0), (0, 1, 0))).to_4x4()
cu2 = bpy.data.curves.new('sub', 'FONT'); cu2.body = 'BARCHE SPORTIVE E DI LUSSO'; cu2.size = 0.26; cu2.extrude = 0.01; cu2.align_x = 'CENTER'; cu2.align_y = 'CENTER'
cu2.materials.append(S.MATS['stone']['mat'])
t2 = bpy.data.objects.new('sign_sub', cu2); C.objects.link(t2)
t2.matrix_world = Matrix.Translation((X1 + 0.10, 0, GH + 0.25)) @ Matrix(((0, 0, 1), (1, 0, 0), (0, 1, 0))).to_4x4()
for k, mt in enumerate(('flag_g', 'flag_w', 'flag_r')):
    pass
for fy in (-9.0, 9.0):
    base = (X1 + 0.3, fy, GH + 1.6)
    S.obj('flagpole', [(base[0] + 0.03 * math.cos(2 * math.pi * q / 8), base[1] + 0.03 * math.sin(2 * math.pi * q / 8), base[2] + zz) for zz in (0, 3.2) for q in range(8)],
          [(q, (q + 1) % 8, 8 + (q + 1) % 8, 8 + q) for q in range(8)], 'chrome', C)
    for k, mt in enumerate(('flag_g', 'flag_w', 'flag_r')):
        v = [(base[0] + 0.05 + 0.3 * k + 0.0, base[1], base[2] + 2.4), (base[0] + 0.05 + 0.3 * (k + 1), base[1] + 0.05 * math.sin(k), base[2] + 2.4),
             (base[0] + 0.05 + 0.3 * (k + 1), base[1] + 0.05 * math.sin(k), base[2] + 3.15), (base[0] + 0.05 + 0.3 * k, base[1], base[2] + 3.15)]
        S.obj('flag', v, [(0, 1, 2, 3)], mt, C, smooth=False, solidify=0.01)
# bricole: three-pile bundles either side of the approach, painted in the marina's blue and white
def bricola(x, y):
    for k, (dx, dy) in enumerate(((0, 0), (0.32, 0.12), (0.12, -0.3))):
        cx, cy = x + dx, y + dy
        for q in range(6):
            z0 = -0.6 + q * 0.75
            mt = 'pile_wood' if q < 1 else ('pile_blue' if q % 2 else 'pile_white')
            S.obj('pile', [(cx + 0.16 * math.cos(2 * math.pi * a / 10), cy + 0.16 * math.sin(2 * math.pi * a / 10), z0 + zz) for zz in (0, 0.75) for a in range(10)],
                  [(a, (a + 1) % 10, 10 + (a + 1) % 10, 10 + a) for a in range(10)] + [tuple(range(10, 20))], mt, C)
    box('bricola_band', (x + 0.15, y - 0.06, 3.2), (0.32, 0.32, 0.06), 'steel_dark')
for by in (-9.5, -1.0, 1.0, 9.5):
    bricola(X1 + 8.0, by)
box('wait_pontoon', (X1 + 4.0, -11.5, 0.32), (6.0, 1.0, 0.12), 'deck', 0.02)
box('wait_float', (X1 + 4.0, -11.5, 0.12), (5.9, 0.9, 0.12), 'steel_dark')
for k in range(4):
    box('wait_fender', (X1 + 0.5 + k * 2.4, -10.45, 0.25), (0.25, 0.08, 0.12), 'fender', 0.05)
# the fondamenta lamps on the front
for fy in (-8.0, 0.0, 8.0):
    box('wall_lamp', (X1 + 0.25, fy, GH + 2.1 if fy == 0 else 4.0), (0.12, 0.15, 0.2), 'lamp', 0.04)

# ---------------------------------------------------------------- the boats for sale, the real models, moored either side of the pontoon
def load_mesh(path, name, coll):
    raw = zlib.decompress(open(path, 'rb').read()); n = struct.unpack('>i', raw[:4])[0]
    import numpy as np
    a = np.frombuffer(raw[4:4 + n * 48], dtype='>f4').reshape(n, 12).astype(np.float32)
    me = bpy.data.meshes.new(name)
    verts = a[:, 0:3]
    me.vertices.add(n); me.vertices.foreach_set('co', verts.ravel())
    nt = n // 3
    me.loops.add(n); me.loops.foreach_set('vertex_index', np.arange(n, dtype=np.int32))
    me.polygons.add(nt); me.polygons.foreach_set('loop_start', np.arange(0, n, 3, dtype=np.int32)); me.polygons.foreach_set('loop_total', np.full(nt, 3, dtype=np.int32))
    me.update(); me.validate()
    col = me.color_attributes.new('col', 'FLOAT_COLOR', 'CORNER')
    rgb = np.ones((n, 4), np.float32); rgb[:, 0:3] = np.clip(a[:, 9:12], 0, 1) ** 2.2
    col.data.foreach_set('color', rgb.ravel())
    gl = np.clip(-a[:, 8] - 1.0, 0, 1)
    me.normals_split_custom_set_from_vertices if False else None
    m = bpy.data.materials.new(name + '_m'); m.use_nodes = True
    ntree = m.node_tree; p = ntree.nodes['Principled BSDF']
    at = ntree.nodes.new('ShaderNodeVertexColor'); at.layer_name = 'col'
    ntree.links.new(at.outputs['Color'], p.inputs['Base Color'])
    p.inputs['Roughness'].default_value = 0.3; p.inputs['Coat Weight'].default_value = 0.4
    me.materials.append(m)
    me.shade_smooth()
    try: me.set_sharp_from_angle(angle=math.radians(40))
    except Exception: pass
    ob = bpy.data.objects.new(name, me); coll.objects.link(ob)
    return ob
DISPLAY = bpy.data.collections.new('display'); bpy.context.scene.collection.children.link(DISPLAY)
# (mesh, y side, x of its centre, heading 0 = bow to +x, the gates): bows towards the back wall so they show off to the gates
boats = [('albatro28race', -1, 5.0), ('keylargo27', 1, 5.2), ('shadow19', -1, -4.2), ('asmarine580', 1, -4.0)]
for (mesh, side, x) in boats:
    p = os.path.join(MESHES, mesh + '.mesh')
    if not os.path.exists(p): print('missing', p); continue
    ob = load_mesh(p, mesh, DISPLAY)
    bb = [ob.matrix_world @ Vector(c) for c in ob.bound_box]
    beam = max(v.y for v in bb) - min(v.y for v in bb)
    ob.matrix_world = Matrix.Translation((x, side * (PON_W / 2 + 0.45 + beam / 2), 0.0)) @ Matrix.Rotation(math.pi, 4, 'Z')
    # fenders between hull and pontoon
    for k in range(3):
        box('fender_hang', (x - 2.0 + k * 2.0, side * (PON_W / 2 + 0.18), 0.32), (0.10, 0.10, 0.22), 'fender', 0.08, coll=DISPLAY)
glass_ok = True
for g in ('albatro28race_glass', 'keylargo27_glass', 'shadow19_glass', 'asmarine580_glass'):
    pass

# the Blender file to open and review (everything live: booleans, modifiers), and a glTF for any other viewer
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(OUT, 'shop_santelena.blend'), compress=True)
try:
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, 'shop_santelena.glb'), export_format='GLB', export_apply=True, export_vertex_color='ACTIVE')
except Exception as e:
    try: bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, 'shop_santelena.glb'), export_format='GLB', export_apply=True)
    except Exception as e2: print('glb export failed', e2)
# export the building (without the display boats) for the game
S.export(C, os.path.join(OUT, 'shop_santelena'))

if '--norender' not in sys.argv:
    # light inside: warm area lights under the trusses, spots on the boats
    sc = bpy.context.scene
    for k in range(4):
        L_ = bpy.data.lights.new('in%d' % k, 'AREA'); L_.energy = 1600; L_.size = 5.0; L_.color = (1.0, 0.88, 0.70)
        o = bpy.data.objects.new('in%d' % k, L_); sc.collection.objects.link(o); o.location = (X0 + 5 + k * 8.5, 0, EAVE - 0.8)
    for (mesh, side, x) in boats:
        L_ = bpy.data.lights.new('spot', 'SPOT'); L_.energy = 1400; L_.spot_size = math.radians(55); L_.color = (1.0, 0.92, 0.80)
        o = bpy.data.objects.new('spot', L_); sc.collection.objects.link(o); o.location = (x, side * 4.5, EAVE - 0.6)
        o.rotation_euler = (Vector((x, side * 3.0, 0.5)) - o.location).to_track_quat('-Z', 'Y').to_euler()
    views = [('esterno', (X1 + 30, -22, 9.0), (X1 - 6, 0, 3.0), 30),
             ('portoni', (X1 + 16, 3.0, 2.6), (X1, 0, 3.4), 30),
             ('interno', (X0 + 4.5, -6.0, WALK + 2.4), (X1 - 6, 1.0, 0.6), 22),
             ('pontile', (X1 - 3.5, 0.0, 2.2), (X0 + 6, 0, 0.8), 24)]
    S.photos(OUT, 'shop_santelena', LEN, views=views, res=(1280, 800))
