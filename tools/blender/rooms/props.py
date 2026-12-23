"""Real models (Poly Haven, CC0; what is not: docs/MODEL_CREDITS.md) made small enough for a phone: python3 props.py SRC_DIR OUT_DIR [names].
SRC_DIR/NAME/NAME.gltf (1k). For each: OUT/NAME.mesh and NAME_far.mesh (12 floats a corner as lib.py's: x y z, normal, u v, 80, then how open to the light it is), NAME.jpg its colours
and NAME_a.jpg (half as big): 0 a hole, 128..255 how it shines. The foot of the thing stands at 0 0 0, metres."""
import bpy, sys, os, math, struct, zlib, cv2, numpy as np
from mathutils import Vector, Matrix
K = 1 << 10
# name: (source, which objects (starts, None all), triangles near, far, picture, turn about z, metres high or None, turn x)
JOBS = {
 'scatolone': ('cardboard_box_01', None, 900, 200, 512, 0, None, 0), 'pianta_grande': ('potted_plant_01', ('potted_plant_01_leaves', 'potted_plant_01_pot', 'potted_plant_01_stem', 'potted_plant_01_pebbles'), 6500, 1400, 1024, 0, None, 0),
 'pianta_media': ('potted_plant_02', None, 5200, 1200, 1024, 0, None, 0), 'pianta_piccola': ('potted_plant_04', None, 1900, 420, 512, 0, None, 0), 'veliero': ('dutch_ship_medium', None, 9000, 1500, 1024, 0, .62, 0),
 'vaso_blu': ('antique_ceramic_vase_01', None, 1100, 260, 512, 0, None, 0), 'vaso_bianco': ('ceramic_vase_02', None, 800, 200, 256, 0, None, 0), 'vaso_ottone': ('brass_vase_03', None, 900, 220, 256, 0, None, 0), 'brocca': ('ceramic_vase_04', None, 800, 200, 256, 0, None, 0),
 'pistola': ('service_pistol', 'P', 2400, 500, 512, 0, None, 90), 'bottiglie': ('wine_bottles_01', None, 2600, 640, 1024, 0, None, 0), 'radio_vecchia': ('boombox', None, 2600, 500, 512, 0, None, 0), 'registratore': ('cassette_player', None, 1400, 300, 512, 0, None, 0),
 'cassetta': ('metal_toolbox', None, 2600, 500, 512, 0, None, 0), 'piede_porco': ('crowbar_01', None, 500, 140, 256, 0, None, 0), 'cesoie': ('bolt_cutters_01', None, 1300, 260, 512, 0, None, 0), 'taccuino': ('binder_notebook', ('binder_notebook_closed',), 1100, 240, 512, 0, None, 0),
 'cartellina': ('clipboard', None, 900, 220, 256, 0, None, 0), 'telecamera': ('security_camera_01', None, 1500, 340, 512, 0, None, 0), 'giubbotto': ('life_jacket', None, 1900, 420, 512, 0, None, 0), 'salvagente': ('lifebuoy', None, 1900, 420, 512, 0, None, 0),
 'binocolo': ('binoculars', None, 2000, 420, 256, 0, None, 0), 'orologio_mensola': ('mantel_clock_01', None, 1900, 420, 512, 0, None, 0), 'busto': ('marble_bust_01', None, 2600, 500, 512, 0, None, 0), 'valigia': ('vintage_suitcase', ('vintage_suitcase_01',), 1500, 320, 512, 0, None, 0),
 'tanica': ('metal_jerrycan_green', None, 1800, 380, 512, 0, None, 0), 'bombolette': ('spray_paint_bottles', None, 900, 240, 512, 0, None, 0), 'cornice_oro': ('fancy_picture_frame_02', ('fancy_picture_frame_02',), 3800, 800, 512, 0, None, 0), 'cornice_liscia': ('fancy_picture_frame_01', ('fancy_picture_frame_01',), 900, 300, 256, 0, None, 0),
 'cestino': ('wicker_basket_01', None, 3000, 600, 512, 0, None, 0), 'ricetrasmittente': ('vintage_radio_transceiver', None, 4200, 800, 1024, 0, None, 0), 'orologio_tasca': ('pocket_watch', None, 1200, 260, 256, 0, None, 90), 'bussola': ('seadogs_compass', None, 1500, 320, 512, 0, None, 0),
 'lampada_tavolo': ('desk_lamp_arm_01', None, 2600, 520, 256, 0, None, 0), 'specchio_antico': ('ornate_mirror_01', None, 1800, 400, 512, 0, None, 0), 'tazze': ('tea_set_01', None, 3200, 700, 512, 0, None, 0), 'penne': ('stationery_supplies', None, 1300, 300, 256, 0, None, 0),
}
def pick(name, objs, which):
    objs = [o for o in objs if 'glass' not in o.name]
    if which is None: return objs
    if which == 'B': return [o for o in objs if 'dirt' in o.name]
    if which == 'P': return [o for o in objs if 'magazine' not in o.name and 'bullet' not in o.name and 'dirty' not in o.name]
    return [o for o in objs if any(o.name == w or o.name.startswith(w + '_') for w in which)] or objs
