"""Builds the five boat workshops of GTACTV ("officine") into game meshes.

  python3 build.py SOURCE.blend OUTDIR [--only id[,id]] [--nobake] [--norender] [--samples N]

The first three are the artist's (GTACTV-Cantieri-v3.blend, collections COLOMBUOLA, OFFICINA MERCATO, DARSENA 27):
their buildings, cranes and colours are kept; the character, the 3D mock-up of the menu, the stray materials and the
moving parts (the game animates doors, slings and cables itself) are removed; then every corner gets dressed. The last two
are new and built here in the same frame and the same style. Common frame of all five (metres): the water at z = 0,
the boat comes in from -x through the door at x = DOOR_X and stops at the berth (x = 0, y = 0) heading +x; y across.
Per workshop: <id>_hi.mesh, <id>_lo.mesh, <id>_hi_glass.mesh, <id>_lo_glass.mesh, <id>_shafts.mesh, <id>.txt (layout)
and photos (the phone's view: baked light x texture)."""
import sys, os, math, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import bpy
args = [a for a in sys.argv[1:] if not a.startswith('--')]
SRC = os.path.abspath(args[0]); OUT = os.path.abspath(args[1]); os.makedirs(OUT, exist_ok=True)
def opt(name, default=None):
    for i, a in enumerate(sys.argv):
        if a == name and i + 1 < len(sys.argv): return sys.argv[i + 1]
    return default
ONLY = opt('--only'); SAMPLES = int(opt('--samples', '48'))
BAKE = '--nobake' not in sys.argv; RENDER = '--norender' not in sys.argv

import lib, props as P, dress as D
from lib import *

