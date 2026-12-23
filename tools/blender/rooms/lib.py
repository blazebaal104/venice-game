"""Rooms you walk in (the police stations' insides): geometry, materials, the light baked into a lightmap, the export.

A corner of the game's .mesh is 12 floats: x y z, normal, u v, code r g b.  Codes read by render/StationRoom.kt:
  10 + tile + gloss*0.9   a surface: tile 0..15 of rooms.jpg (4x4, world metres, on the normal's main axis), 'rgb' its tint; uv = lightmap
  -1 - gloss              the same without a tile
  40 + gloss*0.9          a printed thing: uv = the decal sheet, r g = its place in the lightmap
  50                      a lit print (a screen, a sign): uv = the decal sheet, r = how bright, g = 1 only when it is dark
  60 + n                  a live picture n (the map, a monitor): uv inside it, r = how bright
  70                      a lamp: rgb, on with the lamps
The lightmap: rgb the lamps' light, alpha the day's; each the square root of light / 4.
Frame: x into the building from the door (0, 0), y left, z up, metres. Nothing here copies a real place's plan."""
import math, os, struct, zlib
import bpy, bmesh
import numpy as np
from mathutils import Vector, Matrix

from lib_names import TILES
MAT = {}
def mat(name, rgb, tile=None, gloss=.1, emit=0.0, glass=False): MAT[name] = dict(rgb=tuple(rgb), tile=None if tile is None else TILES.index(tile), gloss=gloss, emit=emit, glass=glass); return name
def lin(c): return tuple(max(0., v) ** 2.2 for v in c)

for a in (('terrazzo', (.74, .74, .72), 'terrazzo', .62), ('terrazzo_ven', (.62, .52, .43), 'terrazzo_ven', .66), ('ceil', (.88, .88, .87), 'ceiling', .02), ('lino', (.40, .45, .48), 'lino', .38), ('lino_warm', (.50, .43, .35), 'lino', .34),
          ('white', (.86, .86, .84), 'plaster', .05), ('cream', (.80, .73, .60), 'marmorino', .16), ('cream_hi', (.86, .81, .71), 'plaster', .04), ('blue', (.13, .24, .40), 'plaster', .10), ('dark', (.13, .145, .165), 'plaster', .08), ('ceil_dark', (.52, .54, .56), 'ceiling', .02), ('panel_blue', (.25, .34, .48), 'fabric', .02), ('graph', (.36, .39, .43), 'plaster', .08), ('concrete', (.58, .59, .59), 'plaster', .30), ('masegno', (.33, .33, .32), 'plaster', .16), ('stucco_red', (.56, .33, .27), 'marmorino', .06), ('stucco_ochre', (.70, .58, .40), 'marmorino', .06), ('shutter', (.13, .22, .17), None, .2), ('win_dark', (.05, .065, .08), None, .85), ('fur', (.70, .34, .10), 'fabric', .02), ('rust', (.30, .17, .11), 'metal', .1), ('sage', (.52, .57, .50), 'marmorino', .14),
          ('oak', (.72, .55, .37), 'oak', .30), ('walnut', (.42, .27, .17), 'walnut', .36), ('beam', (.36, .25, .17), 'beam', .10), ('fabric', (.15, .19, .25), 'fabric', .02), ('fabric_red', (.42, .12, .10), 'fabric', .02), ('leather', (.09, .075, .065), None, .42),
          ('steel', (.62, .64, .66), 'metal', .62), ('steel_dark', (.24, .26, .28), 'metal', .45), ('perf', (.50, .52, .55), 'perf', .42), ('cork', (.66, .48, .31), 'cork', .03), ('istria', (.84, .82, .76), 'marble', .42), ('brick', (.56, .33, .25), 'brick', .05), ('carpet', (.20, .23, .28), 'carpet', .01),
          ('p_white', (.87, .87, .86), None, .38), ('p_grey', (.55, .57, .59), None, .34), ('p_dark', (.085, .09, .10), None, .42), ('p_black', (.035, .036, .04), None, .55), ('p_blue', (.10, .23, .47), None, .40), ('p_red', (.62, .07, .06), None, .50), ('p_green', (.10, .34, .20), None, .3), ('p_yellow', (.86, .66, .10), None, .4),
          ('chrome', (.72, .73, .75), None, .86), ('brass', (.70, .53, .25), None, .72), ('paper', (.90, .89, .85), None, .03), ('soil', (.12, .085, .06), None, .02), ('leaf', (.15, .34, .13), None, .30), ('leaf2', (.23, .42, .17), None, .28), ('pot', (.80, .80, .78), None, .30), ('terracotta', (.60, .33, .22), None, .08), ('ceramic', (.92, .92, .90), None, .70), ('rubber', (.05, .05, .052), None, .12), ('radiator', (.82, .80, .75), None, .45), ('door_blue', (.16, .27, .43), None, .34), ('water', (.62, .78, .86), None, .85)): mat(*a)