def pics(m, n):
    """a material's colour, hole and shine as arrays (n x n), its uv's wrap forgotten"""
    nt = m.node_tree; bs = next((q for q in nt.nodes if q.type == 'BSDF_PRINCIPLED'), None)
    def img(sock, chan=None):
        if not sock.is_linked: return None
        l = sock.links[0]; q = l.from_node; hop = 0; c = None
        while q.type != 'TEX_IMAGE' and hop < 6:
            if q.type in ('SEPARATE_COLOR', 'SEPRGB'): c = {'Red': 0, 'Green': 1, 'Blue': 2}.get(l.from_socket.name, 0)
            i = next((s for s in q.inputs if s.is_linked), None)
            if i is None: return None
            l = i.links[0]; q = l.from_node; hop += 1
        if q.type != 'TEX_IMAGE' or q.image is None: return None
        im = q.image; w, h = im.size; a = np.empty(w * h * 4, np.float32); im.pixels.foreach_get(a); a = a.reshape(h, w, 4)[::-1]
        if l.from_socket.name == 'Alpha': return a[..., 3]
        return a[..., c] if c is not None else a[..., :3]
    col = img(bs.inputs['Base Color']); al = img(bs.inputs['Alpha']); ro = img(bs.inputs['Roughness']); fc = np.array(bs.inputs['Base Color'].default_value[:3]) ** (1 / 2.2)
    col = np.ones((n, n, 3), np.float32) * fc if col is None else col; ro = np.ones((n, n), np.float32) * bs.inputs['Roughness'].default_value if ro is None else (ro if ro.ndim == 2 else ro[..., 1]); al = np.ones((n, n), np.float32) if al is None else (al if al.ndim == 2 else al[..., 0])
    f = lambda a: cv2.resize(np.ascontiguousarray(a, np.float32), (n, n), interpolation=cv2.INTER_AREA); return f(col), f(al), f(ro), bs.inputs['Transmission Weight'].default_value
# ---- made here: cloth that really fell, a net
def matt(name, img, rough=.9):
    """a material with a picture (h w 4, 0..1, rows from the top)"""
    h, w, _ = img.shape; im = bpy.data.images.new(name, w, h, alpha=True, float_buffer=True); im.pixels.foreach_set(np.ascontiguousarray(img[::-1], np.float32).ravel()); m = bpy.data.materials.new(name); m.use_nodes = True; nt = m.node_tree; t = nt.nodes.new('ShaderNodeTexImage'); t.image = im; b = nt.nodes['Principled BSDF']; nt.links.new(t.outputs['Color'], b.inputs['Base Color']); nt.links.new(t.outputs['Alpha'], b.inputs['Alpha']); b.inputs['Roughness'].default_value = rough; return m
