"""Shared machinery for the boat workshops ("officine"): game materials, geometry accumulators, the conversion of the
artist's .blend (GTACTV-Cantieri-v3.blend) into game objects, the light bake into vertex colours, the export into the
game's .mesh format and a preview render that shows exactly what the phone shows (baked light x texture detail).

Game material codes (attr.x of the .mesh, read by render/WorkshopScene.kt):
  code >= 100            emissive (lamps, LEDs, screens, signs): rgb is the emitted colour
  20 <= code < 100       textured: tile = (code - 20) % 16 of the CC0 atlas (ws_atlas.jpg, 4x4), detail strength
                         = 1 / (1 + (code - 20) // 16) (full, half, a third); the fraction is gloss * 0.9.
                         rgb is the baked light x the material's tint; the shader multiplies the tile's local
                         variation (tile / tile mean), projected on the dominant axis of the normal (world metres)
  code < 0               flat: gloss = -1 - code, rgb is baked light x colour
Tiers: 'core' goes to both _hi and _lo, 'detail' only to _hi."""
import math, os, struct, zlib, json, random
import bpy, bmesh
import numpy as np
from mathutils import Vector, Matrix

HERE = os.path.dirname(os.path.abspath(__file__))
ATLAS = json.load(open(os.path.join(HERE, 'atlas_meta.json')))
TILE = {t['name']: t['tile'] for t in ATLAS}
TILE_M = {t['tile']: t['metres'] for t in ATLAS}

def lin(c): return tuple(max(0.0, x) ** 2.2 for x in c)
def srgb(c): return tuple(max(0.0, x) ** (1 / 2.2) for x in c)

# ------------------------------------------------------------------ materials
MAT = {}
def gm(name, col, tile=None, detail=0, gloss=0.15, emit=0.0, glass=False, metal=0.0):
    """col: sRGB tint. tile: atlas tile name or None. detail: 0 full, 1 half, 2 a third. emit: Cycles strength"""
    if name in MAT: return name
    m = bpy.data.materials.new('g_' + name); m.use_nodes = True
    p = m.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin(col), 1)
    p.inputs['Roughness'].default_value = max(0.05, 1 - gloss)
    p.inputs['Metallic'].default_value = 0.0          # the bake wants the diffuse colour; the game adds the gloss
    if emit:
        p.inputs['Emission Color'].default_value = (*lin(col), 1); p.inputs['Emission Strength'].default_value = emit
    if glass:
        p.inputs['Alpha'].default_value = 0.25; p.inputs['Transmission Weight'].default_value = 0.9
    MAT[name] = dict(mat=m, srgb=tuple(col), tile=(TILE[tile] if tile else None), detail=detail, gloss=min(0.95, gloss),
                     emit=emit > 0, emitk=emit, glass=glass, metal=metal)
    return name

def code_of(name):
    m = MAT[name]
    if m['emit']: return 100.0
    if m['tile'] is not None: return 20.0 + m['tile'] + 16 * m['detail'] + min(0.95, m['gloss']) * 0.9
    return -1.0 - m['gloss']