mat('lit_win', (1., .70, .38), emit=1.1); mat('mirror', (.55, .60, .62), gloss=.95); mat('panel', (1., .97, .92), emit=2.); mat('tube', (1., .95, .86), emit=9.); mat('warm', (1., .74, .44), emit=16.); mat('dim', (1., .93, .82), emit=2.2)
mat('glass', (.70, .80, .82), glass=True, gloss=.9); mat('glass_frost', (.86, .90, .92), glass=True, gloss=.3)
mat('plate', (.5, .5, .5)); mat('kraft', (.72, .57, .39), None, .04); mat('decal', (.8, .8, .8)); mat('screen', (.5, .5, .5)); mat('live', (.2, .2, .2))

# ------------------------------------------------------------------ what is being built
class Piece:
    """one mesh of the game: a room, a door leaf, the panes of a room"""
    def __init__(s, name): s.name = name; s.f = []       # (points, material, smooth group, extra per corner)
PIECES = {}; CUR = [None]; STACK = [Matrix.Identity(4)]; LIGHTS = []; SOLID = []; SPOTS = []; ROOMS = []; DOORS = []; LINKS = []; STEPS = []; VIEWS = []; WINDOWS = []; LAMPS = []; PROPS = []
def reset(): PROPS.clear(); PIECES.clear(); LAMPS.clear(); LIGHTS.clear(); SOLID.clear(); SPOTS.clear(); ROOMS.clear(); DOORS.clear(); LINKS.clear(); STEPS.clear(); VIEWS.clear(); WINDOWS.clear(); STACK[:] = [Matrix.Identity(4)]; G[0] = 0
def piece(name): CUR[0] = PIECES.setdefault(name, Piece(name)); return CUR[0]
class at:
    """a place to build at: x, y, z and the turn (degrees). A thing's front looks along its +y, its back stands at y = 0"""
    def __init__(s, x=0, y=0, rz=0, z=0, rx=0, ry=0): s.m = Matrix.Translation((x, y, z)) @ Matrix.Rotation(math.radians(rz), 4, 'Z') @ Matrix.Rotation(math.radians(ry), 4, 'Y') @ Matrix.Rotation(math.radians(rx), 4, 'X')
    def __enter__(s): STACK.append(STACK[-1] @ s.m); return s
    def __exit__(s, *a): STACK.pop()
def W(p): return STACK[-1] @ Vector(p)
def wdir(): m = STACK[-1]; return math.degrees(math.atan2(m[1][1], m[0][1]))
G = [0]
def face(pts, m, sm=0, ex=None): CUR[0].f.append(([tuple(W(p)) for p in pts], m, sm, ex))
def solid(x0, y0, x1, y1, z=1.0):
    a = W((x0, y0, 0)); b = W((x1, y1, 0)); SOLID.append((min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y), z))
def spot(kind, x, y, rz=90, z=0.0, **kw):
    """something to do or a place to be: [kind], where, which way to look (degrees in the thing's frame, 90 = its front)"""
    p = W((x, y, z)); SPOTS.append((kind, p.x, p.y, p.z, (wdir() - 90 + rz + 540) % 360 - 180, kw))
def prop(name, x=0, y=0, z=0, rz=0, s=1., rx=0, ry=0, tag=None):
    """a real model (props.py) standing here; inside own('item_X') it is there only with it"""
    n = CUR[0].name if CUR[0] else ''; PROPS.append((name, tag or (n if n.startswith('item_') else '-'), STACK[-1] @ at(x, y, rz, z, rx, ry).m @ Matrix.Scale(s, 4)))
def link(a, b): LINKS.append((a, b))
def view(k, plan, world, turn, ground=0., past=.35): VIEWS.append((k, *plan, *world, turn, ground, past))       # past: how far outside the panes the real house's front wall ends
def stairs_at(x0, y0, x1, y1, z0, z1, ax):
    a, b = W((x0, y0, 0)), W((x1, y1, 0)); STEPS.append((min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y), z0, z1, ax))
def light(kind, p, power, size=(.6, .6), rgb=(1, .95, .88), aim=None, layer='lamp', spread=180): LIGHTS.append((kind, tuple(W(p)), power, size, rgb, None if aim is None else tuple(W(aim)), layer, spread)); q = W(p); layer == 'lamp' and power >= 6 and LAMPS.append((q.x, q.y, q.z, size[0], power))