def add_light(kind, loc, energy, size=0.5, color=(1, 0.88, 0.7), aim=None, spot=50):
    L_ = bpy.data.lights.new('l', kind); L_.energy = energy; L_.color = color
    if kind == 'AREA': L_.size = size
    if kind == 'SPOT': L_.spot_size = math.radians(spot); L_.spot_blend = 0.6
    if kind in ('POINT', 'SPOT'): L_.shadow_soft_size = size
    o = bpy.data.objects.new('l', L_); bpy.context.scene.collection.objects.link(o); o.location = loc
    if aim is not None: o.rotation_euler = (Vector(aim) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
    return o

def floor_height(x, y):
    sc = bpy.context.scene; dg = bpy.context.evaluated_depsgraph_get()
    hit, loc, *_ = sc.ray_cast(dg, Vector((x, y, 3.0)), Vector((0, 0, -1)), distance=5)
    return loc.z if hit else 0.9

def lamp_row(xs, y, ztop, drop, energy=180):
    for x in xs:
        P.bell_lamp(x, y, ztop, drop)
        add_light('AREA', (x, y, ztop - drop - 0.35), energy, size=0.5, color=(1.0, 0.82, 0.6), aim=(x, y, 0))

LAYOUT = {}
def layout(**kw): LAYOUT.update(kw)

# ================================================================== 1 · COLOMBUOLA (the artist's: petrol plaster, yellow crane)
def colombuola():
    coll = keep_collection('COLOMBUOLA'); base_materials()
    fz = floor_height(0, 6.0); print('floor', fz)
    d = D.Dresser(fz, seed=11)
    N = (-9.75, 7.78), (9.75, 7.78); S = (9.75, -7.78), (-9.75, -7.78)
    d.run(*N, (0, -1), ['workbench_peg', 'toolbox_red', 'drawers', 'shelving', 'props', 'compressor', 'shelving_bins', 'drums4', 'extinguisher', 'cones'])
    d.run(*S, (0, 1), ['welding', 'bottles', 'stand', 'test_tank', 'stand', 'coffee', 'toolbox_blue', 'ropes', 'drums2', 'extinguisher'])
    d.run((9.78, 7.7), (9.78, 3.6), (-1, 0), ['office'])
    d.run((9.78, -3.6), (9.78, -7.7), (-1, 0), ['sanding', 'jack'])
    d.run((-9.78, -7.7), (-9.78, -3.6), (1, 0), ['drums2', 'ropes'])
    d.run((-9.78, 3.6), (-9.78, 7.7), (1, 0), ['stands', 'cones'])
    d.run(*N, (0, -1), ['toolbox_blue', 'shelving_bins', 'drums2', 'cones', 'drawers'])
    d.run(*S, (0, 1), ['toolbox_red', 'drums2', 'ropes', 'shelving'])
    d.island(-9.5, 3.7, 7.0, 7.4, ['hull_barchino', 'engines', 'pallet', 'trolley'])
    d.island(-9.5, -7.4, 7.0, -3.7, ['engines', 'pallet', 'pallet_jack', 'trolley', 'jack'])
    d.hang(*N, (0, -1), [P.clock, lambda: P.sign('fumo'), P.calendar, lambda: P.sign('carichi'), lambda: P.sign('dpi'), P.radio], 2.75, every=3.1)
    d.hang(*S, (0, 1), [lambda: P.sign('uscita'), lambda: P.sign('carichi'), lambda: P.sign('alta'), P.clock, lambda: P.sign('fumo')], 2.75, every=3.6)
    with place(0, 7.78, fz, math.pi): P.wall_cables(18.0, 2.4)
    with place(0, -7.78, fz, 0): P.wall_cables(18.0, 2.4)
    for sy in (-1, 1): d.edge_line(-9.5, 7.0, sy * 3.55)
    d.floor_marks(-9.5, 3.6, 9.5, 7.6, n=26, puddles=3, seed=4); d.floor_marks(-9.5, -7.6, 9.5, -3.6, n=26, puddles=3, seed=8)
    P.floor_cable([(-6.0, 7.5), (-5.5, 6.2), (-3.0, 5.8), (-2.2, 4.4)])
    P.floor_cable([(4.0, -7.5), (4.3, -6.0), (6.5, -5.2)])
    # the roof: bell lamps between the vaults, LED strips over the quays, shafts from the glazed strips of the vault
    lamp_row((-8.0, -5.0, 4.0, 7.0), 5.6, 9.9, 3.5); lamp_row((-8.0, -5.0, 4.0, 7.0), -5.6, 9.9, 3.5)
    for sy in (-1, 1): P.led_strip(-8.5, 8.5, sy * 4.2, 6.0)
    for x in (-7.0, -1.0, 5.0):
        for sy in (-1, 1): D.shaft((x, sy * 5.9, 9.7), (x + 1.2, sy * 4.6, fz), 1.3, 0.8)
    layout(name='Colombuola', lift='crane', door_x=-10.0, door_hw=3.3, door_h=5.0, berth=(0.0, 0.0), floor=fz,
           sling_x=(-2.1, 1.5), crane_z=7.0, basin_hw=3.3, basin_x1=7.0, cam=(-6.5, -6.2, 3.6))
    return coll

# ================================================================== 2 · OFFICINA MERCATO (the artist's: red steel, travel lift, mezzanine)
def mercato():
    coll = keep_collection('OFFICINA MERCATO'); base_materials(); lib.WALL_FOR_CONCRETE[0] = 'concrete_wall'
    fz = floor_height(-6.0, -6.0); print('floor', fz)
    d = D.Dresser(fz, seed=21)
    N = (-9.75, 7.78), (9.75, 7.78); S = (9.75, -7.78), (-9.75, -7.78)
    d.run(*S, (0, 1), ['spray', 'sanding', 'drums4', 'shelving', 'toolbox_blue', 'workbench_peg', 'bottles', 'extinguisher'], clear=2.0)
    d.run(*N, (0, -1), ['drawers', 'toolbox_red', 'workbench', 'props', 'compressor', 'stand', 'stand', 'ropes', 'cones'], clear=2.0)
    d.run((9.78, -3.6), (9.78, -7.7), (-1, 0), ['test_tank'], clear=2.0)
    d.run((9.78, 7.7), (9.78, 3.6), (-1, 0), ['coffee'], clear=2.0)
    d.run((-9.78, -7.7), (-9.78, -3.6), (1, 0), ['drums2', 'jack'], clear=2.0)
    d.run((-9.78, 3.6), (-9.78, 7.7), (1, 0), ['shelving_bins'], clear=2.0)
    d.run(*N, (0, -1), ['toolbox_blue', 'drums2', 'shelving_bins', 'cones'], clear=2.0)
    d.island(-9.5, 3.7, 5.5, 7.4, ['hull_topetta', 'engines', 'pallet', 'trolley'])
    d.island(-9.5, -7.4, 5.5, -3.7, ['pallet', 'engines', 'pallet_jack', 'jack'])
    d.hang(*S, (0, 1), [lambda: P.sign('vernice'), lambda: P.sign('fumo'), P.clock, lambda: P.sign('dpi'), lambda: P.sign('uscita')], 2.6, every=3.5)
    d.hang(*N, (0, -1), [P.calendar, lambda: P.sign('carichi'), P.radio, lambda: P.sign('alta')], 2.4, every=4.0)
    with place(0, -7.78, fz, 0): P.wall_cables(18.0, 3.4)
    for sy in (-1, 1): d.edge_line(-9.5, 5.4, sy * 3.55)
    d.floor_marks(-9.5, 3.6, 9.5, 7.6, n=22, puddles=3, seed=14); d.floor_marks(-9.5, -7.6, 9.5, -3.6, n=28, puddles=4, seed=18)
    P.floor_cable([(-3.0, -7.5), (-2.5, -6.0), (0.5, -5.0), (1.0, -4.0)])
    for x in (-7.5, -2.5, 2.5, 7.5): P.led_strip(x - 1.6, x + 1.6, 0.0, 7.7)
    for x in (-7.5, -2.5, 2.5, 7.5):
        add_light('AREA', (x, 0.0, 7.6), 380, size=3.0, color=(0.92, 0.96, 1.0), aim=(x, 0.0, 0))
    for x in (-6.0, 0.0, 6.0):
        for sy in (-1, 1): D.shaft((x, sy * 8.0, 7.2), (x + 0.8, sy * 4.8, fz), 1.5, 0.7)
    layout(name='Officina Mercato', lift='travel', door_x=-10.0, door_hw=3.3, door_h=5.0, berth=(0.0, 0.0), floor=fz,
           sling_x=(-2.1, 1.3), crane_z=6.4, basin_hw=3.3, basin_x1=5.5, cam=(-6.0, -6.0, 3.4))
    return coll

# ================================================================== 3 · DARSENA 27 (the artist's: the modern steel shed, paint booth, glass)
def darsena():
    coll = keep_collection('DARSENA 27'); base_materials(); lib.WALL_FOR_CONCRETE[0] = 'panel_steel'
    fz = floor_height(0, 5.0); print('floor', fz)
    d = D.Dresser(fz, seed=31)
    d.run((-8.8, 10.45), (8.1, 10.45), (0, -1), ['drawers', 'toolbox_red', 'shelving_bins'], clear=2.0)
    d.run((8.15, 10.3), (8.15, 3.0), (-1, 0), ['test_tank', 'drums2'], clear=2.0)
    d.run((-8.8, 2.75), (6.0, 2.75), (0, 1), [], clear=2.0)
    d.run((8.1, -6.0), (-8.8, -6.0), (0, 1), ['toolbox_blue', 'workbench_peg', 'compressor', 'stand', 'stand', 'props'], clear=2.0)
    d.run((-8.85, 3.0), (-8.85, 10.3), (1, 0), ['coffee'], clear=2.0)
    d.island(-8.6, 3.0, 8.0, 7.3, ['hull_barchino', 'engines', 'pallet', 'trolley', 'pallet_jack'])
    d.island(-8.6, -5.9, 8.0, -2.9, ['trolley', 'jack'])
    d.hang((8.1, -6.0), (-8.8, -6.0), (0, 1), [lambda: P.sign('fumo'), P.clock, lambda: P.sign('dpi'), lambda: P.sign('carichi')], 2.6, every=4.0)
    d.hang((-8.8, 10.45), (8.1, 10.45), (0, -1), [P.calendar, lambda: P.sign('uscita')], 2.6, every=4.0)
    with place(0, -6.0, fz, 0): P.wall_cables(16.0, 3.2)
    for sy in (-1, 1): d.edge_line(-8.6, 5.8, sy * 2.85)
    d.floor_marks(-8.6, 3.0, 8.0, 10.2, n=24, puddles=3, seed=24); d.floor_marks(-8.6, -5.8, 8.0, -2.9, n=14, puddles=2, seed=28)
    for x in (-6.5, -2.0, 2.5, 6.5):
        for y in (-3.5, 1.2, 6.5): P.led_strip(x - 1.2, x + 1.2, y, 7.0)
        add_light('AREA', (x, 1.2, 6.9), 300, size=2.4, color=(0.95, 0.98, 1.0), aim=(x, 1.2, 0))
    for x in (-6.0, 0.0, 6.0):
        for y in (-0.5, 5.05): D.shaft((x, y, 8.2), (x + 0.4, y - 1.8, fz), 1.4, 0.7)
    layout(name='Darsena 27', lift='towers', door_x=-9.0, door_hw=2.6, door_h=5.0, berth=(0.0, 0.0), floor=fz,
           sling_x=(-2.1, 1.3), crane_z=6.8, basin_hw=2.6, basin_x1=5.8, cam=(-5.5, -5.0, 3.4))
    return coll

import newyards as NY
def fresh():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    g = bpy.data.collections.new('game'); sc.collection.children.link(g); lib.GAME[0] = g
    base_materials()
    return g

def squero():
    g = fresh()
    NY_build(NY.squero)
    layout(name='Squero della Giudecca', lift='cradle', door_x=-10.0, door_hw=3.3, door_h=5.4, berth=(0.0, 0.0), floor=NY.FZ,
           sling_x=(-2.0, 1.6), crane_z=6.6, basin_hw=3.3, basin_x1=1.0, cam=(-6.0, -6.0, 3.4))
    return g

def corse():
    g = fresh()
    NY_build(NY.corse)
    layout(name='Misericordia Corse', lift='crane', door_x=-10.0, door_hw=3.3, door_h=5.4, berth=(0.0, 0.0), floor=NY.FZ,
           sling_x=(-2.0, 1.6), crane_z=6.8, basin_hw=3.3, basin_x1=6.5, cam=(-6.0, -6.0, 3.4))
    return g

def NY_build(fn):
    # two passes: the shell is built and made into objects so the dresser can cast rays at it; then the props
    import types
    calls = []
    class Rec(D.Dresser):
        def run(self, *a, **k): calls.append(('run', a, k))
        def island(self, *a, **k): calls.append(('island', a, k))
        def hang(self, *a, **k): calls.append(('hang', a, k))
        def floor_marks(self, *a, **k): calls.append(('floor_marks', a, k))
        def edge_line(self, *a, **k): calls.append(('edge_line', a, k))
        def reserve(self, *a, **k): calls.append(('reserve', a, k))
    rec = Rec.__new__(Rec)
    fn(rec, add_light)
    build_objects(lib.GAME[0])
    bpy.context.view_layer.update()
    d = D.Dresser(NY.FZ, seed=hash(fn.__name__) % 100)
    for (kind, a, k) in calls: getattr(d, kind)(*a, **k)
    for s in P.SHAFT_LIST: D.SHAFTS.append(s)
    P.SHAFT_LIST.clear()

VIEWS = {'darsena27': [('door', (-12.5, 0.0, 2.6), (6, 0, 1.2), 17), ('platform', (-8.0, 3.4, 3.6), (6, 8, 0.9), 15),
                       ('passage', (-8.0, -3.0, 3.0), (6, -5.0, 0.9), 15), ('back', (7.5, 0.0, 4.5), (-6, 2, 1.0), 16),
                       ('booth', (0.0, 4.0, 2.4), (3, 9, 1.8), 18), ('detailS', (0, -3.0, 2.4), (-3, -6.0, 1.6), 18)]}
WORKSHOPS = {'colombuola': colombuola, 'mercato': mercato, 'darsena27': darsena, 'squero': squero, 'corse': corse}

def run(ws_id):
    t0 = time.time()
    bpy.ops.wm.open_mainfile(filepath=SRC)
    lib.MAT.clear(); lib.ACC.clear(); lib.TEXTS.clear(); lib.OBJS.clear(); LAYOUT.clear()
    coll = WORKSHOPS[ws_id]()
    sc = bpy.data.scenes[0]; game = lib.GAME[0]
    if coll is not game:
        convert_collection(coll)
        for o in list(coll.all_objects):
            if o.type != 'LIGHT': o.hide_render = True; o.hide_viewport = True
    build_objects(game)
    # the world: a soft evening sky through the door and the skylights
    w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True
    w.node_tree.nodes['Background'].inputs['Color'].default_value = (0.35, 0.42, 0.55, 1); w.node_tree.nodes['Background'].inputs['Strength'].default_value = 0.8
    if BAKE: bake(sc, SAMPLES)
    # the core (both tiers) and the detail (the better tiers add it): nothing stored twice in the APK
    core = [o for o in lib.OBJS if o.get('tier') == 'core']; det = [o for o in lib.OBJS if o.get('tier') != 'core']
    nl = write(os.path.join(OUT, f'{ws_id}_core.mesh'), core, False); nd = write(os.path.join(OUT, f'{ws_id}_detail.mesh'), det, False)
    write(os.path.join(OUT, f'{ws_id}_glass.mesh'), lib.OBJS, True)
    nh = nl + nd
    D.write_shafts(os.path.join(OUT, f'{ws_id}_shafts.mesh'))
    with open(os.path.join(OUT, f'{ws_id}.txt'), 'w') as f:
        for k, v in LAYOUT.items():
            f.write(f'{k} ' + (' '.join(f'{x:.3f}' for x in v) if isinstance(v, tuple) else (f'{v:.3f}' if isinstance(v, float) else str(v))) + '\n')
    print('DONE', ws_id, 'hi', nh, 'lo', nl, 'verts', f'{time.time() - t0:.0f}s', flush=True)
    if RENDER:
        fz = LAYOUT['floor']; dx = LAYOUT['door_x']
        views = VIEWS.get(ws_id) or [('door', (dx - 3.5, 0.0, 2.6), (6, 0, 1.2), 17), ('quayN', (dx + 1.0, 6.5, fz + 3.2), (6, -1, fz), 15),
                 ('quayS', (dx + 1.0, -6.5, fz + 3.2), (6, 1, fz), 15), ('back', (8.5, 0.0, 4.5), (-6, 0, 1.0), 16),
                 ('detailN', (-2, 3.8, fz + 1.7), (2, 7.8, fz + 1.2), 18), ('detailS', (2, -3.8, fz + 1.7), (-2, -7.8, fz + 1.2), 18)]
        preview_render(sc, views, OUT, ws_id, res=(1280, 720), samples=6)

for k in (ONLY.split(',') if ONLY else WORKSHOPS):
    run(k)
