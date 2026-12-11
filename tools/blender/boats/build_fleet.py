"""Builds the working boats and engines of fleet_geo.py in Blender (two levels of detail), renders photos for review
and exports the game meshes.
  blender -b --factory-startup --python build_fleet.py -- OUTDIR [--norender]
OUTDIR gets: fleet.blend, photo_*.jpg, mototopo_hi.mesh / mototopo_lo.mesh, outboard115_hi.mesh / outboard115_lo.mesh
(game mesh format as build_taxi.py: zlib, big-endian; int count, then per vertex pos3 nrm3 uv2 attr4,
attr = (-1-gloss, r, g, b)). The scale photo puts the player's boat and the taxi next to the mototopo, read from the
game's own meshes."""
import bpy, bmesh, math, os, sys, struct, zlib
from mathutils import Vector, Matrix

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import fleet_geo as G

args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
OUT = os.path.abspath(args[0] if args else os.path.join(HERE, 'out'))
RENDER = '--norender' not in args
os.makedirs(OUT, exist_ok=True)
ASSETS = os.path.join(HERE, '../../../app/src/main/assets')

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene

def lin(c): return tuple(x ** 2.2 for x in c)

MATS = {}
def principled(name, srgb, rough=0.4, metal=0.0, coat=0.0, emit=0.0, game_gloss=None, glass=False):
    m = bpy.data.materials.new(name); m.use_nodes = True
    p = m.node_tree.nodes['Principled BSDF']
    p.inputs['Base Color'].default_value = (*lin(srgb), 1)
    p.inputs['Roughness'].default_value = rough
    p.inputs['Metallic'].default_value = metal
    p.inputs['Coat Weight'].default_value = coat
    p.inputs['Coat Roughness'].default_value = 0.05
    if emit:
        p.inputs['Emission Color'].default_value = (*lin(srgb), 1)
        p.inputs['Emission Strength'].default_value = emit
    g = game_gloss if game_gloss is not None else max(1 - rough, coat * 0.85)
    MATS[name] = dict(mat=m, srgb=srgb, gloss=min(0.95, g), glass=glass)
    return m