# a base palette every workshop can use
def base_materials():
    gm('concrete', (0.52, 0.50, 0.46), 'concrete_floor_02', gloss=0.18)
    gm('concrete_oily', (0.30, 0.30, 0.29), 'hangar_concrete_floor', gloss=0.30)
    gm('epoxy_grey', (0.42, 0.45, 0.45), 'garage_floor', 1, gloss=0.45)
    gm('epoxy_green', (0.22, 0.34, 0.30), 'garage_floor', 1, gloss=0.5)
    gm('brick', (0.55, 0.30, 0.24), 'red_brick_03', gloss=0.08)
    gm('brick_light', (0.80, 0.72, 0.60), 'white_sandstone_blocks_02', gloss=0.08)
    gm('istria', (0.86, 0.84, 0.78), 'white_sandstone_blocks_02', 1, gloss=0.15)
    gm('plaster_red', (0.62, 0.36, 0.28), 'red_plaster_weathered', gloss=0.06)
    gm('plaster_ochre', (0.74, 0.58, 0.36), 'red_plaster_weathered', 1, gloss=0.06)
    gm('plaster_white', (0.80, 0.78, 0.72), 'red_plaster_weathered', 2, gloss=0.06)
    gm('corrugated', (0.50, 0.53, 0.52), 'corrugated_iron_02', gloss=0.35)
    gm('panel_steel', (0.62, 0.64, 0.66), 'box_profile_metal_sheet', 1, gloss=0.45)
    gm('panel_anthracite', (0.17, 0.18, 0.20), 'box_profile_metal_sheet', 1, gloss=0.4)
    gm('rust', (0.45, 0.30, 0.20), 'rusty_metal_02', gloss=0.2)
    gm('checker', (0.50, 0.50, 0.48), 'metal_plate', 1, gloss=0.55)
    gm('wood_dark', (0.30, 0.20, 0.13), 'dark_wooden_planks', gloss=0.15)
    gm('wood_weathered', (0.38, 0.29, 0.21), 'weathered_planks', gloss=0.1)
    gm('wood_grey', (0.36, 0.33, 0.30), 'wood_planks_grey', gloss=0.1)
    gm('wood_varnish', (0.52, 0.28, 0.12), 'dark_wooden_planks', 1, gloss=0.7)
    gm('concrete_wall', (0.62, 0.60, 0.56), 'concrete_wall_008', gloss=0.1)
    gm('rubber_floor', (0.10, 0.10, 0.11), 'rubber_tiles', gloss=0.2)
    gm('shutter', (0.58, 0.60, 0.62), 'painted_metal_shutter', gloss=0.4)
    gm('steel', (0.60, 0.62, 0.64), gloss=0.55, metal=1)
    gm('steel_dark', (0.22, 0.23, 0.25), gloss=0.45, metal=1)
    gm('chrome', (0.85, 0.86, 0.88), gloss=0.9, metal=1)
    gm('alu', (0.75, 0.76, 0.78), gloss=0.5, metal=1)
    gm('cast_iron', (0.13, 0.14, 0.15), 'rusty_metal_02', 2, gloss=0.3)
    gm('black', (0.04, 0.04, 0.045), gloss=0.25)
    gm('rubber', (0.05, 0.05, 0.055), 'rubber_tiles', 2, gloss=0.12)
    gm('yellow', (0.95, 0.66, 0.06), 'rusty_metal_02', 2, gloss=0.4)
    gm('yellow_clean', (0.97, 0.75, 0.08), gloss=0.5)
    gm('orange', (0.95, 0.38, 0.06), gloss=0.4)
    gm('red', (0.72, 0.08, 0.06), gloss=0.5)
    gm('red_dark', (0.45, 0.06, 0.05), gloss=0.45)
    gm('blue', (0.08, 0.22, 0.52), gloss=0.5)
    gm('navy', (0.06, 0.10, 0.20), gloss=0.4)
    gm('green', (0.10, 0.36, 0.22), gloss=0.45)
    gm('teal', (0.06, 0.32, 0.34), gloss=0.4)
    gm('petrol', (0.07, 0.30, 0.34), 'red_plaster_weathered', 2, gloss=0.25)
    gm('white', (0.86, 0.86, 0.84), gloss=0.4)
    gm('ivory', (0.82, 0.80, 0.72), gloss=0.35)
    gm('grey', (0.45, 0.46, 0.47), gloss=0.3)
    gm('grey_light', (0.68, 0.69, 0.70), gloss=0.3)
    gm('cardboard', (0.62, 0.47, 0.30), gloss=0.03)
    gm('paper', (0.92, 0.91, 0.86), gloss=0.05)
    gm('cloth_blue', (0.10, 0.18, 0.34), gloss=0.03)
    gm('cloth_orange', (0.95, 0.35, 0.05), gloss=0.03)
    gm('rope', (0.78, 0.70, 0.52), gloss=0.05)
    gm('rope_blue', (0.12, 0.25, 0.55), gloss=0.05)
    gm('copper', (0.70, 0.38, 0.20), gloss=0.6, metal=1)
    gm('brass', (0.78, 0.62, 0.28), gloss=0.7, metal=1)
    gm('glass', (0.55, 0.70, 0.75), glass=True, gloss=0.9)
    gm('glass_frost', (0.80, 0.85, 0.88), glass=True, gloss=0.5)
    gm('stain', (0.30, 0.28, 0.25), 'hangar_concrete_floor', gloss=0.35)
    gm('puddle', (0.22, 0.24, 0.25), gloss=0.95)
    gm('lamp_warm', (1.0, 0.82, 0.58), emit=8.0)
    gm('lamp_cool', (0.90, 0.96, 1.0), emit=8.0)
    gm('led_blue', (0.30, 0.60, 1.0), emit=6.0)
    gm('led_red', (1.0, 0.15, 0.10), emit=6.0)
    gm('led_green', (0.2, 1.0, 0.35), emit=6.0)
    gm('led_amber', (1.0, 0.55, 0.08), emit=6.0)
    gm('screen', (0.25, 0.55, 0.85), emit=2.5)
    gm('screen_green', (0.25, 0.85, 0.45), emit=2.5)
    gm('sign_green', (0.10, 0.70, 0.30), emit=2.0)
    gm('sign_white', (0.95, 0.95, 0.92), emit=1.6)
    gm('safety_sign_red', (0.80, 0.08, 0.06), gloss=0.4)
    gm('safety_sign_blue', (0.05, 0.25, 0.65), gloss=0.4)
    gm('safety_sign_yellow', (0.98, 0.78, 0.05), gloss=0.4)
    gm('hazard', (0.95, 0.70, 0.05), gloss=0.4)
    gm('water_dark', (0.02, 0.05, 0.06), gloss=0.9)

