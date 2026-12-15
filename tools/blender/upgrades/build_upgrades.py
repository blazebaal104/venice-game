"""The pictures of the taxi's upgrades (jobs/Jobs.kt: MOTORE, COMFORT, SCAFO ladders), modelled and lit in Blender:
one studio shot each, written as OUTDIR/<image>.jpg (engine_0..5, comfort_0..5, hull_0..5), then copied by hand to
app/src/main/assets/upgrades/. Night-navy studio so they sit in the game's cards.
  blender -b --factory-startup --python build_upgrades.py -- OUTDIR [only,these]"""
import bpy, math, os, sys
from mathutils import Vector

args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
OUT = os.path.abspath(args[0] if args else 'out'); os.makedirs(OUT, exist_ok=True)
ONLY = set(args[1].split(',')) if len(args) > 1 and args[1] else None


def lin(c): return tuple(max(0.0, x) ** 2.2 for x in c)


def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.render.engine = 'CYCLES'; sc.cycles.device = 'CPU'; sc.cycles.samples = 48
    sc.cycles.use_denoising = True
    try: sc.cycles.denoiser = 'OPENIMAGEDENOISE'
    except Exception: pass
    sc.cycles.max_bounces = 6
    sc.render.resolution_x, sc.render.resolution_y = 560, 420
    sc.render.image_settings.file_format = 'JPEG'; sc.render.image_settings.quality = 86
    for vt in ('AgX', 'Filmic'):
        try: sc.view_settings.view_transform = vt; break
        except Exception: pass
    try: sc.view_settings.look = 'AgX - Medium High Contrast'
    except Exception: pass
    w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True
    bg = w.node_tree.nodes['Background']; bg.inputs['Color'].default_value = (*lin((0.06, 0.13, 0.24)), 1); bg.inputs['Strength'].default_value = 0.6
    return sc


def mat(name, c, rough=0.4, metal=0.0, coat=0.0, emit=0.0, emit_col=None):
    m = bpy.data.materials.new(name); m.use_nodes = True
    p = m.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin(c), 1)
    p.inputs['Roughness'].default_value = rough; p.inputs['Metallic'].default_value = metal
    for k in ('Coat Weight', 'Clearcoat'):
        if k in p.inputs: p.inputs[k].default_value = coat; break
    if emit > 0:
        for k in ('Emission Color', 'Emission'):
            if k in p.inputs: p.inputs[k].default_value = (*lin(emit_col or c), 1); break
        if 'Emission Strength' in p.inputs: p.inputs['Emission Strength'].default_value = emit
    return m


