"""Builds the Venetian water taxi in Blender from taxi_geo.py, in two levels of detail, renders photos and exports
the game meshes.
  blender -b --factory-startup --python build_taxi.py -- OUTDIR [--norender]
OUTDIR gets: taxi.blend, photo_*.jpg, taxi_hi.mesh / taxi_hi_glass.mesh / taxi_lo.mesh / taxi_lo_glass.mesh
(game mesh format: zlib, big-endian; int count, then per vertex pos3 nrm3 uv2 attr4 with attr = (-1-gloss, r, g, b))."""
import bpy, bmesh, math, os, sys, struct, zlib
from mathutils import Vector, Matrix

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import taxi_geo as G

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

wood('hull_wood', (0.40, 0.14, 0.04), (0.70, 0.31, 0.10), game=(0.56, 0.22, 0.07))
wood('transom_wood', (0.40, 0.14, 0.04), (0.70, 0.31, 0.10), scale=(45.0, 0.3, 45.0), game=(0.56, 0.22, 0.07))
wood('cabin_wood', (0.42, 0.15, 0.045), (0.74, 0.34, 0.11), game=(0.60, 0.24, 0.08))
wood('door_wood', (0.30, 0.10, 0.03), (0.55, 0.22, 0.07), scale=(45.0, 45.0, 0.3), game=(0.44, 0.16, 0.05))
wood('deck', (0.50, 0.22, 0.07), (0.80, 0.42, 0.16), scale=(0.25, 55.0, 55.0), game=(0.66, 0.31, 0.11))
wood('deck_dark', (0.30, 0.10, 0.03), (0.50, 0.19, 0.06), game=(0.40, 0.15, 0.045))
wood('wheel_wood', (0.35, 0.12, 0.04), (0.6, 0.25, 0.08), scale=(8, 8, 8), game=(0.48, 0.19, 0.06))
principled('caulk', (0.93, 0.88, 0.74), rough=0.5, coat=0.6)
principled('hull_white', (0.92, 0.92, 0.89), rough=0.25, coat=0.8)
principled('bottom', (0.90, 0.90, 0.87), rough=0.35, coat=0.3)
principled('pinstripe', (0.85, 0.65, 0.20), rough=0.3, coat=0.6)
principled('green', (0.03, 0.36, 0.14), rough=0.25, coat=0.8)
principled('chrome', (0.92, 0.93, 0.95), rough=0.07, metal=1.0, game_gloss=0.95)
principled('brass', (0.85, 0.65, 0.30), rough=0.2, metal=1.0, game_gloss=0.85)
principled('prop_steel', (0.80, 0.80, 0.82), rough=0.18, metal=1.0, game_gloss=0.85)
principled('tint_glass', (0.015, 0.018, 0.02), rough=0.06, coat=0.5, game_gloss=0.95)
principled('clear_glass', (0.55, 0.68, 0.66), rough=0.02, alpha=0.22, game_gloss=0.95, glass=True)
principled('floor', (0.22, 0.22, 0.23), rough=0.85)
principled('dash', (0.06, 0.06, 0.065), rough=0.5)
principled('gauge', (0.95, 0.93, 0.86), rough=0.2, coat=1.0)
principled('black', (0.03, 0.03, 0.03), rough=0.35)
principled('leather', (0.88, 0.83, 0.72), rough=0.45, coat=0.15)
principled('canvas', (0.93, 0.91, 0.85), rough=0.9, game_gloss=0.05)
principled('lamp', (1.0, 0.98, 0.9), rough=0.05, emit=1.5, game_gloss=0.9)
principled('lamp_red', (0.95, 0.08, 0.06), rough=0.1, emit=2.0, game_gloss=0.8)
principled('lamp_green', (0.08, 0.85, 0.25), rough=0.1, emit=2.0, game_gloss=0.8)
principled('flag_red', (0.78, 0.06, 0.07), rough=0.85, game_gloss=0.1)
principled('flag_gold', (0.96, 0.74, 0.14), rough=0.85, game_gloss=0.1)
principled('flag_green', (0.0, 0.52, 0.24), rough=0.85, game_gloss=0.1)
principled('flag_white', (0.96, 0.96, 0.95), rough=0.85, game_gloss=0.1)
principled('staff', (0.55, 0.34, 0.15), rough=0.3, coat=1.0)
principled('drive_black', (0.025, 0.025, 0.028), rough=0.22, coat=0.6, game_gloss=0.7)
principled('plate_yellow', (0.98, 0.80, 0.10), rough=0.35, coat=0.5)
principled('plate_text', (0.02, 0.02, 0.02), rough=0.5)