# ------------------------------------------------------------------ geometry accumulators
class Acc:
    def __init__(self): self.v = []; self.f = []
ACC = {}
TIER = ['core']
def acc(m):
    assert m in MAT, m
    return ACC.setdefault((m, TIER[0]), Acc())
def poly(m, pts):
    a = acc(m); b = len(a.v); a.v.extend([tuple(p) for p in pts]); a.f.append(tuple(range(b, b + len(pts))))
def quad(m, a_, b_, c_, d_): poly(m, [a_, b_, c_, d_])
def quad_grid(m, p0, du, dv, nu=None, nv=None, cell=0.5):
    p0 = Vector(p0); du = Vector(du); dv = Vector(dv)
    nu = nu or max(1, int(round(du.length / cell))); nv = nv or max(1, int(round(dv.length / cell)))
    a = acc(m); b = len(a.v)
    for j in range(nv + 1):
        for i in range(nu + 1):
            a.v.append(tuple(p0 + du * (i / nu) + dv * (j / nv)))
    for j in range(nv):
        for i in range(nu):
            q = b + j * (nu + 1) + i
            a.f.append((q, q + 1, q + nu + 2, q + nu + 1))
def _R(rz=0.0, rx=0.0, ry=0.0): return Matrix.Rotation(rz, 3, 'Z') @ Matrix.Rotation(ry, 3, 'Y') @ Matrix.Rotation(rx, 3, 'X')
def box(m, c, h, rz=0.0, rx=0.0, ry=0.0, grid=False, cell=0.5):
    """centre c, half sizes h. grid=True subdivides the faces (big surfaces that take the light bake)"""
    R = _R(rz, rx, ry); c = Vector(c); hx, hy, hz = h
    if not grid:
        P = lambda x, y, z: tuple(c + R @ Vector((x, y, z)))
        a = acc(m); b = len(a.v)
        a.v.extend([P(-hx, -hy, -hz), P(hx, -hy, -hz), P(hx, hy, -hz), P(-hx, hy, -hz), P(-hx, -hy, hz), P(hx, -hy, hz), P(hx, hy, hz), P(-hx, hy, hz)])
        for f in ((0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)):
            a.f.append(tuple(b + i for i in f))
    else:
        for (o, du, dv) in (((-hx, -hy, -hz), (0, 2 * hy, 0), (2 * hx, 0, 0)), ((-hx, -hy, hz), (2 * hx, 0, 0), (0, 2 * hy, 0)),
                            ((-hx, -hy, -hz), (2 * hx, 0, 0), (0, 0, 2 * hz)), ((hx, -hy, -hz), (0, 2 * hy, 0), (0, 0, 2 * hz)),
                            ((hx, hy, -hz), (-2 * hx, 0, 0), (0, 0, 2 * hz)), ((-hx, hy, -hz), (0, -2 * hy, 0), (0, 0, 2 * hz))):
            quad_grid(m, c + R @ Vector(o), R @ Vector(du), R @ Vector(dv), cell=cell)