def grained(name, dark, light, scale=(0.3, 45.0, 45.0), rough=0.4, coat=0.6, game=None, noise=2.0):
    """wood grain or worn paint: noise between two colours (the game gets the average)"""
    m = principled(name, game or tuple((a + b) / 2 for a, b in zip(dark, light)), rough=rough, coat=coat)
    nt = m.node_tree; p = nt.nodes['Principled BSDF']
    tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping')
    mp.inputs['Scale'].default_value = scale
    nz = nt.nodes.new('ShaderNodeTexNoise')
    nz.inputs['Scale'].default_value = noise; nz.inputs['Detail'].default_value = 8.0
    nz.inputs['Roughness'].default_value = 0.62; nz.inputs['Distortion'].default_value = 1.5
    ramp = nt.nodes.new('ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].position = 0.36; ramp.color_ramp.elements[0].color = (*lin(dark), 1)
    ramp.color_ramp.elements[1].position = 0.64; ramp.color_ramp.elements[1].color = (*lin(light), 1)
    nt.links.new(tc.outputs['Object'], mp.inputs['Vector']); nt.links.new(mp.outputs['Vector'], nz.inputs['Vector'])
    nt.links.new(nz.outputs['Fac'], ramp.inputs['Fac']); nt.links.new(ramp.outputs['Color'], p.inputs['Base Color'])
    return m

# mototopo: a working boat, not a yacht. Matte dark green topsides with wear, ochre band, a pale hardwood strake,
# red-brown antifouling, white boot top; painted plywood decks with grime; weathered (not varnished) wood
grained('mt_topsides', (0.16, 0.31, 0.23), (0.21, 0.37, 0.28), scale=(0.6, 6, 6), rough=0.7, coat=0.0, game=(0.18, 0.34, 0.25), noise=3.5)
grained('mt_transom', (0.16, 0.31, 0.23), (0.21, 0.37, 0.28), scale=(6, 0.6, 6), rough=0.7, coat=0.0, game=(0.18, 0.34, 0.25), noise=3.5)
principled('seam', (0.06, 0.13, 0.09), rough=0.7, game_gloss=0.15)
principled('oil', (0.08, 0.08, 0.07), rough=0.2, coat=0.5, game_gloss=0.6)
principled('worn', (0.52, 0.53, 0.48), rough=0.9, game_gloss=0.05)
principled('rust', (0.48, 0.20, 0.06), rough=0.9, game_gloss=0.05)
principled('rust_light', (0.52, 0.30, 0.14), rough=0.9, game_gloss=0.05)
principled('scuff', (0.28, 0.32, 0.28), rough=0.9, game_gloss=0.05)
grained('mt_band', (0.62, 0.40, 0.10), (0.84, 0.58, 0.18), scale=(0.4, 8, 8), rough=0.6, coat=0.0, game=(0.76, 0.5, 0.14), noise=4.0)
grained('antifouling', (0.34, 0.12, 0.08), (0.40, 0.15, 0.10), scale=(1, 1, 1), rough=0.85, coat=0.0, game=(0.37, 0.13, 0.09), noise=1.2)
principled('boot', (0.86, 0.86, 0.82), rough=0.5)
grained('mt_inside', (0.33, 0.35, 0.31), (0.48, 0.49, 0.43), scale=(0.5, 12, 12), rough=0.85, coat=0.0, game=(0.42, 0.43, 0.38), noise=3.0)
grained('cap_wood', (0.27, 0.19, 0.12), (0.38, 0.28, 0.18), scale=(0.3, 45, 45), rough=0.9, coat=0.0, game=(0.33, 0.24, 0.15), )
grained('strake_wood', (0.58, 0.50, 0.38), (0.76, 0.68, 0.54), scale=(0.3, 45, 45), rough=0.7, coat=0.0, game=(0.68, 0.60, 0.47))
grained('deck_paint', (0.36, 0.39, 0.35), (0.42, 0.45, 0.40), scale=(3, 3, 3), rough=0.85, coat=0.0, game=(0.39, 0.42, 0.37), noise=12.0)
grained('hold_floor', (0.20, 0.19, 0.17), (0.34, 0.32, 0.28), scale=(0.3, 30, 30), rough=0.9, coat=0.0, game=(0.28, 0.27, 0.24))
principled('grime', (0.13, 0.12, 0.10), rough=0.95, game_gloss=0.03)
principled('hatch', (0.39, 0.42, 0.37), rough=0.7, game_gloss=0.2)
principled('helm_steel', (0.62, 0.64, 0.66), rough=0.35, metal=0.6, game_gloss=0.55)
principled('screen', (0.18, 0.24, 0.26), rough=0.05, coat=0.8, game_gloss=0.9)
principled('gauge', (0.92, 0.9, 0.84), rough=0.2, coat=1.0)
principled('canvas', (0.80, 0.78, 0.70), rough=0.9, game_gloss=0.05)
principled('canvas_edge', (0.22, 0.24, 0.26), rough=0.8, game_gloss=0.1)
principled('dash', (0.06, 0.06, 0.065), rough=0.5)
principled('black', (0.03, 0.03, 0.03), rough=0.5)
principled('rubber', (0.03, 0.03, 0.03), rough=0.85, game_gloss=0.06)
principled('rope', (0.80, 0.74, 0.58), rough=0.9, game_gloss=0.05)
principled('chrome', (0.88, 0.89, 0.91), rough=0.15, metal=1.0, game_gloss=0.85)
principled('prop_steel', (0.70, 0.66, 0.55), rough=0.3, metal=1.0, game_gloss=0.7)
principled('crane', (0.88, 0.62, 0.08), rough=0.5, coat=0.0)
principled('crane_dark', (0.12, 0.12, 0.13), rough=0.5)
principled('lamp', (1.0, 0.98, 0.9), rough=0.05, emit=1.5, game_gloss=0.9)
principled('lamp_red', (0.95, 0.08, 0.06), rough=0.1, emit=2.0, game_gloss=0.8)
principled('lamp_green', (0.08, 0.85, 0.25), rough=0.1, emit=2.0, game_gloss=0.8)
grained('pallet', (0.55, 0.42, 0.26), (0.72, 0.58, 0.38), scale=(0.3, 30, 30), rough=0.85, coat=0.0, game=(0.64, 0.5, 0.32))
principled('crate_red', (0.52, 0.14, 0.11), rough=0.7)
principled('crate_yellow', (0.70, 0.58, 0.18), rough=0.7)
principled('bottle', (0.22, 0.14, 0.06), rough=0.15, coat=0.4)
principled('post_paint', (0.55, 0.57, 0.58), rough=0.6, game_gloss=0.25)
principled('strap', (0.95, 0.48, 0.08), rough=0.6)
principled('shrink', (0.62, 0.74, 0.86), rough=0.08, coat=1.0, game_gloss=0.85)
principled('gas', (0.15, 0.32, 0.72), rough=0.4, coat=0.2)
principled('carton', (0.66, 0.5, 0.32), rough=0.9, game_gloss=0.05)
principled('tarp', (0.14, 0.36, 0.20), rough=0.8, game_gloss=0.1)
principled('plate_white', (0.93, 0.93, 0.90), rough=0.4)
principled('plate_text', (0.02, 0.02, 0.02), rough=0.5)
# outboard: gloss black top cowl, satin grey lower cowl (apron), silver split line, dark grey cast leg
principled('ob_cowl', (0.56, 0.56, 0.565), rough=0.32, metal=0.5, coat=0.35, game_gloss=0.65)     # Yamaha grey (metallic)
principled('ob_lower', (0.5, 0.5, 0.505), rough=0.4, metal=0.45, coat=0.2, game_gloss=0.5)
principled('ob_seam', (0.05, 0.05, 0.055), rough=0.6, game_gloss=0.2)
principled('ob_stripe', (0.72, 0.73, 0.76), rough=0.25, metal=0.8, game_gloss=0.7)
principled('ob_leg', (0.5, 0.5, 0.505), rough=0.35, metal=0.5, coat=0.3, game_gloss=0.6)     # the gearcase in the same grey
principled('ob_bracket', (0.46, 0.46, 0.47), rough=0.45, metal=0.4, game_gloss=0.4)
principled('anode', (0.62, 0.62, 0.6), rough=0.7, metal=0.6, game_gloss=0.2)
principled('prop_black', (0.62, 0.63, 0.65), rough=0.2, metal=0.9, game_gloss=0.85)
principled('decal_white', (0.95, 0.95, 0.94), rough=0.3)

def make_coll(name):
    c = bpy.data.collections.new(name); scene.collection.children.link(c); return c

def obj_from_part(p, coll, lod):
    me = bpy.data.meshes.new(p.name or 'part')
    me.from_pydata(p.v, [], p.f)
    names = sorted(set(p.m))
    for n in names: me.materials.append(MATS[n]['mat'])
    idx = {n: i for i, n in enumerate(names)}
    for poly, mn in zip(me.polygons, p.m): poly.material_index = idx[mn]
    bm = bmesh.new(); bm.from_mesh(me)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    if p.name == 'mt_hull':
        # the painted bands follow the waterline exactly: cut the hull along the band heights, then paint by height
        # (per-quad painting made a staircase where the forefoot rises through the bands)
        for zc in (0.06, 0.13):
            g = bm.verts[:] + bm.edges[:] + bm.faces[:]
            bmesh.ops.bisect_plane(bm, geom=g, plane_co=(0, 0, zc), plane_no=(0, 0, 1))
        mi = {n: i for i, n in enumerate(names)}
        for fc in bm.faces:
            z = fc.calc_center_median().z; cur = names[fc.material_index]
            if cur in ('mt_band',): continue
            if z < 0.06: fc.material_index = mi['antifouling']
            elif z < 0.13: fc.material_index = mi['boot']
            elif cur in ('antifouling', 'boot'): fc.material_index = mi['mt_transom' if abs(fc.normal.x) > 0.9 else 'mt_topsides']
    bm.to_mesh(me); bm.free()
    if p.smooth:
        me.shade_smooth(); me.set_sharp_from_angle(angle=math.radians(p.sharp))
    else:
        me.shade_flat()
    ob = bpy.data.objects.new(f'{p.name}_{lod}', me); coll.objects.link(ob)
    if p.bevel and lod == 'hi':
        b = ob.modifiers.new('bevel', 'BEVEL'); b.width = p.bevel; b.segments = 2; b.limit_method = 'ANGLE'
    return ob

TEXT_ROT = {1: Matrix(((-1, 0, 0), (0, 0, 1), (0, 1, 0))), -1: Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0)))}
def text(coll, body, size, loc, sg, mat='plate_text', name='txt', rot=None):
    cu = bpy.data.curves.new(name, 'FONT')
    cu.body = body; cu.align_x = 'CENTER'; cu.align_y = 'CENTER'; cu.size = size; cu.extrude = 0.0
    try: cu.font = bpy.data.fonts.load('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf')
    except Exception: pass
    cu.materials.append(MATS[mat]['mat'])
    t = bpy.data.objects.new(name, cu); coll.objects.link(t)
    t.matrix_world = Matrix.Translation(loc) @ (rot if rot is not None else TEXT_ROT[sg]).to_4x4()
    return t

