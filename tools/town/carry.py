"""What the people of the quays wear and carry, modelled round the body at rest: name -> (bone, -1: goes with the feet, piece). Colours linear square roots, as the game squares them; tint: takes the wearer's colour."""
import bpy, math, numpy as np
from mathutils import Vector
import moves as M
class Piece:
    def __init__(s): s.p = []; s.n = []; s.c = []; s.t = []; s.up = None
    def add(s, o, col, tint=0):
        """a Blender object as it stands, smooth where it is smooth"""
        for m in list(o.modifiers): pass
        dg = bpy.context.evaluated_depsgraph_get(); e = o.evaluated_get(dg); me = e.to_mesh(); me.calc_loop_triangles(); W = o.matrix_world; R = W.to_3x3().inverted().transposed(); cn = me.corner_normals; key = {}
        for t in me.loop_triangles:
            for l in t.loops:
                v = me.vertices[me.loops[l].vertex_index].co; n = R @ Vector(cn[l].vector); n.normalize(); k = (*[round(x, 4) for x in W @ v], *[round(x, 1) for x in n])
                if k not in key: key[k] = len(s.p); s.p.append((W @ v)[:]); s.n.append(n[:]); s.c.append((*col, 0 if tint else 255))
                s.t.append(key[k])
        e.to_mesh_clear(); bpy.data.objects.remove(o)
    def bytes(s):
        import struct; v = np.zeros(len(s.p), np.dtype([('p', '<i2', 4), ('n', 'i1', 4), ('c', 'u1', 4)])); v['p'][:, :3] = np.round(np.array(s.p) * 8192); v['n'][:, :3] = np.round(np.array(s.n) * 127); c = np.array(s.c, float); v['c'][:, :3] = np.round(np.clip(c[:, :3], 0, 1) * 255); v['c'][:, 3] = c[:, 3]; t = np.array(s.t, '<u2'); return struct.pack('<2i', len(v), len(t)) + v.tobytes() + t.tobytes() + (b'\0\0' if len(t) % 2 else b'')
def new(V, F, smooth=True): me = bpy.data.meshes.new('q'); me.from_pydata([tuple(map(float, v)) for v in V], [], [tuple(map(int, f)) for f in F]); me.validate(); me.polygons.foreach_set('use_smooth', [smooth] * len(me.polygons)); o = bpy.data.objects.new('q', me); bpy.context.scene.collection.objects.link(o); return o
def sharp(o, a=35): bpy.context.view_layer.objects.active = o; [q.select_set(False) for q in bpy.context.selected_objects]; o.select_set(True); bpy.ops.object.shade_auto_smooth(angle=math.radians(a)); return o
def box(c, h, r=.01, seg=2, rot=None):
    bpy.ops.mesh.primitive_cube_add(size=2, location=c); o = bpy.context.object; o.scale = h; bpy.ops.object.transform_apply(location=False, rotation=False)
    if rot: o.rotation_euler = rot
    if r: m = o.modifiers.new('b', 'BEVEL'); m.width = r; m.segments = seg
    return sharp(o, 40)
def loft(rows, n, cap=True, smooth=True):
    """rows of (centre, rx, ry) or of n points"""
    V = []
    for q in rows: V += [(q[0][0] + q[1] * math.cos(2 * math.pi * i / n), q[0][1] + q[2] * math.sin(2 * math.pi * i / n), q[0][2]) for i in range(n)] if len(q) == 3 and np.ndim(q[1]) == 0 else [tuple(p) for p in q]
    k = len(rows); F = [(a * n + i, a * n + (i + 1) % n, (a + 1) * n + (i + 1) % n, (a + 1) * n + i) for a in range(k - 1) for i in range(n)]
    if cap: F += [tuple(range(n))[::-1], tuple((k - 1) * n + i for i in range(n))]
    return sharp(new(V, F), 50)
def rod(a, b, r, n=8):
    a, b = Vector(a), Vector(b); bpy.ops.mesh.primitive_cylinder_add(vertices=n, radius=r, depth=(b - a).length, location=(a + b) / 2, rotation=(b - a).to_track_quat('Z', 'Y').to_euler()); return sharp(bpy.context.object, 50)