def boxp(m, x0, y0, z0, x1, y1, z1, grid=False):
    box(m, ((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2), (abs(x1 - x0) / 2, abs(y1 - y0) / 2, abs(z1 - z0) / 2), grid=grid)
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
def torus(m, c, R, r, axis='z', segs=(20, 8), arc=1.0):
    a = acc(m); b = len(a.v); n0 = segs[0] + (0 if arc >= 1.0 else 1)
    for i in range(n0):
        u = 2 * math.pi * arc * i / segs[0]
        for j in range(segs[1]):
            v = 2 * math.pi * j / segs[1]
            x = (R + r * math.cos(v)) * math.cos(u); y = (R + r * math.cos(v)) * math.sin(u); z = r * math.sin(v)
            p = (x, y, z) if axis == 'z' else ((z, x, y) if axis == 'x' else (x, z, y))
            a.v.append((c[0] + p[0], c[1] + p[1], c[2] + p[2]))
    rng = segs[0] if arc >= 1.0 else segs[0]
    for i in range(rng):
        for j in range(segs[1]):
            i2 = (i + 1) % n0; j2 = (j + 1) % segs[1]
            a.f.append((b + i * segs[1] + j, b + i2 * segs[1] + j, b + i2 * segs[1] + j2, b + i * segs[1] + j2))
def disc(m, c, r, z, segs=24, normal_up=True):
    pts = [(c[0] + r * math.cos(2 * math.pi * k / segs), c[1] + r * math.sin(2 * math.pi * k / segs), z) for k in range(segs)]
    poly(m, pts if normal_up else pts[::-1])
def sphere(m, c, r, segs=12, rings=8, squash=1.0):
    a = acc(m); b = len(a.v)
    for j in range(rings + 1):
        th = math.pi * j / rings
        for i in range(segs):
            ph = 2 * math.pi * i / segs
            a.v.append((c[0] + r * math.sin(th) * math.cos(ph), c[1] + r * math.sin(th) * math.sin(ph), c[2] + r * squash * math.cos(th)))
    for j in range(rings):
        for i in range(segs):
            i2 = (i + 1) % segs
            a.f.append((b + j * segs + i, b + (j + 1) * segs + i, b + (j + 1) * segs + i2, b + j * segs + i2))
def decal(m, c, r, z=0.004, segs=10, seed=0, squash=1.0, rot=0.0):
    """an irregular flat blob on the floor (stain, puddle)"""
    rr = random.Random(seed)
    pts = []
    for k in range(segs):
        an = 2 * math.pi * k / segs
        q = r * (0.65 + 0.35 * rr.random())
        x = q * math.cos(an); y = q * math.sin(an) * squash
        pts.append((c[0] + x * math.cos(rot) - y * math.sin(rot), c[1] + x * math.sin(rot) + y * math.cos(rot), z))
    poly(m, pts)

TEXTS = []
ROTS = {'+x': Matrix(((0, 0, 1), (1, 0, 0), (0, 1, 0))), '-x': Matrix(((0, 0, -1), (-1, 0, 0), (0, 1, 0))),
        '-y': Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0))), '+y': Matrix(((-1, 0, 0), (0, 0, 1), (0, 1, 0))), '+z': Matrix.Identity(3)}
def text(s, loc, facing, size, m, depth=0.006, align='CENTER'):
    """facing: the direction the text faces (its normal): +x -x +y -y +z"""
    TEXTS.append((s, Matrix.Translation(loc) @ ROTS[facing].to_4x4(), size, m, TIER[0], depth, align))

# ------------------------------------------------------------------ objects
OBJS = []
GAME = [None]
WALL_FOR_CONCRETE = ['concrete_wall']
def build_objects(coll):
    for (m, tier), a in ACC.items():
        if not a.f: continue
        me = bpy.data.meshes.new(f'{m}_{tier}')
        me.from_pydata(a.v, [], a.f)
        me.materials.append(MAT[m]['mat'])
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5); bm.to_mesh(me); bm.free()
        me.shade_flat()
        ob = bpy.data.objects.new(f'{m}_{tier}', me); coll.objects.link(ob)
        ob['mat'] = m; ob['tier'] = tier
        OBJS.append(ob)
    ACC.clear()
    for (s, mw, size, m, tier, depth, align) in TEXTS:
        cu = bpy.data.curves.new('t', 'FONT'); cu.body = s; cu.size = size; cu.extrude = depth; cu.align_x = align; cu.align_y = 'CENTER'
        cu.materials.append(MAT[m]['mat'])
        ob = bpy.data.objects.new('text', cu); coll.objects.link(ob); ob.matrix_world = mw
        dg = bpy.context.evaluated_depsgraph_get()
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg), depsgraph=dg)
        bpy.data.objects.remove(ob)
        ob = bpy.data.objects.new('text', me); coll.objects.link(ob); ob.matrix_world = mw
        ob['mat'] = m; ob['tier'] = tier
        OBJS.append(ob)
    TEXTS.clear()