def mt_side_y(x, z):
    pts = G.mt_section(x, 8, 8, 5)
    best = pts[-1]
    for (y0, z0), (y1, z1) in zip(pts, pts[1:]):
        if z0 <= z <= z1 and z1 > z0:
            return y0 + (y1 - y0) * (z - z0) / (z1 - z0)
    return best[0]

def build_mototopo(lod):
    coll = make_coll(f'mototopo_{lod}')
    for p in G.mototopo(lod): obj_from_part(p, coll, lod)
    # registration on both bow sides: a white plate with VE and the number, painted on
    x, z = G.MT_REG['x'], G.MT_REG['z']
    for sg in (1, -1) if lod == 'hi' else ():
        y = sg * (mt_side_y(x, z) + 0.012)
        pl = G.Part('reg', smooth=False)
        hw, hh = 0.42, 0.11
        pts = [(x - hw, y, z - hh), (x + hw, y, z - hh), (x + hw, y, z + hh), (x - hw, y, z + hh)]
        pl.poly(pts, 'plate_white', flip=(sg < 0))
        obj_from_part(pl, coll, lod)
        if lod == 'hi':
            text(coll, 'VE 3184', 0.15, (x, y + sg * 0.004, z), sg, name=f'reg_{sg}')
    return coll

def build_outboard(lod, x0=0.0, y0=0.0, z0=0.0, coll=None, tag=''):
    coll = coll or make_coll(f'outboard115_{lod}{tag}')
    obs = []
    for p in G.outboard(lod):
        p.v = [(v[0] + x0, v[1] + y0, v[2] + z0) for v in p.v]
        obs.append(obj_from_part(p, coll, lod))
    sx, sz, ss = G.OB_DECALS['side']; bx, bz, bs = G.OB_DECALS['back']
    for sg in (1, -1):
        # flat text on a curved cowl: stand it off the widest point under it, or the middle sinks in ("1 5")
        w = max(G.ob_cowl_section(min(1.0, max(0.0, (-sx - 0.08 + dx) / G.OB_CL)), lod)[0] for dx in (-0.12, -0.06, 0.0, 0.06, 0.12)) + 0.004
        text(coll, '115', ss, (x0 + sx, y0 + sg * (w + 0.0012), z0 + sz), sg, mat='decal_white', name=f'hp_{sg}{tag}')
        if lod == 'hi':
            text(coll, 'FOUR STROKE', ss * 0.28, (x0 + sx, y0 + sg * (w + 0.0012), z0 + sz - ss * 0.75), sg, mat='decal_white', name=f'fs_{sg}{tag}')
    # on the back of the cowl, facing aft
    tb, _, _ = G.ob_cowl_section(1.0, lod)
    back = Matrix(((0, 0, -1), (-1, 0, 0), (0, 1, 0)))
    text(coll, '115', bs, (x0 + bx - 0.0115, y0, z0 + bz), 1, mat='decal_white', name=f'hp_back{tag}', rot=back)
    return coll