def tube(pts, r, n=8):
    P = [np.array(p, float) for p in pts]; rows = []; u = None
    for i, p in enumerate(P):
        d = P[min(i + 1, len(P) - 1)] - P[max(i - 1, 0)]; d /= np.linalg.norm(d); u = np.cross(d, [0.2, 0.3, 1.0]) if u is None else u - d * (u @ d); u /= np.linalg.norm(u); w = np.cross(d, u); q = r[i] if np.ndim(r) else r; q = q if np.ndim(q) else (q, q); rows.append([p + u * q[0] * math.cos(2 * math.pi * k / n) + w * q[1] * math.sin(2 * math.pi * k / n) for k in range(n)])
    return loft(rows, n)
IRON = (.13, .13, .14); WOOD = (.47, .33, .21); G = lambda k: (k, k, k)
def wheel(p, c, r, w=.03):
    bpy.ops.mesh.primitive_torus_add(major_radius=r - w / 2, minor_radius=w / 2, major_segments=18, minor_segments=6, location=c, rotation=(0, math.pi / 2, 0)); p.add(bpy.context.object, (.09, .09, .09)); p.add(rod((c[0] - w * .6, c[1], c[2]), (c[0] + w * .6, c[1], c[2]), r * .3, 10), (.45, .45, .46)); [p.add(rod(c, (c[0], c[1] + (r - w) * math.cos(a), c[2] + (r - w) * math.sin(a)), .007, 5), (.45, .45, .46)) for a in np.arange(5) * 1.2566]
