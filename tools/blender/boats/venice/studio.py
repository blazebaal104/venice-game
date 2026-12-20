"""Studio for the Venetian boats: NOT modelling. Every boat in this folder models itself from scratch in its own file
(its own hull, deck, fittings); this module only gives them the empty scene, materials that remember their game colour,
a way to turn vertex/face lists into Blender objects, the game-mesh export and the photo shoot.
Game mesh format: zlib, big-endian; int count, then per vertex pos3 nrm3 uv2 attr4 with attr = (-1-gloss, r, g, b)."""
import bpy, bmesh, math, os, struct, zlib
import numpy as np
from mathutils import Vector

MATS = {}


def lin(c): return tuple(x ** 2.2 for x in c)


def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    MATS.clear()


def mat(name, srgb, rough=0.4, metal=0.0, coat=0.0, alpha=1.0, emit=0.0, gloss=None, glass=False, grain=None):
    """a Principled material; grain=(dark, light, scale) gives wood figure in the photos (the game gets srgb)"""
    m = bpy.data.materials.new(name); m.use_nodes = True
    nt = m.node_tree; p = nt.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin(srgb), 1)
    p.inputs['Roughness'].default_value = rough
    p.inputs['Metallic'].default_value = metal
    p.inputs['Coat Weight'].default_value = coat
    p.inputs['Coat Roughness'].default_value = 0.03
    if alpha < 1.0:
        p.inputs['Alpha'].default_value = alpha
        p.inputs['Transmission Weight'].default_value = 0.6
    if emit:
        p.inputs['Emission Color'].default_value = (*lin(srgb), 1); p.inputs['Emission Strength'].default_value = emit
    if grain:
        dark, light, sc = grain
        tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = sc
        nz = nt.nodes.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 2.0; nz.inputs['Detail'].default_value = 9.0
        nz.inputs['Distortion'].default_value = 1.6
        ramp = nt.nodes.new('ShaderNodeValToRGB')
        ramp.color_ramp.elements[0].position = 0.35; ramp.color_ramp.elements[0].color = (*lin(dark), 1)
        ramp.color_ramp.elements[1].position = 0.66; ramp.color_ramp.elements[1].color = (*lin(light), 1)
        nt.links.new(tc.outputs['Object'], mp.inputs['Vector']); nt.links.new(mp.outputs['Vector'], nz.inputs['Vector'])
        nt.links.new(nz.outputs['Fac'], ramp.inputs['Fac']); nt.links.new(ramp.outputs['Color'], p.inputs['Base Color'])
    g = gloss if gloss is not None else max(1 - rough, coat * 0.85)
    MATS[name] = dict(mat=m, srgb=srgb, gloss=min(0.95, g), glass=glass)
    return m


def obj(name, verts, faces, mats, coll, smooth=True, sharp=40.0, subdiv=0, bevel=0.0, solidify=0.0, weld=True):
    """verts, faces (index tuples), mats (one material name per face, or one name for all)"""
    me = bpy.data.meshes.new(name)
    me.from_pydata([tuple(map(float, v)) for v in verts], [], [tuple(f) for f in faces])
    fm = mats if isinstance(mats, (list, tuple)) else [mats] * len(faces)
    names = sorted(set(fm))
    for n in names: me.materials.append(MATS[n]['mat'])
    ix = {n: i for i, n in enumerate(names)}
    for poly, n in zip(me.polygons, fm): poly.material_index = ix[n]
    if weld:
        bm = bmesh.new(); bm.from_mesh(me)
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
        bmesh.ops.dissolve_degenerate(bm, dist=1e-5, edges=bm.edges[:])
        bad = [f for f in bm.faces if f.calc_area() < 1e-12]
        if bad: bmesh.ops.delete(bm, geom=bad, context='FACES')
        bm.to_mesh(me); bm.free()
        me.validate()
    if smooth:
        me.shade_smooth(); me.set_sharp_from_angle(angle=math.radians(sharp))
    else:
        me.shade_flat()
    ob = bpy.data.objects.new(name, me); coll.objects.link(ob)
    if solidify:
        s = ob.modifiers.new('solid', 'SOLIDIFY'); s.thickness = solidify; s.offset = 0.0
    if subdiv:
        s = ob.modifiers.new('sub', 'SUBSURF'); s.levels = subdiv; s.render_levels = subdiv
    if bevel:
        b = ob.modifiers.new('bevel', 'BEVEL'); b.width = bevel; b.segments = 3; b.limit_method = 'ANGLE'
        b.angle_limit = math.radians(45)
    return ob


