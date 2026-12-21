"""Preview renders of the fuel stations from their exported .mesh (what the phone gets): day, dusk, night.
  python3 render.py MESHDIR OUTDIR"""
import sys, os, math, struct, zlib
import bpy, numpy as np
from mathutils import Vector
bpy.ops.wm.read_factory_settings(use_empty=True)
MD, OUT = sys.argv[-2], sys.argv[-1]; os.makedirs(OUT, exist_ok=True)
sc = bpy.context.scene
def load(path):
    raw = zlib.decompress(open(path, 'rb').read()); n = struct.unpack('>i', raw[:4])[0]
    return np.frombuffer(raw[4:4 + n * 48], dtype='>f4').reshape(n, 12).astype(np.float32)
def mat(name, emit):
    m = bpy.data.materials.new(name); m.use_nodes = True; nt = m.node_tree; p = nt.nodes['Principled BSDF']
    vc = nt.nodes.new('ShaderNodeVertexColor'); vc.layer_name = 'col'
    nt.links.new(vc.outputs['Color'], p.inputs['Base Color']); p.inputs['Roughness'].default_value = 0.6
    if emit: nt.links.new(vc.outputs['Color'], p.inputs['Emission Color']); p.inputs['Emission Strength'].default_value = 0.0
    return m, p
MS, PS = mat('surf', False); ME, PE = mat('emit', True)
def add(a, name):
    n = len(a); me = bpy.data.meshes.new(name)
    me.vertices.add(n); me.vertices.foreach_set('co', a[:, 0:3].ravel()); me.loops.add(n); me.loops.foreach_set('vertex_index', np.arange(n, dtype=np.int32))
    nt = n // 3; me.polygons.add(nt); me.polygons.foreach_set('loop_start', np.arange(0, n, 3, dtype=np.int32)); me.polygons.foreach_set('loop_total', np.full(nt, 3, dtype=np.int32))
    me.update(); col = me.color_attributes.new('col', 'FLOAT_COLOR', 'CORNER')
    rgb = np.ones((n, 4), np.float32); c = np.clip(a[:, 9:12], 0, 1.2)
    code = a[:, 8]
    # textured city layers: a mid grey-brown tinted by rgb (the atlas isn't here)
    base = np.where(code[:, None] >= 0, c * np.array([0.62, 0.55, 0.48]), c)
    rgb[:, 0:3] = np.clip(base, 0, 1) ** 2.2; col.data.foreach_set('color', rgb.ravel())
    me.materials.append(MS); me.materials.append(ME)
    em = (np.abs(code[0::3] + 0.5) < 0.01).astype(np.int32); me.polygons.foreach_set('material_index', em)
    ob = bpy.data.objects.new(name, me); sc.collection.objects.link(ob); return ob
# water
bpy.ops.mesh.primitive_plane_add(size=400, location=(0, 0, 0)); w = bpy.context.object
wm = bpy.data.materials.new('w'); wm.use_nodes = True; wp = wm.node_tree.nodes['Principled BSDF']; wp.inputs['Base Color'].default_value = (0.03, 0.09, 0.09, 1); wp.inputs['Roughness'].default_value = 0.08; w.data.materials.append(wm)
# quay
bpy.ops.mesh.primitive_cube_add(size=1); q = bpy.context.object; qm = bpy.data.materials.new('q'); qm.use_nodes = True; qm.node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value = (0.45, 0.42, 0.38, 1); q.data.materials.append(qm)
sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN')); sc.collection.objects.link(sun)
world = bpy.data.worlds.new('w'); sc.world = world; world.use_nodes = True; bg = world.node_tree.nodes['Background']
cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); sc.collection.objects.link(cam); sc.camera = cam
sc.render.engine = 'CYCLES'; sc.cycles.samples = 24; sc.cycles.use_denoising = True
try: sc.cycles.denoiser = 'OPENIMAGEDENOISE'
except Exception: pass
sc.render.resolution_x, sc.render.resolution_y = 800, 450; sc.render.image_settings.file_format = 'JPEG'
sc.view_settings.view_transform = 'AgX'
LIGHT = {'giorno': ((0.75, 0.0, 0.6), 4.0, (0.55, 0.7, 0.95), 1.0, 0.0), 'tramonto': ((1.45, 0.0, -0.9), 2.2, (0.9, 0.5, 0.3), 0.35, 3.0),
         'notte': ((1.2, 0.0, 0.5), 0.05, (0.02, 0.03, 0.07), 0.08, 8.0)}
import glob
for path in sorted(glob.glob(os.path.join(MD, 'fuel_*.mesh'))):
    if path.endswith('_lod.mesh'): continue
    nm = os.path.basename(path)[5:-5]
    if len(sys.argv) > 3 and sys.argv[-3] not in (nm, 'all') : pass
    a = load(path); ob = add(a, nm)
    lo = a[:, 0:3].min(0); hi = a[:, 0:3].max(0); L = hi[0] - lo[0]
    ymax = a[np.abs(a[:,8]) < 9999, 1].max()
    q.location = (0, ymax + 6, 0.5); q.scale = (L + 30, 12, 1.0)
    views = [('a', (L * 0.55, lo[1] - L * 0.55 - 6, 5 + L * 0.12), (0, (lo[1] + hi[1]) / 2, 1.2), 28),
             ('b', (-L * 0.25, lo[1] - 7, 2.2), (L * 0.12, (lo[1] + hi[1]) / 2 + 0.5, 1.6), 22)]
    for lk, (rot, se, bgc, bgs, ems) in LIGHT.items():
        sun.rotation_euler = rot; sun.data.energy = se; sun.data.color = (1.0, 0.85, 0.7) if lk == 'tramonto' else (1, 1, 1)
        bg.inputs['Color'].default_value = (*bgc, 1); bg.inputs['Strength'].default_value = bgs
        PE.inputs['Emission Strength'].default_value = ems
        for (vn, loc, tgt, lens) in (views if lk == 'giorno' else views[:1]):
            cam.location = loc; cam.data.lens = lens; cam.rotation_euler = (Vector(tgt) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
            sc.render.filepath = os.path.join(OUT, f'{nm}_{lk}_{vn}.jpg'); bpy.ops.render.render(write_still=True); print('R', nm, lk, vn, flush=True)
    bpy.data.objects.remove(ob)
