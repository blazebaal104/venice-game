"""Builds the four ACTV vaporetto types in Blender from vap_geo.py, each in two levels of detail, lines them up in one
scene, renders photos and exports the game meshes (scaled 0.9 like the rest of the fleet):
  blender -b --factory-startup --python build_vap.py -- OUTDIR [--norender]
OUTDIR gets TYPE.mesh (detailed, 'Realistica'), TYPE_lod.mesh (simple: 'Semplice', far away, reflections), photo_*.jpg"""
import bpy, bmesh, math, os, sys, struct, zlib
from mathutils import Vector, Matrix

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import taxi_geo as G
import vap_geo as VG

args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
OUT = os.path.abspath(args[0] if args else os.path.join(HERE, 'out'))
RENDER = '--norender' not in args
os.makedirs(OUT, exist_ok=True)

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene

def lin(c): return tuple(x ** 2.2 for x in c)

# ---------------------------------------------------------------- materials
# name: (sRGB colour, roughness, metallic, coat, extra) ; game gloss derived
MATS = {}
def principled(name, srgb, rough=0.4, metal=0.0, coat=0.0, trans=0.0, emit=0.0, game_gloss=None, glass=False, alpha=1.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    p = m.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin(srgb), 1)
    p.inputs['Roughness'].default_value = rough
    p.inputs['Metallic'].default_value = metal
    p.inputs['Coat Weight'].default_value = coat
    p.inputs['Coat Roughness'].default_value = 0.03
    if trans:
        p.inputs['Transmission Weight'].default_value = trans
        p.inputs['IOR'].default_value = 1.5
    if alpha < 1.0:
        p.inputs['Alpha'].default_value = alpha
        try: m.blend_method = 'BLEND'
        except Exception: pass
    if emit:
        p.inputs['Emission Color'].default_value = (*lin(srgb), 1)
        p.inputs['Emission Strength'].default_value = emit
    g = game_gloss if game_gloss is not None else max(1 - rough, coat * 0.85)
    MATS[name] = dict(mat=m, srgb=srgb, gloss=min(0.95, g), glass=glass)
    return m

