"""Pictures of bridges of the kit, in the sun, over water between two quays: python3 look.py ATLAS.jpg OUT.jpg cards.json [cols] [det]"""
import bpy, sys, json, math, os
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import kit
from PIL import Image
atlas, out, cards = sys.argv[1:4]; cols = int(sys.argv[4]) if len(sys.argv) > 4 else 2; det = int(sys.argv[5]) if len(sys.argv) > 5 else 0
bpy.ops.wm.read_factory_settings(use_empty=True); sc = bpy.context.scene
def flat(n, c, r=.9):
    m = bpy.data.materials.new(n); m.use_nodes = True; b = m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (*c, 1); b.inputs['Roughness'].default_value = r; return m
m = bpy.data.materials.new('k'); m.use_nodes = True; nt = m.node_tree; b = nt.nodes['Principled BSDF']; b.inputs['Roughness'].default_value = .85; t = nt.nodes.new('ShaderNodeTexImage'); t.image = bpy.data.images.load(os.path.abspath(atlas)); a = nt.nodes.new('ShaderNodeVertexColor'); a.layer_name = 'c'; x = nt.nodes.new('ShaderNodeMix'); x.data_type = 'RGBA'; x.blend_type = 'MULTIPLY'; x.inputs[0].default_value = 1; nt.links.new(t.outputs[0], x.inputs[6]); nt.links.new(a.outputs[0], x.inputs[7]); nt.links.new(x.outputs[2], b.inputs['Base Color'])
wat = flat('w', (.03, .075, .065), .12); quay = flat('q', (.32, .30, .27)); w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True; w.node_tree.nodes['Background'].inputs[0].default_value = (.45, .62, .9, 1); w.node_tree.nodes['Background'].inputs[1].default_value = .7
s = bpy.data.lights.new('s', 'SUN'); s.energy = 3.6; s.angle = .01; so = bpy.data.objects.new('s', s); so.rotation_euler = (math.radians(48), 0, math.radians(-28)); sc.collection.objects.link(so); cam = bpy.data.cameras.new('c'); co = bpy.data.objects.new('c', cam); sc.collection.objects.link(co); sc.camera = co
sc.render.engine = 'CYCLES'; sc.cycles.samples = 12; sc.cycles.use_denoising = False; sc.render.resolution_x = 760; sc.render.resolution_y = 430; sc.view_settings.view_transform = 'Standard'; ims = []
def obj(P, F, mat, uv=None, col=None):
    me = bpy.data.meshes.new('o'); me.from_pydata(P, [], F); me.materials.append(mat); o = bpy.data.objects.new('o', me); sc.collection.objects.link(o)
    if uv is not None: me.uv_layers.new().data.foreach_set('uv', np.array(uv, np.float32).ravel())
    if col is not None: c = me.color_attributes.new('c', 'FLOAT_COLOR', 'CORNER'); c.data.foreach_set('color', np.array(col, np.float32).ravel())
    return o
def box(x0, x1, y0, y1, z0, z1, mat): return obj([(x, y, z) for x in (x0, x1) for y in (y0, y1) for z in (z0, z1)], [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (1, 5, 7, 3), (0, 2, 6, 4)], mat)
for name, sp in json.load(open(cards)):
    v = kit.build(sp, det); n = len(v); os_ = [obj(v[:, :3].tolist(), np.arange(n).reshape(-1, 3).tolist(), m, np.stack([v[:, 6], 1 - v[:, 7]], 1), np.concatenate([v[:, 9:12], np.ones((n, 1))], 1))]; L = max(sp['a'], sp.get('b', sp['a'])); S = sp.get('S') or 2 * L - 1
    os_ += [obj([(-60, -60, 0), (60, -60, 0), (60, 60, 0), (-60, 60, 0)], [(0, 1, 2, 3)], wat), box(S / 2, S / 2 + 40, -60, 60, -1, 1.095, quay), box(-S / 2 - 40, -S / 2, -60, 60, -1, 1.095, quay)]
    d = sp.get('dist') or L * 1.5 + 4; th = math.radians(sp.get('view', 28)); co.location = (d * math.sin(th) * .9, -d * math.cos(th), sp.get('eye', 2.4)); q = np.array((0, 0, 1.8)) - np.array(co.location); co.rotation_euler = (math.atan2(math.hypot(q[0], q[1]), -q[2]), 0, math.atan2(-q[0], q[1])); cam.lens = 30
    sc.render.filepath = '/tmp/l.png'; bpy.ops.render.render(write_still=True); im = Image.open('/tmp/l.png').convert('RGB').copy(); from PIL import ImageDraw; ImageDraw.Draw(im).text((6, 6), '%s  %d tris' % (name, n // 3), fill=(255, 255, 0)); ims.append(im); print(name, n // 3, flush=True)
    for o in os_: bpy.data.objects.remove(o)
r = (len(ims) + cols - 1) // cols; S = Image.new('RGB', (cols * 760, r * 430)); [S.paste(i, (k % cols * 760, k // cols * 430)) for k, i in enumerate(ims)]; S.save(out, quality=88)
