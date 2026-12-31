#!/usr/bin/env python3
"""The Lavori page's pictures: each job's boat as the game draws it (hull + its kit, in its own paint), rendered in Cycles
on a transparent ground. usage: python3 tools/blender/jobs/render_cards.py [name...]   (needs: pip install bpy)"""
import bpy, struct, sys, zlib, math, os
import numpy as np
from mathutils import Vector
R = os.path.abspath(os.path.join(os.path.dirname(__file__), '../../..')); A = R + '/app/src/main/assets/'
OUT = A + 'jobs/cards/'
def load(p):
    d = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', d[:4])[0]
    return np.frombuffer(d[4:], '>f4', n * 12).reshape(n, 12).astype('f4').copy()
SLOT = {(1, 0, 1): 0, (0, 1, 1): 1, (1, 1, 0): 2, (0, 0, 1): 3, (1, 0, 0): 4, (0, 1, 0): 5}      # render/Shaders: the key colours
def variant(i):
    for l in open(A + 'boats/catalog.txt'):
        if l.startswith('%d ' % i):
            h, p, k = l.split('|'); return h.split()[1].split('/')[-1], [list(map(float, q.split(','))) for q in p.split()], k.split()
def boat(i, slots):
    name, paint, parts = variant(i); P = A + 'boats/parts/'
    out = [load(P + 'hull_%s.mesh' % name)]
    for q in parts:
        n, at = q.split('@'); x, y, z, yaw, _ = map(float, at.split(','))
        if n.startswith(('cover_', 'line_')) or not os.path.exists(P + n + '.mesh'): continue
        d = load(P + n + '.mesh'); c, s = math.cos(yaw), math.sin(yaw)
        for o in (0, 3): d[:, o], d[:, o + 1] = d[:, o] * c - d[:, o + 1] * s, d[:, o] * s + d[:, o + 1] * c
        d[:, :3] += (x, y, z); out.append(d)
    a = np.concatenate(out); key = np.round(a[:, 9:12], 2)
    for k, v in slots.items():
        m = (np.abs(key - np.array(k)) < .01).all(1); a[m, 8] = paint[v][0]; a[m, 9:12] = paint[v][1:]
    return a
def build(a):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    n = len(a); me = bpy.data.meshes.new('b'); me.vertices.add(n); me.vertices.foreach_set('co', a[:, :3].ravel())
    me.loops.add(n); me.loops.foreach_set('vertex_index', np.arange(n)); t = n // 3
    me.polygons.add(t); me.polygons.foreach_set('loop_start', np.arange(0, n, 3)); me.update()
    me.normals_split_custom_set(a[:, 3:6].tolist())
    # the code's fraction is the finish (render/Shaders: -1 matt .. -2 mirror-bright)
    fr = np.where((a[:, 8] <= -1) & (a[:, 8] > -2), -a[:, 8] - 1, .35); rough = np.clip(.75 - .68 * fr, .06, .75)
    col = np.ones((n, 4), 'f4'); col[:, :3] = np.clip(a[:, 9:12], 0, 1) ** 1.0; col[:, 3] = rough
    ca = me.color_attributes.new('c', 'FLOAT_COLOR', 'CORNER'); ca.data.foreach_set('color', col.ravel())
    m = bpy.data.materials.new('m'); m.use_nodes = True; nt = m.node_tree; b = nt.nodes['Principled BSDF']
    v = nt.nodes.new('ShaderNodeVertexColor'); v.layer_name = 'c'; nt.links.new(v.outputs['Color'], b.inputs['Base Color']); nt.links.new(v.outputs['Alpha'], b.inputs['Roughness'])
    b.inputs['Coat Weight'].default_value = .25; b.inputs['Coat Roughness'].default_value = .08
    me.materials.append(m); o = bpy.data.objects.new('b', me); bpy.context.scene.collection.objects.link(o)