def wood(name, dark, light, scale=(0.3, 45.0, 45.0), rough=0.32, coat=1.0, game=None):
    m = principled(name, game or tuple((a + b) / 2 for a, b in zip(dark, light)), rough=rough, coat=coat)
    nt = m.node_tree; p = nt.nodes['Principled BSDF']
    tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping')
    mp.inputs['Scale'].default_value = scale
    nz = nt.nodes.new('ShaderNodeTexNoise')
    nz.inputs['Scale'].default_value = 2.0; nz.inputs['Detail'].default_value = 8.0
    nz.inputs['Roughness'].default_value = 0.62; nz.inputs['Distortion'].default_value = 1.5
    ramp = nt.nodes.new('ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].position = 0.36; ramp.color_ramp.elements[0].color = (*lin(dark), 1)
    ramp.color_ramp.elements[1].position = 0.64; ramp.color_ramp.elements[1].color = (*lin(light), 1)
    nt.links.new(tc.outputs['Object'], mp.inputs['Vector']); nt.links.new(mp.outputs['Vector'], nz.inputs['Vector'])
    nt.links.new(nz.outputs['Fac'], ramp.inputs['Fac']); nt.links.new(ramp.outputs['Color'], p.inputs['Base Color'])
    return m


principled('cream', (0.87, 0.84, 0.72), rough=0.35, coat=0.3)
principled('wheel_grey', (0.60, 0.62, 0.63), rough=0.4, coat=0.2)
principled('white_paint', (0.92, 0.93, 0.92), rough=0.3, coat=0.4)
principled('green_band', (0.06, 0.28, 0.17), rough=0.3, coat=0.4)
principled('hull_green', (0.05, 0.15, 0.11), rough=0.35, coat=0.3)
principled('hull_black', (0.04, 0.045, 0.05), rough=0.35, coat=0.3)
principled('red_band', (0.72, 0.09, 0.07), rough=0.3, coat=0.4)
principled('antifoul', (0.30, 0.09, 0.06), rough=0.7)
principled('antifoul_red', (0.45, 0.11, 0.07), rough=0.7)
principled('deck_grey', (0.42, 0.44, 0.44), rough=0.85)
principled('deck_white', (0.80, 0.81, 0.80), rough=0.7)
wood('rail_wood', (0.32, 0.17, 0.08), (0.55, 0.33, 0.16), scale=(0.4, 40, 40), coat=0.6, game=(0.46, 0.28, 0.14))
principled('rubber', (0.03, 0.03, 0.03), rough=0.75, game_gloss=0.1)
principled('glass', (0.02, 0.025, 0.03), rough=0.05, coat=0.6, game_gloss=0.95)
principled('gasket', (0.02, 0.02, 0.02), rough=0.6)
principled('roof', (0.76, 0.77, 0.77), rough=0.6)
principled('fascia', (0.88, 0.86, 0.78), rough=0.4)
principled('underside', (0.90, 0.90, 0.88), rough=0.6)
principled('raft_red', (0.82, 0.14, 0.07), rough=0.45, coat=0.3)
principled('strap', (0.95, 0.95, 0.94), rough=0.7)
principled('rail', (0.82, 0.83, 0.85), rough=0.15, metal=1.0, game_gloss=0.85)
principled('lamp', (1.0, 0.98, 0.9), rough=0.05, emit=1.5, game_gloss=0.9)
principled('black_paint', (0.035, 0.035, 0.04), rough=0.4)
principled('hazard_yellow', (0.96, 0.78, 0.08), rough=0.5)
principled('rope', (0.86, 0.79, 0.62), rough=0.9, game_gloss=0.05)
principled('ring_orange', (0.97, 0.42, 0.08), rough=0.5)
principled('logo_blue', (0.08, 0.33, 0.68), rough=0.35)
principled('logo_green', (0.10, 0.58, 0.30), rough=0.35)
principled('seat_green', (0.10, 0.34, 0.20), rough=0.45)
principled('board_black', (0.02, 0.02, 0.02), rough=0.2, coat=0.6)
principled('vent_grey', (0.45, 0.46, 0.46), rough=0.5)
principled('led_amber', (1.0, 0.62, 0.10), rough=0.3, emit=3.0, game_gloss=0.5)
principled('text_black', (0.02, 0.02, 0.02), rough=0.4)
principled('cut', (0.87, 0.84, 0.72), rough=0.35, coat=0.3)
principled('interior', (0.03, 0.03, 0.035), rough=0.8, game_gloss=0.05)
principled('lamp_red', (0.95, 0.08, 0.06), rough=0.1, emit=2.0, game_gloss=0.8)
principled('lamp_green', (0.08, 0.85, 0.25), rough=0.1, emit=2.0, game_gloss=0.8)
principled('flag_red', (0.78, 0.06, 0.07), rough=0.85, game_gloss=0.1)
principled('flag_green', (0.0, 0.52, 0.24), rough=0.85, game_gloss=0.1)
principled('flag_white', (0.96, 0.96, 0.95), rough=0.85, game_gloss=0.1)


# ---------------------------------------------------------------- objects
SCALE = 0.9
ORDER = ['lancione', 'motoscafo', 'motobattello', 'motonave']
_sel = [a for a in args[1:] if not a.startswith('--')]
if _sel: ORDER = [t for t in ORDER if t in _sel[0].split(',')]
OFFS = {'lancione': (6.0, -15.0), 'motoscafo': (2.0, -7.0), 'motobattello': (0.0, 2.0), 'motonave': (-3.0, 13.0)}

def make_coll(name):
    c = bpy.data.collections.new(name); scene.collection.children.link(c); return c

def obj_from_part(p, coll, lod, off):
    me = bpy.data.meshes.new(p.name or 'part')
    me.from_pydata(p.v, [], p.f)
    names = sorted(set(p.m))
    for n in names: me.materials.append(MATS[n]['mat'])
    idx = {n: i for i, n in enumerate(names)}
    for poly, mn in zip(me.polygons, p.m): poly.material_index = idx[mn]
    bm = bmesh.new(); bm.from_mesh(me)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    bm.to_mesh(me); bm.free()
    if p.smooth: me.shade_smooth(); me.set_sharp_from_angle(angle=math.radians(p.sharp))
    else: me.shade_flat()
    ob = bpy.data.objects.new(f'{p.name}_{lod}', me); coll.objects.link(ob); ob.location = off
    if p.bevel and lod == 'hi':
        b = ob.modifiers.new('bevel', 'BEVEL'); b.width = p.bevel; b.segments = 3; b.limit_method = 'ANGLE'; b.angle_limit = math.radians(40)
    cut = getattr(p, 'cutter', None)
    if cut is not None and cut.f:
        c = obj_from_part(cut, coll, lod, off); c.hide_render = True; c.display_type = 'WIRE'; c['no_export'] = True
        bo = ob.modifiers.new('windows', 'BOOLEAN'); bo.operation = 'DIFFERENCE'; bo.solver = 'EXACT'; bo.object = c
        bo.use_self = True; bo.use_hole_tolerant = True
        try: bo.material_mode = 'TRANSFER'
        except Exception: pass
    return ob

def text_obj(t, coll, off):
    cu = bpy.data.curves.new('txt', 'FONT')
    cu.body = t.body; cu.align_x = t.align; cu.align_y = 'CENTER'; cu.size = t.size; cu.extrude = t.extrude
    cu.materials.append(MATS[t.mat]['mat'])
    o = bpy.data.objects.new('txt', cu); coll.objects.link(o)
    rot = Matrix(((-1, 0, 0), (0, 0, 1), (0, 1, 0))) if t.side > 0 else Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0)))
    o.matrix_world = Matrix.Translation(Vector(t.pos) + Vector(off)) @ Matrix.Rotation(t.yaw, 4, 'Z') @ rot.to_4x4()