coll_mt_hi = build_mototopo('hi')
coll_mt_lo = build_mototopo('lo')
coll_ob_hi = build_outboard('hi')
coll_ob_lo = build_outboard('lo')
bpy.context.view_layer.update()

# ---------------------------------------------------------------- export (game)
def export(colls, path):
    dg = bpy.context.evaluated_depsgraph_get()
    buf = bytearray(); count = 0
    for coll in colls:
        for ob in coll.objects:
            if ob.type not in ('MESH', 'FONT') or ob.hide_render: continue
            ev = ob.evaluated_get(dg)
            me = bpy.data.meshes.new_from_object(ev)
            me.transform(ob.matrix_world)
            bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
            me.calc_loop_triangles()
            cn = me.corner_normals
            props = []
            for m in me.materials:
                info = MATS.get(m.name.split('.')[0]) if m else None
                props.append(info or dict(srgb=(0.7, 0.7, 0.7), gloss=0.2, glass=False))
            if not props: props = [dict(srgb=(0.7, 0.7, 0.7), gloss=0.2, glass=False)]
            for t in me.loop_triangles:
                info = props[min(t.material_index, len(props) - 1)]
                c = info['srgb']; attr = (-1.0 - info['gloss'], c[0], c[1], c[2])
                for li in t.loops:
                    v = me.vertices[me.loops[li].vertex_index].co; n = cn[li].vector
                    buf += struct.pack('>12f', v.x, v.y, v.z, n.x, n.y, n.z, 0.0, 0.0, *attr); count += 1
            bpy.data.meshes.remove(me)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', count) + bytes(buf), 9))
    print('EXPORT', os.path.basename(path), count, 'verts')

