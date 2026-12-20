"""The workshops seen from the water: one building per yard, in the style of its interior, with the door opening the game
closes with its own roll-up shutter (GameRenderer.drawWorkshopDoors). Exported as landmarks (assets/landmarks/ws_<id>.mesh,
the city's own material layers so they sit in the city's light): local +x into the building from the door, the origin at
the middle of the building (x = 0 is 11 m in from the door), z = 0 the water.
  python3 exterior.py OUTDIR"""
import sys, os, math, struct, zlib
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import bpy, bmesh
import numpy as np
bpy.ops.wm.read_factory_settings(use_empty=True)
import lib
from lib import *
OUT = os.path.abspath(sys.argv[-1]); os.makedirs(OUT, exist_ok=True)

# city material layers (assets/tex/c_NN): code = layer (>= 0) with a tint, or -1 - gloss flat, -0.5 a light
EXT = {}
def em(name, code, rgb):
    gm(name, rgb); EXT[name] = (code, rgb)
em('x_brick', 11, (1.0, 0.95, 0.92)); em('x_brick2', 13, (1.0, 1.0, 1.0)); em('x_plaster', 16, (1.0, 1.0, 1.0))
em('x_plaster_petrol', 16, (0.35, 0.62, 0.66)); em('x_plaster_ochre', 16, (1.0, 0.80, 0.55)); em('x_concrete', 10, (1.0, 1.0, 1.0))
em('x_stone', 17, (1.0, 1.0, 1.0)); em('x_istria', 16, (1.05, 1.05, 1.02)); em('x_roof', 19, (1.0, 1.0, 1.0)); em('x_metal', 31, (0.9, 0.92, 0.95))
em('x_metal_dark', 31, (0.35, 0.37, 0.4)); em('x_wood', 26, (1.0, 1.0, 1.0)); em('x_wood_dark', 28, (1.0, 1.0, 1.0)); em('x_rust', 33, (1.0, 1.0, 1.0))
em('x_red', -1.5, (0.72, 0.08, 0.06)); em('x_yellow', -1.45, (0.95, 0.68, 0.06)); em('x_black', -1.3, (0.05, 0.05, 0.06)); em('x_white', -1.4, (0.9, 0.9, 0.88))
em('x_dark', -1.1, (0.03, 0.035, 0.04)); em('x_glass', -1.9, (0.12, 0.2, 0.25)); em('x_steel', -1.7, (0.55, 0.58, 0.6)); em('x_teal', -1.4, (0.05, 0.32, 0.34))
em('x_light', -0.5, (1.0, 0.85, 0.6)); em('x_sign_w', -0.5, (0.95, 0.95, 0.92)); em('x_sign_r', -0.5, (1.0, 0.2, 0.15)); em('x_sign_y', -0.5, (1.0, 0.75, 0.2))

D0 = -11.0; D1 = 11.0; HW = 9.0     # the building: from the door (x = -11) back 22 m, 18 m wide