# ---------------------------------------------------------------- objects
def make_coll(name):
    c = bpy.data.collections.new(name); scene.collection.children.link(c); return c

CLOSED = {'cabin', 'cutter'}

def obj_from_part(p, coll, lod):
    me = bpy.data.meshes.new(p.name or 'part')
    me.from_pydata(p.v, [], p.f)
    names = sorted(set(p.m))
    for n in names: me.materials.append(MATS[n]['mat'])
    idx = {n: i for i, n in enumerate(names)}
    for poly, mn in zip(me.polygons, p.m): poly.material_index = idx[mn]
    bm = bmesh.new(); bm.from_mesh(me)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    if p.name in CLOSED:
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me); bm.free()
    if p.smooth:
        me.shade_smooth(); me.set_sharp_from_angle(angle=math.radians(p.sharp))
    else:
        me.shade_flat()
    ob = bpy.data.objects.new(f'{p.name}_{lod}', me); coll.objects.link(ob)
    if p.solidify:
        s = ob.modifiers.new('solid', 'SOLIDIFY'); s.thickness = p.solidify; s.offset = 0.0
    if p.bevel and lod == 'hi':
        b = ob.modifiers.new('bevel', 'BEVEL'); b.width = p.bevel; b.segments = 3; b.limit_method = 'ANGLE'
        b.angle_limit = math.radians(40); b.harden_normals = False
    return ob

def plate(coll, lod):
    """yellow licence plate on both cabin sides, with TAXI lettering on the detailed model"""
    P = G.PLATE
    out = G.rounded_rect((P['x0'] + P['x1']) / 2, (P['z0'] + P['z1']) / 2, (P['x1'] - P['x0']) / 2, (P['z1'] - P['z0']) / 2, 0.02, 3)
    pp = G.Part('plate', smooth=False)
    for sg in (1, -1):
        pts = [(u, sg * (G.cab_side_y(u, v) + 0.004), v) for (u, v) in out]
        pp.poly(pts, 'plate_yellow', flip=(sg < 0))
    obj_from_part(pp, coll, lod)
    if lod != 'hi': return
    xc = (P['x0'] + P['x1']) / 2; zc = (P['z0'] + P['z1']) / 2
    for sg in (1, -1):
        cu = bpy.data.curves.new(f'taxi_text_{sg}', 'FONT')
        cu.body = 'TAXI 27'; cu.align_x = 'CENTER'; cu.align_y = 'CENTER'; cu.size = 0.085; cu.extrude = 0.0008
        cu.materials.append(MATS['plate_text']['mat'])
        t = bpy.data.objects.new(f'taxi_text_{sg}', cu); coll.objects.link(t)
        y = sg * (G.cab_side_y(xc, zc) + 0.0065)
        rot = Matrix(((-1, 0, 0), (0, 0, 1), (0, 1, 0))) if sg > 0 else Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0)))
        t.matrix_world = Matrix.Translation((xc, y, zc)) @ rot.to_4x4()