# ------------------------------------------------------------------ the artist's blend: keep one collection, clean it, convert it
CHARACTER = ('Busto', 'Scarpa', 'Suola', 'Pantalone cargo', 'Ada', 'Pattina', 'Spalla', 'Gomito', 'Polso', 'Manica', 'Profilo',
             'Avambraccio', 'Guanto', 'Pollice', 'Collo', 'Cintura', 'Fibbia', 'Zip', 'Berretto', 'Visiera', 'Logo', 'Tecnico',
             'Cricchetto', 'Basamento', 'Impugnatura', 'Cacciavite', 'Coperchio', 'Cassa', 'Banco mobile', 'Vassoio')
MOVING = ('Doghe', 'Cavo acciaio', 'Imbragatura', 'Fascia certificata', 'Porta industriale', 'Portone', 'Porta scorrevole',
          'Bozzello', 'Gancio')
def keep_collection(name):
    """deletes everything but the collection [name] (made visible and evaluated) and returns its objects"""
    sc = bpy.data.scenes[0]
    for s in list(bpy.data.scenes)[1:]: bpy.data.scenes.remove(s)
    sc.timeline_markers.clear()
    vl = sc.view_layers[0]
    for lc in vl.layer_collection.children: lc.exclude = lc.name != name
    keep = set(bpy.data.collections[name].all_objects)
    for o in list(bpy.data.objects):
        if o not in keep: bpy.data.objects.remove(o)
    for c in list(bpy.data.collections):
        if c.name != name and c not in bpy.data.collections[name].children_recursive: bpy.data.collections.remove(c)
    sc.frame_set(1)
    vl.update()
    removed = 0
    for o in list(bpy.data.collections[name].all_objects):
        nm = o.name
        if (o.type not in ('MESH', 'CURVE', 'FONT', 'LIGHT', 'EMPTY') or nm.startswith(CHARACTER) or nm.startswith('Interfaccia')
                or any(s.material and (s.material.name.startswith('UI') or s.material.name.startswith('mhp_')) for s in o.material_slots)):
            bpy.data.objects.remove(o); removed += 1
    print('kept', name, len(bpy.data.collections[name].all_objects), 'objects, removed', removed, flush=True)
    g = bpy.data.collections.new('game'); sc.collection.children.link(g); GAME[0] = g
    return bpy.data.collections[name]

def map_blend_material(bm):
    """the artist's materials -> game materials (the identity kept: same names, the same colours)"""
    if bm is None: return 'grey'
    n = bm.name.split('.')[0]
    table = {'Acciaio': 'steel', 'Ghisa': 'cast_iron', 'Gomma': 'rubber', 'Avorio': 'ivory', 'Petrolio': 'petrol',
             'concrete_floor_02': 'concrete', 'dark_wood': 'wood_dark', 'Smalto': 'red', 'Giallo sicurezza': 'yellow',
             'Alta visibilità': 'orange', 'Nastro riflettente': 'hazard', 'Rame ossidato': 'copper', 'Salvia': 'b_salvia',
             'Twill blu': 'cloth_blue', 'Luce': 'lamp_warm', 'Vetri satinati': 'b_vetri_satinati', 'Vetro azzurrato': 'glass'}
    if n == 'Salvia': gm('b_salvia', (0.30, 0.44, 0.40), gloss=0.15)
    if n == 'Vetri satinati': gm('b_vetri_satinati', (0.70, 0.86, 1.0), emit=2.0)
    if n == 'Acqua': return None
    if n in table: return table[n]
    # anything else: its own flat game material from the Principled values
    p = next((x for x in bm.node_tree.nodes if x.type == 'BSDF_PRINCIPLED'), None) if bm.use_nodes else None
    col = srgb(p.inputs['Base Color'].default_value[:3]) if p else (0.5, 0.5, 0.5)
    gl = 1 - p.inputs['Roughness'].default_value if p else 0.3
    return gm('b_' + bm.name, col, gloss=gl)