def collection(name):
    c = bpy.data.collections.new(name); bpy.context.scene.collection.children.link(c); return c


def decimate(coll, target_tris):
    """for the game's lighter copies: collapse-decimate the heavy objects so the whole collection lands near
    target_tris triangles (small parts, under 400 triangles, stay as modelled so rails and fittings keep their shape)"""
    bpy.context.view_layer.update()
    dg = bpy.context.evaluated_depsgraph_get()
    counts = {}
    for ob in coll.all_objects:
        if ob.type != 'MESH' or ob.hide_render: continue
        me = ob.evaluated_get(dg).to_mesh(); me.calc_loop_triangles(); counts[ob.name] = len(me.loop_triangles); ob.evaluated_get(dg).to_mesh_clear()
    total = sum(counts.values()); small = sum(c for c in counts.values() if c < 400)
    if total <= target_tris: return total
    ratio = max(0.04, (target_tris - small) / max(1, total - small))
    for ob in coll.all_objects:
        if counts.get(ob.name, 0) >= 400:
            m = ob.modifiers.new('lod', 'DECIMATE'); m.ratio = ratio; m.use_collapse_triangulate = True
    return total


def export(coll, path):
    """writes path.mesh (opaque) and path_glass.mesh (see-through) from the evaluated objects of coll"""
    if os.environ.get('DECIMATE_TRIS'): decimate(coll, int(os.environ['DECIMATE_TRIS']))
    bpy.context.view_layer.update()
    dg = bpy.context.evaluated_depsgraph_get()
    bufs = {False: bytearray(), True: bytearray()}; counts = {False: 0, True: 0}
    for ob in list(coll.all_objects):
        if ob.type not in ('MESH', 'FONT', 'CURVE') or ob.hide_render: continue
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg))
        me.transform(ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles()
        nt_ = len(me.loop_triangles)
        if nt_ == 0: bpy.data.meshes.remove(me); continue
        tl = np.empty(nt_ * 3, np.int32); me.loop_triangles.foreach_get('loops', tl)
        tm = np.empty(nt_, np.int32); me.loop_triangles.foreach_get('material_index', tm)
        lv = np.empty(len(me.loops), np.int32); me.loops.foreach_get('vertex_index', lv)
        co = np.empty(len(me.vertices) * 3, np.float32); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3)
        cn = np.empty(len(me.loops) * 3, np.float32); me.corner_normals.foreach_get('vector', cn); cn = cn.reshape(-1, 3)
        props = [MATS.get(m.name.split('.')[0]) if m else None for m in me.materials] or [None]
        props = [p or dict(srgb=(0.7, 0.7, 0.7), gloss=0.2, glass=False) for p in props]
        tm = np.minimum(tm, len(props) - 1)
        attr = np.array([(-1.0 - p['gloss'], *p['srgb']) for p in props], np.float32)
        isg = np.array([p['glass'] for p in props])
        loops = tl.reshape(-1, 3)
        for g in (False, True):
            sel = isg[tm] == g
            if not sel.any(): continue
            L = loops[sel].reshape(-1)
            arr = np.zeros((len(L), 12), np.float32)
            arr[:, 0:3] = co[lv[L]]; arr[:, 3:6] = cn[L]
            arr[:, 8:12] = np.repeat(attr[tm[sel]], 3, axis=0)
            bufs[g] += arr.astype('>f4').tobytes(); counts[g] += len(L)
        bpy.data.meshes.remove(me)
    for g, p in ((False, path + '.mesh'), (True, path + '_glass.mesh')):
        if counts[g] == 0:
            if os.path.exists(p): os.remove(p)
            continue
        open(p, 'wb').write(zlib.compress(struct.pack('>i', counts[g]) + bytes(bufs[g]), 9))
        print('EXPORT', os.path.basename(p), counts[g], 'verts', flush=True)
    return counts[False]