# ------------------------------------------------------------------ shapes
def quad(m, a, b, c, d, ex=None): face((a, b, c, d), m, 0, ex)
def box(m, x0, y0, z0, x1, y1, z1, r=0.0, skip=''):
    """a box, its edges broken by [r]; skip: letters of the sides nobody sees (x X y Y z Z: low, high)"""
    if x0 > x1: x0, x1 = x1, x0
    if y0 > y1: y0, y1 = y1, y0
    if z0 > z1: z0, z1 = z1, z0
    r = min(r, (x1 - x0) * .45, (y1 - y0) * .45, (z1 - z0) * .45)
    P = lambda x, y, z: (x, y, z)
    if r <= 0:
        q = {'z': ((x0, y1, z0), (x1, y1, z0), (x1, y0, z0), (x0, y0, z0)), 'Z': ((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)), 'y': ((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)), 'Y': ((x1, y1, z0), (x0, y1, z0), (x0, y1, z1), (x1, y1, z1)), 'x': ((x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)), 'X': ((x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (x1, y0, z1))}
        for k, v in q.items():
            if k not in skip: face(v, m)
        return
    X = (x0, x0 + r, x1 - r, x1); Y = (y0, y0 + r, y1 - r, y1); Z = (z0, z0 + r, z1 - r, z1)
    G[0] += 1; g = G[0]
    def f(k, *v):
        if not any(c in skip for c in k): face(v, m, g)
    f('z', (X[1], Y[2], Z[0]), (X[2], Y[2], Z[0]), (X[2], Y[1], Z[0]), (X[1], Y[1], Z[0])); f('Z', (X[1], Y[1], Z[3]), (X[2], Y[1], Z[3]), (X[2], Y[2], Z[3]), (X[1], Y[2], Z[3]))
    f('y', (X[1], Y[0], Z[1]), (X[2], Y[0], Z[1]), (X[2], Y[0], Z[2]), (X[1], Y[0], Z[2])); f('Y', (X[2], Y[3], Z[1]), (X[1], Y[3], Z[1]), (X[1], Y[3], Z[2]), (X[2], Y[3], Z[2]))
    f('x', (X[0], Y[2], Z[1]), (X[0], Y[1], Z[1]), (X[0], Y[1], Z[2]), (X[0], Y[2], Z[2])); f('X', (X[3], Y[1], Z[1]), (X[3], Y[2], Z[1]), (X[3], Y[2], Z[2]), (X[3], Y[1], Z[2]))
    f('Zy', (X[1], Y[0], Z[2]), (X[2], Y[0], Z[2]), (X[2], Y[1], Z[3]), (X[1], Y[1], Z[3])); f('ZY', (X[2], Y[3], Z[2]), (X[1], Y[3], Z[2]), (X[1], Y[2], Z[3]), (X[2], Y[2], Z[3]))
    f('Zx', (X[0], Y[2], Z[2]), (X[0], Y[1], Z[2]), (X[1], Y[1], Z[3]), (X[1], Y[2], Z[3])); f('ZX', (X[3], Y[1], Z[2]), (X[3], Y[2], Z[2]), (X[2], Y[2], Z[3]), (X[2], Y[1], Z[3]))
    f('zy', (X[1], Y[1], Z[0]), (X[2], Y[1], Z[0]), (X[2], Y[0], Z[1]), (X[1], Y[0], Z[1])); f('zY', (X[2], Y[2], Z[0]), (X[1], Y[2], Z[0]), (X[1], Y[3], Z[1]), (X[2], Y[3], Z[1]))
    f('zx', (X[1], Y[2], Z[0]), (X[1], Y[1], Z[0]), (X[0], Y[1], Z[1]), (X[0], Y[2], Z[1])); f('zX', (X[2], Y[1], Z[0]), (X[2], Y[2], Z[0]), (X[3], Y[2], Z[1]), (X[3], Y[1], Z[1]))
    f('xy', (X[0], Y[1], Z[1]), (X[1], Y[0], Z[1]), (X[1], Y[0], Z[2]), (X[0], Y[1], Z[2])); f('Xy', (X[2], Y[0], Z[1]), (X[3], Y[1], Z[1]), (X[3], Y[1], Z[2]), (X[2], Y[0], Z[2]))
    f('xY', (X[1], Y[3], Z[1]), (X[0], Y[2], Z[1]), (X[0], Y[2], Z[2]), (X[1], Y[3], Z[2])); f('XY', (X[3], Y[2], Z[1]), (X[2], Y[3], Z[1]), (X[2], Y[3], Z[2]), (X[3], Y[2], Z[2]))
    for i, xi, xo in (('x', 1, 0), ('X', 2, 3)):
        for j, yi, yo in (('y', 1, 0), ('Y', 2, 3)):
            for k, zi, zo in (('z', 1, 0), ('Z', 2, 3)):
                v = [(X[xo], Y[yi], Z[zi]), (X[xi], Y[yo], Z[zi]), (X[xi], Y[yi], Z[zo])]
                if ((i == 'X') + (j == 'Y') + (k == 'Z')) % 2 == 0: v = v[::-1]
                f(i + j + k, *v)
def boxc(m, x, y, z, w, d, h, r=0.0, skip=''): box(m, x - w / 2, y - d / 2, z, x + w / 2, y + d / 2, z + h, r, skip)
def _ring(p, d, r, n):
    d = Vector(d).normalized(); a = Vector((0, 0, 1)) if abs(d.z) < .9 else Vector((1, 0, 0)); u = a.cross(d).normalized(); v = d.cross(u)
    return [Vector(p) + u * (math.cos(2 * math.pi * k / n) * r) + v * (math.sin(2 * math.pi * k / n) * r) for k in range(n)]
def tube(m, pts, r, n=8, caps=True, closed=False):
    if isinstance(r, (list, tuple)) and len(r) != len(pts): r = [r[0] + (r[-1] - r[0]) * q / max(1, len(pts) - 1) for q in range(len(pts))]
    pts = [Vector(p) for p in pts]; N = len(pts); rs = r if isinstance(r, (list, tuple)) else [r] * N; G[0] += 1; g = G[0]; R = []; u = None
    for i, p in enumerate(pts):
        d = (pts[(i + 1) % N] - pts[i - 1]) if closed else pts[min(N - 1, i + 1)] - pts[max(0, i - 1)]; d.normalize()
        if u is None: a = Vector((0, 0, 1)) if abs(d.z) < .9 else Vector((1, 0, 0)); u = a.cross(d).normalized()
        else: u = (u - d * u.dot(d)).normalized()
        v = d.cross(u); R.append([p + u * (math.cos(2 * math.pi * k / n) * rs[i]) + v * (math.sin(2 * math.pi * k / n) * rs[i]) for k in range(n)])
    for i in range(N if closed else N - 1):
        A = R[i]; B = R[(i + 1) % N]
        for k in range(n): face((A[k], A[(k + 1) % n], B[(k + 1) % n], B[k]), m, g)
    if caps and not closed: face(R[0][::-1], m); face(R[-1], m)
def cyl(m, x, y, z0, z1, r, n=16, r1=None, caps=True): tube(m, [(x, y, z0), (x, y, z1)], [r, r if r1 is None else r1], n, caps)
def lathe(m, x, y, prof, n=16):
    """prof: (radius, z) from the foot up"""
    G[0] += 1; g = G[0]; R = [[(x + math.cos(2 * math.pi * k / n) * r, y + math.sin(2 * math.pi * k / n) * r, z) for k in range(n)] for r, z in prof]
    for A, B in zip(R, R[1:]):
        for k in range(n): face((A[k], A[(k + 1) % n], B[(k + 1) % n], B[k]), m, g)
    if prof[0][0] > 1e-4: face(R[0][::-1], m)
    if prof[-1][0] > 1e-4: face(R[-1], m)
def ball(m, x, y, z, r, n=12, k=6, sq=1.0): lathe(m, x, y, [(max(1e-4, r * math.sin(math.pi * i / k)), z - r * sq * math.cos(math.pi * i / k)) for i in range(k + 1)], n)
def disc(m, x, y, z, r, n=20): face([(x + math.cos(2 * math.pi * k / n) * r, y + math.sin(2 * math.pi * k / n) * r, z) for k in range(n)], m)
def cushion(m, x0, y0, z0, x1, y1, z1, r=.03, puff=.02):
    """a padded slab: rounded edges and a swollen top"""
    n = 5; G[0] += 1; g = G[0]
    X = [x0 + r * .3] + [x0 + r + (x1 - x0 - 2 * r) * i / (n - 1) for i in range(n)] + [x1 - r * .3]; Y = [y0 + r * .3] + [y0 + r + (y1 - y0 - 2 * r) * i / (n - 1) for i in range(n)] + [y1 - r * .3]; N = len(X)
    def h(i, j):
        if i in (0, N - 1) or j in (0, N - 1): return z1 - r * .55
        return z1 + puff * math.sin(math.pi * (i - 1) / (n - 1)) * math.sin(math.pi * (j - 1) / (n - 1))
    for i in range(N - 1):
        for j in range(N - 1): face(((X[i], Y[j], h(i, j)), (X[i + 1], Y[j], h(i + 1, j)), (X[i + 1], Y[j + 1], h(i + 1, j + 1)), (X[i], Y[j + 1], h(i, j + 1))), m, g)
    o = [(X[0], Y[0]), (X[-1], Y[0]), (X[-1], Y[-1]), (X[0], Y[-1])]; e = [(x0, y0), (x1, y0), (x1, y1), (x0, y1)]
    for k in range(4):
        a, b = o[k], o[(k + 1) % 4]; c, d = e[(k + 1) % 4], e[k]; zt = z1 - r * .55; zm = z1 - r * 1.4
        face(((*d, zm), (*c, zm), (*b, zt), (*a, zt)), m, g); face(((*d, z0 + r * .5), (*c, z0 + r * .5), (*c, zm), (*d, zm)), m, g); face(((*a, z0), (*b, z0), (*c, z0 + r * .5), (*d, z0 + r * .5)), m, g)
    face([(*p, z0) for p in o[::-1]], m)
SHEET = {}
def decal(name, x, y, z, w=None, h=None, flat=False, lit=None, night=False, gloss=.05, d=0.0):
    """a printed thing of the sheet: standing (its front to +y, its foot at z) or lying [flat]; centred on x"""
    u0, v0, u1, v1, asp = SHEET[name]
    if w is None: w = h * asp
    if h is None: h = w / asp
    if flat: p = ((x + w / 2, y + d, z), (x - w / 2, y + d, z), (x - w / 2, y + d - h, z), (x + w / 2, y + d - h, z)); p = p[::-1]; uv = ((u1, v1), (u0, v1), (u0, v0), (u1, v0)); p = ((x - w / 2, y, z), (x + w / 2, y, z), (x + w / 2, y + h, z), (x - w / 2, y + h, z)); uv = ((u1, v0), (u0, v0), (u0, v1), (u1, v1))
    else: p = ((x + w / 2, y, z), (x - w / 2, y, z), (x - w / 2, y, z + h), (x + w / 2, y, z + h)); uv = ((u0, v1), (u1, v1), (u1, v0), (u0, v0))
    face(p, 'decal' if lit is None else 'screen', 0, ('d', uv, gloss) if lit is None else ('s', uv, lit, 1. if night else 0.))
def live(n, x, y, z, w, h, k=1.0):
    """a live picture: a piece of its own, live_ROOM_n"""
    keep = CUR[0]; piece(f'live_{keep.name}_{n}'); face(((x + w / 2, y, z), (x - w / 2, y, z), (x - w / 2, y, z + h), (x + w / 2, y, z + h)), 'live', 0, ('l', ((0, 1), (1, 1), (1, 0), (0, 0)), n, k)); CUR[0] = keep

# ------------------------------------------------------------------ into Blender: one mesh, its lightmap, the bake
def blender_mesh():
    """every bakeable face of every piece as one object (merged corners, so that round things unwrap in one island)"""
    vs = []; idx = {}; seen = set(); fs = []; ms = []; sm = []; back = []; names = sorted(MAT)
    for pn, p in PIECES.items():
        for k, (pts, m, g, ex) in enumerate(p.f):
            if MAT[m]['glass']: continue
            l = []
            for q in pts:
                key = (pn, g if g else ('f', k), round(q[0], 4), round(q[1], 4), round(q[2], 4)); i = idx.get(key)
                if i is None: i = idx[key] = len(vs); vs.append(q)
                l.append(i)
            if len(set(l)) < 3: continue
            l = [v for i, v in enumerate(l) if v != l[i - 1]] if ex is None else l; key = tuple(sorted(l))
            if key in seen or len(set(l)) < len(l): l = list(range(len(vs), len(vs) + len(pts))); vs.extend(pts)      # (the other side of a leaf)
            seen.add(key)
            fs.append(l); ms.append(names.index(m)); sm.append(g > 0); back.append((pn, k, len(l)))
    me = bpy.data.meshes.new('rooms'); me.from_pydata(vs, [], fs); me.validate(verbose=False)
    if len(me.polygons) != len(fs): raise SystemExit(f'validate dropped faces: {len(fs)} -> {len(me.polygons)}')
    for n in names:
        m = MAT[n]; b = bpy.data.materials.new('r_' + n); b.use_nodes = True; bs = b.node_tree.nodes['Principled BSDF']; c = lin(m['rgb'])
        bs.inputs['Base Color'].default_value = (*c, 1); bs.inputs['Roughness'].default_value = 1.; bs.inputs['Specular IOR Level'].default_value = 0.
        if m['emit'] and LAYER[0] == 'lamp': bs.inputs['Emission Color'].default_value = (*c, 1); bs.inputs['Emission Strength'].default_value = m['emit']
        me.materials.append(b)
    me.polygons.foreach_set('material_index', np.array(ms, np.int32)); me.polygons.foreach_set('use_smooth', np.array(sm, bool)); me.update()
    ob = bpy.data.objects.new('rooms', me); bpy.context.scene.collection.objects.link(ob); bpy.context.view_layer.objects.active = ob; ob.select_set(True)
    bpy.ops.object.shade_smooth_by_angle(angle=math.radians(40), keep_sharp_edges=False)
    return ob, back
for _k in ('p_white', 'cream_hi'): MAT[_k + '_r'] = dict(MAT[_k])         # the same, in the thickness of a wall round a window
LAYER = ['lamp']
def prop_mesh(name, far=True):
    r = zlib.decompress(open(f'{PROPDIR[0]}/{name}{"_far" if far else ""}.mesh', 'rb').read()); return np.frombuffer(r[4:], '>f4').reshape(-1, 12).astype(np.float32)
PROPDIR = [os.environ.get('ROOMS_PROPS') or os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../../app/src/main/assets/jobs/station/props')]
def props_in():
    """the models stand in the bake and throw their shadows and colour (not those that come and go); and round each, little plates that measure the light there. -> the plates"""
    kinds = {}; vs = []; fs = []; sc = bpy.context.scene
    for name, tag, M in PROPS:
        if name not in kinds:
            a = prop_mesh(name); me = bpy.data.meshes.new('p_' + name); n = len(a) // 3; me.from_pydata([tuple(v) for v in a[:, :3]], [], [(3 * i, 3 * i + 1, 3 * i + 2) for i in range(n)]); u = me.uv_layers.new(name='UVMap'); uv = a[:, 6:8].copy(); uv[:, 1] = 1 - uv[:, 1]; u.data.foreach_set('uv', uv.ravel())
            b = bpy.data.materials.new('p_' + name); b.use_nodes = True; bs = b.node_tree.nodes['Principled BSDF']; t = b.node_tree.nodes.new('ShaderNodeTexImage'); t.image = bpy.data.images.load(f'{PROPDIR[0]}/{name}.jpg'); b.node_tree.links.new(t.outputs['Color'], bs.inputs['Base Color']); bs.inputs['Roughness'].default_value = 1.; bs.inputs['Specular IOR Level'].default_value = 0.
            h = b.node_tree.nodes.new('ShaderNodeTexImage'); h.image = bpy.data.images.load(f'{PROPDIR[0]}/{name}_a.jpg'); h.image.colorspace_settings.name = 'Non-Color'; g = b.node_tree.nodes.new('ShaderNodeMath'); g.operation = 'GREATER_THAN'; g.inputs[1].default_value = .28; b.node_tree.links.new(h.outputs['Color'], g.inputs[0]); b.node_tree.links.new(g.outputs[0], bs.inputs['Alpha']); me.materials.append(b)
            kinds[name] = (me, a[:, :3].min(0), a[:, :3].max(0))
        me, lo, hi = kinds[name]
        if tag == '-': o = bpy.data.objects.new('p_' + name, me); o.matrix_world = M; sc.collection.objects.link(o)
        c = [M @ Vector((x, y, z)) for x in (lo[0], hi[0]) for y in (lo[1], hi[1]) for z in (lo[2], hi[2])]; L = Vector([min(q[i] for q in c) for i in range(3)]); H = Vector([max(q[i] for q in c) for i in range(3)]); mid = (L + H) / 2; e = .03
        for ax, s in ((0, 1), (0, -1), (1, 1), (1, -1), (2, 1)):
            p = mid.copy(); p[ax] = (H if s > 0 else L)[ax] + s * .035; n = Vector((0, 0, 0)); n[ax] = s; u = Vector((0, 0, 1)) if ax < 2 else Vector((1, 0, 0)); w = n.cross(u); b = len(vs); vs += [tuple(p + u * (i * e) + w * (j * e)) for i, j in ((-1, -1), (-1, 1), (1, 1), (1, -1))]
            q = (b, b + 1, b + 2, b + 3); nn = (Vector(vs[b + 1]) - Vector(vs[b])).cross(Vector(vs[b + 2]) - Vector(vs[b])); fs.append(q if nn.dot(n) > 0 else q[::-1])
    if not fs: return None
    me = bpy.data.meshes.new('plates'); me.from_pydata(vs, [], fs); k = math.ceil(math.sqrt(len(fs))); u = me.uv_layers.new(name='lm')
    for i, p in enumerate(me.polygons):
        for l, (a, b) in zip(p.loop_indices, ((0, 0), (1, 0), (1, 1), (0, 1))): u.data[l].uv = ((i % k + a) / k, (i // k + b) / k)
    m = bpy.data.materials.new('r_white'); m.name = 'r_plate'; m.use_nodes = True; m.node_tree.nodes['Principled BSDF'].inputs['Specular IOR Level'].default_value = 0.; me.materials.append(m); o = bpy.data.objects.new('plates', me); sc.collection.objects.link(o); o['k'] = k; return o
def plates_read(im, k, n):
    """the baked picture of the plates (rows from the top) -> n x 3"""
    c = im.shape[0] // k; b = im[::-1]; return np.array([b[i // k * c + 2:i // k * c + c - 2, i % k * c + 2:i % k * c + c - 2].reshape(-1, 3).mean(0) for i in range(n)])
def unwrap(ob, size):
    me = ob.data; me.uv_layers.new(name='lm'); bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='SELECT')
    bpy.ops.uv.smart_project(angle_limit=math.radians(50), island_margin=2.2 / size, area_weight=0., correct_aspect=False, scale_to_bounds=False, margin_method='ADD', rotate_method='AXIS_ALIGNED')
    bpy.ops.object.mode_set(mode='OBJECT')
def bake(ob, size, samples, layer, sky):
    sc = bpy.context.scene; sc.render.engine = 'CYCLES'; sc.cycles.device = 'CPU'; sc.cycles.samples = samples; sc.cycles.max_bounces = 6; sc.cycles.diffuse_bounces = 5; sc.cycles.sample_clamp_indirect = 4.; sc.cycles.use_adaptive_sampling = False
    im = bpy.data.images.new('lm_' + layer, size, size, float_buffer=True, alpha=False); im.colorspace_settings.name = 'Non-Color'
    for s in ob.material_slots:
        nt = s.material.node_tree; t = nt.nodes.get('bk') or nt.nodes.new('ShaderNodeTexImage'); t.name = 'bk'; t.image = im; nt.nodes.active = t
        bs = nt.nodes['Principled BSDF']; e = MAT[s.material.name[2:].split('.')[0]]['emit']; bs.inputs['Emission Strength'].default_value = e if layer == 'lamp' else 0.
    lo = []
    for kind, p, power, sz, rgb, aim, lay, spread in LIGHTS:
        if lay != layer: continue
        L = bpy.data.lights.new('l', kind); L.energy = power; L.color = rgb
        if kind == 'AREA': L.shape = 'RECTANGLE'; L.size, L.size_y = sz; L.spread = math.radians(spread)
        else: L.shadow_soft_size = sz[0]
        o = bpy.data.objects.new('l', L); o.location = p
        if aim: o.rotation_euler = (Vector(aim) - Vector(p)).to_track_quat('-Z', 'Y').to_euler()
        sc.collection.objects.link(o); lo.append(o)
    w = sc.world or bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True; w.node_tree.nodes['Background'].inputs[0].default_value = (*sky, 1); w.node_tree.nodes['Background'].inputs[1].default_value = 1.
    b = sc.render.bake; b.use_pass_direct = True; b.use_pass_indirect = True; b.use_pass_color = False; b.margin = 3; b.margin_type = 'EXTEND'
    bpy.ops.object.select_all(action='DESELECT'); ob.select_set(True); bpy.context.view_layer.objects.active = ob
    bpy.ops.object.bake(type='DIFFUSE')
    for o in lo: bpy.data.objects.remove(o)
    a = np.empty(size * size * 4, np.float32); im.pixels.foreach_get(a); return a.reshape(size, size, 4)[::-1, :, :3].copy()
def borrow(me, uv, back, size=2048):
    """a strip narrower than two texels (the bevel of an edge) has no light of its own in the picture: it takes that of the biggest face it touches, all of it from the shared edge. loop -> uv"""
    P = {}; info = []
    for p in me.polygons:
        q = uv[list(p.loop_indices)] * size; r = np.roll(q, -1, 0); A = abs((q[:, 0] * r[:, 1] - r[:, 0] * q[:, 1]).sum()) / 2; info.append((A, 2 * A / max(1e-6, np.linalg.norm(q[:, None] - q[None], axis=2).max())))
        for l in p.loop_indices: c = me.vertices[me.loops[l].vertex_index].co; P.setdefault((back[p.index][0], round(c.x, 4), round(c.y, 4), round(c.z, 4)), []).append((p.index, l))
    # points all over the faces that have light of their own, for the thin ones that touch none of them: the nearest that looks the same way
    from scipy.spatial import cKDTree
    pt = []; pf = []; pu = []; pn = []
    for p in me.polygons:
        if info[p.index][1] < 3.: continue
        li = list(p.loop_indices); V3 = np.array([me.vertices[me.loops[l].vertex_index].co for l in li]); U2 = uv[li]; c3 = V3.mean(0); c2 = U2.mean(0); m = min(9, max(1, int(np.linalg.norm(V3.max(0) - V3.min(0)) / .25)))
        for a in range(len(li)):
            for q in range(m):
                for r_ in (.12, .5, .9): t = q / m; e3 = V3[a] * (1 - t) + V3[(a + 1) % len(li)] * t; e2 = U2[a] * (1 - t) + U2[(a + 1) % len(li)] * t; pt.append(e3 + (c3 - e3) * r_); pu.append(e2 + (c2 - e2) * r_); pn.append(p.normal[:])
    tree = cKDTree(np.array(pt)); pu = np.array(pu); pn = np.array(pn)
    def far(p):
        c = np.array(p.center); d, i = tree.query(c, k=48); ok = [q for q, e in zip(i, d) if pn[q] @ np.array(p.normal) > .8 and e < 1.2]; return pu[ok[0]] if ok else None
    out = {}; thin = 0
    for p in me.polygons:
        if info[p.index][1] >= 2.: continue
        thin += 1; keys = [(back[p.index][0], *(round(v, 4) for v in me.vertices[me.loops[l].vertex_index].co)) for l in p.loop_indices]; n = {}
        for k in keys:
            for i, l in P[k]:
                if i != p.index and info[i][1] >= 2. and me.polygons[i].normal.dot(p.normal) > .25: n.setdefault(i, {})[k] = l
        n = {i: v for i, v in n.items() if len(v) >= 2} or n
        if not n:
            q = far(p)
            if q is not None:
                for l in p.loop_indices: out[l] = q
            continue
        i = max(n, key=lambda i: (len(n[i]) >= 2, info[i][0])); v = n[i]; c = uv[list(me.polygons[i].loop_indices)].mean(0)
        for l, k in zip(p.loop_indices, keys):
            if k not in v: k = min(v, key=lambda q: sum((a - b) ** 2 for a, b in zip(q[1:], k[1:])))
            e = uv[v[k]]; d = c - e; out[l] = e + d * min(.5, 1. / size / max(1e-9, np.abs(d).max()))
    print('thin faces', thin, 'corners lit from a neighbour', len(out)); return out
def export(ob, back, out, size=2048):
    """per piece its corners; the lightmap's v runs down like a picture's"""
    me = ob.data; me.calc_loop_triangles(); uv = np.empty(len(me.loops) * 2, np.float32); me.uv_layers['lm'].data.foreach_get('uv', uv); uv = uv.reshape(-1, 2); nr = np.empty(len(me.loops) * 3, np.float32); me.corner_normals.foreach_get('vector', nr); nr = nr.reshape(-1, 3)
    lu_ = borrow(me, uv, back, size)
    rows = {n: [] for n in PIECES}
    for t in me.loop_triangles:
        pn, k, _ = back[t.polygon_index]; pts, m, g, ex = PIECES[pn].f[k]; M = MAT[m]; ls = me.polygons[t.polygon_index].loop_start
        for l in t.loops:
            co = me.vertices[me.loops[l].vertex_index].co; n = nr[l]; q = lu_.get(l, uv[l]); lu = (q[0], 1 - q[1])
            if ex is None:
                if M['emit']: r = (*lu, 70., *M['rgb'])
                else: r = (*lu, (-1. - M['gloss']) if M['tile'] is None else 10. + M['tile'] + min(.95, M['gloss']) * .9, *M['rgb'])
            else:
                e = ex[1][l - ls]
                r = (*e, 40. + ex[2] * .9, *lu, 0.) if ex[0] == 'd' else (*e, 50., ex[2], ex[3], 0.) if ex[0] == 's' else (*e, 60. + ex[2], ex[3], 0., 0.)
            rows[pn].append((*co, *n, *r))
    for pn, p in PIECES.items():
        if pn.startswith('x_'): continue
        gl = []
        for pts, m, g, ex in p.f:
            if not MAT[m]['glass']: continue
            a, b, c = (Vector(q) for q in pts[:3]); n = (b - a).cross(c - a).normalized()
            for i in range(1, len(pts) - 1):
                for q in (pts[0], pts[i], pts[i + 1]): gl.append((*q, *n, 0., 0., -1. - MAT[m]['gloss'], *MAT[m]['rgb']))
        for nm, r in ((pn, rows[pn]), (pn + '_glass', gl)):
            if not r: continue
            a = np.array(r, np.float32); open(f'{out}_{nm}.mesh', 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9)); print('piece', nm, len(a) // 3, 'triangles', flush=True)
