"""The two pictures the far models of the station wear: the front straight on and the square from above, rendered in Blender
from the detailed model with bare colours (no light, no shadow: the game puts those in itself)."""
import os, numpy as np, bpy, cv2
import ferrovia_atlas as FA

def scene(v, tags, want, atlas, texdir):
    sc = bpy.context.scene; a = np.array(v, np.float32).reshape(-1, 3, 12); a = a[np.array([t in want for t in tags])]; n = len(a)
    me = bpy.data.meshes.new('s'); me.from_pydata(a[:, :, :3].reshape(-1, 3).tolist(), [], np.arange(n * 3).reshape(-1, 3).tolist()); ob = bpy.data.objects.new('s', me); sc.collection.objects.link(ob)
    uv = me.uv_layers.new(name='u'); t = a[:, :, 6:8].reshape(-1, 2).copy(); t[:, 1] = 1 - t[:, 1]; uv.data.foreach_set('uv', t.ravel()); keys = {}; idx = []
    S = [2.6] * 6 + [2.4] * 5 + [1.5] * 4 + [1.8] * 3 + [2.2] * 4 + [2.6] * 4 + [2] * 3 + [3] * 2 + [1.5] * 4
    def mat(k):
        m = bpy.data.materials.new(str(k)); m.use_nodes = True; nt = m.node_tree; nt.nodes.clear(); o = nt.nodes.new('ShaderNodeOutputMaterial'); e = nt.nodes.new('ShaderNodeEmission'); nt.links.new(e.outputs[0], o.inputs[0]); L = k[0]
        if L < 0: e.inputs[0].default_value = (*[min(1, max(0, c)) for c in k[1:]], 1); return m
        i = nt.nodes.new('ShaderNodeTexImage')
        if L > 199: i.image = atlas; u = nt.nodes.new('ShaderNodeUVMap'); u.uv_map = 'u'; nt.links.new(u.outputs[0], i.inputs[0]); nt.links.new(i.outputs[0], e.inputs[0]); return m
        i.image = bpy.data.images.load(texdir + 'c_%02d.png' % int(L), check_existing=True); i.image.alpha_mode = 'CHANNEL_PACKED'; i.projection = 'BOX'
        if L < 5.5: i.image.colorspace_settings.name = 'Non-Color'
        g = nt.nodes.new('ShaderNodeNewGeometry'); p = nt.nodes.new('ShaderNodeMapping'); p.inputs['Scale'].default_value = (1 / S[int(L)],) * 3; x = nt.nodes.new('ShaderNodeMix'); x.data_type = 'RGBA'; x.blend_type = 'MULTIPLY'; x.inputs[0].default_value = 1
        x.inputs[7].default_value = (*[c * (2 if L < 5.5 else 1) for c in k[1:]], 1); nt.links.new(g.outputs['Position'], p.inputs[0]); nt.links.new(p.outputs[0], i.inputs[0]); nt.links.new(i.outputs[0], x.inputs[6]); nt.links.new(x.outputs[2], e.inputs[0]); return m
    for q in a:
        k = tuple(np.round(q[0, 8:12], 3).tolist())
        if k not in keys: keys[k] = len(keys); me.materials.append(mat(k))
        idx.append(keys[k])
    me.polygons.foreach_set('material_index', idx); return ob

def run(m):
    P = FA.Paint(); im = P.all(); out = FA.save(im); tex = FA.TEX; pics = {}
    for name, want in (('front', 'b'), ('square', 'gb')):
        bpy.ops.wm.read_factory_settings(use_empty=True); sc = bpy.context.scene; at = bpy.data.images.load(os.path.abspath(out + '.jpg'))
        v, t = (m.v + m.d, m.tags + m.dtags) if name == 'front' else (m.v, m.tags); scene(v, t, want if name == 'front' else 'g', at, os.path.abspath(tex) + '/')
        cam = bpy.data.cameras.new('c'); co = bpy.data.objects.new('c', cam); sc.collection.objects.link(co); sc.camera = co; cam.type = 'ORTHO'; cam.clip_end = 300
        _, _, w, h = FA.REG[name]
        if name == 'front': co.location = ((FA.WX0 + FA.WX1) / 2, -60, (FA.G + FA.FZ1) / 2); co.rotation_euler = (np.pi / 2, 0, 0); cam.ortho_scale = FA.WX1 - FA.WX0; sc.render.pixel_aspect_y = 1.0
        else: co.location = ((FA.QX0 + FA.QX1) / 2, (FA.QY0 + FA.QY1) / 2, 40); cam.ortho_scale = FA.QX1 - FA.QX0
        sc.render.engine = 'CYCLES'; sc.cycles.samples = 24; sc.cycles.use_denoising = False; sc.cycles.max_bounces = 0; sc.view_settings.view_transform = 'Standard'; sc.render.resolution_x = w; sc.render.resolution_y = h
        sc.render.film_transparent = True; sc.render.image_settings.file_format = 'PNG'; sc.render.image_settings.color_mode = 'RGBA'; sc.render.filepath = '/tmp/%s.png' % name; bpy.ops.render.render(write_still=True)
        a = cv2.imread('/tmp/%s.png' % name, cv2.IMREAD_UNCHANGED); hole = (a[:, :, 3] < 250).astype(np.uint8); b = a[:, :, :3]
        # outside the shapes: the nearest colour, so that the small mip levels do not bleed black
        b = cv2.inpaint(cv2.resize(b, None, fx=.25, fy=.25, interpolation=cv2.INTER_AREA), cv2.dilate(cv2.resize(hole, None, fx=.25, fy=.25, interpolation=cv2.INTER_NEAREST), np.ones((3, 3), np.uint8)), 3, cv2.INPAINT_TELEA); b = cv2.resize(b, (w, h)); b = np.where(hole[:, :, None] > 0, b, a[:, :, :3]); pics[name] = b[:, :, ::-1]
    FA.save(im, pics['front'], pics['square']); print('baked')