def shell(wall, H, door_hw, door_h=5.4, base=None, inside='x_dark'):
    """the walls with the door opening in the front; a dark hall behind the door (the city never sees in)"""
    for sy in (-1, 1): box(wall, (0, sy * (HW - 0.15), H / 2), (11.0, 0.15, H / 2), grid=True, cell=2.0)
    box(wall, (D1 - 0.15, 0, H / 2), (0.15, HW, H / 2), grid=True, cell=2.0)
    for sy in (-1, 1):
        w = (HW - door_hw) / 2; box(wall, (D0 + 0.15, sy * (door_hw + w), H / 2), (0.15, w, H / 2), grid=True, cell=2.0)
    box(wall, (D0 + 0.15, 0, door_h + (H - door_h) / 2), (0.15, door_hw, (H - door_h) / 2))
    if base:
        for sy in (-1, 1): box(base, (0, sy * (HW + 0.02), 0.6), (11.05, 0.05, 0.6))
        for sy in (-1, 1): w = (HW - door_hw) / 2; box(base, (D0 - 0.02, sy * (door_hw + w), 0.6), (0.05, w, 0.6))
    # inside, just past the door: a dark hall and dark water, a few lamps
    box(inside, (D0 + 6.0, 0, -0.2), (5.5, door_hw, 0.05))
    for sy in (-1, 1): box(inside, (D0 + 6.0, sy * door_hw, door_h / 2), (5.5, 0.05, door_h / 2))
    box(inside, (D0 + 11.4, 0, door_h / 2), (0.05, door_hw, door_h / 2)); box(inside, (D0 + 6.0, 0, door_h), (5.5, door_hw, 0.05))
    for k in range(3): box('x_light', (D0 + 3 + k * 3, 0, door_h - 0.08), (0.6, 0.06, 0.02))
    # the drum of the shutter over the door, the door's frame
    box('x_steel', (D0 - 0.25, 0, door_h + 0.35), (0.25, door_hw + 0.5, 0.35))
    for sy in (-1, 1): box('x_steel', (D0 - 0.08, sy * (door_hw + 0.25), door_h / 2), (0.08, 0.12, door_h / 2))
    for sy in (-1, 1):
        for k in range(8): box('x_yellow' if k % 2 else 'x_black', (D0 - 0.17, sy * (door_hw + 0.25), 0.3 + k * 0.6), (0.01, 0.12, 0.3))

def front(H, door_hw, accent, trim='x_istria', lamp_z=4.7):
    """the water front round the door: pilasters, a cornice, a stone band, windows with frames and bars, wall lamps
    either side of the door, rubber fenders along the base, downpipes and a vent - so it reads as a working yard"""
    side_c = lambda sy: sy * (door_hw + (HW - door_hw) / 2)
    side_w = (HW - door_hw) / 2
    box(accent, (D0 - 0.08, 0, H - 0.18), (0.1, HW + 0.12, 0.18))                       # cornice
    for sy in (-1, 1):
        box(trim, (D0 - 0.05, side_c(sy), 1.35), (0.06, side_w, 0.12))                  # stone band
        for y in (door_hw + 0.75, HW - 0.35):
            box(accent, (D0 - 0.07, sy * y, H / 2), (0.08, 0.22, H / 2))                 # pilasters
        # two windows a side
        for y in (abs(side_c(sy)),):
            box('x_white', (D0 - 0.05, sy * y, 3.1), (0.04, 0.72, 0.95)); box('x_glass', (D0 - 0.07, sy * y, 3.1), (0.02, 0.6, 0.83))
            box('x_white', (D0 - 0.09, sy * y, 3.1), (0.015, 0.03, 0.83)); box('x_white', (D0 - 0.09, sy * y, 3.25), (0.015, 0.6, 0.025))
            box(trim, (D0 - 0.1, sy * y, 2.1), (0.1, 0.82, 0.06))                         # sill
            for b in range(4): box('x_metal_dark', (D0 - 0.12, sy * y - 0.45 + b * 0.3, 3.0), (0.012, 0.012, 0.75))  # bars
        # a wall lamp each side of the door, its arm and its glow
        y = sy * (door_hw + 0.95)
        box('x_metal_dark', (D0 - 0.25, y, lamp_z + 0.15), (0.25, 0.03, 0.03)); box('x_metal_dark', (D0 - 0.48, y, lamp_z), (0.1, 0.12, 0.12))
        box('x_light', (D0 - 0.48, y, lamp_z - 0.14), (0.08, 0.1, 0.02))
        # rubber fenders along the base, a downpipe at the corner
        for f in range(3): box('x_black', (D0 - 0.14, side_c(sy) - side_w * 0.6 + f * side_w * 0.6, 0.55), (0.14, 0.32, 0.12))
        box('x_metal_dark', (D0 - 0.09, sy * (HW - 0.12), H / 2), (0.06, 0.06, H / 2))
    box('x_metal_dark', (D0 - 0.05, 5.6, H - 1.2), (0.04, 0.55, 0.3))                    # vent
    for g in range(5): box('x_black', (D0 - 0.07, 5.6, H - 1.38 + g * 0.09), (0.01, 0.5, 0.012))