export([coll_mt_hi], os.path.join(OUT, 'mototopo_hi.mesh'))
export([coll_mt_lo], os.path.join(OUT, 'mototopo_lo.mesh'))
export([coll_ob_hi], os.path.join(OUT, 'outboard115_hi.mesh'))
export([coll_ob_lo], os.path.join(OUT, 'outboard115_lo.mesh'))

# ---------------------------------------------------------------- the game's own meshes, for the scale photo
GAME = {}
def game_mesh(path, name, coll, scale=1.0, off=(0, 0, 0), stretch=None):
    try: d = zlib.decompress(open(path, 'rb').read())
    except Exception as e:
        print('no', path, e); return None
    c = struct.unpack('>i', d[:4])[0]
    f = struct.unpack('>%df' % (c * 12), d[4:4 + c * 48])
    verts = []; faces = []; cols = []
    for i in range(c):
        v = f[i * 12:(i + 1) * 12]
        x, y = v[0], v[1]
        z = v[2]
        if stretch and not (x < 0.02 and abs(y) < 0.24):      # the player's hull, as the game stretches it
            x = x * stretch[0] if x > 0 else x; y = y * stretch[1]
        elif stretch:                                          # its outboard, grown about the tilt tube (Boat.EK)
            x = -0.08 + (x + 0.08) * 1.3; y = y * 1.3; z = 0.55 + (z - 0.55) * 1.3
        verts.append((x * scale + off[0], y * scale + off[1], z * scale + off[2]))
        if i % 3 == 2: faces.append((i - 2, i - 1, i))
        cols.append((max(0, v[9]), max(0, v[10]), max(0, v[11])))
    me = bpy.data.meshes.new(name); me.from_pydata(verts, [], faces)
    ca = me.color_attributes.new('col', 'FLOAT_COLOR', 'POINT')
    for i, cc in enumerate(cols): ca.data[i].color = (*lin(cc), 1)
    mat = bpy.data.materials.new(name + '_m'); mat.use_nodes = True
    nt = mat.node_tree; at = nt.nodes.new('ShaderNodeVertexColor'); at.layer_name = 'col'
    nt.links.new(at.outputs['Color'], nt.nodes['Principled BSDF'].inputs['Base Color'])
    nt.nodes['Principled BSDF'].inputs['Roughness'].default_value = 0.35
    me.materials.append(mat); me.shade_flat()
    ob = bpy.data.objects.new(name, me); coll.objects.link(ob)
    return ob