BOATS = {}
for ty in ORDER:
    off = (OFFS[ty][0], OFFS[ty][1], 0.0)
    for lod in ('hi', 'lo'):
        coll = make_coll(f'{ty}_{lod}')
        parts, texts, ex, dims = VG.TYPES[ty](lod)
        for p in parts:
            if p.f: obj_from_part(p, coll, lod, off)
        for t in texts: text_obj(t, coll, off)
        BOATS[(ty, lod)] = (coll, off, ex, dims)
    print('BUILT', ty, 'exhaust', tuple(round(v * SCALE, 2) for v in ex), flush=True)
bpy.context.view_layer.update()

def export(coll, off, path):
    dg = bpy.context.evaluated_depsgraph_get()
    buf = bytearray(); count = 0
    for ob in coll.objects:
        if ob.get('no_export') or ob.type not in ('MESH', 'FONT'): continue
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg))
        me.transform(Matrix.Scale(SCALE, 4) @ Matrix.Translation(-Vector(off)) @ ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles(); cn = me.corner_normals
        props = [MATS.get(m.name.split('.')[0]) if m else None for m in me.materials] or [None]
        for t in me.loop_triangles:
            info = props[min(t.material_index, len(props) - 1)] or dict(srgb=(0.7, 0.7, 0.7), gloss=0.2)
            c = info['srgb']; attr = (-1.0 - info['gloss'], c[0], c[1], c[2])
            for li in t.loops:
                v = me.vertices[me.loops[li].vertex_index].co; n = cn[li].vector
                buf += struct.pack('>12f', v.x, v.y, v.z, n.x, n.y, n.z, 0.0, 0.0, *attr); count += 1
        bpy.data.meshes.remove(me)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', count) + bytes(buf), 9))
    print('EXPORT', os.path.basename(path), count, 'verts', count // 3, 'tris', flush=True)

for ty in ORDER:
    export(*BOATS[(ty, 'hi')][:2], os.path.join(OUT, f'{ty}.mesh'))
    export(*BOATS[(ty, 'lo')][:2], os.path.join(OUT, f'{ty}_lod.mesh'))

world = bpy.data.worlds.new('sky'); scene.world = world; world.use_nodes = True
wn = world.node_tree.nodes; bg = wn['Background']
sky = wn.new('ShaderNodeTexSky'); sky.sky_type = 'HOSEK_WILKIE'; sky.turbidity = 2.2; sky.ground_albedo = 0.3
SUN = Vector((0.35, -0.55, 0.72)).normalized(); sky.sun_direction = SUN
world.node_tree.links.new(sky.outputs['Color'], bg.inputs['Color']); bg.inputs['Strength'].default_value = 0.6
sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN')); scene.collection.objects.link(sun)
sun.data.energy = 4.2; sun.data.angle = math.radians(1.0); sun.rotation_euler = SUN.to_track_quat('Z', 'Y').to_euler()
water_m = principled('water', (0.09, 0.30, 0.27), rough=0.07)
nt = water_m.node_tree; p = nt.nodes['Principled BSDF']
wtc = nt.nodes.new('ShaderNodeTexCoord'); wmp = nt.nodes.new('ShaderNodeMapping'); wmp.inputs['Scale'].default_value = (1.0, 2.2, 1.0)
nz = nt.nodes.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 2.6; nz.inputs['Detail'].default_value = 9; nz.inputs['Roughness'].default_value = 0.6
nt.links.new(wtc.outputs['Object'], wmp.inputs['Vector']); nt.links.new(wmp.outputs['Vector'], nz.inputs['Vector'])
bump = nt.nodes.new('ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.7; bump.inputs['Distance'].default_value = 0.12
nt.links.new(nz.outputs['Fac'], bump.inputs['Height']); nt.links.new(bump.outputs['Normal'], p.inputs['Normal'])
wme = bpy.data.meshes.new('water'); wme.from_pydata([(-300, -300, 0), (300, -300, 0), (300, 300, 0), (-300, 300, 0)], [], [(0, 1, 2, 3)])
wme.materials.append(water_m); water = bpy.data.objects.new('water', wme); scene.collection.objects.link(water)
cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); scene.collection.objects.link(cam); scene.camera = cam
def aim(loc, target, lens):
    cam.location = loc; cam.data.lens = lens
    cam.rotation_euler = (Vector(target) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
def show(lod, only=None):
    for (ty, l), (coll, off, ex, dims) in BOATS.items():
        coll.hide_render = (l != lod) or (only is not None and ty != only)

if RENDER:
    r = scene.render
    r.engine = 'CYCLES'; scene.cycles.device = 'CPU'; scene.cycles.samples = 40; scene.cycles.use_denoising = True
    r.resolution_x, r.resolution_y = 1280, 800
    r.image_settings.file_format = 'JPEG'; r.image_settings.quality = 88
    shots = [('0_flotta_prua', 'hi', None, (44, -46, 15), (1, -1, 1.2), 40),
             ('0_flotta_poppa', 'hi', None, (-46, -44, 14), (-1, -1, 1.0), 40),
             ('0_flotta_semplice', 'lo', None, (44, -46, 15), (1, -1, 1.2), 40)]
    for ty in ORDER:
        L = BOATS[(ty, 'hi')][3][0]; ox, oy = OFFS[ty]
        shots.append((f'{ty}_prua', 'hi', ty, (ox + 0.62 * L, oy - 0.55 * L, 0.2 * L), (ox + 0.08 * L, oy, 1.4), 40))
        shots.append((f'{ty}_poppa', 'hi', ty, (ox - 0.62 * L, oy - 0.5 * L, 0.18 * L), (ox - 0.08 * L, oy, 1.3), 40))
        shots.append((f'{ty}_dettaglio', 'hi', ty, (ox + 0.34 * L, oy - 0.24 * L, 0.11 * L), (ox + 0.22 * L, oy, 1.4), 32))
        shots.append((f'{ty}_fronte', 'hi', ty, (ox + 0.95 * L, oy - 0.16 * L, 2.2), (ox + 0.1 * L, oy, 1.1), 45))
        shots.append((f'{ty}_semplice', 'lo', ty, (ox + 0.62 * L, oy - 0.55 * L, 0.2 * L), (ox + 0.08 * L, oy, 1.4), 40))
    for name, lod, only, loc, tgt, lens in shots:
        show(lod, only); aim(loc, tgt, lens)
        r.filepath = os.path.join(OUT, f'photo_{name}.jpg')
        bpy.ops.render.render(write_still=True)
        print('RENDERED', name, flush=True)