def sign(txt, z, size, m, x=D0 - 0.02, panel=None, pw=None):
    if panel: box(panel, (x + 0.04, 0, z), (0.06, pw or (len(txt) * size * 0.36 + 0.5), size * 0.9))
    text(txt, (x - 0.04, 0, z), '-x', size, m, depth=0.04)

def pitched(H, rise, m, over=0.5):
    for sy in (-1, 1):
        a = (D0 - over, sy * (HW + over), H); b = (D1 + over, sy * (HW + over), H); c = (D1 + over, 0, H + rise); d = (D0 - over, 0, H + rise)
        poly(m, [a, b, c, d] if sy < 0 else [d, c, b, a])
    for x in (D0, D1):
        poly('x_plaster', [(x, -HW, H), (x, HW, H), (x, 0, H + rise)] if x == D1 else [(x, HW, H), (x, -HW, H), (x, 0, H + rise)])

def colombuola():
    H = 7.5
    shell('x_plaster_petrol', H, 3.9, base='x_brick')
    # a barrel vault of corrugated sheet, glazed strips
    n = 14
    for k in range(n):
        a0 = math.pi * k / n; a1 = math.pi * (k + 1) / n
        y0 = -HW * math.cos(a0); y1 = -HW * math.cos(a1); z0 = H + 3.2 * math.sin(a0); z1 = H + 3.2 * math.sin(a1)
        m = 'x_glass' if k in (3, 10) else 'x_metal'
        poly(m, [(D0 - 0.4, y0, z0), (D1 + 0.4, y0, z0), (D1 + 0.4, y1, z1), (D0 - 0.4, y1, z1)][::-1])
    for x in (D0, D1):
        pts = [(x, -HW * math.cos(math.pi * k / n), H + 3.2 * math.sin(math.pi * k / n)) for k in range(n + 1)]
        poly('x_plaster_petrol', pts if x == D1 else pts[::-1])
    for k in range(5): box('x_yellow', (-8 + k * 4, HW + 0.05, 5.0), (0.15, 0.04, 2.0))      # the crane's columns showing
    front(H, 3.9, 'x_plaster', 'x_istria')
    sign('COLOMBUOLA', 8.4, 0.75, 'x_sign_y', panel='x_dark', pw=4.8)
    sign('OFFICINA NAUTICA', 7.65, 0.28, 'x_white')

def mercato():
    H = 8.5
    shell('x_concrete', H, 3.9)
    box('x_concrete', (0, 0, H + 0.1), (11.2, HW + 0.2, 0.1))
    for k in range(6):
        x = D0 + 1 + k * 4
        for sy in (-1, 1): box('x_red', (x, sy * (HW + 0.12), H / 2), (0.15, 0.1, H / 2))
    for sy in (-1, 1): box('x_red', (0, sy * (HW + 0.12), H - 0.3), (11, 0.1, 0.18))
    for sy in (-1, 1): box('x_glass', (0, sy * (HW + 0.02), 6.9), (10.5, 0.02, 0.8))
    box('x_concrete', (-6.5, -5.5, H + 1.8), (2.6, 2.3, 1.8))         # the tower
    front(H, 3.9, 'x_red', 'x_concrete')
    sign('OFFICINA MERCATO', 7.55, 0.62, 'x_sign_w', panel='x_red', pw=5.4)