coll_cmp = make_coll('confronto')
PLAYER_SCALE = 0.75; TAXI_SCALE = 0.95
# in a row towards the camera (which looks from -y): the player's boat in front, the taxi, the mototopo behind
CMP_MT_X = 0.0
PLAYER_KX, PLAYER_KY = 1.65, 1.32
game_mesh(os.path.join(ASSETS, 'boat.mesh'), 'player', coll_cmp, PLAYER_SCALE, (-2.22 * PLAYER_KX * PLAYER_SCALE - 22.0, 0, 0), (PLAYER_KX, PLAYER_KY))
game_mesh(os.path.join(ASSETS, 'live/taxi_hi.mesh'), 'taxi', coll_cmp, TAXI_SCALE, (-13.2, 0, 0))
game_mesh(os.path.join(ASSETS, 'live/taxi_hi_glass.mesh'), 'taxi_glass', coll_cmp, TAXI_SCALE, (-13.2, 0, 0))
# a 1.8 m person standing on a float in front of them, and a 1 m grid on the back wall
fig = G.Part('figure', smooth=True)
G.cyl('', (-26.8, -2.0, 0.0), (-26.8, -2.0, 1.55), 0.17, 'black', segs=12, part=fig)
G.revolve('', [(0, 0), (0, 0.12), (0.12, 0.12), (0.24, 0)], (-26.8, -2.0, 1.56), 'black', segs=12, axis='z', part=fig)
obj_from_part(fig, coll_cmp, 'hi')
grid = G.Part('grid', smooth=False)
for k in range(0, 5):
    G.box('', (-10.5, 3.0, k * 1.0), (18.0, 0.01, 0.006), 'black', part=grid)
obj_from_part(grid, coll_cmp, 'hi')
for k, lab in enumerate(['0 m', '1 m', '2 m', '3 m', '4 m']):
    text(coll_cmp, lab, 0.22, (-28.4, 3.0 - 0.02, k * 1.0 + 0.12), -1, mat='black', name=f'grid_{k}')
coll_cmp.hide_render = True

# ---------------------------------------------------------------- scene: sky, sun, water, cameras
world = bpy.data.worlds.new('sky'); scene.world = world; world.use_nodes = True
wn = world.node_tree.nodes; bg = wn['Background']
sky = wn.new('ShaderNodeTexSky'); sky.sky_type = 'HOSEK_WILKIE'; sky.turbidity = 2.2; sky.ground_albedo = 0.3
SUN = Vector((0.55, -0.45, 0.70)).normalized()
sky.sun_direction = SUN
world.node_tree.links.new(sky.outputs['Color'], bg.inputs['Color']); bg.inputs['Strength'].default_value = 0.85
sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN')); scene.collection.objects.link(sun)
sun.data.energy = 4.0; sun.data.angle = math.radians(1.0)
sun.rotation_euler = SUN.to_track_quat('Z', 'Y').to_euler()