def shoot(a, out, az, el=16, lens=70, w=900, h=560):
    build(a); s = bpy.context.scene
    wd = bpy.data.worlds.new('w'); s.world = wd; wd.use_nodes = True; nt = wd.node_tree; bg = nt.nodes['Background']
    # a soft sky, bright above and warm at the horizon, so the varnish and the glass have something to reflect
    tc = nt.nodes.new('ShaderNodeTexCoord'); sep = nt.nodes.new('ShaderNodeSeparateXYZ'); rp = nt.nodes.new('ShaderNodeValToRGB')
    nt.links.new(tc.outputs['Generated'], sep.inputs[0]); nt.links.new(sep.outputs['Z'], rp.inputs[0]); nt.links.new(rp.outputs[0], bg.inputs[0])
    e = rp.color_ramp.elements; e[0].position = 0; e[0].color = (.16, .2, .24, 1); e[1].position = 1; e[1].color = (.42, .62, .95, 1); q = e.new(.03); q.color = (1, .86, .7, 1); q = e.new(.25); q.color = (.72, .84, 1, 1)
    bg.inputs[1].default_value = .85
    for rot, en, c, ang in (((.75, .1, .7), 3.6, (1, .93, .82), .03), ((1.0, 0, -2.4), 1.0, (.75, .85, 1), .3)):
        l = bpy.data.lights.new('s', 'SUN'); l.energy = en; l.color = c; l.angle = ang; lo = bpy.data.objects.new('s', l); lo.rotation_euler = rot; s.collection.objects.link(lo)
    lo, hi = a[:, :3].min(0), a[:, :3].max(0); mid = (lo + hi) / 2; mid[2] = lo[2] + (hi[2] - lo[2]) * .42
    cam = bpy.data.cameras.new('c'); cam.lens = lens; co = bpy.data.objects.new('c', cam); s.collection.objects.link(co); s.camera = co
    az, el = math.radians(az), math.radians(el); d = Vector((math.cos(az) * math.cos(el), math.sin(az) * math.cos(el), math.sin(el)))
    co.rotation_euler = d.to_track_quat('Z', 'Y').to_euler(); bpy.context.view_layer.update()
    # as close as fits the frame
    rt = np.array(co.matrix_world.to_3x3()); p = (a[:, :3] - mid) @ rt; tx = 18 / lens; ty = tx * h / w
    dist = max((np.abs(p[:, 0]) / tx + p[:, 2]).max(), (np.abs(p[:, 1]) / ty + p[:, 2]).max()) * 1.03
    co.location = Vector(mid) + d * float(dist)
    s.render.engine = 'CYCLES'; s.cycles.samples = 96; s.cycles.use_denoising = True; s.render.film_transparent = True
    s.render.resolution_x = w; s.render.resolution_y = h; s.render.image_settings.color_mode = 'RGBA'; s.render.filepath = '/tmp/card.png'; s.view_settings.view_transform = 'AgX'; s.view_settings.look = 'AgX - Medium High Contrast'
    bpy.ops.render.render(write_still=True)
    from PIL import Image
    Image.open('/tmp/card.png').save(out, quality=90, method=6)
if __name__ == '__main__':
    want = sys.argv[1:] or ['taxi', 'polizia', 'ambulanza', 'merci', 'traghetto', 'pesca']
    for job, vid, az in (('polizia', 401, -38), ('ambulanza', 398, -40), ('merci', 434, -42), ('traghetto', 0, -36)):
        if job in want: shoot(boat(vid, SLOT), OUT + job + '.webp', az)
    if 'taxi' in want:          # the player's own: honey topsides, dark cabin (render/GameRenderer.taxiLook)
        vid = next(int(l.split()[0]) for l in open(A + 'boats/catalog.txt') if len(l.split()) > 1 and l.split()[0].isdigit() and l.split()[1].split('/')[-1] == 'taxi')
        a = boat(vid, SLOT)
        for f, t in (((.56, .22, .07), (.72, .42, .16)), ((.60, .24, .08), (.40, .15, .05))):
            m = (np.abs(a[:, 9:12] - np.array(f)) < .007).all(1); a[m, 9:12] = t
        shoot(a, OUT + 'taxi.webp', -40)
    if 'pesca' in want:
        a = load(A + 'boat.mesh'); b = load(A + 'dealer/outboard.mesh') if False else None
        shoot(a, OUT + 'pesca.webp', -38)