def weave(cols, n=256):
    r = np.random.default_rng(3); a = np.ones((n, n, 4), np.float32); y, x = np.mgrid[0:n, 0:n]; k = np.minimum(len(cols) - 1, x * len(cols) // n); a[..., :3] = np.array(cols, np.float32)[k]; t = .94 + .05 * np.sin(x * math.pi) * 1 + .035 * r.standard_normal((n, n)) + .03 * ((x + y) % 2); a[..., :3] *= t[..., None]; e = np.minimum.reduce([x, y, n - 1 - x, n - 1 - y]) < 4; a[e, :3] *= .86; return np.clip(a, 0, 1)
def grid(name, w, h, nx, ny, mat, co):
    vs = [co(i / nx, j / ny) for j in range(ny + 1) for i in range(nx + 1)]; fs = [(j * (nx + 1) + i, j * (nx + 1) + i + 1, (j + 1) * (nx + 1) + i + 1, (j + 1) * (nx + 1) + i) for j in range(ny) for i in range(nx)]; me = bpy.data.meshes.new(name); me.from_pydata(vs, [], fs); u = me.uv_layers.new(name='UVMap')
    for p in me.polygons:
        for l in p.loop_indices: v = me.loops[l].vertex_index; u.data[l].uv = (v % (nx + 1) / nx, 1 - v // (nx + 1) / ny)
        p.use_smooth = True
    me.materials.append(mat); o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o); return o
def lathe_o(name, prof, mat, n=18):
    vs = [(r * math.cos(2 * math.pi * k / n), r * math.sin(2 * math.pi * k / n), z) for r, z in prof for k in range(n)]; fs = [(i * n + k, i * n + (k + 1) % n, (i + 1) * n + (k + 1) % n, (i + 1) * n + k) for i in range(len(prof) - 1) for k in range(n)]; me = bpy.data.meshes.new(name); me.from_pydata(vs, [], fs); u = me.uv_layers.new(name='UVMap'); [p.__setattr__('use_smooth', True) for p in me.polygons]
    for q in u.data: q.uv = (.5, .5)
    me.materials.append(mat); o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o); return o
def flat(name, c, rough): return matt(name, np.tile(np.array((*c, 1), np.float32), (16, 16, 1)), rough)
def flag(cols, seed):
    """on its pole by the sleeve; the cloth falls, and is kept as it lies"""
    W, H = 1.35, .95; o = grid('telo', W, H, 54, 38, matt('stoffa', weave(cols), .85), lambda u, v: (.02 + u * W * .97, .02 * math.sin(u * 9 + seed) * u, 2.02 - v * H + .10 * u)); g = o.vertex_groups.new(name='pin')
    g.add([j * 55 for j in range(39)], 1., 'REPLACE'); c = o.modifiers.new('c', 'CLOTH'); st = c.settings; st.quality = 8; st.mass = .25; st.tension_stiffness = st.compression_stiffness = 25; st.bending_stiffness = .35; st.air_damping = 2.; st.vertex_group_mass = 'pin'; c.collision_settings.use_self_collision = True; c.collision_settings.self_distance_min = .008
    pole = lathe_o('asta', [(.0001, 0), (.15, 0), (.15, .02), (.05, .05), (.022, .09), (.016, .12), (.016, 2.12), (.03, 2.13), (.036, 2.17), (.02, 2.21), (.006, 2.27), (.0001, 2.28)], flat('ottone', (.62, .45, .20), .35)); pole.modifiers.new('k', 'COLLISION')
    w = bpy.context.scene; w.frame_start = 1; w.frame_end = 90; c.point_cache.frame_end = 90
    for f in range(1, 91): w.frame_set(f)
    bpy.context.view_layer.objects.active = o; o.select_set(True); bpy.ops.object.modifier_apply(modifier='c'); return [o, pole]
def nets():
    n = 256; a = np.zeros((n, n, 4), np.float32); y, x = np.mgrid[0:n, 0:n]; q = 21; d = np.minimum(np.abs((x + y) % q - q / 2), np.abs((x - y) % q - q / 2)); a[..., :3] = (.12, .34, .24); a[..., 3] = d < 1.7; k = (np.hypot((x + y) % q - q / 2, (x - y) % q - q / 2) < 3.4); a[k, 3] = 1; a[k, :3] = (.08, .26, .18); r = np.random.default_rng(5); a[..., :3] *= (.85 + .3 * r.random((n, n)))[..., None]; m = matt('rete', a, .8); out = []
    for L in range(4):
        def co(u, v, L=L):
            t = u * 2 * math.pi; r = (.06 + .24 * v) * (1 + .13 * math.sin(5 * t + L * 2) * v); z = (.20 - L * .035) * (1 - v ** 1.8) + .012 + .02 * math.sin(7 * t + L) * v; return (r * math.cos(t + L), r * math.sin(t + L), max(.004, z))
        out.append(grid('rete', 1, 1, 34, 8, m, co))
    cork = flat('sughero', (.72, .30, .16), .7)
    for k in range(9):
        o = lathe_o('galleggiante', [(.0001, -.028), (.02, -.024), (.026, 0), (.02, .024), (.0001, .028)], cork, 10); t = k * .7; o.location = ((.18 + .02 * (k % 3)) * math.cos(t), (.18 + .02 * (k % 3)) * math.sin(t), .045 + .03 * (k % 2)); o.rotation_euler = (1.3, k, k * 1.3); out.append(o)
    return out