def build_lod(lod):
    coll = make_coll(f'taxi_{lod}')
    parts = G.build(lod)
    obs = {}
    for p in parts:
        obs[p.name] = obj_from_part(p, coll, lod)
    # window pockets in the cabin: exact boolean against the cutter prisms (kept as a live modifier)
    cut = obj_from_part(G.window_cutters(), coll, lod)
    cut.hide_render = True; cut.display_type = 'WIRE'; cut['no_export'] = True
    b = obs['cabin'].modifiers.new('windows', 'BOOLEAN'); b.operation = 'DIFFERENCE'; b.solver = 'EXACT'; b.object = cut
    try: b.material_mode = 'TRANSFER'
    except Exception: pass
    plate(coll, lod)
    return coll

coll_hi = build_lod('hi')
coll_lo = build_lod('lo')
bpy.context.view_layer.update()

# ---------------------------------------------------------------- export (game)
def export(coll, path_opaque, path_glass):
    dg = bpy.context.evaluated_depsgraph_get()
    bufs = {False: bytearray(), True: bytearray()}; counts = {False: 0, True: 0}
    for ob in coll.objects:
        if ob.get('no_export') or ob.type not in ('MESH', 'FONT'): continue
        ev = ob.evaluated_get(dg)
        me = bpy.data.meshes.new_from_object(ev)
        me.transform(ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles()
        cn = me.corner_normals
        props = []
        for m in me.materials:
            info = MATS.get(m.name.split('.')[0]) if m else None
            if info is None: info = dict(srgb=(0.7, 0.7, 0.7), gloss=0.2, glass=False)
            props.append(info)
        if not props: props = [dict(srgb=(0.7, 0.7, 0.7), gloss=0.2, glass=False)]
        for t in me.loop_triangles:
            info = props[min(t.material_index, len(props) - 1)]
            c = info['srgb']; attr = (-1.0 - info['gloss'], c[0], c[1], c[2]); g = info['glass']
            for li in t.loops:
                v = me.vertices[me.loops[li].vertex_index].co; n = cn[li].vector
                bufs[g] += struct.pack('>12f', v.x, v.y, v.z, n.x, n.y, n.z, 0.0, 0.0, *attr); counts[g] += 1
        bpy.data.meshes.remove(me)
    for g, path in ((False, path_opaque), (True, path_glass)):
        open(path, 'wb').write(zlib.compress(struct.pack('>i', counts[g]) + bytes(bufs[g]), 9))
        print('EXPORT', os.path.basename(path), counts[g], 'verts')

export(coll_hi, os.path.join(OUT, 'taxi_hi.mesh'), os.path.join(OUT, 'taxi_hi_glass.mesh'))
export(coll_lo, os.path.join(OUT, 'taxi_lo.mesh'), os.path.join(OUT, 'taxi_lo_glass.mesh'))

# ---------------------------------------------------------------- scene: sky, sun, water, cameras
world = bpy.data.worlds.new('sky'); scene.world = world; world.use_nodes = True
wn = world.node_tree.nodes; bg = wn['Background']
sky = wn.new('ShaderNodeTexSky'); sky.sky_type = 'HOSEK_WILKIE'; sky.turbidity = 2.2; sky.ground_albedo = 0.3
SUN = Vector((0.35, 0.62, 0.70)).normalized()
sky.sun_direction = SUN
world.node_tree.links.new(sky.outputs['Color'], bg.inputs['Color']); bg.inputs['Strength'].default_value = 0.55
sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN')); scene.collection.objects.link(sun)
sun.data.energy = 4.0; sun.data.angle = math.radians(1.0)
sun.rotation_euler = SUN.to_track_quat('Z', 'Y').to_euler()

water_m = principled('water', (0.09, 0.30, 0.27), rough=0.07)
nt = water_m.node_tree; p = nt.nodes['Principled BSDF']
wtc = nt.nodes.new('ShaderNodeTexCoord'); wmp = nt.nodes.new('ShaderNodeMapping'); wmp.inputs['Scale'].default_value = (1.0, 2.2, 1.0)
nz = nt.nodes.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 2.6; nz.inputs['Detail'].default_value = 9; nz.inputs['Roughness'].default_value = 0.6
nt.links.new(wtc.outputs['Object'], wmp.inputs['Vector']); nt.links.new(wmp.outputs['Vector'], nz.inputs['Vector'])
bump = nt.nodes.new('ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.7; bump.inputs['Distance'].default_value = 0.12
nt.links.new(nz.outputs['Fac'], bump.inputs['Height']); nt.links.new(bump.outputs['Normal'], p.inputs['Normal'])
wme = bpy.data.meshes.new('water'); wme.from_pydata([(-80, -80, 0), (80, -80, 0), (80, 80, 0), (-80, 80, 0)], [], [(0, 1, 2, 3)])
wme.materials.append(water_m)
water = bpy.data.objects.new('water', wme); scene.collection.objects.link(water)
floor_m = principled('studio_floor', (0.78, 0.79, 0.80), rough=0.8)
fme = bpy.data.meshes.new('floor'); fme.from_pydata([(-80, -80, -1.1), (80, -80, -1.1), (80, 80, -1.1), (-80, 80, -1.1)], [], [(0, 1, 2, 3)])
fme.materials.append(floor_m)
floor = bpy.data.objects.new('floor', fme); scene.collection.objects.link(floor)

cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); scene.collection.objects.link(cam); scene.camera = cam

def aim(loc, target, lens):
    cam.location = loc; cam.data.lens = lens
    d = Vector(target) - Vector(loc)
    cam.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()

bpy.ops.wm.save_as_mainfile(filepath=os.path.join(OUT, 'taxi.blend'))

if RENDER:
    r = scene.render
    r.engine = 'CYCLES'; scene.cycles.device = 'CPU'; scene.cycles.samples = 56
    scene.cycles.use_denoising = True
    try: scene.cycles.denoiser = 'OPENIMAGEDENOISE'
    except Exception: pass
    scene.cycles.max_bounces = 6; scene.cycles.transmission_bounces = 6
    r.resolution_x, r.resolution_y = 1280, 800
    r.image_settings.file_format = 'JPEG'; r.image_settings.quality = 88
    VIEWS = [  # name, camera, target, lens, water, lod
        ('1_tre_quarti_prua', (9.8, 7.4, 3.0), (0.4, 0, 0.75), 38, True, 'hi'),
        ('2_tre_quarti_poppa', (-10.0, 6.8, 2.8), (-1.0, 0, 0.6), 38, True, 'hi'),
        ('3_fianco', (0.0, -15.5, 1.0), (0.0, 0, 0.35), 50, False, 'hi'),
        ('4_dall_alto', (0.0, 0.02, 17.0), (0.0, 0, 0.0), 40, False, 'hi'),
        ('5_motore_poppa', (-8.2, -3.6, 0.55), (-5.25, 0, -0.05), 50, False, 'hi'),
        ('6_plancia_parabrezza', (3.4, 2.3, 2.45), (1.3, -0.15, 1.0), 28, True, 'hi'),
        ('7_prua', (7.6, -3.0, 0.95), (4.0, 0, 0.55), 35, False, 'hi'),
        ('8_semplice_prua', (9.8, 7.4, 3.0), (0.4, 0, 0.75), 38, True, 'lo'),
        ('9_semplice_poppa', (-10.0, 6.8, 2.8), (-1.0, 0, 0.6), 38, True, 'lo'),
    ]
    only = os.environ.get('TAXI_VIEWS')
    for name, loc, tgt, lens, wat, lod in VIEWS:
        if only and name[0] not in only: continue
        coll_hi.hide_render = lod != 'hi'; coll_lo.hide_render = lod != 'lo'
        water.hide_render = not wat; floor.hide_render = wat
        aim(loc, tgt, lens)
        r.filepath = os.path.join(OUT, f'photo_{name}.jpg')
        bpy.ops.render.render(write_still=True)
        print('RENDERED', name, flush=True)