def wood(name, c, rough=0.25, coat=0.8, scale=18.0):
    """varnished planks: a wave texture streaking the colour along X"""
    m = mat(name, c, rough=rough, coat=coat); nt = m.node_tree; p = nt.nodes['Principled BSDF']
    tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (0.5, scale, scale)
    wv = nt.nodes.new('ShaderNodeTexWave'); wv.wave_type = 'BANDS'; wv.bands_direction = 'Y'
    wv.inputs['Distortion'].default_value = 4.0; wv.inputs['Detail'].default_value = 3.0
    ramp = nt.nodes.new('ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].color = (*lin(tuple(x * 0.72 for x in c)), 1); ramp.color_ramp.elements[1].color = (*lin(tuple(min(1, x * 1.18) for x in c)), 1)
    nt.links.new(tc.outputs['Object'], mp.inputs['Vector']); nt.links.new(mp.outputs['Vector'], wv.inputs['Vector'])
    nt.links.new(wv.outputs['Fac'], ramp.inputs['Fac']); nt.links.new(ramp.outputs['Color'], p.inputs['Base Color'])
    return m


def patterned(name, a, b, kind='checker', scale=30.0, rough=0.35, metal=0.0, coat=0.0):
    m = mat(name, a, rough=rough, metal=metal, coat=coat); nt = m.node_tree; p = nt.nodes['Principled BSDF']
    tc = nt.nodes.new('ShaderNodeTexCoord')
    if kind == 'checker': t = nt.nodes.new('ShaderNodeTexChecker')
    else: t = nt.nodes.new('ShaderNodeTexBrick'); t.inputs['Mortar Size'].default_value = 0.01
    t.inputs['Scale'].default_value = scale
    t.inputs['Color1'].default_value = (*lin(a), 1); t.inputs['Color2'].default_value = (*lin(b), 1)
    nt.links.new(tc.outputs['Object'], t.inputs['Vector']); nt.links.new(t.outputs['Color'], p.inputs['Base Color'])
    return m


def stripes(name, a, b, n):
    """awning canvas: hard stripes along Y"""
    m = mat(name, a, rough=0.8); nt = m.node_tree; p = nt.nodes['Principled BSDF']
    tc = nt.nodes.new('ShaderNodeTexCoord'); sep = nt.nodes.new('ShaderNodeSeparateXYZ')
    mul = nt.nodes.new('ShaderNodeMath'); mul.operation = 'MULTIPLY'; mul.inputs[1].default_value = n
    fr = nt.nodes.new('ShaderNodeMath'); fr.operation = 'FRACT'
    gt = nt.nodes.new('ShaderNodeMath'); gt.operation = 'GREATER_THAN'; gt.inputs[1].default_value = 0.5
    mx = nt.nodes.new('ShaderNodeMix'); mx.data_type = 'RGBA'
    mx.inputs[6].default_value = (*lin(a), 1); mx.inputs[7].default_value = (*lin(b), 1)
    nt.links.new(tc.outputs['Object'], sep.inputs[0]); nt.links.new(sep.outputs[1], mul.inputs[0]); nt.links.new(mul.outputs[0], fr.inputs[0])
    nt.links.new(fr.outputs[0], gt.inputs[0]); nt.links.new(gt.outputs[0], mx.inputs['Factor']); nt.links.new(mx.outputs[2], p.inputs['Base Color'])
    return m


def obj(o, m, bevel=0.0, smooth=True, seg=3):
    if m is not None:
        o.data.materials.clear(); o.data.materials.append(m)
    if bevel > 0:
        b = o.modifiers.new('b', 'BEVEL'); b.width = bevel; b.segments = seg; b.limit_method = 'ANGLE'
    if smooth:
        for poly in o.data.polygons: poly.use_smooth = True
    return o


def box(loc, size, m, bevel=0.02, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_cube_add(location=loc, rotation=rot)
    o = bpy.context.object; o.scale = (size[0] / 2, size[1] / 2, size[2] / 2)
    bpy.ops.object.transform_apply(scale=True)
    return obj(o, m, bevel, smooth=False)


def cyl(loc, r, depth, m, rot=(0, 0, 0), verts=40, bevel=0.0):
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=depth, location=loc, rotation=rot)
    return obj(bpy.context.object, m, bevel)


def sphere(loc, r, m, scale=(1, 1, 1)):
    bpy.ops.mesh.primitive_uv_sphere_add(radius=r, location=loc, segments=32, ring_count=16)
    o = bpy.context.object; o.scale = scale
    return obj(o, m)


def torus(loc, R, r, m, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_torus_add(location=loc, rotation=rot, major_radius=R, minor_radius=r, major_segments=48, minor_segments=16)
    return obj(bpy.context.object, m)


def studio(target, radius, yaw=-38.0, pitch=24.0, floor_z=None):
    sc = bpy.context.scene
    # a curved navy backdrop: floor sweeping up behind the subject
    fz = floor_z if floor_z is not None else target[2] - radius
    bpy.ops.mesh.primitive_plane_add(size=radius * 14, location=(target[0], target[1], fz))
    fl = bpy.context.object; obj(fl, mat('floor', (0.05, 0.1, 0.19), rough=0.22, coat=0.4), smooth=False)
    # lights: a big warm key, a cool rim behind, a soft fill
    def area(name, loc, power, size, col):
        L = bpy.data.lights.new(name, 'AREA'); L.energy = power * radius * radius; L.size = size * radius; L.color = col
        o = bpy.data.objects.new(name, L); sc.collection.objects.link(o); o.location = loc
        d = Vector(target) - Vector(loc); o.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()
    t = Vector(target)
    area('key', t + Vector((radius * 2.2, -radius * 2.6, radius * 2.8)), 260, 2.0, (1.0, 0.94, 0.86))
    area('rim', t + Vector((-radius * 2.8, radius * 2.4, radius * 2.0)), 320, 1.4, (0.55, 0.75, 1.0))
    area('fill', t + Vector((-radius * 2.5, -radius * 2.5, radius * 0.8)), 70, 3.0, (0.8, 0.88, 1.0))
    cam = bpy.data.cameras.new('cam'); cam.lens = 50
    co = bpy.data.objects.new('cam', cam); sc.collection.objects.link(co); sc.camera = co
    a = math.radians(yaw); p = math.radians(pitch)
    dist = radius / math.tan(math.radians(17.5)) * 1.05
    d = Vector((math.cos(p) * math.sin(a), -math.cos(p) * math.cos(a), math.sin(p)))
    co.location = t + d * dist
    co.rotation_euler = (t - co.location).to_track_quat('-Z', 'Y').to_euler()


def shoot(name):
    bpy.context.scene.render.filepath = os.path.join(OUT, name + '.jpg')
    bpy.ops.render.render(write_still=True)
    print('rendered', name, flush=True)


# ================================================================ MOTORE: inboard marine diesels
ENGINES = [
    # cover colour, accent, block colour, cylinders, turbo, intercooler
    ((0.86, 0.86, 0.84), (0.78, 0.08, 0.06), (0.22, 0.22, 0.24), 4, False, False),   # Yanmar 4LHA
    ((0.16, 0.17, 0.18), (0.70, 0.72, 0.75), (0.12, 0.12, 0.13), 4, True, False),    # Volvo Penta D4
    ((0.10, 0.24, 0.58), (0.85, 0.86, 0.88), (0.15, 0.16, 0.18), 6, True, False),    # FPT N67
    ((0.92, 0.92, 0.90), (0.80, 0.06, 0.05), (0.25, 0.26, 0.28), 6, True, True),     # Yanmar 6LY
    ((0.05, 0.05, 0.06), (0.75, 0.76, 0.80), (0.10, 0.10, 0.11), 6, True, True),     # Volvo Penta D6
    ((0.30, 0.31, 0.35), (0.95, 0.62, 0.10), (0.08, 0.08, 0.09), 6, True, True),     # MAN i6: graphite and gold
]


def engine(k):
    cover, accent, block, cyls, turbo, ic = ENGINES[k]
    mc = mat('cover', cover, rough=0.18, coat=0.9, metal=0.2 if sum(cover) < 2.4 and sum(cover) > 1.5 else 0.0)
    ma = mat('accent', accent, rough=0.25, coat=0.6)
    mb = mat('block', block, rough=0.45, metal=0.6)
    ms = mat('steel', (0.78, 0.79, 0.82), rough=0.18, metal=1.0)
    mr = mat('rubber', (0.03, 0.03, 0.035), rough=0.7)
    L = 0.9 if cyls == 4 else 1.25
    # engine bed rails and mounts
    for y in (-0.32, 0.32):
        box((0, y, 0.05), (L + 0.5, 0.08, 0.1), mb, 0.01)
        for x in (-L / 2, L / 2): cyl((x, y, 0.16), 0.06, 0.14, mr)
    # sump, block, the head with its rocker cover
    box((0, 0, 0.24), (L, 0.46, 0.22), mb, 0.04)
    box((0, 0, 0.52), (L, 0.56, 0.38), mb, 0.05)
    box((0, 0, 0.82), (L * 0.96, 0.46, 0.22), mc, 0.08, )
    for i in range(cyls):
        x = -L / 2 + L * (i + 0.5) / cyls
        cyl((x, 0, 0.95), 0.05, 0.06, ms)                                          # oil cap / injector bosses
    box((0, -0.235, 0.82), (L * 0.9, 0.012, 0.06), ma, 0.005)                      # the maker's stripe
    # front: pulleys and belt
    fx = L / 2 + 0.05
    for (z, r) in ((0.35, 0.13), (0.62, 0.08), (0.55, 0.09)):
        cyl((fx, 0.12 if r == 0.09 else (-0.12 if r == 0.08 else 0), z), r, 0.05, ms, rot=(0, math.pi / 2, 0))
    box((fx + 0.03, 0, 0.47), (0.03, 0.06, 0.32), mr, 0.01)
    # exhaust elbow on the side, the heat exchanger
    cyl((0.1, 0.36, 0.62), 0.09, L * 0.7, ms, rot=(0, math.pi / 2, 0))
    torus((-L * 0.25, 0.42, 0.75), 0.13, 0.055, ms, rot=(math.pi / 2, 0, 0))
    if turbo:
        torus((-L / 2 + 0.05, -0.38, 0.72), 0.1, 0.06, ms, rot=(0, math.pi / 2, 0))
        cyl((-L / 2 + 0.05, -0.38, 0.72), 0.06, 0.14, mb, rot=(0, math.pi / 2, 0))
    if ic:
        box((-0.1, -0.38, 0.4), (L * 0.6, 0.12, 0.22), ma, 0.03)
    # the gearbox at the back
    box((-L / 2 - 0.2, 0, 0.42), (0.3, 0.34, 0.36), mb, 0.05)
    cyl((-L / 2 - 0.42, 0, 0.36), 0.06, 0.2, ms, rot=(0, math.pi / 2, 0))
    studio((0, 0, 0.5), 0.55 + L * 0.35, floor_z=0.0)


# ================================================================ COMFORT
def bench(leather):
    seat_c = (0.86, 0.83, 0.76) if leather else (0.32, 0.35, 0.40)
    ms = mat('seat', seat_c, rough=0.42 if leather else 0.65, coat=0.25 if leather else 0.0)
    mp = mat('pipe', (0.62, 0.44, 0.24) if leather else (0.2, 0.22, 0.25), rough=0.35)
    mw = wood('base', (0.45, 0.2, 0.07)) if leather else mat('ply', (0.55, 0.45, 0.32), rough=0.7)
    box((0, 0, 0.2), (1.9, 0.5, 0.4), mw, 0.02)
    n = 3
    for i in range(n):
        x = -0.95 + 1.9 * (i + 0.5) / n
        c = box((x, 0, 0.5), (1.9 / n - 0.02, 0.5, 0.18), ms, 0.06, )
        c.modifiers.new('s', 'SUBSURF').levels = 2 if leather else 1
        b = box((x, 0.24, 0.85), (1.9 / n - 0.02, 0.14, 0.55), ms, 0.06, rot=(-0.12, 0, 0))
        b.modifiers.new('s', 'SUBSURF').levels = 2 if leather else 1
        if leather:
            cyl((x, -0.25, 0.5), 0.012, 1.9 / n - 0.06, mp, rot=(0, math.pi / 2, 0))
            for t in (-0.18, 0.0, 0.18):
                sphere((x + t * 0.8, 0.15, 0.95), 0.018, mp)                      # buttons in the backrest
    studio((0, 0.05, 0.55), 1.05, floor_z=0.0)


def comfort(k):
    if k == 0: bench(False); return
    if k == 2: bench(True); return
    if k == 1:
        # teak deck: planks with black caulking, a varnished edge
        ma = wood('teak', (0.62, 0.40, 0.18), rough=0.5, coat=0.1, scale=30.0)
        mb = wood('teak2', (0.55, 0.34, 0.14), rough=0.5, coat=0.1, scale=30.0)
        mk = mat('caulk', (0.02, 0.02, 0.02), rough=0.6)
        box((0, 0, -0.012), (1.9, 1.2, 0.02), mk, 0.0)
        for i in range(12):
            y = -0.6 + 1.2 * (i + 0.5) / 12
            box((0, y, 0.0), (1.9, 1.2 / 12 - 0.008, 0.03), ma if i % 2 else mb, 0.003)
        box((0, -0.64, 0.02), (1.96, 0.08, 0.08), wood('edge', (0.42, 0.16, 0.05)), 0.02)
        studio((0, 0, 0), 0.9, pitch=38, floor_z=-0.05); return
    if k == 3:
        # the cabin's headlining from below: varnished panel, three warm spots in chrome rings
        mw = wood('head', (0.5, 0.22, 0.08))
        ms = mat('chrome', (0.85, 0.86, 0.9), rough=0.12, metal=1.0)
        ml = mat('lamp', (1.0, 0.82, 0.5), rough=0.3, emit=22.0, emit_col=(1.0, 0.78, 0.45))
        box((0, 0, 1.0), (2.0, 1.0, 0.05), mw, 0.02)
        for x in (-0.6, 0.0, 0.6):
            torus((x, 0, 0.97), 0.07, 0.018, ms)
            cyl((x, 0, 0.965), 0.06, 0.02, ml)
            L = bpy.data.lights.new('spot%d' % int(x * 10), 'POINT'); L.energy = 30; L.color = (1.0, 0.75, 0.45); L.shadow_soft_size = 0.05
            o = bpy.data.objects.new('spot', L); bpy.context.scene.collection.objects.link(o); o.location = (x, 0, 0.9)
        studio((0, 0, 0.98), 0.95, pitch=-22, floor_z=-0.6); return
    if k == 4:
        # cabin side: varnished frame round a mirror-dark window
        mw = wood('frame', (0.55, 0.22, 0.07))
        mg = mat('glass', (0.02, 0.025, 0.035), rough=0.03, metal=0.9)
        ms = mat('chrome', (0.85, 0.86, 0.9), rough=0.12, metal=1.0)
        box((0, 0, 0.55), (2.0, 0.08, 1.1), mw, 0.03)
        for x in (-0.5, 0.5):
            g = box((x, -0.045, 0.62), (0.8, 0.02, 0.5), mg, 0.05)
            torus((x, -0.06, 0.62), 0.0, 0.0, ms) if False else None
            for (dx, dz, sx, sz) in ((0, 0.27, 0.84, 0.02), (0, -0.27, 0.84, 0.02), (0.42, 0, 0.02, 0.56), (-0.42, 0, 0.02, 0.56)):
                box((x + dx, -0.06, 0.62 + dz), (sx, 0.02, sz), ms, 0.005)
        studio((0, 0, 0.6), 1.0, yaw=-28, pitch=10, floor_z=0.0); return
    if k == 5:
        # the stern canopy on brass posts, a brass rail
        mb = mat('brass', (0.85, 0.62, 0.24), rough=0.15, metal=1.0)
        mc = stripes('canvas', (0.66, 0.06, 0.07), (0.94, 0.92, 0.86), 7.0)
        mw = wood('deck', (0.6, 0.38, 0.16), rough=0.5, coat=0.1)
        box((0, 0, 0.0), (2.0, 1.4, 0.06), mw, 0.02)
        for x in (-0.85, 0.85):
            for y in (-0.6, 0.6): cyl((x, y, 0.55), 0.022, 1.1, mb)
        box((0, 0, 1.12), (1.9, 1.4, 0.03), mc, 0.02)
        for y in (-0.72, 0.72): box((0, y, 1.08), (1.94, 0.02, 0.1), mat('fringe', (0.62, 0.08, 0.08), rough=0.8), 0.005)
        cyl((0, -0.68, 0.5), 0.02, 1.8, mb, rot=(0, math.pi / 2, 0))
        studio((0, 0, 0.55), 1.15, pitch=18, floor_z=-0.03); return


# ================================================================ SCAFO: a slice of the hull, seen from below the turn
def hull(k):
    import bmesh
    me = bpy.data.meshes.new('hull'); bm = bmesh.new()
    prof = [(0.0, -0.45), (0.25, -0.38), (0.6, -0.2), (0.95, 0.05), (1.15, 0.3), (1.25, 0.55), (1.28, 0.95)]
    xs = [-1.2 + 2.4 * i / 24 for i in range(25)]
    rows = []
    for x in xs:
        bow = 1.0 - 0.12 * ((x + 1.2) / 2.4) ** 2
        rows.append([bm.verts.new((x, y * bow, z)) for (y, z) in prof])
    for i in range(len(rows) - 1):
        for j in range(len(prof) - 1):
            bm.faces.new((rows[i][j], rows[i + 1][j], rows[i + 1][j + 1], rows[i][j + 1]))
    bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new('hull', me); bpy.context.scene.collection.objects.link(o)
    for p in o.data.polygons: p.use_smooth = True
    sol = o.modifiers.new('sol', 'SOLIDIFY'); sol.thickness = 0.04
    # materials by height: bottom paint, boot stripe, varnished topsides
    bottoms = [mat('b0', (0.9, 0.9, 0.87), rough=0.5), mat('b1', (0.9, 0.9, 0.87), rough=0.5),
               patterned('b2', (0.62, 0.64, 0.68), (0.3, 0.32, 0.36), 'checker', scale=60.0, rough=0.4, coat=0.5),
               mat('b3', (0.08, 0.12, 0.26), rough=0.45),
               patterned('b4', (0.72, 0.38, 0.18), (0.55, 0.26, 0.12), 'brick', scale=8.0, rough=0.28, metal=1.0),
               patterned('b5', (0.80, 0.44, 0.22), (0.66, 0.33, 0.16), 'brick', scale=8.0, rough=0.12, metal=1.0)]
    tops = [wood('t', (0.56, 0.22, 0.07)), wood('t', (0.56, 0.22, 0.07)), wood('t', (0.56, 0.22, 0.07)),
            wood('t3', (0.46, 0.14, 0.05), rough=0.12, coat=1.0), wood('t4', (0.46, 0.14, 0.05), rough=0.12, coat=1.0),
            wood('t5', (0.5, 0.16, 0.05), rough=0.04, coat=1.0)]
    stripe = mat('stripe', (0.85, 0.62, 0.18), rough=0.15, metal=1.0) if k == 5 else mat('stripe', (0.03, 0.36, 0.14), rough=0.3, coat=0.6)
    for m in (bottoms[k], stripe, tops[k]): o.data.materials.append(m)
    for p in o.data.polygons:
        z = p.center.z
        p.material_index = 0 if z < 0.2 else (1 if z < 0.3 else 2)
    # the other side: mirrored
    mi = o.modifiers.new('mir', 'MIRROR'); mi.use_axis = (False, True, False)
    # the rubbing strake on the sheer
    cyl((0, -1.29, 0.95), 0.035, 2.4, mat('strake', (0.85, 0.62, 0.24), rough=0.15, metal=1.0) if k >= 5 else wood('rub', (0.4, 0.15, 0.05)), rot=(0, math.pi / 2, 0))
    if k >= 1:
        mf = mat('fender', (0.95, 0.95, 0.94), rough=0.35, coat=0.3)
        mr = mat('rope', (0.85, 0.8, 0.68), rough=0.8)
        for x in (-0.8, 0.0, 0.8):
            f = sphere((x, -1.42, 0.55), 0.11, mf, scale=(1, 1, 2.3))
            cyl((x, -1.38, 0.86), 0.008, 0.22, mr)
    # the deck over it (so it reads as a boat, not a trough) and the cabin's foot
    import bmesh as bm2
    dm = bpy.data.meshes.new('deck'); b2 = bm2.new()
    top = [bm2_v for bm2_v in []]
    xs2 = [-1.2 + 2.4 * i / 24 for i in range(25)]
    left = [b2.verts.new((x, -1.28 * (1.0 - 0.12 * ((x + 1.2) / 2.4) ** 2), 0.95)) for x in xs2]
    right = [b2.verts.new((x, 1.28 * (1.0 - 0.12 * ((x + 1.2) / 2.4) ** 2), 0.95)) for x in xs2]
    for i in range(24): b2.faces.new((left[i], left[i + 1], right[i + 1], right[i]))
    b2.to_mesh(dm); b2.free()
    do = bpy.data.objects.new('deck', dm); bpy.context.scene.collection.objects.link(do)
    do.data.materials.append(wood('deckw', (0.62, 0.40, 0.18), rough=0.5, coat=0.1, scale=40.0))
    box((0.1, 0, 1.25), (1.6, 1.9, 0.6), wood('cab', (0.5, 0.17, 0.06) if k >= 3 else (0.6, 0.24, 0.08)), 0.12)
    studio((0, -0.3, 0.25), 1.45, yaw=-8, pitch=-6, floor_z=-0.75)


JOBS = [('engine_%d' % k, engine, k) for k in range(6)] + [('comfort_%d' % k, comfort, k) for k in range(6)] + [('hull_%d' % k, hull, k) for k in range(6)]
for name, fn, k in JOBS:
    if ONLY and name not in ONLY: continue
    try:
        reset(); fn(k); shoot(name)
    except Exception as e:
        import traceback; traceback.print_exc(); print('FAILED', name, e, flush=True)