def convert_collection(coll, skip_moving=True, small_detail=0.9):
    """bakes the collection's meshes into the accumulators: world space, one game material per face"""
    dg = bpy.context.evaluated_depsgraph_get()
    n_in = 0
    for o in list(coll.all_objects):
        if o.type not in ('MESH', 'CURVE', 'FONT'): continue
        if skip_moving and o.name.startswith(MOVING): continue
        ev = o.evaluated_get(dg)
        try: me = bpy.data.meshes.new_from_object(ev, depsgraph=dg)
        except Exception: continue
        me.transform(o.matrix_world)
        dims = o.dimensions; diag = math.sqrt(dims.x ** 2 + dims.y ** 2 + dims.z ** 2)
        TIER[0] = 'detail' if diag < small_detail else 'core'
        mats = [map_blend_material(s.material) for s in o.material_slots] or ['grey']
        vs = me.vertices
        for p in me.polygons:
            gmn = mats[p.material_index] if p.material_index < len(mats) else mats[0]
            if gmn is None: continue
            # the artist used the floor concrete everywhere: walls get the wall finish, ceilings plaster
            if gmn == 'concrete' and p.normal.z < 0.6:
                gmn = WALL_FOR_CONCRETE[0] if p.normal.z > -0.6 else 'plaster_white'
            poly(gmn, [tuple(vs[i].co) for i in p.vertices])
        n_in += 1
        bpy.data.meshes.remove(me)
    TIER[0] = 'core'
    print('converted', n_in, 'objects', flush=True)
    lights = [o for o in coll.all_objects if o.type == 'LIGHT']
    return lights

# ------------------------------------------------------------------ bake density, bake, export
def densify(ob, cell=0.95, passes=6):
    me = ob.data; bm = bmesh.new(); bm.from_mesh(me)
    for _ in range(passes):
        long = [e for e in bm.edges if e.calc_length() > cell and any(f.calc_area() > 0.35 for f in e.link_faces)]
        if not long: break
        bmesh.ops.subdivide_edges(bm, edges=long, cuts=1, use_grid_fill=True)
    bmesh.ops.triangulate(bm, faces=bm.faces[:])
    bm.to_mesh(me); bm.free()

def bakeable(ob): return ob.type == 'MESH' and ob.get('mat') is not None and not MAT[ob['mat']]['emit'] and not MAT[ob['mat']]['glass']

def bake(sc, samples=32):
    sc.render.engine = 'CYCLES'; sc.cycles.device = 'CPU'
    sc.cycles.samples = samples
    sc.render.bake.use_pass_direct = True; sc.render.bake.use_pass_indirect = True; sc.render.bake.use_pass_color = True
    sc.render.bake.target = 'VERTEX_COLORS'
    bpy.ops.object.select_all(action='DESELECT')
    targets = [ob for ob in OBJS if bakeable(ob)]
    for ob in targets:
        densify(ob)
        ca = ob.data.color_attributes.new('bake', 'FLOAT_COLOR', 'CORNER')
        ob.data.color_attributes.active_color = ca
        ob.select_set(True)
    bpy.context.view_layer.objects.active = targets[0]
    print('BAKING', len(targets), 'objects', sum(len(o.data.loops) for o in targets), 'corners', flush=True)
    bpy.ops.object.bake(type='DIFFUSE', target='VERTEX_COLORS')
    print('BAKED', flush=True)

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
        ek = min(1.0, max(0.5, m['emitk'] / 6.0)) if m['emit'] else 1.0
        rgb = np.tile(np.array(m['srgb'], np.float32) * ek, (len(me.loops), 1))
        if 'bake' in me.color_attributes:
            ca = me.color_attributes['bake']
            col = np.empty(len(ca.data) * 4, np.float32); ca.data.foreach_get('color', col); col = col.reshape(-1, 4)[:, :3]
            if len(col) == len(me.loops): rgb = np.clip(col, 0, 4) ** (1 / 2.2)
        arr = np.zeros((n * 3, 12), np.float32)
        arr[:, 0:3] = co[lv[tl]]; arr[:, 3:6] = cn[tl]
        arr[:, 8] = code_of(ob['mat']); arr[:, 9:12] = rgb[tl]
        chunks.append(arr)
        bpy.data.meshes.remove(me)
    a = np.concatenate(chunks) if chunks else np.zeros((0, 12), np.float32)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    print('EXPORT', os.path.basename(path), len(a), 'verts', flush=True)
    return len(a)