OWN = {'bandiera_it': lambda: flag(((.03, .40, .20), (.90, .90, .88), (.72, .06, .09)), 1.), 'bandiera_rossa': lambda: flag(((.50, .05, .07),) * 5 + ((.74, .55, .16),), 2.6), 'reti': nets}
JOBS.update({'albero': ('pachira_aquatica_01', ('pachira_aquatica_01_bark_d', 'pachira_aquatica_01_leaves_d'), 6500, 1500, 1024, 0, 1.9, 0), 'felce': ('fern_02', ('fern_02_b',), 1000, 340, 512, 0, None, 0), 'calatea': ('calathea_orbifolia_01', ('calathea_orbifolia_01_b',), 1300, 400, 512, 0, None, 0), 'anturio': ('anthurium_botany_01', ('anthurium_botany_01_c',), 1300, 400, 512, 0, None, 0)})
JOBS.update({'giacca': ('glb:26e7c5710ca5471d9f5f977dd1499ea0', None, 2600, 560, 512, 180, None, 0), 'giacca_scura': ('glb:5645433aa729429f9b60aa33bb921bdd', None, 2900, 600, 512, 180, None, 0), 'macchina_scrivere': ('glb:1d6009449fe84fd79454c4081eb743bf', None, 3600, 700, 512, 180, .155, 0), 'stivali': ('rubber_boots', 'B', 1500, 360, 512, 0, None, 0)})
def hang(use):
    """a jacket modelled with its arms out, hung up: the sleeves come down, the body goes flat"""
    P = [o.matrix_world @ v.co for o in use for v in o.data.vertices]; zt = max(p.z for p in P); w = max(abs(p.x) for p in P); zs = zt - .20 * w; sx = .27 * w; body = [p for p in P if abs(p.x) < sx * .8]; ym = sum(p.y for p in body) / len(body)
    for o in use:
        inv = o.matrix_world.inverted()
        for v in o.data.vertices:
            p = o.matrix_world @ v.co; s = 1 if p.x > 0 else -1; d = abs(p.x) - sx
            if d > -.06 * w:
                k = min(1., max(0., (d + .06 * w) / (.22 * w))); a = math.radians(38) * k * k * (3 - 2 * k); x = abs(p.x) - sx; z = p.z - zs; p.x = s * (sx + x * math.cos(a) + z * math.sin(a)); p.z = zs - x * math.sin(a) + z * math.cos(a)
            p.y = ym + (p.y - ym) * .62; p.x *= .94; v.co = inv @ p
ART = {'quadro_guardi': 'guardi_canal', 'quadro_marieschi': 'marieschi_salute', 'quadro_monet': 'monet_dario'}
for q in ART: JOBS[q] = ('fancy_picture_frame_01', None, 860, 300, 1024, 0, None, 0)
JOBS.update({'bandiera_it': ('own', None, 3000, 700, 512, 90, None, 0), 'bandiera_rossa': ('own', None, 3000, 700, 512, 90, None, 0), 'reti': ('own', None, 3200, 900, 512, 0, None, 0),
 'motore': ('glb:901881ad93764b5ca082b7ff5ff532d0', None, 4200, 800, 1024, 0, .99, 0), 'lavabo': ('glb:b02727808f1f46468e071edfd291060e', None, 1900, 420, 512, 180, .96, 0), 'lavabo_pietra': ('glb:06292c9fb8cc46058a7e0a9d3e69d012', None, 2600, 520, 1024, 0, .50, 0),
 'asciugamano': ('glb:2b3543bb1b924a36ac8b12d871477989', None, 1900, 420, 512, 0, .62, 0), 'asciugamano_blu': ('glb:e9992561269c4600b4ac09cd2f3e1ac6', None, 1500, 360, 512, 90, .50, 0), 'chiavi': ('glb:92167e12a3f04ca691a5126f25976017', None, 1500, 320, 256, 0, .027, 90)})
