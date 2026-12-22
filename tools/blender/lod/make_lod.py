"""Build the far LOD of a landmark mesh that has none: assets/landmarks/<name>.mesh -> <name>_lod.mesh.
The vertices carry a material per triangle (layer code + tint), so each distinct material becomes a Blender material
slot (faces keep it through the decimation), the mesh is collapsed to RATIO of its triangles (planar areas first,
the silhouette kept), and written back with flat normals. Coplanar fights removed (zfight.py) like every landmark.
  python3 make_lod.py ASSETS_LANDMARKS_DIR name [name...] [--ratio 0.25]"""
import sys, os, struct, zlib, math
import numpy as np
import bpy, bmesh
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')); import zfight
args = [a for a in sys.argv[1:] if not a.startswith('--')]
RATIO = float(sys.argv[sys.argv.index('--ratio') + 1]) if '--ratio' in sys.argv else 0.25
D = args[0]; names = args[1:]

def read(path):
    raw = zlib.decompress(open(path, 'rb').read()); n = struct.unpack('>i', raw[:4])[0]
    return np.frombuffer(raw[4:4 + n * 48], '>f4').reshape(n, 12).astype(np.float32)

def write(path, a):
    a = zfight.fix_all(a)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    return len(a) // 3

for name in names:
    bpy.ops.wm.read_factory_settings(use_empty=True)
    a = read(os.path.join(D, name + '.mesh')); n = len(a) // 3
    keys = {}; fm = np.zeros(n, np.int32)
    for t in range(n):
        k = tuple(np.round(a[t * 3, 8:12], 4)); fm[t] = keys.setdefault(k, len(keys))
    # weld the vertices (positions only) so the collapse has a connected surface to work on
    pos = a[:, 0:3]; q = np.round(pos / 0.002).astype(np.int64)
    uniq, inv = np.unique(q, axis=0, return_inverse=True)
    verts = [tuple(pos[np.where(inv == i)[0][0]]) for i in range(len(uniq))] if len(uniq) < 2000 else None
    if verts is None:
        first = np.full(len(uniq), -1, np.int64)
        for i, u in enumerate(inv.ravel()):
            if first[u] < 0: first[u] = i
        verts = [tuple(pos[i]) for i in first]
    faces = []; fmat = []
    inv = inv.ravel()
    for t in range(n):
        f = (int(inv[t * 3]), int(inv[t * 3 + 1]), int(inv[t * 3 + 2]))
        if len(set(f)) == 3: faces.append(f); fmat.append(int(fm[t]))
    me = bpy.data.meshes.new(name); me.from_pydata(verts, [], faces)
    for i in range(len(keys)): me.materials.append(bpy.data.materials.new('m%d' % i))
    for p, m in zip(me.polygons, fmat): p.material_index = m
    ob = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(ob)
    bpy.context.view_layer.objects.active = ob
    mod = ob.modifiers.new('dec', 'DECIMATE'); mod.decimate_type = 'COLLAPSE'; mod.ratio = RATIO; mod.use_collapse_triangulate = True
    dg = bpy.context.evaluated_depsgraph_get(); me2 = bpy.data.meshes.new_from_object(ob.evaluated_get(dg), depsgraph=dg)
    me2.calc_loop_triangles()
    inv_keys = {v: k for k, v in keys.items()}
    out = np.zeros((len(me2.loop_triangles) * 3, 12), np.float32); k = 0
    for tri in me2.loop_triangles:
        attr = inv_keys[me2.polygons[tri.polygon_index].material_index]
        nr = tri.normal
        for vi in tri.vertices:
            out[k, 0:3] = me2.vertices[vi].co; out[k, 3:6] = nr; out[k, 8:12] = attr; k += 1
    m = write(os.path.join(D, name + '_lod.mesh'), out)
    print('LOD %s: %d -> %d triangles (%.0f%%)' % (name, n, m, 100.0 * m / max(1, n)), flush=True)