# ------------------------------------------------------------------ the phone's view, in Cycles: baked light x tile detail, no lights
def preview_materials(atlas_path):
    from PIL import Image
    A = Image.open(atlas_path).convert('RGB'); S = A.size[0] // 4; P = S // 32
    tiles = {}
    for t in range(16):
        im = A.crop(((t % 4) * S + P, (t // 4) * S + P, (t % 4) * S + S - P, (t // 4) * S + S - P))
        arr = np.asarray(im, np.float32) / 255.0; lin_ = arr ** 2.2; mean = lin_.reshape(-1, 3).mean(0)
        det = lin_ / np.maximum(mean, 1e-3)
        p = f'/tmp/ws_tile_{t}.png'
        Image.fromarray(np.clip(det / 3.0 * 255, 0, 255).astype(np.uint8)).save(p)
        tiles[t] = p
    out = {}
    for name, m in MAT.items():
        pm = bpy.data.materials.new('prev_' + name); pm.use_nodes = True
        nt = pm.node_tree; nt.nodes.clear()
        o = nt.nodes.new('ShaderNodeOutputMaterial'); em = nt.nodes.new('ShaderNodeEmission')
        nt.links.new(em.outputs[0], o.inputs['Surface'])
        if m['glass']:
            tr = nt.nodes.new('ShaderNodeBsdfTransparent'); mx = nt.nodes.new('ShaderNodeMixShader'); mx.inputs[0].default_value = 0.25
            em.inputs['Color'].default_value = (*lin(m['srgb']), 1)
            nt.links.new(tr.outputs[0], mx.inputs[1]); nt.links.new(em.outputs[0], mx.inputs[2]); nt.links.new(mx.outputs[0], o.inputs['Surface'])
        elif m['emit']:
            em.inputs['Color'].default_value = (*lin(m['srgb']), 1); em.inputs['Strength'].default_value = 2.0
        else:
            vc = nt.nodes.new('ShaderNodeVertexColor'); vc.layer_name = 'bake'
            if m['tile'] is not None:
                tx = nt.nodes.new('ShaderNodeTexImage'); tx.image = bpy.data.images.load(tiles[m['tile']], check_existing=True)
                tx.image.colorspace_settings.name = 'Non-Color'; tx.projection = 'BOX'; tx.projection_blend = 0.1
                tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping')
                k = 1.0 / TILE_M[m['tile']]; mp.inputs['Scale'].default_value = (k, k, k)
                nt.links.new(tc.outputs['Object'], mp.inputs['Vector']); nt.links.new(mp.outputs[0], tx.inputs['Vector'])
                mul = nt.nodes.new('ShaderNodeVectorMath'); mul.operation = 'MULTIPLY'
                k3 = nt.nodes.new('ShaderNodeVectorMath'); k3.operation = 'SCALE'; k3.inputs['Scale'].default_value = 3.0
                nt.links.new(tx.outputs['Color'], k3.inputs[0])
                st = 1.0 / (1 + m['detail'])
                mixd = nt.nodes.new('ShaderNodeMix'); mixd.data_type = 'RGBA'; mixd.inputs['Factor'].default_value = st
                mixd.inputs['A'].default_value = (1, 1, 1, 1)
                nt.links.new(k3.outputs[0], mixd.inputs['B'])
                nt.links.new(vc.outputs['Color'], mul.inputs[0]); nt.links.new(mixd.outputs['Result'], mul.inputs[1])
                nt.links.new(mul.outputs[0], em.inputs['Color'])
            else:
                nt.links.new(vc.outputs['Color'], em.inputs['Color'])
        out[name] = pm
    return out

def preview_render(sc, views, outdir, tag, res=(1280, 720), samples=8):
    """views: (name, loc, target, lens). Swaps every object to its preview material, renders, restores."""
    prev = preview_materials(os.path.join(HERE, 'ws_atlas.jpg'))
    saved = []
    for ob in OBJS:
        if ob.get('mat') is None: continue
        saved.append((ob, ob.data.materials[0] if ob.data.materials else None))
        ob.data.materials.clear(); ob.data.materials.append(prev[ob['mat']])
    hidden = [o for o in sc.objects if o.type == 'LIGHT' and not o.hide_render]
    for o in hidden: o.hide_render = True
    sc.render.engine = 'CYCLES'; sc.cycles.samples = samples; sc.cycles.use_denoising = False
    sc.render.resolution_x, sc.render.resolution_y = res; sc.render.image_settings.file_format = 'JPEG'
    sc.view_settings.view_transform = 'Standard'
    cam = bpy.data.objects.get('prevcam') or bpy.data.objects.new('prevcam', bpy.data.cameras.new('prevcam'))
    if cam.name not in sc.collection.objects: sc.collection.objects.link(cam)
    sc.camera = cam
    for (nm, loc, tgt, lens) in views:
        cam.location = loc; cam.data.lens = lens
        cam.rotation_euler = (Vector(tgt) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
        sc.render.filepath = os.path.join(outdir, f'{tag}_{nm}.jpg')
        bpy.ops.render.render(write_still=True); print('PHOTO', tag, nm, flush=True)
    for o in hidden: o.hide_render = False
    for ob, m in saved:
        ob.data.materials.clear()
        if m: ob.data.materials.append(m)

# ------------------------------------------------------------------ placing a prop built in its own frame
class place:
    """with place(x, y, z, rz, s=1): everything built inside (in the prop's own frame: x along the wall, y out of it
    into the room, z up) is moved into the room"""
    def __init__(self, x, y, z, rz=0.0, s=1.0):
        self.M = Matrix.Translation((x, y, z)) @ Matrix.Rotation(rz, 4, 'Z') @ Matrix.Scale(s, 4)
    def __enter__(self):
        self.mark = {k: len(a.v) for k, a in ACC.items()}; self.tmark = len(TEXTS); return self
    def __exit__(self, *a):
        for k, ac in ACC.items():
            i0 = self.mark.get(k, 0)
            for i in range(i0, len(ac.v)): ac.v[i] = tuple(self.M @ Vector(ac.v[i]))
        for i in range(self.tmark, len(TEXTS)):
            t = TEXTS[i]; TEXTS[i] = (t[0], self.M @ t[1], t[2], t[3], t[4], t[5], t[6])

# ------------------------------------------------------------------ game meshes reused as props (outboards, boats under repair)
VCOL = {}
REPO = os.path.abspath(os.path.join(HERE, '..', '..', '..'))
def _read_mesh(path):
    raw = zlib.decompress(open(path, 'rb').read()); n = struct.unpack('>i', raw[:4])[0]
    return np.frombuffer(raw[4:4 + n * 48], dtype='>f4').reshape(n, 12).astype(np.float32)
def mesh_prop(rel, M, gloss=0.5, tier=None):
    """places a game .mesh (path relative to the repo) with matrix M as a baked object of its own (its vertex colours
    are the albedo for the bake)"""
    key = rel
    if key not in VCOL: VCOL[key] = _read_mesh(os.path.join(REPO, rel))
    a = VCOL[key]; n = len(a)
    me = bpy.data.meshes.new(os.path.basename(rel))
    me.vertices.add(n); me.vertices.foreach_set('co', a[:, 0:3].ravel())
    me.loops.add(n); me.loops.foreach_set('vertex_index', np.arange(n, dtype=np.int32))
    nt = n // 3
    me.polygons.add(nt); me.polygons.foreach_set('loop_start', np.arange(0, n, 3, dtype=np.int32)); me.polygons.foreach_set('loop_total', np.full(nt, 3, dtype=np.int32))
    me.update(); me.validate()
    col = me.color_attributes.new('col', 'FLOAT_COLOR', 'CORNER')
    rgb = np.ones((n, 4), np.float32); rgb[:, 0:3] = np.clip(a[:, 9:12], 0, 1) ** 2.2
    col.data.foreach_set('color', rgb.ravel())
    name = 'vcol'
    if name not in MAT:
        m = bpy.data.materials.new('g_vcol'); m.use_nodes = True
        nt_ = m.node_tree; p = nt_.nodes['Principled BSDF']
        at = nt_.nodes.new('ShaderNodeVertexColor'); at.layer_name = 'col'
        nt_.links.new(at.outputs['Color'], p.inputs['Base Color']); p.inputs['Roughness'].default_value = 0.5
        MAT[name] = dict(mat=m, srgb=(0.7, 0.7, 0.7), tile=None, detail=0, gloss=gloss, emit=False, emitk=0, glass=False, metal=0)
    me.materials.append(MAT[name]['mat'])
    ob = bpy.data.objects.new(os.path.basename(rel), me); GAME[0].objects.link(ob); ob.matrix_world = M
    ob['mat'] = name; ob['tier'] = tier or TIER[0]
    OBJS.append(ob)
    return ob
def cur_matrix():
    """the matrix of the place() frames currently open (props call mesh_prop inside them)"""
    M = Matrix.Identity(4)
    for f in PLACE_STACK: M = M @ f
    return M
PLACE_STACK = []
_enter, _exit = place.__enter__, place.__exit__
def _penter(self): PLACE_STACK.append(self.M); return _enter(self)
def _pexit(self, *a): PLACE_STACK.pop(); return _exit(self, *a)
place.__enter__ = _penter; place.__exit__ = _pexit