def photos(out, name, L, samples=None, views=None, res=(1100, 700)):
    """Venice-ish daylight on lagoon water; views: list of (tag, camera, target, lens), default four around the boat"""
    sc = bpy.context.scene
    w = bpy.data.worlds.new('sky'); sc.world = w; w.use_nodes = True
    wn = w.node_tree.nodes; bg = wn['Background']
    tc = wn.new('ShaderNodeTexCoord'); sep = wn.new('ShaderNodeSeparateXYZ'); ramp = wn.new('ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].position = 0.0; ramp.color_ramp.elements[0].color = (0.80, 0.84, 0.88, 1)
    ramp.color_ramp.elements[1].position = 0.55; ramp.color_ramp.elements[1].color = (0.20, 0.42, 0.80, 1)
    w.node_tree.links.new(tc.outputs['Generated'], sep.inputs['Vector']); w.node_tree.links.new(sep.outputs['Z'], ramp.inputs['Fac'])
    w.node_tree.links.new(ramp.outputs['Color'], bg.inputs['Color']); bg.inputs['Strength'].default_value = 0.9
    SUN = Vector((0.45, 0.55, 0.62)).normalized()
    sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN')); sc.collection.objects.link(sun)
    sun.data.energy = 4.2; sun.data.angle = math.radians(1.5); sun.rotation_euler = SUN.to_track_quat('Z', 'Y').to_euler()
    wm = bpy.data.materials.new('lagoon'); wm.use_nodes = True; p = wm.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin((0.08, 0.28, 0.26)), 1); p.inputs['Roughness'].default_value = 0.06
    nt = wm.node_tree; tcw = nt.nodes.new('ShaderNodeTexCoord'); nz = nt.nodes.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 1.8
    bp = nt.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value = 0.5; bp.inputs['Distance'].default_value = 0.1
    nt.links.new(tcw.outputs['Object'], nz.inputs['Vector']); nt.links.new(nz.outputs['Fac'], bp.inputs['Height']); nt.links.new(bp.outputs['Normal'], p.inputs['Normal'])
    me = bpy.data.meshes.new('lagoon'); me.from_pydata([(-90, -90, 0), (90, -90, 0), (90, 90, 0), (-90, 90, 0)], [], [(0, 1, 2, 3)])
    me.materials.append(wm); wo = bpy.data.objects.new('lagoon', me); sc.collection.objects.link(wo)
    cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); sc.collection.objects.link(cam); sc.camera = cam
    r = sc.render; r.engine = 'CYCLES'; sc.cycles.device = 'CPU'
    sc.cycles.samples = samples or int(os.environ.get('SAMPLES', '40')); sc.cycles.use_denoising = True; sc.cycles.max_bounces = 5
    r.resolution_x, r.resolution_y = res; r.image_settings.file_format = 'JPEG'; r.image_settings.quality = 88
    views = views or [('a', (L * 0.95, L * 0.80, L * 0.36), (L * 0.05, 0, 0.45), 42),
                      ('b', (-L * 0.95, L * 0.70, L * 0.45), (-L * 0.05, 0, 0.4), 42),
                      ('c', (-L * 0.10, -L * 0.35, L * 0.95), (L * 0.02, 0, 0.3), 36),
                      ('d', (0.0, -L * 1.45, 0.75), (0.0, 0, 0.55), 45)]
    only = os.environ.get('VIEWS')
    files = []
    for tag, loc, tgt, lens in views:
        if only and tag not in only: continue
        cam.location = loc; cam.data.lens = lens
        cam.rotation_euler = (Vector(tgt) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
        f = os.path.join(out, f'{name}_{tag}.jpg'); r.filepath = f
        bpy.ops.render.render(write_still=True); files.append(f)
        print('PHOTO', f, flush=True)
    return files