water_m = principled('water', (0.09, 0.30, 0.27), rough=0.07)
nt = water_m.node_tree; p = nt.nodes['Principled BSDF']
p.inputs['Alpha'].default_value = 0.9
wtc = nt.nodes.new('ShaderNodeTexCoord'); wmp = nt.nodes.new('ShaderNodeMapping'); wmp.inputs['Scale'].default_value = (1.0, 2.2, 1.0)
nz = nt.nodes.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 2.6; nz.inputs['Detail'].default_value = 9; nz.inputs['Roughness'].default_value = 0.6
nt.links.new(wtc.outputs['Object'], wmp.inputs['Vector']); nt.links.new(wmp.outputs['Vector'], nz.inputs['Vector'])
bump = nt.nodes.new('ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.7; bump.inputs['Distance'].default_value = 0.12
nt.links.new(nz.outputs['Fac'], bump.inputs['Height']); nt.links.new(bump.outputs['Normal'], p.inputs['Normal'])
wme = bpy.data.meshes.new('water'); wme.from_pydata([(-90, -90, 0), (90, -90, 0), (90, 90, 0), (-90, 90, 0)], [], [(0, 1, 2, 3)])
wme.materials.append(water_m)
water = bpy.data.objects.new('water', wme); scene.collection.objects.link(water)
floor_m = principled('studio_floor', (0.78, 0.79, 0.80), rough=0.8)
fme = bpy.data.meshes.new('floor'); fme.from_pydata([(-90, -90, -1.2), (90, -90, -1.2), (90, 90, -1.2), (-90, 90, -1.2)], [], [(0, 1, 2, 3)])
fme.materials.append(floor_m)
floor = bpy.data.objects.new('floor', fme); scene.collection.objects.link(floor)

cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); scene.collection.objects.link(cam); scene.camera = cam
def aim(loc, target, lens):
    cam.location = loc; cam.data.lens = lens
    d = Vector(target) - Vector(loc)
    cam.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()

bpy.ops.wm.save_as_mainfile(filepath=os.path.join(OUT, 'fleet.blend'))

if RENDER:
    r = scene.render
    r.engine = 'CYCLES'; scene.cycles.device = 'CPU'; scene.cycles.samples = 48
    scene.cycles.use_denoising = True
    try: scene.cycles.denoiser = 'OPENIMAGEDENOISE'
    except Exception: pass
    r.resolution_x, r.resolution_y = 1280, 800
    r.image_settings.file_format = 'JPEG'; r.image_settings.quality = 86
    ALL = [coll_mt_hi, coll_mt_lo, coll_ob_hi, coll_ob_lo, coll_cmp]
    VIEWS = [  # name, camera, target, lens, water, collections shown
        ('mt1_tre_quarti_prua', (15.5, 11.0, 6.0), (0.3, 0, 0.6), 36, True, [coll_mt_hi]),
        ('mt2_tre_quarti_poppa', (-15.0, -10.5, 5.5), (-1.0, 0, 0.6), 36, True, [coll_mt_hi]),
        ('mt3_fianco', (0.0, -26.0, 1.2), (0.0, 0, 0.4), 45, False, [coll_mt_hi]),
        ('mt4_dall_alto', (0.0, 0.02, 24.0), (0.0, 0, 0.0), 40, False, [coll_mt_hi]),
        ('mt5_plancia_gru', (-7.4, 3.8, 3.4), (-3.4, -0.2, 1.0), 30, True, [coll_mt_hi]),
        ('mt6_semplice', (15.5, 11.0, 6.0), (0.3, 0, 0.6), 36, True, [coll_mt_lo]),
        ('ob1_tre_quarti_poppa', (-3.4, -2.5, 1.1), (-0.4, 0, 0.05), 50, False, [coll_ob_hi]),
        ('ob2_fianco', (-0.35, -5.2, 0.1), (-0.35, 0, 0.0), 50, False, [coll_ob_hi]),
        ('ob3_dietro', (-3.6, 0.0, 0.9), (-0.6, 0, 0.3), 60, False, [coll_ob_hi]),
        ('cf1_confronto_scala', (-10.0, -60.0, 1.6), (-10.0, 0.0, 1.6), 'ORTHO', False, [coll_cmp, coll_mt_hi]),
    ]
    only = os.environ.get('FLEET_VIEWS')
    for name, loc, tgt, lens, wat, show in VIEWS:
        if only and not any(name.startswith(o) for o in only.split(',')): continue
        for c in ALL: c.hide_render = c not in show
        water.hide_render = not wat; floor.hide_render = wat
        if lens == 'ORTHO':
            cam.data.type = 'ORTHO'; cam.data.ortho_scale = 38.5; aim(loc, tgt, 50)
        else:
            cam.data.type = 'PERSP'; aim(loc, tgt, lens)
        r.filepath = os.path.join(OUT, f'photo_{name}.jpg')
        bpy.ops.render.render(write_still=True)
        print('RENDERED', name, flush=True)