def one(name, src, out):
    s, which, near, far, size, rz, high, rx = JOBS[name]; bpy.ops.wm.read_factory_settings(use_empty=True)
    if s == 'own': OWN[name]()
    else: bpy.ops.import_scene.gltf(filepath=f'{src}/../glb/{s[4:]}.glb' if s.startswith('glb:') else f'{src}/{s}/{s}.gltf', merge_vertices=True)
    obs = [o for o in bpy.data.objects if o.type == 'MESH' and o.data.materials and len(o.data.polygons)]; use = pick(name, obs, which); name.startswith('giacca') and hang(use)
    for o in bpy.data.objects: o.select_set(o in use)
    bpy.context.view_layer.objects.active = use[0]
    bpy.ops.object.parent_clear(type='CLEAR_KEEP_TRANSFORM'); bpy.ops.object.make_single_user(object=True, obdata=True); bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    # each thing's own share of the triangles: leaves and stones are many small ones, let them thin out more
    tot = sum(len(o.data.loop_triangles) or (o.data.calc_loop_triangles() or len(o.data.loop_triangles)) for o in use); w = [math.sqrt(len(o.data.loop_triangles) / tot) * (2.2 if 'leaves' in o.name or 'plant_04_plant' in o.name else .35 if 'pebbles' in o.name or 'dirt' in o.name else 1) for o in use]; sw = sum(w)
    def slim(goal):
        res = []
        for o, q in zip(use, w):
            c = o.copy(); c.data = o.data.copy(); bpy.context.scene.collection.objects.link(c); n = len(o.data.loop_triangles); g = max(24, goal * q / sw)
            bpy.context.view_layer.objects.active = c
            if 'leaves' in o.name and n > g * 3:
                # whole leaves go, the ones that stay grow: a leaf cut down to nothing is a triangle
                import bmesh, random; bm = bmesh.new(); bm.from_mesh(c.data); bm.verts.ensure_lookup_table(); seen = set(); isl = []
                for v in bm.verts:
                    if v.index in seen: continue
                    st = [v]; seen.add(v.index); L = []
                    while st:
                        a = st.pop(); L.append(a)
                        for e in a.link_edges:
                            b = e.other_vert(a)
                            if b.index not in seen: seen.add(b.index); st.append(b)
                    isl.append(L)
                per = n / max(1, len(isl)); keep = min(1., max(.34, g / (len(isl) * 14.))); R = random.Random(3); gone = []; 
                for L in isl:
                    if R.random() > keep: gone += L
                    else: m = sum((a.co for a in L), Vector()) / len(L); k = min(1.5, (1 / keep) ** .42); [setattr(a, 'co', m + (a.co - m) * k) for a in L]
                bmesh.ops.delete(bm, geom=gone, context='VERTS'); bm.to_mesh(c.data); bm.free(); c.data.calc_loop_triangles(); n = len(c.data.loop_triangles)
            if n > g: d = c.modifiers.new('d', 'DECIMATE'); d.ratio = g / n; d.use_collapse_triangulate = True; bpy.ops.object.modifier_apply(modifier='d')
            bpy.ops.object.select_all(action='DESELECT'); c.select_set(True); bpy.ops.mesh.customdata_custom_splitnormals_clear(); bpy.ops.object.shade_smooth_by_angle(angle=math.radians(48), keep_sharp_edges=False); res.append(c)
        return res
    mats = []; [mats.append(m) for o in use for m in o.data.materials if m not in mats]; g = math.ceil(math.sqrt(len(mats))); cell = size // g; pad = 4; col = np.zeros((size, size, 3), np.float32); a = np.ones((size, size), np.float32); gl = np.zeros((size, size), np.float32)
    for i, m in enumerate(mats):
        c, al, ro, tr = pics(m, cell - 2 * pad); tr > .3 and name == 'bottiglie' and (c.__imul__(np.array((.20, .26, .14), np.float32)), al.__iadd__(1)); y, x = i // g * cell, i % g * cell; P = lambda v: cv2.copyMakeBorder(v, pad, pad, pad, pad, cv2.BORDER_REPLICATE); holes = al < .5
        if holes.mean() > .01: # the colour of the leaf goes on past its edge: no pale rim
            e = holes.astype(np.uint8); _, lab = cv2.distanceTransformWithLabels(e, cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL); ys, xs = np.where(e == 0); at_ = np.zeros(lab.max() + 1, np.int64); at_[lab[ys, xs]] = ys * c.shape[1] + xs; c = c.reshape(-1, 3)[at_[lab]]
        if name in ART and 'canvas' in m.name: # another picture in the same frame
            v = cv2.imread(f'{src}/../art/{ART[name]}.jpg')[..., ::-1].astype(np.float32) / 255; h_, w_ = v.shape[:2]; k_ = min(w_, int(h_ * 1.36)); v = v[:, (w_ - k_) // 2:(w_ + k_) // 2]; c = cv2.resize(v, (c.shape[1], c.shape[0]), interpolation=cv2.INTER_AREA); ro = ro * 0 + .55
        col[y:y + cell, x:x + cell] = P(c); a[y:y + cell, x:x + cell] = P(al); gl[y:y + cell, x:x + cell] = P(np.clip(1 - ro, 0, 1))
    lo = Vector((1e9,) * 3); hi = -lo; T = Matrix.Rotation(math.radians(rz), 4, 'Z') @ Matrix.Rotation(math.radians(rx), 4, 'X')
    for o in use:
        for v in o.data.vertices: p = T @ v.co; lo = Vector(map(min, lo, p)); hi = Vector(map(max, hi, p))
    k = 1 if high is None else high / (hi.z - lo.z); T = Matrix.Scale(k, 4) @ Matrix.Translation((-(lo.x + hi.x) / 2, -(lo.y + hi.y) / 2, -lo.z)) @ T; sz = (hi - lo) * k
    for tag, goal in (('', near), ('_far', far)):
        cs = slim(goal); rows = []; dg = bpy.context.evaluated_depsgraph_get()
        # how open to the light each corner is: rays up and out against the whole thing
        from mathutils.bvhtree import BVHTree; V = []; F = []
        for c in cs: b = len(V); V += [T @ v.co for v in c.data.vertices]; c.data.calc_loop_triangles(); F += [tuple(b + i for i in t.vertices) for t in c.data.loop_triangles]
        bv = BVHTree.FromPolygons(V, F); dirs = [Vector((math.cos(q * 2.4) * math.sqrt(1 - z * z), math.sin(q * 2.4) * math.sqrt(1 - z * z), z)) for q, z in enumerate([1 - (i + .5) / 9 * 1.25 for i in range(18)] if False else [1 - (i + .5) / 18 * 1.7 for i in range(18)])]; far_ = max(sz) * .6; memo = {}
        def open_(p, n):
            key = tuple(round(q, 3) for q in (*p, *n)); r = memo.get(key)
            if r is None:
                o = p + n * max(sz) * .004; t = h = 0
                for d in dirs:
                    f = d.dot(n)
                    if f > .05: t += f; h += 0 if bv.ray_cast(o, d, far_)[0] else f
                r = memo[key] = .25 + .75 * h / max(t, 1e-6)
            return r
        for c in cs:
            me = c.data; uv = me.uv_layers.active.data; nr = me.corner_normals; R3 = T.to_3x3().normalized()
            for t in me.loop_triangles:
                i = mats.index(me.materials[t.material_index]); ox, oy = i % g * cell + pad, i // g * cell + pad; U = [uv[l].uv for l in t.loops]; bu, bv_ = math.floor(min(u[0] for u in U) + 1e-4), math.floor(min(u[1] for u in U) + 1e-4)
                for l, vi, u in zip(t.loops, t.vertices, U):
                    p = T @ me.vertices[vi].co; n = (R3 @ Vector(nr[l].vector)).normalized(); rows.append((*p, *n, (ox + min(1.02, max(-.02, u[0] - bu)) * (cell - 2 * pad)) / size, (oy + (1 - min(1.02, max(-.02, u[1] - bv_))) * (cell - 2 * pad)) / size, 80., open_(p, n), 0., 0.))
        r = np.array(rows, np.float32); open(f'{out}/{name}{tag}.mesh', 'wb').write(zlib.compress(struct.pack('>i', len(r)) + r.astype('>f4').tobytes(), 9))
        for c in cs: bpy.data.objects.remove(c)
        print(name + tag, len(r) // 3, 'triangles', [round(v, 2) for v in sz], len(mats), 'materials', flush=True)
    cv2.imwrite(f'{out}/{name}.jpg', np.clip(col[..., ::-1] * 255 + .5, 0, 255).astype(np.uint8), [cv2.IMWRITE_JPEG_QUALITY, 88]); al = np.where(a < .5, 0, 128 + np.clip(gl, 0, 1) * 127); al = cv2.resize(al.astype(np.float32), (size // 2, size // 2), interpolation=cv2.INTER_AREA); cv2.imwrite(f'{out}/{name}_a.jpg', al.astype(np.uint8), [cv2.IMWRITE_JPEG_QUALITY, 85])
if __name__ == '__main__':
    src, out, *names = sys.argv[1:]; os.makedirs(out, exist_ok=True)
    for n in names or JOBS:
        try: one(n, src, out)
        except Exception as e: import traceback; traceback.print_exc(); print(n, 'FAILED', e)
