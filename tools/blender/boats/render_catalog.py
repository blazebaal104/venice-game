"""Photographs the boat models of the game's catalogue (app/src/main/assets/boats) in Blender, for review: every
model "family/name" in catalog.txt (its first variant: hull + parts, the paint slots filled with its livery), on calm
water, from a high three-quarter view; and a 1:1 scale row of a few against a 1.8 m figure.
  blender -b --factory-startup --python render_catalog.py -- OUTDIR [model,model,...]
Writes OUTDIR/cat_<model>.jpg."""
import bpy, math, os, sys, struct, zlib
from mathutils import Vector

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, '../../../app/src/main/assets/boats')
args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
OUT = os.path.abspath(args[0] if args else os.path.join(HERE, 'out'))
ONLY = set(args[1].split(',')) if len(args) > 1 and args[1] else None
os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene

def rd(p):
    b = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]
    f = struct.unpack('>%df' % (n * 12), b[4:4 + n * 48])
    return [f[i * 12:(i + 1) * 12] for i in range(n)]

SLOTS = {(1, 0, 1): 0, (0, 1, 1): 1, (1, 1, 0): 2, (0, 0, 1): 3, (1, 0, 0): 4, (0, 1, 0): 5}
MATS = {}
def lin(c): return tuple(max(0.0, x) ** 2.2 for x in c)
def decal_material():
    if 'decal' in MATS: return MATS['decal']
    m = bpy.data.materials.new('decal'); m.use_nodes = True; nt = m.node_tree
    p = nt.nodes['Principled BSDF']; tx = nt.nodes.new('ShaderNodeTexImage')
    tx.image = bpy.data.images.load(os.path.join(ASSETS, 'decals.png')); tx.interpolation = 'Linear'
    nt.links.new(tx.outputs['Color'], p.inputs['Base Color']); p.inputs['Roughness'].default_value = 0.35
    MATS['decal'] = m; return m

def material(code, rgb):
    if code > 299: return decal_material()
    key = (round(code, 2), round(rgb[0], 3), round(rgb[1], 3), round(rgb[2], 3))
    if key in MATS: return MATS[key]
    m = bpy.data.materials.new('m%d' % len(MATS)); m.use_nodes = True
    p = m.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin(rgb), 1)
    if code > 0:          # planked / varnished wood: grain
        nt = m.node_tree
        tc = nt.nodes.new('ShaderNodeTexCoord'); mpp = nt.nodes.new('ShaderNodeMapping'); mpp.inputs['Scale'].default_value = (0.6, 32.0, 1.0)
        nz = nt.nodes.new('ShaderNodeTexWave'); nz.wave_type = 'BANDS'; nz.bands_direction = 'Y'; nz.inputs['Scale'].default_value = 1.0
        nz.inputs['Distortion'].default_value = 0.35; nz.inputs['Detail'].default_value = 2.0; nz.inputs['Detail Scale'].default_value = 1.5
        nt.links.new(tc.outputs['Object'], mpp.inputs['Vector']); nt.links.new(mpp.outputs['Vector'], nz.inputs['Vector'])
        mp = nt.nodes.new('ShaderNodeMapRange'); mp.inputs['To Min'].default_value = 0.82; mp.inputs['To Max'].default_value = 1.06
        mx = nt.nodes.new('ShaderNodeMix'); mx.data_type = 'RGBA'; mx.blend_type = 'MULTIPLY'; mx.inputs['Factor'].default_value = 1.0
        mx.inputs[6].default_value = (*lin(rgb), 1)
        nt.links.new(nz.outputs['Fac'], mp.inputs['Value'])
        cm = nt.nodes.new('ShaderNodeCombineColor')
        for k in range(3): nt.links.new(mp.outputs['Result'], cm.inputs[k])
        nt.links.new(cm.outputs['Color'], mx.inputs[7]); nt.links.new(mx.outputs[2], p.inputs['Base Color'])
        p.inputs['Roughness'].default_value = 0.35; p.inputs['Coat Weight'].default_value = 0.6
    else:
        g = min(0.97, -code - 1.0)
        p.inputs['Roughness'].default_value = max(0.05, 0.85 - 0.8 * g)
        if g > 0.85 and sum(rgb) < 0.4:     # glass
            p.inputs['Roughness'].default_value = 0.03; p.inputs['Coat Weight'].default_value = 1.0
        if g > 0.85 and sum(rgb) > 1.8: p.inputs['Metallic'].default_value = 0.9
        if g >= 0.95 and (rgb[2] > 0.9 and rgb[0] < 0.2 or rgb[0] > 0.95 and rgb[1] > 0.5 and rgb[2] < 0.1):   # lamps
            p.inputs['Emission Color'].default_value = (*lin(rgb), 1); p.inputs['Emission Strength'].default_value = 3.0
    MATS[key] = m
    return m