def darsena():
    H = 7.4
    shell('x_metal_dark', H, 3.3)
    # the sawtooth roof: three teeth with glazing facing north
    for k in range(3):
        y0 = -HW + k * 6; y1 = y0 + 6
        poly('x_metal_dark', [(D0, y0, H), (D1, y0, H), (D1, y1, H + 2.0), (D0, y1, H + 2.0)][::-1])
        poly('x_glass', [(D0, y1, H), (D1, y1, H), (D1, y1, H + 2.0), (D0, y1, H + 2.0)])
        for x in (D0, D1): poly('x_metal_dark', [(x, y0, H), (x, y1, H), (x, y1, H + 2.0)] if x == D1 else [(x, y1, H), (x, y0, H), (x, y1, H + 2.0)])
    for sy in (-1, 1): box('x_glass', (0, sy * (HW + 0.02), 6.0), (10.5, 0.02, 0.6))
    for sy in (-1, 1): box('x_teal', (0, sy * (HW + 0.05), 4.6), (11.0, 0.03, 0.12))
    front(H, 3.3, 'x_teal', 'x_steel')
    sign('DARSENA 27', 6.75, 0.72, 'x_sign_w', panel='x_dark', pw=4.2)

def squero():
    H = 7.0
    shell('x_brick2', H, 3.9, base='x_istria')
    pitched(H, 3.4, 'x_roof')
    for sy in (-1, 1):
        for k in range(5):
            x = -7 + k * 3.6
            box('x_istria', (x, sy * (HW + 0.03), 3.4), (0.75, 0.05, 1.25)); box('x_dark', (x, sy * (HW + 0.06), 3.4), (0.62, 0.02, 1.1))
    box('x_wood_dark', (D0 - 0.1, 0, 5.9), (0.1, 4.4, 0.25))
    front(H, 3.9, 'x_istria', 'x_istria')
    sign('SQUERO DELLA GIUDECCA', 7.7, 0.44, 'x_white')
    text('dal 1873', (D0 - 0.06, 0, 7.15), '-x', 0.24, 'x_sign_y', depth=0.03)

def corse():
    H = 8.0
    shell('x_metal_dark', H, 3.7)
    box('x_black', (0, 0, H + 0.1), (11.2, HW + 0.2, 0.1))
    for sy in (-1, 1): box('x_red', (0, sy * (HW + 0.05), 3.0), (11.0, 0.03, 0.18)); box('x_white', (0, sy * (HW + 0.05), 2.7), (11.0, 0.03, 0.06))
    for sy in (-1, 1): box('x_glass', (0, sy * (HW + 0.02), 6.2), (10.5, 0.02, 0.7))
    for k in range(12): box('x_white' if k % 2 else 'x_black', (D0 - 0.05, -2.4 + k * 0.4, H - 0.4), (0.02, 0.2, 0.2))
    front(H, 3.7, 'x_red', 'x_steel')
    sign('MISERICORDIA CORSE', 6.85, 0.58, 'x_sign_r', panel='x_black', pw=6.2)

def write_ext(path, objs):
    bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get()
    chunks = []
    for ob in objs:
        code, rgb = EXT[ob['mat']]
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg), depsgraph=dg); me.transform(ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles(); n = len(me.loop_triangles)
        if n == 0: continue
        arr = np.zeros((n * 3, 12), np.float32); k = 0
        for t in me.loop_triangles:
            nr = t.normal
            for vi in t.vertices:
                co = me.vertices[vi].co
                arr[k, 0:3] = co; arr[k, 3:6] = nr; arr[k, 8] = code; arr[k, 9:12] = rgb; k += 1
        chunks.append(arr)
    a = np.concatenate(chunks)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    print('EXPORT', os.path.basename(path), len(a), flush=True)

for nm, fn in (('colombuola', colombuola), ('mercato', mercato), ('darsena27', darsena), ('squero', squero), ('corse', corse)):
    lib.ACC.clear(); lib.TEXTS.clear(); lib.OBJS.clear()
    coll = bpy.data.collections.new(nm); bpy.context.scene.collection.children.link(coll)
    fn()
    build_objects(coll)
    write_ext(os.path.join(OUT, f'ws_{nm}.mesh'), lib.OBJS)
    for o in list(coll.objects): bpy.data.objects.remove(o)