def pieces(rest, clips):
    bpy.ops.wm.read_factory_settings(use_empty=True); o = {}; mid = (rest[7] + rest[15]) / 2; B = {n: i for i, n in enumerate(M.J)}; H = rest[5]; N = rest[4]
    hand = lambda s: rest[B[s + ' Hand']]
    # umbrella: a real canopy, eight gores that sag between the ribs
    p = Piece(); h = mid + [-.17, -.27, -.13]; top = h + [.05, .05, 1.02]; p.add(rod(h - [0, 0, .10], top, .007), IRON); p.add(tube([h - [0, 0, .10], h + [0, 0, -.16], h + [.02, 0, -.19], h + [.045, 0, -.17]], .011), WOOD); R = .56; n = 32; rows = []
    for u in (0.02, .3, .55, .78, 1.0): rows.append([top + [R * u * (1 - .045 * (1 - abs(math.cos(4 * a))) * u) * math.cos(a), R * u * (1 - .045 * (1 - abs(math.cos(4 * a))) * u) * math.sin(a), -.235 * u ** 1.9 + .02 * (1 - abs(math.cos(4 * a))) * u * u] for a in np.arange(n) * 2 * math.pi / n])
    p.add(loft(rows, n, cap=False), G(.5), 1); [p.add(rod(top - [0, 0, .02], top + [R * .97 * math.cos(a), R * .97 * math.sin(a), -.235], .0022, 4), (.4, .4, .42)) for a in np.arange(8) * math.pi / 4]; o['ombrello'] = (3, p)
    # a knitted cap: a turned-up cuff and ribs
    def knit(rows, n, d): return [[(c[0] + (rx + d * (i % 2)) * math.cos(2 * math.pi * i / n), c[1] + (ry + d * (i % 2)) * math.sin(2 * math.pi * i / n), c[2]) for i in range(n)] for c, rx, ry in rows]
    c = H + [0, -.012, 0]; p = Piece(); p.add(loft(knit([(c + [0, 0, .100], .092, .112), (c + [0, 0, .102], .100, .121), (c + [0, 0, .128], .101, .122), (c + [0, 0, .148], .098, .119), (c + [0, .002, .152], .093, .113)], 28, .003), 28, cap=False), G(.47), 1); p.add(loft(knit([(c + [0, .002, .140], .093, .113), (c + [0, .004, .175], .090, .108), (c + [0, .007, .208], .076, .090), (c + [0, .010, .232], .050, .060), (c + [0, .012, .243], .018, .020)], 28, .0025), 28), G(.5), 1)
    if False: pass
    o['berretto'] = (5, p)
    p = Piece(); q = c + [0, .004, 0]; p.add(loft([(q + [0, 0, .118], .150, .172), (q + [0, 0, .114], .158, .182), (q + [0, 0, .121], .158, .182), (q + [0, 0, .126], .098, .118)], 24, cap=False), G(.45), 1); p.add(loft([(q + [0, 0, .122], .095, .115), (q + [0, 0, .170], .092, .110), (q + [0, 0, .218], .080, .094), (q + [0, 0, .232], .066, .078), (q + [0, 0, .222], .030, .040)], 20), G(.5), 1); p.add(loft([(q + [0, 0, .126], .0975, .1175), (q + [0, 0, .150], .0955, .1145)], 20, cap=False), (.12, .11, .11)); o['cappello'] = (5, p)
    # a scarf wound twice, one end hanging
    p = Piece(); c = N + [0, .002, .012]; pts = []; rr = []
    for k in range(37): a = -math.pi / 2 + k * 2 * math.pi / 18 * .98; w = .098 + .010 * (k > 18); pts.append(c + [w * math.cos(a), (w + .004) * math.sin(a) - .006, .012 * math.sin(a * 1.0) + (.030 if k > 18 else 0.0)]); rr.append((.026 + .004 * math.sin(k * 1.9), .034))
    p.add(tube(pts, rr, 9), G(.5), 1); y = c[1] - .118
    V = []; m = 9
    for k in range(m + 1):
        for i in range(5): V.append((.012 + .078 * i / 4 + .006 * math.sin(k * .9), y - .030 - .012 * math.sin(k * .7 + i) + .006 * abs(i - 2), c[2] + .01 - .038 * k))
    e = new(V, [(k * 5 + i, k * 5 + i + 1, k * 5 + i + 6, k * 5 + i + 5) for k in range(m) for i in range(4)]); q = e.modifiers.new('s', 'SOLIDIFY'); q.thickness = .010; p.add(e, G(.47), 1); o['sciarpa'] = (4, p)
    # a backpack: a full bag, a front pocket, straps over the shoulders
    p = Piece(); y = mid[1] + .205; z = mid[2]; b = box((0, y + .085, z - .19), (.150, .078, .220), .055, 4); p.add(b, G(.5), 1); p.add(box((0, y + .168, z - .27), (.115, .026, .105), .022, 3), G(.44), 1); p.add(box((0, y + .165, z - .10), (.125, .012, .006), .004, 1), (.08, .08, .08)); p.add(tube([(-.02, y + .05, z + .03), (-.02, y + .05, z + .065), (.02, y + .05, z + .065), (.02, y + .05, z + .03)], .008, 6), (.10, .10, .10))
    for s in (-1, 1): p.add(tube([(s * .085, y + .02, z + .015), (s * .100, mid[1] + .06, z + .085), (s * .105, mid[1] - .03, z + .080), (s * .112, mid[1] - .165, z - .03), (s * .125, mid[1] - .165, z - .16), (s * .165, mid[1] - .03, z - .27), (s * .150, y, z - .31)], [(.024, .007)] * 7, 8), G(.40), 1)
    o['zaino'] = (3, p)
    # a shopping bag hanging from the left hand
    p = Piece(); g = np.zeros(3); rows = []
    for zz, w, l in ((-.50, .055, .150), (-.49, .062, .160), (-.35, .070, .168), (-.24, .060, .170), (-.17, .042, .172)): rows.append([(w * math.copysign(abs(math.cos(a)) ** .5, math.cos(a)), l * math.copysign(abs(math.sin(a)) ** .5, math.sin(a)), zz + .008 * math.sin(3 * a)) for a in np.arange(16) * math.pi / 8])
    e = loft(rows, 16, cap=False); p.add(e, G(.5), 1); p.add(loft([rows[-1], [(q[0] * .85, q[1] * .95, q[2] - .05) for q in rows[-1]]], 16), (.16, .15, .14)); [p.add(tube([(s * .030, -.075, -.18), (s * .018, -.030, -.09), (0, 0, -.068), (s * .018, .030, -.09), (s * .030, .075, -.18)], .006, 6), (.30, .20, .13)) for s in (-1, 1)]; o['borsa'] = (B['L Hand'], p); p.up = hand('L')
    # a waiter's round tray
    p = Piece(); c = mid + [.24, -.28, -.09]; p.add(loft([(c + [0, 0, 0], .165, .165), (c + [0, 0, .004], .175, .175), (c + [0, 0, .018], .185, .185), (c + [0, 0, .018], .180, .180), (c + [0, 0, .006], .168, .168)], 24), (.70, .71, .73))
    for a, b, k in ((-.075, .05, 0), (.075, .055, 0), (.005, -.085, 1), (.085, -.045, 1)):
        q = c + [a, b, .007]
        if k == 0: p.add(loft([(q, .040, .040), (q + [0, 0, .006], .060, .060), (q + [0, 0, .003], .030, .030)], 14), (.93, .92, .89)); p.add(loft([(q + [0, 0, .006], .020, .020), (q + [0, 0, .02], .032, .032), (q + [0, 0, .052], .036, .036), (q + [0, 0, .050], .031, .031), (q + [0, 0, .042], .029, .029)], 12), (.95, .94, .91)); p.add(loft([(q + [0, 0, .0425], .030, .030), (q + [0, 0, .044], .029, .029)], 10), (.30, .17, .09))
        else: p.add(loft([(q, .034, .034), (q + [0, 0, .004], .006, .006), (q + [0, 0, .065], .006, .006), (q + [0, 0, .080], .034, .034), (q + [0, 0, .125], .044, .044), (q + [0, 0, .125], .036, .036)], 12), (.93, .45, .14)); p.add(rod(q + [.02, 0, .10], q + [.045, 0, .165], .0022, 5), (.12, .10, .10))
    o['vassoio'] = (3, p)
    # the Venetian porter's cart: two big wheels in the middle, two small ones in front for the steps of the bridges
    p = Piece(); y = -.62; RED = (.62, .13, .10)
    for s in (-1, 1):
        p.add(tube([(s * .24, y - .62, .235), (s * .24, y + .10, .235), (s * .235, y + .20, .34), (s * .22, y + .22, .95), (s * .215, y + .28, 1.05), (s * .21, y + .36, 1.07)], .016), RED); p.add(tube([(s * .21, y + .30, 1.062), (s * .21, y + .38, 1.072)], .021), (.07, .07, .07)); wheel(p, (s * .295, y - .16, .19), .19, .045); wheel(p, (s * .20, y - .60, .075), .075, .03); p.add(rod((s * .20, y - .60, .075), (s * .22, y - .56, .23), .010), RED)
    for k in range(6): p.add(rod((-.24, y - .60 + .135 * k, .235), (.24, y - .60 + .135 * k, .235), .011), RED)
    p.add(rod((-.235, y + .21, .55), (.235, y + .21, .55), .012), RED); p.add(rod((-.225, y + .215, .85), (.225, y + .215, .85), .012), RED)
    for k, (w, d, h, cx, cz, col) in enumerate(((.23, .21, .15, 0, .40, (.68, .54, .38)), (.21, .20, .13, .01, .69, (.74, .60, .43)), (.17, .15, .10, -.03, .925, (.66, .52, .36)))):
        cy = y - .30 + .03 * k; p.add(box((cx, cy, cz), (w, d, h), .006, 1), col); p.add(box((cx, cy, cz + h + .0005), (w * .99, .026, .001), 0), (.80, .72, .54)); p.add(box((cx, cy - d - .0008, cz + h * .55), (.026, .001, h * .42), 0), (.80, .72, .54)); p.add(box((cx + w * .5, cy - d - .001, cz), (.05, .001, .035), 0), (.92, .91, .86))
    o['carrello'] = (-1, p)
    # a wheeled suitcase drawn along behind, held by the right hand
    p = Piece(); tilt = .56; hd = mid + np.array([-.27, .30, -.60]) + [-.01, .03, -.05]; g0 = np.array([hd[0], hd[1] - .10 - .985 * math.sin(tilt) - .07 * math.cos(tilt), hd[2] - .06 - .985 * math.cos(tilt) + .07 * math.sin(tilt)]); lift = g0[2]; g0[2] = 0; ct, st = math.cos(tilt), math.sin(tilt); at = lambda x, u, v: (g0[0] + x, 2 * hd[1] - (g0[1] + .10 + u * st + v * ct), .055 + u * ct - v * st + lift * min(1., max(0., u) / .98))
    def slab(x0, u0, v0, hx, hu, hv, r, col, tint=0): p.add(box(at(x0, u0, v0), (hx, hv, hu), r, 3, (tilt, 0, 0)), col, tint)
    slab(0, .30, .0, .185, .275, .105, .035, G(.5), 1); [slab(x, .30, -.106, .008, .24, .003, .002, G(.40), 1) for x in (-.12, -.06, 0, .06, .12)]; slab(0, .30, 0, .187, .277, .006, .003, (.10, .10, .11)); o['valigia'] = (-1, p)
    for s in (-1, 1): p.add(rod(at(s * .075, .56, .07), at(s * .075, .98, .07), .006), (.55, .56, .58)); wheel(p, at(s * .15, .0, .09), .035, .022)
    p.add(rod(at(-.09, .985, .07), at(.09, .985, .07), .013), (.08, .08, .08))
    p = Piece(); q = np.array([0, -.035, 0.]); p.add(loft([(q + [0, 0, -.115], .030, .030), (q + [0, 0, -.111], .005, .005), (q + [0, 0, -.055], .005, .005), (q + [0, 0, -.040], .030, .030), (q + [0, 0, .005], .041, .041), (q + [0, 0, .005], .034, .034)], 12), (.92, .43, .12)); o['bicchiere'] = (B['R Hand'], p); p.up = hand('R')
    p = Piece(); p.add(box((0.0, 0, 0), (.036, .004, .074), .004, 2), (.07, .07, .08)); p.add(box((0.0, .0045, .002), (.032, .0004, .066), 0), (.45, .55, .68)); 
    q = clips['photo'][0]; hR = B['R Hand']; k = q.q[len(q.q) // 2, hR]; P = q.fk()[len(q.q) // 2]; tgt = (P[B['R Hand']] + P[B['L Hand']]) / 2 + [0, -.03, .055]
    p.p = [tuple(M.qr(M.qc(k), np.array(v) + tgt - P[hR]) + rest[hR]) for v in p.p]; p.n = [tuple(M.qr(M.qc(k), np.array(v))) for v in p.n]; o['telefono'] = (hR, p)
    for nm_, tg in (('cellulare', None),):
        q = clips['phone'][0]; hR = B['R Hand']; k = q.q[len(q.q) // 2, hR]; P = q.fk()[len(q.q) // 2]; near = P[5] + (P[hR] - P[5]) * [1, 1, 1]; e = P[5] + np.array([-.098, -.005, .075]); side = -1
        if np.linalg.norm(P[B['L Hand']] - P[5]) < np.linalg.norm(P[hR] - P[5]): hR = B['L Hand']; k = q.q[len(q.q) // 2, hR]; e = P[5] + np.array([.098, -.005, .075])
        p = Piece(); p.add(box((0, 0, 0), (.0045, .035, .073), .004, 2, (.35, 0, 0)), (.08, .08, .09)); p.p = [tuple(M.qr(M.qc(k), np.array(v) + e - P[hR]) + rest[hR]) for v in p.p]; p.n = [tuple(M.qr(M.qc(k), np.array(v))) for v in p.n]; o[nm_] = (hR, p)
    # a broom held upright, its brush on the ground: hangs from the right hand
    p = Piece(); z0 = -(mid[2] - .30) + .02; p.add(rod((0, -.02, .62), (0, -.02, z0 + .13), .012), (.62, .47, .30)); rows = [[(.03 * math.cos(a), -.02 + .025 * math.sin(a), z0 + .17) for a in np.arange(12) * math.pi / 6], [(.10 * math.cos(a), -.02 + .035 * math.sin(a), z0 + .11) for a in np.arange(12) * math.pi / 6], [(.17 * math.cos(a), -.02 + .055 * math.sin(a), z0 - .005 + .01 * (i % 2)) for i, a in enumerate(np.arange(12) * math.pi / 6)]]; p.add(loft(rows, 12), (.60, .52, .24)); p.add(loft([[(v[0] * 1.03, -.02 + (v[1] + .02) * 1.1, v[2] + .012) for v in rows[1]], [(v[0] * 1.03, -.02 + (v[1] + .02) * 1.1, v[2] - .008) for v in rows[1]]], 12, cap=False), (.55, .12, .10)); o['scopa'] = (B['R Hand'], p); p.up = hand('R')
    # a crate carried before the belly
    p = Piece(); c = mid + [0, -.42, -.32]; W, D_, h = .25, .16, .13
    for s in (-1, 1):
        for k in range(3): p.add(box(c + [0, s * D_, -h + .045 + .088 * k], (W, .006, .036), .002, 1), (.70, .55, .36)); p.add(box(c + [s * W, 0, -h + .045 + .088 * k], (.006, D_, .036), .002, 1), (.66, .51, .33))
        for t in (-1, 1): p.add(box(c + [s * (W - .018), t * (D_ - .018), 0], (.014, .014, h), .002, 1), (.60, .46, .30))
    p.add(box(c + [0, 0, -h + .01], (W, D_, .006), 0), (.56, .42, .27)); r = np.random.default_rng(5)
    for k in range(17): bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1 if k % 2 else 2, radius=.040, location=c + [(k % 6 - 2.5) * .078 + r.normal(0, .006), (k // 6 - 1) * .088 + r.normal(0, .006), h - .055 + r.normal(0, .008)]); q = bpy.context.object; bpy.ops.object.shade_smooth(); p.add(q, (.93, .50 + .06 * r.random(), .10))
    o['cassetta'] = (3, p); return o