def place(verts, part):
    x, y, z, yaw, pitch = part
    cy, sy, cp, sp = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch)
    out = []
    for v in verts:
        a = list(v)
        for o in (0, 3):
            x0, y0, z0 = a[o], a[o + 1], a[o + 2]
            x1 = x0 * cp + z0 * sp; z1 = -x0 * sp + z0 * cp
            x2 = x1 * cy - y0 * sy; y2 = x1 * sy + y0 * cy
            if o == 0: a[0], a[1], a[2] = x2 + x, y2 + y, z1 + z
            else: a[3], a[4], a[5] = x2, y2, z1
        out.append(a)
    return out

def build(line, name):
    h, p, parts = line.split('|')
    model = h.split()[1].split('/')[-1]
    paints = [tuple(map(float, q.split(','))) for q in p.split()]
    verts = list(rd(os.path.join(ASSETS, 'parts', 'hull_%s%s.mesh' % (model, os.environ.get('CAT_LOD', '')))))
    for q in parts.split():
        if '@' not in q: continue
        n, t = q.split('@')
        if n.startswith('cover_') or n.startswith('line_'): continue      # the mooring lines reach a quay that isn't here
        f = os.path.join(ASSETS, 'parts', n + '.mesh')
        if not os.path.exists(f): continue
        verts += place(rd(f), tuple(map(float, t.split(','))))
    pos = []; faces = []; fmat = []; mats = []; mi = {}; uvs = []
    for i in range(0, len(verts) - 2, 3):
        tri = verts[i:i + 3]
        code = tri[0][8]; rgb = tuple(tri[0][9:12])
        k = SLOTS.get(tuple(round(c) for c in rgb)) if code < 0 and all(abs(c - round(c)) < 1e-3 for c in rgb) else None
        if k is not None: code, rgb = paints[k][0], paints[k][1:4]
        m = material(code, rgb)
        if m.name not in mi: mi[m.name] = len(mats); mats.append(m)
        base = len(pos)
        for v in tri: pos.append((v[0], v[1], v[2])); uvs.append((v[6], 1.0 - v[7]))
        faces.append((base, base + 1, base + 2)); fmat.append(mi[m.name])
    me = bpy.data.meshes.new(name); me.from_pydata(pos, [], faces)
    for m in mats: me.materials.append(m)
    for poly, k in zip(me.polygons, fmat): poly.material_index = k; poly.use_smooth = True
    uvl = me.uv_layers.new(name='uv')
    for poly in me.polygons:
        for li in poly.loop_indices: uvl.data[li].uv = uvs[me.loops[li].vertex_index]
    ob = bpy.data.objects.new(name, me); scene.collection.objects.link(ob)
    bpy.context.view_layer.objects.active = ob; ob.select_set(True)
    bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.remove_doubles(threshold=0.0005); bpy.ops.object.mode_set(mode='OBJECT')
    try: bpy.ops.object.shade_auto_smooth(angle=math.radians(40))
    except Exception:
        try: bpy.ops.object.shade_smooth_by_angle(angle=math.radians(40))
        except Exception: pass
    ob.select_set(False)
    return ob, model, float(h.split()[2]), float(h.split()[3])

