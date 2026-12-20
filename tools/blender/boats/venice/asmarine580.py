"""AS Marine 580 Open - the modern Italian day boat (5.80 m x 2.25 m) with the plumb, straight-up bow and a flush teak deck.
Modelled from scratch in the box-modelling way, with Blender's own mesh operators: the plan outline of the deck is a
single n-gon; it is extruded straight down (plumb topsides with a little flare), the bottom ring is filled, cut up and
pushed down into a deep V that rises to the plumb forefoot, and a bevel rounds the deck edge and the chine. Anthracite
topsides with a white boot top, a flush deck of teak planks with black seams, the low centre console in white with a
teak top, the big aft sun bed over the engine well, the bow lounge, minimal stainless, hidden pop-up cleats.
  python3 asmarine580.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
import bpy, bmesh
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.80
XT, XB = -2.85, 2.95
DECKZ = 0.72

def ss(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)

S.reset()
M = S.mat
M('anthracite', (0.14, 0.15, 0.16), rough=0.10, coat=1.0, gloss=0.92)
M('white', (0.95, 0.95, 0.94), rough=0.15, coat=0.9)
M('bottom', (0.92, 0.92, 0.90), rough=0.35)
M('teak', (0.56, 0.38, 0.20), rough=0.55, grain=((0.43, 0.27, 0.13), (0.67, 0.48, 0.28), (0.3, 45, 45)))
M('seam', (0.03, 0.03, 0.03), rough=0.6)
M('steel', (0.88, 0.89, 0.91), rough=0.07, metal=1.0, gloss=0.95)
M('cush', (0.90, 0.88, 0.82), rough=0.5, coat=0.15)
M('cush_d', (0.30, 0.31, 0.32), rough=0.5, coat=0.15)
M('glass', (0.20, 0.22, 0.24), rough=0.02, alpha=0.45, gloss=0.95, glass=True)
M('dash', (0.05, 0.05, 0.055), rough=0.5)
M('screen', (0.02, 0.05, 0.08), rough=0.05, coat=1.0, emit=0.2)
M('black', (0.03, 0.03, 0.03), rough=0.4)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('asmarine580')

# ---------------------------------------------------------------- plan outline of the deck: wide, square-ish stern, a
# straight fine entry to the plumb bow
def half_beam(x):
    t = ss(-0.6, XB, x)
    return 1.12 * (1 - t ** 1.45) ** 0.70 * (0.95 + 0.05 * ss(XT, -1.5, x)) + 0.004
N = 90
xs = [XT + (XB - XT) * (0.5 - 0.5 * math.cos(math.pi * k / N)) for k in range(N + 1)]
outline = [(x, half_beam(x)) for x in xs] + [(x, -half_beam(x)) for x in reversed(xs[:-1])]
bm = bmesh.new()
verts = [bm.verts.new((x, y, DECKZ)) for (x, y) in outline]
# drop the duplicate tip vertex on the starboard run start
deck_face = bm.faces.new(verts[:-1] if (verts[-1].co - verts[0].co).length < 1e-6 else verts)
# extrude the outline down: the topsides
ext = bmesh.ops.extrude_face_region(bm, geom=[deck_face])
new_verts = [e for e in ext['geom'] if isinstance(e, bmesh.types.BMVert)]
def keel_z(x): return -0.32 + 0.62 * ss(0.8, XB, x) ** 1.8          # rises to the plumb forefoot
def chine_z(x): return 0.02 + 0.18 * ss(0.8, XB, x) ** 1.6
for v in new_verts:
    x, y = v.co.x, v.co.y
    v.co.z = chine_z(x)
    v.co.y = y * 0.955                       # the topsides flare out going up (the chine sits inside the deck edge)
top = verts[:-1] if (verts[-1].co - verts[0].co).length < 1e-6 else verts
try: bm.faces.new(top)
except ValueError: pass
bm.normal_update()
# the original deck face is now at the bottom of the extrusion: find the face made of the new verts (the bottom) and
# cut it into a grid, then push its inside down into the V
bottom = [f for f in bm.faces if all(v in new_verts for v in f.verts)]
bmesh.ops.triangulate(bm, faces=bottom)
bottom = [f for f in bm.faces if all(v in new_verts for v in f.verts)]
edges = list({e for f in bottom for e in f.edges})
bmesh.ops.subdivide_edges(bm, edges=edges, cuts=4, use_grid_fill=True)
bmesh.ops.beautify_fill(bm, faces=[f for f in bm.faces if all(abs(v.co.z - chine_z(v.co.x)) < 0.002 or v.co.z < chine_z(v.co.x) for v in f.verts) and f.normal.z < -0.5], edges=[])
for v in bm.verts:
    x, y, z = v.co
    if abs(z - chine_z(x)) < 1e-4 or z < chine_z(x) - 1e-4:
        hb = half_beam(x) * 0.955
        f = min(1.0, abs(y) / max(hb, 1e-3))
        if f < 0.999:
            # deep V with a slight convexity
            v.co.z = keel_z(x) + (chine_z(x) - keel_z(x)) * (f * (1 + 0.10 * (1 - f)))
bm.normal_update()
bmesh.ops.recalc_face_normals(bm, faces=bm.faces[:])
me = bpy.data.meshes.new('hull'); bm.to_mesh(me); bm.free()
# materials: deck (top) teak-coloured base under the planks, topsides anthracite with a white boot top, bottom white
for nm in ('anthracite', 'white', 'bottom', 'teak'): me.materials.append(S.MATS[nm]['mat'])
for p in me.polygons:
    c = p.center
    if p.normal.z > 0.9 and c.z > DECKZ - 0.01: p.material_index = 3
    elif c.z < 0.0 or (p.normal.z < -0.3): p.material_index = 2
    elif c.z < 0.10: p.material_index = 1
    else: p.material_index = 0
me.shade_smooth(); me.set_sharp_from_angle(angle=math.radians(30))
hull = bpy.data.objects.new('hull', me); C.objects.link(hull)
bv = hull.modifiers.new('bevel', 'BEVEL'); bv.width = 0.035; bv.segments = 4; bv.limit_method = 'ANGLE'; bv.angle_limit = math.radians(35)
wn = hull.modifiers.new('wn', 'WEIGHTED_NORMAL')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

def rod(pts, r, mt, segs=10, closed=False, name='rod'):
    vs = [Vector(p) for p in pts]; nP = len(vs); prev = None; rings = []
    for i in range(nP):
        a = vs[(i - 1) % nP] if closed else vs[max(i - 1, 0)]; b = vs[(i + 1) % nP] if closed else vs[min(i + 1, nP - 1)]
        t = (b - a).normalized()
        if prev is None:
            ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0)); prev = t.cross(ref).cross(t).normalized()
        nrm = (prev - t * prev.dot(t)).normalized(); prev = nrm; bi = t.cross(nrm)
        rings.append([tuple(vs[i] + r * (math.cos(2 * math.pi * k / segs) * nrm + math.sin(2 * math.pi * k / segs) * bi)) for k in range(segs)])
    if closed: rings.append(rings[0])
    v, f = [], []
    quads(v, f, rings, closed=True)
    if not closed:
        c0 = len(v); v.append(tuple(pts[0])); c1 = len(v); v.append(tuple(pts[-1])); last = (len(rings) - 1) * segs
        for k in range(segs): f.append((c0, (k + 1) % segs, k)); f.append((c1, last + k, last + (k + 1) % segs))
    return S.obj(name, v, f, mt, C, sharp=70.0)

def block(name, c, h, mt, bev=0.02):
    x, y, z = c; a, b, d = h
    v = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

# flush teak deck: planks that follow the curve of the deck edge (sprung decking), with black seams between
TOP = DECKZ + 0.004
for k in range(14):
    inset0 = 0.06 + k * 0.075; inset1 = inset0 + 0.068
    for side in (1, -1):
        rr = []
        for x in [XT + 0.08 + (XB - 0.15 - XT - 0.08) * q / 80 for q in range(81)]:
            hb = half_beam(x)
            a, b = hb - inset0, hb - inset1
            if b < 0.0: continue
            rr.append([(x, side * a, TOP), (x, side * b, TOP)])
        if len(rr) > 1:
            v, f = [], []; quads(v, f, rr, flip=(side < 0)); S.obj('plank', v, f, 'teak', C, smooth=False, solidify=0.006)
# king plank and the margin board at the edge
v, f = [], []
quads(v, f, [[(x, 0.05, TOP + 0.001), (x, -0.05, TOP + 0.001)] for x in [XT + 0.08 + (XB - 0.15 - XT - 0.08) * q / 80 for q in range(81)]], flip=True)
S.obj('king', v, f, 'teak', C, smooth=False, solidify=0.008)
# the open cockpit is not cut (the 580 is flush-decked): seating stands on the deck
# console: white, square with rounded edges, a teak top, a tall smoked screen, the wheel; a leaning post with a cushion
CX = 0.35
block('console', (CX, 0, TOP + 0.42), (0.30, 0.34, 0.42), 'white', 0.06)
block('console_top', (CX - 0.02, 0, TOP + 0.86), (0.32, 0.36, 0.02), 'teak', 0.01)
block('dash', (CX - 0.18, 0, TOP + 0.82), (0.10, 0.30, 0.004), 'dash', 0.003)
block('mfd', (CX - 0.15, 0.10, TOP + 0.83), (0.07, 0.11, 0.003), 'screen', 0.002)
ws = []
for q in range(2):
    ws.append([(CX + 0.18 - q * 0.10, 0.34 * (1 - 2 * k / 8), TOP + 0.88 + q * 0.36) for k in range(9)])
gv, gf = [], []; quads(gv, gf, ws); S.obj('screen', gv, gf, 'glass', C, solidify=0.010)
wc = (CX - 0.45, -0.08, TOP + 0.88)
rod([(wc[0] - 0.17 * math.sin(a) * 0.5, wc[1] + 0.17 * math.cos(a), wc[2] + 0.17 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.016, 'black', 10, True, 'wheel')
rod([wc, (CX - 0.30, -0.08, TOP + 0.82)], 0.024, 'steel', 12, name='hub')
rod([(CX - 0.30, 0.26, TOP + 0.75), (CX - 0.40, 0.28, TOP + 0.90)], 0.010, 'steel', 8, name='throttle')
block('post', (CX - 0.95, 0, TOP + 0.36), (0.20, 0.40, 0.36), 'white', 0.05)
block('post_cush', (CX - 0.95, 0, TOP + 0.76), (0.22, 0.42, 0.05), 'cush', 0.045)
block('post_back', (CX - 1.14, 0, TOP + 0.98), (0.04, 0.40, 0.16), 'cush', 0.04)
# the big aft sun bed over the engine well, in two cushions, with a dark welt; a step-down swim platform
for k, (x0, x1) in enumerate(((XT + 0.10, -1.55), (-1.55, -0.95))):
    hb = half_beam((x0 + x1) / 2) - 0.12
    block('sunbed_base', ((x0 + x1) / 2, 0, TOP + 0.12), ((x1 - x0) / 2, hb, 0.12), 'white', 0.04)
    block('sunbed', ((x0 + x1) / 2, 0, TOP + 0.29), ((x1 - x0) / 2 - 0.005, hb - 0.01, 0.055), 'cush', 0.05)
    block('sunbed_welt', ((x0 + x1) / 2, 0, TOP + 0.235), ((x1 - x0) / 2, hb, 0.008), 'cush_d', 0.006)
# bow lounge: a C of cushions on the foredeck, a small table
for s in (1, -1):
    block('bow_seat', (1.75, s * (half_beam(1.75) - 0.30), TOP + 0.14), (0.45, 0.16, 0.14), 'white', 0.04)
    block('bow_cush', (1.75, s * (half_beam(1.75) - 0.30), TOP + 0.32), (0.45, 0.16, 0.05), 'cush', 0.045)
block('bow_front', (2.32, 0, TOP + 0.14), (0.12, half_beam(2.32) - 0.12, 0.14), 'white', 0.04)
block('bow_front_c', (2.32, 0, TOP + 0.32), (0.12, half_beam(2.32) - 0.12, 0.05), 'cush', 0.045)
rod([(1.75, 0, TOP), (1.75, 0, TOP + 0.55)], 0.035, 'steel', 12, name='table_leg')
block('table', (1.75, 0, TOP + 0.57), (0.30, 0.22, 0.015), 'teak', 0.01)
# stainless: a low rail aft, flush pop-up cleats, the bow light set in the stem, side lights in the topsides
for s in (1, -1):
    pts = [(x, s * (half_beam(x) - 0.04), TOP + 0.22) for x in [XT + 0.15 + 0.8 * k / 8 for k in range(9)]]
    rod([(pts[0][0], pts[0][1], TOP)] + pts + [(pts[-1][0], pts[-1][1], TOP)], 0.012, 'steel', 8, name='aft_rail')
    for x in (2.5, 0.0, XT + 0.25):
        block('popup_cleat', (x, s * (half_beam(x) - 0.06), TOP + 0.006), (0.06, 0.015, 0.004), 'steel', 0.003)
    block('side_light', (2.55, s * (half_beam(2.55) * 0.97 + 0.004), DECKZ - 0.08), (0.06, 0.004, 0.012), 'lamp_r' if s > 0 else 'lamp_g', 0.003)
block('bow_light', (XB - 0.06, 0, DECKZ - 0.05), (0.02, 0.02, 0.012), 'lamp_w', 0.004)
block('swim', (XT - 0.25, 0, 0.30), (0.25, 0.95, 0.04), 'white', 0.03)
for k in range(10):
    block('swim_teak', (XT - 0.25, -0.86 + k * 0.19, 0.345), (0.24, 0.085, 0.005), 'teak', 0.003)
block('ob_bracket', (XT - 0.12, 0, 0.50), (0.12, 0.24, 0.16), 'anthracite', 0.03)
rod([(XT + 0.30, -0.85, TOP), (XT + 0.30, -0.85, TOP + 0.85)], 0.01, 'steel', 8, name='stern_pole')
block('stern_lamp', (XT + 0.30, -0.85, TOP + 0.88), (0.022, 0.022, 0.032), 'lamp_w', 0.014)

S.export(C, os.path.join(OUT, 'asmarine580'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'asmarine580', L)