# ---- scene: sky, sun, water
world = bpy.data.worlds.new('sky'); scene.world = world; world.use_nodes = True
wn = world.node_tree.nodes; bg = wn['Background']
sky = wn.new('ShaderNodeTexSky'); sky.sky_type = 'HOSEK_WILKIE'; sky.turbidity = 2.4
SUN = Vector((0.5, -0.55, 0.66)).normalized(); sky.sun_direction = SUN
world.node_tree.links.new(sky.outputs['Color'], bg.inputs['Color']); bg.inputs['Strength'].default_value = 0.8
sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN')); scene.collection.objects.link(sun)
sun.data.energy = 4.0; sun.data.angle = math.radians(1.5); sun.rotation_euler = SUN.to_track_quat('Z', 'Y').to_euler()
wm = bpy.data.materials.new('water'); wm.use_nodes = True; wp = wm.node_tree.nodes['Principled BSDF']
wp.inputs['Base Color'].default_value = (*lin((0.08, 0.27, 0.25)), 1); wp.inputs['Roughness'].default_value = 0.08
nt = wm.node_tree; nz = nt.nodes.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 3.0; nz.inputs['Detail'].default_value = 8
bump = nt.nodes.new('ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.5; bump.inputs['Distance'].default_value = 0.08
nt.links.new(nz.outputs['Fac'], bump.inputs['Height']); nt.links.new(bump.outputs['Normal'], wp.inputs['Normal'])
wme = bpy.data.meshes.new('water'); wme.from_pydata([(-200, -200, 0), (200, -200, 0), (200, 200, 0), (-200, 200, 0)], [], [(0, 1, 2, 3)])
wme.materials.append(wm); scene.collection.objects.link(bpy.data.objects.new('water', wme))
cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); scene.collection.objects.link(cam); scene.camera = cam
r = scene.render; r.engine = 'CYCLES'; scene.cycles.device = 'CPU'; scene.cycles.samples = int(os.environ.get('CAT_SAMPLES', '20'))
scene.cycles.use_denoising = True
try: scene.cycles.denoiser = 'OPENIMAGEDENOISE'
except Exception: pass
r.resolution_x, r.resolution_y = [int(q) for q in os.environ.get('CAT_SIZE', '760,470').split(',')]; r.image_settings.file_format = 'JPEG'; r.image_settings.quality = 82
scene.view_settings.view_transform = 'AgX' if 'AgX' in [i.identifier for i in scene.view_settings.bl_rna.properties['view_transform'].enum_items] else 'Filmic'

lines = [l.strip() for l in open(os.path.join(ASSETS, 'catalog.txt')) if not l.startswith('#') and '/' in l.split('|')[0]]
first = {}
for l in lines:
    m = l.split()[1].split('/')[-1]
    if m not in first and (ONLY is None or m in ONLY): first[m] = l
for name, line in first.items():
    ob, model, Ln, Bn = build(line, name)
    d = max(Ln * 1.05, 6.0)
    tgt = Vector((0.0, 0.0, 0.25 + Ln * 0.03))
    vw = [float(q) for q in os.environ.get('CAT_VIEW', '0.72,-0.82,0.52').split(',')]; loc = Vector((d * vw[0], d * vw[1], d * vw[2]))
    cam.location = loc; cam.data.lens = 40
    cam.rotation_euler = (tgt - loc).to_track_quat('-Z', 'Y').to_euler()
    r.filepath = os.path.join(OUT, 'cat_%s.jpg' % name)
    bpy.ops.render.render(write_still=True)
    print('RENDERED', name, flush=True)
    bpy.data.objects.remove(ob)
