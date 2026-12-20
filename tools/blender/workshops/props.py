"""The workshop prop library: everything a Venetian boatyard has lying about, modelled in code. Every prop is built in
its own frame: x along the wall it stands against (centred), y out of the wall into the room, z up from the floor.
PROPS[name] = (width along the wall, depth into the room, builder). Wall props (hung on the wall) have depth ~0.1."""
import math, random
from lib import *

R = random.Random(7)
SHAFT_LIST = []
def rr(a, b): return a + (b - a) * R.random()

# ------------------------------------------------------------------ small pieces
def handle(m, x, y, z, w=0.12):
    cyl(m, (x - w / 2, y, z), (x + w / 2, y, z), 0.008, 6)
    cyl(m, (x - w / 2, y - 0.02, z), (x - w / 2, y, z), 0.006, 4, caps=False); cyl(m, (x + w / 2, y - 0.02, z), (x + w / 2, y, z), 0.006, 4, caps=False)

def wrench(x, z, L=0.25, m='chrome'):
    box(m, (x, 0.03, z), (0.012, 0.006, L / 2))
    torus(m, (x, 0.03, z + L / 2 + 0.02), 0.022, 0.007, axis='y', segs=(10, 4)); box(m, (x, 0.03, z - L / 2 - 0.02), (0.024, 0.006, 0.02))
def hammer(x, z, m='wood_varnish'):
    box(m, (x, 0.035, z), (0.014, 0.012, 0.15)); box('steel_dark', (x, 0.035, z + 0.16), (0.06, 0.016, 0.02))
def screwdriver(x, z, col='red'):
    box(col, (x, 0.035, z + 0.06), (0.014, 0.014, 0.05)); cyl('chrome', (x, 0.035, z + 0.01), (x, 0.035, z - 0.14), 0.004, 5)
def saw(x, z):
    poly('steel', [(x - 0.22, 0.03, z - 0.04), (x + 0.18, 0.03, z - 0.04), (x + 0.18, 0.03, z + 0.06), (x - 0.22, 0.03, z + 0.02)])
    box('red', (x + 0.24, 0.03, z + 0.02), (0.06, 0.012, 0.05))
def outline(x, z, w, h):
    """the painted tool shape on the board"""
    poly('white', [(x - w, 0.021, z - h), (x + w, 0.021, z - h), (x + w, 0.021, z + h), (x - w, 0.021, z + h)])

# ------------------------------------------------------------------ the props
def pegboard(col='petrol'):
    """a tool wall: a perforated board with a frame, painted tool outlines and the tools on their hooks"""
    box('wood_grey' if col == 'wood' else 'panel_steel', (0, 0.01, 1.9), (0.9, 0.01, 0.55))
    for dz in (-0.56, 0.56): box('steel_dark', (0, 0.02, 1.9 + dz), (0.92, 0.02, 0.015))
    for dx in (-0.92, 0.92): box('steel_dark', (dx, 0.02, 1.9), (0.015, 0.02, 0.57))
    xs = [-0.75, -0.6, -0.45, -0.3]
    for i, x in enumerate(xs):
        outline(x, 1.95, 0.03, 0.17 + i * 0.03); wrench(x, 1.95, 0.25 + i * 0.05)
    for i, x in enumerate((-0.1, 0.05)):
        outline(x, 2.0, 0.07, 0.18); hammer(x, 1.97)
    for i, x in enumerate((0.25, 0.32, 0.39, 0.46, 0.53)):
        outline(x, 2.15, 0.02, 0.1); screwdriver(x, 2.2, ['red', 'yellow_clean', 'blue', 'red', 'green'][i])
    outline(0.55, 1.62, 0.3, 0.08); saw(0.55, 1.6)
    for x in (-0.6, -0.3, 0.0):
        cyl('steel', (x, 0.0, 1.55), (x, 0.06, 1.55), 0.004, 4); torus('red', (x, 0.07, 1.45), 0.08, 0.012, axis='y', segs=(12, 4))
    box('hazard', (0, 0.025, 2.47), (0.9, 0.006, 0.02))

def workbench(L=1.9):
    """a heavy bench: butcher-block top, steel frame, a bottom shelf with crates, a vice, tools and a lamp"""
    box('wood_varnish', (0, 0.4, 0.92), (L / 2, 0.38, 0.035))
    for sx in (-1, 1):
        for y in (0.08, 0.72): box('steel_dark', (sx * (L / 2 - 0.05), y, 0.45), (0.03, 0.03, 0.45))
    box('steel_dark', (0, 0.4, 0.2), (L / 2 - 0.05, 0.34, 0.015))
    box('steel_dark', (0, 0.06, 0.6), (L / 2 - 0.05, 0.015, 0.03))
    for k in range(int(L / 0.6)):
        bx = -L / 2 + 0.35 + k * 0.6
        box(R.choice(['blue', 'red', 'grey']), (bx, 0.4, 0.3), (0.22, 0.17, 0.09))
    # the vice
    vx = L / 2 - 0.3
    box('blue', (vx, 0.7, 1.0), (0.09, 0.07, 0.06)); box('blue', (vx, 0.82, 1.0), (0.09, 0.03, 0.06))
    box('steel', (vx, 0.76, 1.07), (0.08, 0.1, 0.01)); cyl('chrome', (vx, 0.85, 0.98), (vx, 1.0, 0.98), 0.012, 6)
    cyl('chrome', (vx - 0.1, 1.0, 0.98), (vx + 0.1, 1.0, 0.98), 0.008, 6)
    # bits on the top: an engine part, a can, rags, a drill
    cyl('red', (-0.3, 0.3, 0.96), (-0.3, 0.3, 1.12), 0.05, 10); cyl('yellow_clean', (-0.3, 0.3, 1.12), (-0.3, 0.3, 1.14), 0.03, 8)
    box('cloth_blue', (0.1, 0.5, 0.965), (0.12, 0.08, 0.01), rz=0.4)
    box('black', (0.35, 0.3, 1.0), (0.1, 0.04, 0.04)); box('yellow_clean', (0.3, 0.3, 1.05), (0.05, 0.04, 0.08))
    cyl('alu', (-0.65, 0.45, 0.96), (-0.65, 0.45, 1.04), 0.09, 12)
    # an articulated lamp
    cyl('black', (-L / 2 + 0.2, 0.15, 0.955), (-L / 2 + 0.2, 0.15, 0.98), 0.07, 10)
    tube('black', [(-L / 2 + 0.2, 0.15, 0.98), (-L / 2 + 0.25, 0.25, 1.4), (-L / 2 + 0.45, 0.45, 1.45)], 0.01, 5)
    cyl('black', (-L / 2 + 0.45, 0.45, 1.45), (-L / 2 + 0.5, 0.5, 1.35), 0.04, 10, r1=0.08)
    disc('lamp_warm', (-L / 2 + 0.5, 0.5), 0.07, 1.345, 10, normal_up=False)

def toolbox_roller(col='red'):
    """a rolling tool chest: 7 drawers with steel pulls, casters, a top tray with tools, a side handle"""
    w, d = 0.38, 0.27
    box(col, (0, d, 0.55), (w, d, 0.43))
    for k in range(7):
        z = 0.2 + k * 0.105
        box('steel_dark', (0, 2 * d + 0.002, z + 0.05), (w - 0.03, 0.002, 0.002))
        cyl('chrome', (-w + 0.08, 2 * d + 0.02, z), (w - 0.08, 2 * d + 0.02, z), 0.007, 6)
    for sx in (-1, 1):
        for sy in (0.05, 2 * d - 0.05): cyl('black', (sx * (w - 0.05), sy - 0.03, 0.05), (sx * (w - 0.05), sy + 0.03, 0.05), 0.045, 10)
    box('steel_dark', (0, d, 0.13), (w, d, 0.02))
    box(col, (0, d, 1.02), (w, d, 0.03)); box('rubber', (0, d, 1.055), (w - 0.02, d - 0.02, 0.004))
    for i in range(4): box(R.choice(['chrome', 'red', 'yellow_clean']), (-0.25 + i * 0.15, d, 1.07), (0.05, 0.015, 0.01), rz=rr(-0.5, 0.5))
    cyl('chrome', (w + 0.05, 0.1, 0.95), (w + 0.05, 2 * d - 0.1, 0.95), 0.012, 6)
    text('PRO', (0, 2 * d + 0.006, 0.95), '+y', 0.05, 'white')

def drawer_cabinet():
    """a tall grey parts cabinet with 12 shallow drawers, labels and a stack of bins on top"""
    box('grey_light', (0, 0.3, 0.75), (0.45, 0.3, 0.75))
    for k in range(12):
        z = 0.12 + k * 0.115
        box('grey', (0, 0.6 + 0.004, z), (0.42, 0.003, 0.05))
        box('paper', (-0.25, 0.608, z + 0.02), (0.05, 0.002, 0.015)); box('chrome', (0.1, 0.612, z), (0.08, 0.008, 0.008))
    for i in range(3): box(['blue', 'red', 'yellow_clean'][i], (-0.25 + i * 0.26, 0.3, 1.58), (0.12, 0.18, 0.08))

def compressor():
    """a horizontal receiver compressor: tank, motor, belt guard, gauge, a hose on the floor"""
    cyl('red', (-0.6, 0.45, 0.4), (0.6, 0.45, 0.4), 0.3, 16)
    for sx in (-0.6, 0.6): sphere('red', (sx, 0.45, 0.4), 0.3, 12, 6)
    for sx in (-0.45, 0.45): box('black', (sx, 0.45, 0.08), (0.05, 0.25, 0.08)); cyl('black', (sx, 0.2, 0.06), (sx, 0.18, 0.06), 0.06, 10)
    box('black', (-0.15, 0.45, 0.82), (0.2, 0.16, 0.13)); cyl('black', (0.25, 0.45, 0.82), (0.45, 0.45, 0.82), 0.12, 12)
    box('yellow', (0.0, 0.25, 0.82), (0.32, 0.03, 0.14))
    cyl('chrome', (0.55, 0.78, 0.55), (0.55, 0.82, 0.55), 0.05, 12)
    tube('black', [(0.6, 0.75, 0.35), (0.9, 1.0, 0.03), (1.3, 1.2, 0.03), (1.6, 0.8, 0.03), (1.2, 0.6, 0.03)], 0.012, 5)

def hose_reel():
    """a spring hose reel on the wall with the yellow air hose hanging down"""
    box('steel_dark', (0, 0.03, 1.8), (0.18, 0.03, 0.18))
    cyl('red', (0, 0.06, 1.8), (0, 0.22, 1.8), 0.22, 18); cyl('yellow_clean', (0, 0.07, 1.8), (0, 0.21, 1.8), 0.18, 18)
    tube('yellow_clean', [(0.0, 0.14, 1.6), (0.05, 0.25, 1.2), (0.0, 0.3, 0.95)], 0.01, 5)
    cyl('chrome', (0.0, 0.3, 0.95), (0.0, 0.3, 0.85), 0.012, 6)

def welding_corner():
    """the welding corner: a red curtain screen on a frame, the welder on its cart, two bottles chained to the wall"""
    for x in (-1.0, 0.0, 1.0): cyl('steel_dark', (x, 1.3, 0.0), (x, 1.3, 1.9), 0.02, 6)
    cyl('steel_dark', (-1.0, 1.3, 1.9), (1.0, 1.3, 1.9), 0.02, 6)
    for k in range(10): box('red_dark', (-0.95 + k * 0.2, 1.3 + (0.03 if k % 2 else -0.03), 1.0), (0.1, 0.004, 0.85))
    box('blue', (-0.4, 0.45, 0.5), (0.22, 0.3, 0.25)); box('screen_green', (-0.4, 0.152, 0.62), (0.08, 0.002, 0.04))
    box('steel_dark', (-0.4, 0.45, 0.2), (0.25, 0.35, 0.02))
    for sx in (-0.6, -0.2): cyl('black', (sx, 0.12, 0.07), (sx, 0.16, 0.07), 0.07, 10)
    for (x, col) in ((0.35, 'green'), (0.65, 'grey')):
        cyl(col, (x, 0.18, 0.0), (x, 0.18, 1.3), 0.11, 14); sphere(col, (x, 0.18, 1.3), 0.11, 10, 5)
        cyl('brass', (x, 0.18, 1.41), (x, 0.18, 1.5), 0.025, 8)
    torus('steel_dark', (0.5, 0.12, 1.05), 0.33, 0.008, axis='y', segs=(16, 4), arc=0.5)
    tube('red', [(0.35, 0.18, 1.45), (0.0, 0.4, 1.2), (-0.3, 0.6, 0.8)], 0.008, 5)
    box('black', (-0.3, 0.6, 0.78), (0.12, 0.05, 0.03))
    box('cloth_orange', (-1.2, 0.03, 1.6), (0.15, 0.02, 0.35))         # an apron on a hook
    box('black', (-0.8, 0.04, 1.75), (0.12, 0.04, 0.1))                # the mask

def gas_bottles():
    for (x, col) in ((-0.2, 'white'), (0.1, 'navy'), (0.4, 'red')):
        cyl(col, (x, 0.18, 0.0), (x, 0.18, 1.4), 0.11, 14); sphere(col, (x, 0.18, 1.4), 0.11, 10, 5)
        cyl('brass', (x, 0.18, 1.5), (x, 0.18, 1.58), 0.025, 8)
    box('steel_dark', (0.1, 0.03, 1.1), (0.45, 0.02, 0.02))
    torus('steel_dark', (0.1, 0.1, 1.0), 0.55, 0.006, axis='y', segs=(20, 4), arc=0.5)

def drums(n=4, oily=True):
    """oil drums on a spill tray, one with a hand pump, a funnel; stains round them"""
    box('yellow', (0, 0.62, 0.06), (0.62, 0.62, 0.06))
    box('steel_dark', (0, 0.62, 0.11), (0.58, 0.58, 0.01))
    cols = ['red', 'navy', 'green', 'steel', 'yellow_clean', 'black']
    for k in range(n):
        x = -0.32 + (k % 2) * 0.62; y = 0.32 + (k // 2) * 0.62
        c = cols[(k * 3 + n) % len(cols)]
        cyl(c, (x, y, 0.12), (x, y, 0.98), 0.29, 16)
        for zz in (0.4, 0.7): torus(c, (x, y, zz), 0.29, 0.012, segs=(16, 4))
        disc('steel_dark', (x, y), 0.27, 0.985, 16)
        if k == 0:
            cyl('chrome', (x + 0.1, y, 0.98), (x + 0.1, y, 1.5), 0.012, 6); box('black', (x + 0.1, y, 1.52), (0.06, 0.03, 0.04))
            tube('black', [(x + 0.1, y, 1.4), (x + 0.4, y + 0.1, 1.2), (x + 0.5, y + 0.2, 0.9)], 0.01, 5)
    if oily:
        decal('stain', (0.1, 1.45), 0.45, 0.004, 12, seed=n, squash=0.6)
    cyl('yellow_clean', (0.75, 1.0, 0.0), (0.75, 1.0, 0.12), 0.1, 10, r1=0.03)

def shelving(levels=5, L=2.0, boxes=True, kind='cardboard'):
    """a steel shelving bay: uprights, beams, chipboard shelves, and on them cardboard boxes, bins, tins"""
    H = 2.4; d = 0.6
    for x in (-L / 2, L / 2):
        for y in (0.04, d - 0.04): box('blue', (x, y, H / 2), (0.025, 0.025, H / 2))
        for z in range(6): cyl('blue', (x, 0.04, 0.2 + z * 0.4), (x, d - 0.04, 0.4 + z * 0.4), 0.008, 4)
    for k in range(levels):
        z = 0.12 + k * (H - 0.2) / (levels - 1)
        for y in (0.04, d - 0.04): box('orange', (0, y, z), (L / 2, 0.02, 0.04))
        box('wood_grey', (0, d / 2, z + 0.045), (L / 2, d / 2 - 0.02, 0.008))
        if not boxes or k == levels - 1 and R.random() < 0.3: continue
        x = -L / 2 + 0.08
        while x < L / 2 - 0.25:
            w = rr(0.16, 0.32); h = rr(0.15, min(0.38, (H - 0.2) / (levels - 1) - 0.08)); dd = rr(0.22, 0.27)
            r_ = R.random()
            if kind == 'cardboard' or r_ < 0.55:
                box('cardboard', (x + w / 2, d / 2 + rr(-0.03, 0.03), z + 0.053 + h / 2), (w / 2, dd, h / 2), rz=rr(-0.06, 0.06))
                box('paper', (x + w / 2, d / 2 + dd + 0.002, z + 0.053 + h * 0.6), (min(0.05, w / 3), 0.002, 0.03))
            elif r_ < 0.8:
                box(R.choice(['blue', 'red', 'yellow_clean', 'green']), (x + w / 2, d / 2, z + 0.053 + 0.07), (w / 2, 0.25, 0.07))
            else:
                for j in range(3): cyl(R.choice(['red', 'blue', 'white', 'yellow_clean']), (x + 0.05 + j * 0.08, d / 2, z + 0.053), (x + 0.05 + j * 0.08, d / 2, z + 0.053 + 0.14), 0.035, 8)
            x += w + rr(0.02, 0.08)

def prop_rack():
    """a wall rack of propellers (three-blade bronze and steel) and trim tabs"""
    box('steel_dark', (0, 0.04, 1.75), (0.95, 0.02, 0.03)); box('steel_dark', (0, 0.04, 1.15), (0.95, 0.02, 0.03))
    for k in range(5):
        x = -0.8 + k * 0.4; z = 1.75 - 0.13
        m = 'brass' if k % 2 else 'steel'
        cyl('steel_dark', (x, 0.0, 1.75), (x, 0.15, 1.75), 0.008, 4)
        cyl(m, (x, 0.12, z), (x, 0.2, z), 0.04, 10)
        for b in range(3):
            a = b * 2.094 + 0.3
            poly(m, [(x + 0.04 * math.cos(a), 0.16, z + 0.04 * math.sin(a)), (x + 0.18 * math.cos(a - 0.25), 0.15, z + 0.18 * math.sin(a - 0.25)),
                     (x + 0.2 * math.cos(a + 0.2), 0.17, z + 0.2 * math.sin(a + 0.2)), (x + 0.04 * math.cos(a + 0.6), 0.16, z + 0.04 * math.sin(a + 0.6))])
    for k in range(4):
        x = -0.7 + k * 0.45
        box('alu', (x, 0.07, 1.0), (0.17, 0.008, 0.12)); cyl('steel_dark', (x - 0.12, 0.08, 1.1), (x + 0.12, 0.08, 1.1), 0.01, 6)
    text('ELICHE · PROPELLERS', (0, 0.07, 2.0), '+y', 0.08, 'white')

OUTBOARD = 'tools/blender/boats/meshes/outboard115_hi.mesh'
def outboard_at(x, y, z, rz=0.0, s=1.0):
    mesh_prop(OUTBOARD, cur_matrix() @ Matrix.Translation((x, y, z)) @ Matrix.Rotation(rz, 4, 'Z') @ Matrix.Scale(s, 4))
def outboard_stand(eng=None, rz=0.0):
    """an A-frame engine stand on casters with an outboard clamped on it"""
    outboard_at(0.05, 0.45, 1.05, math.pi / 2 + rz, 0.9 + 0.25 * R.random())
    for sx in (-0.35, 0.35):
        cyl('yellow', (sx, 0.2, 0.08), (sx * 0.4, 0.45, 1.05), 0.025, 6); cyl('yellow', (sx, 0.7, 0.08), (sx * 0.4, 0.45, 1.05), 0.025, 6)
        cyl('black', (sx, 0.15, 0.05), (sx, 0.25, 0.05), 0.05, 8); cyl('black', (sx, 0.65, 0.05), (sx, 0.75, 0.05), 0.05, 8)
    box('wood_dark', (0, 0.45, 1.1), (0.25, 0.12, 0.05))
    box('steel_dark', (0, 0.45, 0.08), (0.4, 0.3, 0.02))

def test_tank():
    """the engine test tank: a steel tank of water, an outboard clamped to its rim, an exhaust hose, a gauge panel"""
    box('steel', (0, 0.6, 0.5), (0.7, 0.55, 0.5)); box('water_dark', (0, 0.6, 0.97), (0.66, 0.51, 0.01))
    for x in (-0.7, 0.0, 0.7): box('steel_dark', (x, 0.6, 0.5), (0.02, 0.57, 0.52))
    box('wood_dark', (0, 1.13, 1.02), (0.25, 0.06, 0.04))
    outboard_at(0.0, 1.05, 1.05, -math.pi / 2, 1.0)
    box('grey', (-1.0, 0.15, 1.2), (0.22, 0.08, 0.3)); box('screen_green', (-1.0, 0.232, 1.32), (0.15, 0.002, 0.08))
    for k in range(3): cyl('chrome', (-1.12 + k * 0.12, 0.24, 1.1), (-1.12 + k * 0.12, 0.26, 1.1), 0.025, 10)
    text('VASCA PROVA MOTORI', (0, 1.16, 0.75), '+y', 0.07, 'black')
    tube('black', [(0.5, 1.1, 1.0), (0.9, 1.0, 1.5), (1.0, 0.1, 2.6)], 0.06, 8)

def trolley_jack():
    box('red', (0, 0.5, 0.12), (0.12, 0.35, 0.07)); cyl('black', (-0.1, 0.2, 0.05), (0.1, 0.2, 0.05), 0.05, 8)
    cyl('black', (-0.12, 0.8, 0.04), (0.12, 0.8, 0.04), 0.04, 8)
    cyl('steel_dark', (0, 0.15, 0.15), (0, -0.5, 1.0), 0.015, 6); disc('steel_dark', (0, 0.85), 0.07, 0.22)

def boat_stands():
    """a pair of adjustable boat stands (poppets) and a few wooden keel blocks"""
    for x in (-0.4, 0.4):
        for sy in (-1, 1): cyl('blue', (x + sy * 0.25, 0.35, 0.0), (x, 0.35, 0.8), 0.02, 6)
        cyl('chrome', (x, 0.35, 0.8), (x, 0.35, 1.3), 0.018, 6); box('rubber', (x, 0.35, 1.32), (0.1, 0.06, 0.02))
    for k in range(3): box('wood_weathered', (0.0, 0.9, 0.08 + k * 0.15), (0.45, 0.12 - k * 0.015, 0.075))

def rope_fenders():
    """coils of mooring line, a pile of fenders, a lifebuoy on the wall, varnish tins"""
    for k, (x, y, col) in enumerate(((-0.4, 0.4, 'rope'), (0.2, 0.35, 'rope_blue'), (-0.1, 0.8, 'rope'))):
        for j in range(5): torus(col, (x, y, 0.02 + j * 0.025), 0.22 - j * 0.012, 0.014, segs=(18, 4))
    for k in range(5):
        x = 0.55 + (k % 3) * 0.18; y = 0.3 + (k // 3) * 0.25
        cyl(R.choice(['white', 'blue', 'navy']), (x, y, 0.1), (x, y + 0.02, 0.6 + 0.08 * (k % 2)), 0.08, 12)
    torus('orange', (0.0, 0.06, 1.7), 0.28, 0.06, axis='y', segs=(16, 8))
    for k in range(4): box('white', (0.28 * math.cos(k * 1.5708 + 0.78), 0.12, 1.7 + 0.28 * math.sin(k * 1.5708 + 0.78)), (0.04, 0.02, 0.07))
    for k in range(6):
        x = -0.75 + (k % 3) * 0.16; y = 0.85 + (k // 3) * 0.16
        cyl(R.choice(['wood_varnish', 'blue', 'white', 'red']), (x, y, 0.0), (x, y, 0.19), 0.07, 12); disc('steel', (x, y), 0.06, 0.192, 10)

def extinguisher_sign():
    cyl('red', (0, 0.12, 0.65), (0, 0.12, 1.15), 0.08, 12); sphere('red', (0, 0.12, 1.15), 0.08, 10, 4)
    box('black', (0, 0.12, 1.25), (0.03, 0.03, 0.04)); tube('black', [(0.02, 0.12, 1.25), (0.08, 0.2, 1.1), (0.06, 0.2, 0.8)], 0.008, 4)
    box('steel_dark', (0, 0.02, 0.9), (0.06, 0.02, 0.3))
    box('safety_sign_red', (0, 0.01, 1.6), (0.15, 0.006, 0.15)); text('ESTINTORE', (0, 0.018, 1.6), '+y', 0.045, 'white')

def sign(kind):
    """a safety sign plate: (colour, text)"""
    col, txt = {'fumo': ('safety_sign_red', 'VIETATO FUMARE'), 'dpi': ('safety_sign_blue', 'OBBLIGO DPI'),
                'carichi': ('safety_sign_yellow', 'CARICHI SOSPESI'), 'uscita': ('sign_green', 'USCITA'),
                'alta': ('safety_sign_yellow', 'ALTA TENSIONE'), 'vernice': ('safety_sign_yellow', 'INFIAMMABILE')}[kind]
    box(col, (0, 0.006, 0), (0.24, 0.006, 0.16)); box('white', (0, 0.013, 0.04), (0.08, 0.002, 0.08) if col != 'sign_green' else (0.2, 0.002, 0.11))
    text(txt, (0, 0.016, -0.11), '+y', 0.035, 'black' if col in ('safety_sign_yellow',) else 'white')
    if kind == 'uscita': text('USCITA · EXIT', (0, 0.017, 0.04), '+y', 0.06, 'sign_green')

def clock():
    cyl('black', (0, 0.0, 0), (0, 0.05, 0), 0.2, 24)
    cyl('white', (0, 0.05, 0), (0, 0.052, 0), 0.18, 24)
    for k in range(12): box('black', (0.15 * math.cos(k * 0.5236), 0.054, 0.15 * math.sin(k * 0.5236)), (0.01, 0.002, 0.01))
    box('black', (0.03, 0.056, 0.05), (0.006, 0.002, 0.09), ry=0.6); box('black', (0.06, 0.057, -0.02), (0.005, 0.002, 0.12), ry=-1.3)

def calendar():
    box('red', (0, 0.004, 0.18), (0.21, 0.004, 0.05)); box('paper', (0, 0.004, -0.06), (0.21, 0.003, 0.2))
    text('CANTIERE · 2027', (0, 0.01, 0.18), '+y', 0.035, 'white')
    for r_ in range(5):
        for c_ in range(7): box('grey', (-0.18 + c_ * 0.06, 0.008, 0.06 - r_ * 0.06), (0.02, 0.001, 0.015))

def radio():
    box('yellow_clean', (0, 0.12, 0.12), (0.18, 0.08, 0.1)); cyl('black', (0, 0.205, 0.12), (0, 0.21, 0.12), 0.06, 14)
    box('steel_dark', (0, 0.12, 0.25), (0.18, 0.02, 0.01)); cyl('chrome', (0.15, 0.12, 0.22), (0.25, 0.1, 0.6), 0.003, 4)
    box('screen_green', (0.11, 0.201, 0.17), (0.04, 0.002, 0.015))

def coffee_corner():
    """a coffee corner: a counter with a moka-style espresso machine, cups, sugar, a little fridge, a poster"""
    box('wood_varnish', (0, 0.3, 0.92), (0.8, 0.3, 0.03)); box('white', (0, 0.3, 0.45), (0.78, 0.28, 0.45))
    for k in range(3): box('grey_light', (-0.52 + k * 0.52, 0.585, 0.45), (0.24, 0.005, 0.4)); box('chrome', (-0.52 + k * 0.52, 0.6, 0.8), (0.06, 0.01, 0.008))
    box('red', (-0.35, 0.3, 1.1), (0.16, 0.14, 0.15)); box('chrome', (-0.35, 0.44, 1.05), (0.1, 0.01, 0.03)); box('black', (-0.35, 0.36, 0.97), (0.07, 0.05, 0.015))
    for k in range(5): cyl('white', (0.0 + k * 0.08, 0.4, 0.95), (0.0 + k * 0.08, 0.4, 1.02), 0.03, 10)
    cyl('alu', (0.5, 0.3, 0.95), (0.5, 0.3, 1.15), 0.06, 12)
    box('white', (1.15, 0.3, 0.42), (0.28, 0.3, 0.42)); box('chrome', (1.38, 0.61, 0.55), (0.01, 0.01, 0.15))
    box('paper', (0, 0.005, 1.75), (0.35, 0.004, 0.45)); box('blue', (0, 0.01, 1.95), (0.32, 0.003, 0.2))
    text('REGATA STORICA', (0, 0.013, 1.62), '+y', 0.06, 'red')
    box('cardboard', (-0.65, 0.005, 1.65), (0.15, 0.004, 0.25))
    for k in range(4): box('paper', (-0.7 + (k % 2) * 0.1, 0.01, 1.75 - (k // 2) * 0.15), (0.04, 0.002, 0.06))

def office(L=3.2, H=2.6):
    """a glazed site office: aluminium frame, a desk with a monitor (lit), binders, a chair, papers pinned up"""
    box('wood_grey', (0, 0.9, 0.73), (L / 2 - 0.2, 0.35, 0.02))
    for sx in (-1, 1): box('steel_dark', (sx * (L / 2 - 0.25), 0.9, 0.36), (0.02, 0.33, 0.36))
    box('black', (-0.4, 0.8, 0.95), (0.25, 0.02, 0.16)); box('screen', (-0.4, 0.82, 0.95), (0.23, 0.002, 0.14), rz=0)
    box('black', (-0.4, 0.75, 0.77), (0.06, 0.06, 0.02))
    box('black', (0.3, 1.0, 0.76), (0.2, 0.08, 0.01))
    for k in range(8): box(R.choice(['blue', 'red', 'yellow_clean', 'black', 'green']), (0.5 + k * 0.07, 0.65, 0.88), (0.03, 0.13, 0.13))
    cyl('black', (-0.3, 1.5, 0.25), (-0.3, 1.5, 0.45), 0.03, 6); box('navy', (-0.3, 1.5, 0.5), (0.22, 0.22, 0.04)); box('navy', (-0.3, 1.7, 0.8), (0.22, 0.03, 0.25))
    for k in range(6): box('paper', (-1.2 + k * 0.42, 0.012, 1.5 + 0.1 * (k % 2)), (0.1, 0.003, 0.14), ry=rr(-0.08, 0.08))
    # the glazing towards the room
    yy = 1.9
    for k in range(int(L / 0.8) + 1):
        x = -L / 2 + k * (L / int(L / 0.8)); box('alu', (x, yy, H / 2), (0.025, 0.025, H / 2))
    box('alu', (0, yy, 0.95), (L / 2, 0.03, 0.03)); box('alu', (0, yy, H), (L / 2, 0.03, 0.03))
    box('grey_light', (0, yy, 0.45), (L / 2, 0.02, 0.45))
    box('glass', (0, yy, 1.8), (L / 2, 0.005, 0.83))
    box('grey_light', (0, yy / 2, H + 0.02), (L / 2, yy / 2, 0.02))
    disc('lamp_cool', (0, yy / 2), 0.3, H - 0.01, 12, normal_up=False)
    text('UFFICIO', (0, yy + 0.04, H - 0.2), '+y', 0.12, 'white')

def bell_lamp(x, y, z, drop=1.2):
    """an industrial bell lamp on its cable"""
    cyl('black', (x, y, z), (x, y, z - drop), 0.006, 4)
    cyl('steel_dark', (x, y, z - drop), (x, y, z - drop - 0.3), 0.05, 12, r1=0.32)
    disc('lamp_warm', (x, y), 0.25, z - drop - 0.29, 12, normal_up=False)

def led_strip(x0, x1, y, z, fixture=1.5, gap=1.2):
    """a row of LED batten fixtures (1.5 m bodies with a gap between), each on two wires"""
    L = abs(x1 - x0); n = max(1, int((L + gap) / (fixture + gap))); s = (L - n * fixture) / max(1, n - 1) if n > 1 else 0
    for k in range(n):
        a = min(x0, x1) + k * (fixture + s); b = a + fixture
        box('alu', ((a + b) / 2, y, z + 0.035), (fixture / 2, 0.09, 0.035))
        box('lamp_cool', ((a + b) / 2, y, z - 0.002), (fixture / 2 - 0.04, 0.065, 0.004))
        for x in (a + 0.15, b - 0.15): cyl('steel_dark', (x, y, z + 0.07), (x, y, z + 0.9), 0.004, 4)

def chain_hoist(x, y, ztop, zbot):
    box('red', (x, y, ztop - 0.15), (0.12, 0.1, 0.15))
    for k in range(int((ztop - zbot) / 0.06)):
        z = ztop - 0.32 - k * 0.06; torus('steel', (x - 0.03, y, z), 0.022, 0.006, axis='x' if k % 2 else 'y', segs=(8, 3))
        if k % 3 == 0: torus('steel', (x + 0.03, y, z), 0.022, 0.006, axis='y' if k % 2 else 'x', segs=(8, 3))
    torus('yellow_clean', (x, y, zbot - 0.05), 0.05, 0.012, axis='x', segs=(10, 4), arc=0.7)

def cones_mop():
    for k in range(3):
        x = -0.3 + k * 0.08; z = k * 0.06
        cyl('orange', (x, 0.3, z), (x, 0.3, z + 0.55), 0.17, 12, r1=0.03); box('orange', (x, 0.3, z + 0.02), (0.2, 0.2, 0.02))
        torus('white', (x, 0.3, z + 0.3), 0.1, 0.012, segs=(12, 3))
    cyl('yellow_clean', (0.5, 0.35, 0.0), (0.5, 0.35, 0.3), 0.2, 14); cyl('wood_varnish', (0.5, 0.35, 0.2), (0.45, 0.1, 1.4), 0.012, 6)
    cyl('grey', (0.95, 0.3, 0.0), (0.95, 0.3, 0.8), 0.22, 14); disc('black', (0.95, 0.3), 0.2, 0.8, 14)

def sanding_station():
    """a sanding table with a dust extractor drum, an orbital sander, discs, dust on the floor"""
    box('wood_weathered', (0, 0.5, 0.85), (0.7, 0.45, 0.04));
    for sx in (-1, 1):
        for sy in (0.1, 0.9): box('steel_dark', (sx * 0.62, sy, 0.42), (0.03, 0.03, 0.42))
    box('grey_light', (0, 0.5, 0.9), (0.4, 0.25, 0.01))
    cyl('yellow_clean', (0.2, 0.5, 0.9), (0.2, 0.5, 0.97), 0.07, 12); box('black', (0.2, 0.5, 1.02), (0.05, 0.05, 0.05))
    for k in range(6): cyl(R.choice(['red', 'yellow_clean', 'blue']), (-0.4 + k * 0.01, 0.3, 0.89 + k * 0.004), (-0.4 + k * 0.01, 0.3, 0.893 + k * 0.004), 0.075, 12)
    cyl('steel', (1.1, 0.4, 0.0), (1.1, 0.4, 0.75), 0.25, 14); box('red', (1.1, 0.4, 0.85), (0.22, 0.22, 0.1))
    tube('black', [(1.1, 0.4, 0.9), (0.8, 0.6, 1.2), (0.4, 0.6, 1.0)], 0.03, 6)
    decal('plaster_white', (0.2, 1.1), 0.6, 0.004, 10, seed=3, squash=0.5)

def spray_booth_wall():
    """a paint wall: a filter wall with extraction grilles, a duct up through the roof, spray guns on hooks, masking
    paper on a dispenser, paint tins, colour swatches"""
    box('white', (0, 0.08, 1.5), (1.4, 0.08, 1.5))
    for k in range(6):
        x = -1.15 + k * 0.46; box('grey_light', (x, 0.165, 1.4), (0.2, 0.005, 0.9))
        for j in range(6): box('grey', (x, 0.17, 0.7 + j * 0.28), (0.19, 0.003, 0.01))
    box('steel', (0, 0.4, 3.2), (0.4, 0.4, 0.25)); cyl('steel', (0, 0.4, 3.45), (0, 0.4, 7.5), 0.32, 14)
    for k in range(3):
        x = -0.9 + k * 0.25; cyl('chrome', (x, 0.18, 1.55), (x, 0.26, 1.55), 0.006, 4)
        box('black', (x, 0.28, 1.45), (0.025, 0.02, 0.08)); cyl('alu', (x, 0.3, 1.58), (x, 0.3, 1.7), 0.05, 10)
    cyl('steel_dark', (0.9, 0.3, 1.0), (1.3, 0.3, 1.0), 0.012, 6); cyl('paper', (0.92, 0.3, 1.0), (1.28, 0.3, 1.0), 0.07, 12)
    for k in range(8):
        x = -1.2 + k * 0.33; c = ['red', 'blue', 'white', 'navy', 'green', 'yellow_clean', 'black', 'orange'][k]
        cyl('steel', (x, 0.55, 0.0), (x, 0.55, 0.24), 0.1, 12); disc(c, (x, 0.55), 0.1, 0.242, 12)
    for k in range(10): box(['red', 'blue', 'white', 'navy', 'green', 'yellow_clean', 'black', 'orange', 'teal', 'red_dark'][k], (-1.2 + k * 0.26, 0.17, 2.6), (0.1, 0.003, 0.1))
    text('VERNICIATURA', (0, 0.18, 2.88), '+y', 0.12, 'black')

def wall_cables(L=4.0, z=2.6):
    """cable trays and conduits along a wall, with junction boxes"""
    box('steel', (0, 0.12, z), (L / 2, 0.1, 0.03))
    for k in range(4): cyl(R.choice(['black', 'grey', 'blue']), (-L / 2, 0.08 + k * 0.03, z + 0.05), (L / 2, 0.08 + k * 0.03, z + 0.05), 0.012, 5)
    for x in (-L / 2 + 0.5, L / 2 - 0.5):
        box('grey', (x, 0.06, z - 0.5), (0.15, 0.06, 0.2)); cyl('grey', (x, 0.06, z - 0.3), (x, 0.06, z), 0.02, 6)
        box('safety_sign_yellow', (x, 0.125, z - 0.45), (0.05, 0.002, 0.05))

def floor_cable(pts):
    tube('black', [(x, y, 0.012) for (x, y) in pts], 0.012, 5)

def oars_wall():
    """Venetian oars (remi) and forcole on the wall: the squero's signature"""
    for k in range(4):
        x = -0.9 + k * 0.6
        cyl('wood_varnish', (x, 0.08, 0.3), (x + 0.2, 0.08, 3.6), 0.025, 8)
        box('wood_varnish', (x + 0.21, 0.08, 3.75), (0.03, 0.012, 0.2))
    for k in range(3):
        x = -0.6 + k * 0.6
        box('steel_dark', (x, 0.05, 1.6), (0.05, 0.05, 0.02))
        poly('wood_varnish', [(x - 0.1, 0.1, 1.62), (x + 0.1, 0.1, 1.62), (x + 0.14, 0.1, 2.0), (x + 0.02, 0.1, 1.85), (x - 0.06, 0.1, 2.1), (x - 0.12, 0.1, 1.9)])

def steam_box():
    """the steam-bending corner: a long wooden steam box on trestles, a boiler with its pipe, a bending jig with clamps"""
    box('wood_weathered', (0, 0.4, 1.0), (1.5, 0.18, 0.18))
    for x in (-1.2, 1.2):
        for sy in (-1, 1): cyl('wood_dark', (x + sy * 0.2, 0.4, 0.0), (x, 0.4, 0.82), 0.03, 6)
    box('wood_dark', (-1.52, 0.4, 1.0), (0.02, 0.2, 0.2))
    cyl('copper', (2.0, 0.5, 0.0), (2.0, 0.5, 0.9), 0.25, 14); box('black', (2.0, 0.5, 0.2), (0.27, 0.27, 0.2))
    tube('copper', [(2.0, 0.5, 0.9), (2.0, 0.5, 1.3), (1.55, 0.4, 1.3), (1.5, 0.4, 1.18)], 0.025, 6)
    cyl('steel_dark', (2.1, 0.5, 0.9), (2.1, 0.5, 2.2), 0.06, 8)
    box('wood_dark', (0, 1.4, 0.8), (1.2, 0.35, 0.05))
    for k in range(7):
        an = -0.9 + k * 0.3; x = 0.9 * math.sin(an); y = 1.4 + 0.25 * (1 - math.cos(an))
        box('steel_dark', (x, y - 0.05, 0.9), (0.03, 0.03, 0.1)); box('red', (x, y - 0.1, 0.98), (0.04, 0.015, 0.04))
    torus('wood_varnish', (0, 1.85, 0.88), 0.9, 0.025, axis='z', segs=(20, 4), arc=0.4)
    text('PIEGATURA A VAPORE', (0, 0.6, 1.25), '+y', 0.06, 'paper')

def dyno_panel():
    """the racing shop's data wall: three screens with curves, a rack, a fire suppression bottle"""
    box('black', (0, 0.25, 1.0), (0.6, 0.25, 1.0)); box('steel_dark', (0, 0.5, 1.0), (0.58, 0.003, 0.95))
    for k in range(3):
        box('black', (-0.6 + k * 0.6, 0.15, 2.35), (0.27, 0.03, 0.17)); box('screen', (-0.6 + k * 0.6, 0.181, 2.35), (0.25, 0.002, 0.15))
    for k in range(6): box(['led_green', 'led_amber', 'led_red'][k % 3], (-0.4 + k * 0.16, 0.504, 1.7), (0.02, 0.002, 0.02))
    for k in range(5): box('grey', (0, 0.505, 0.5 + k * 0.2), (0.5, 0.002, 0.07))
    cyl('red', (0.9, 0.2, 0.0), (0.9, 0.2, 1.0), 0.12, 12)
    text('BANCO PROVA', (0, 0.507, 1.85), '+y', 0.08, 'white')

def trophies():
    box('wood_varnish', (0, 0.15, 1.6), (0.8, 0.15, 0.02)); box('wood_varnish', (0, 0.15, 2.1), (0.8, 0.15, 0.02))
    for k in range(5):
        x = -0.6 + k * 0.3
        cyl('wood_dark', (x, 0.15, 1.62), (x, 0.15, 1.68), 0.05, 8); cyl('brass', (x, 0.15, 1.68), (x, 0.15, 1.8 + 0.05 * (k % 2)), 0.015, 6)
        cyl('brass', (x, 0.15, 1.8 + 0.05 * (k % 2)), (x, 0.15, 1.95 + 0.05 * (k % 2)), 0.03, 10, r1=0.07)
    for k in range(4): box(R.choice(['paper', 'blue', 'red']), (-0.5 + k * 0.33, 0.01, 2.5), (0.13, 0.004, 0.18))

def carbon_parts():
    for k in range(3):
        x = -0.6 + k * 0.6
        poly('black', [(x - 0.25, 0.05, 1.2), (x + 0.25, 0.05, 1.2), (x + 0.2, 0.05, 2.1), (x - 0.15, 0.05, 2.0)])
        box('steel_dark', (x, 0.03, 2.05), (0.03, 0.03, 0.03))
    text('CARBONIO', (0, 0.06, 2.35), '+y', 0.08, 'grey_light')

def varnish_room(L=3.0):
    """a small glazed varnishing room: frame, glass, a hanging rail with varnished parts drying, tins on a shelf"""
    D = 2.0; H = 2.6
    for x in (-L / 2, L / 2):
        for y in (0.05, D): box('alu', (x, y, H / 2), (0.03, 0.03, H / 2))
    box('alu', (0, D, H), (L / 2, 0.03, 0.03)); box('alu', (0, D, 0.9), (L / 2, 0.03, 0.03))
    box('glass_frost', (0, D, 1.75), (L / 2, 0.005, 0.85)); box('grey_light', (0, D, 0.45), (L / 2, 0.01, 0.45))
    for x in (-L / 2, L / 2): box('glass_frost', (x, D / 2, 1.4), (0.005, D / 2, 1.2))
    box('grey_light', (0, D / 2, H + 0.02), (L / 2, D / 2, 0.02))
    cyl('steel', (-L / 2 + 0.2, 1.0, 2.3), (L / 2 - 0.2, 1.0, 2.3), 0.015, 6)
    for k in range(5):
        x = -L / 2 + 0.5 + k * 0.5; cyl('steel', (x, 1.0, 2.3), (x, 1.0, 2.0), 0.003, 4)
        box('wood_varnish', (x, 1.0, 1.5), (0.04, 0.12, 0.5))
    box('steel_dark', (0, 0.25, 1.1), (L / 2 - 0.1, 0.2, 0.015))
    for k in range(10): cyl(R.choice(['wood_varnish', 'white', 'blue']), (-1.2 + k * 0.26, 0.25, 1.115), (-1.2 + k * 0.26, 0.25, 1.3), 0.07, 10)
    disc('lamp_warm', (0, D / 2), 0.25, H - 0.01, 12, normal_up=False)
    text('SALA VERNICI', (0, D + 0.04, H - 0.18), '+y', 0.11, 'white')

def plank_stack(L=3.0):
    """timber stacked on bearers: sawn planks of oak and larch, offcuts"""
    for k in range(3): box('wood_dark', (-L / 2 + 0.3 + k * (L - 0.6) / 2, 0.4, 0.05), (0.05, 0.35, 0.05))
    for j in range(6):
        for i in range(3):
            box(R.choice(['wood_weathered', 'wood_varnish', 'wood_grey']), (rr(-0.08, 0.08), 0.15 + i * 0.25, 0.13 + j * 0.05), (L / 2 - rr(0, 0.3), 0.11, 0.022))

def hull_cradle():
    """an old wooden boat on a cradle in restoration: a sandolo hull with half its planks off (built from boxes)"""
    for x in (-1.2, 0.0, 1.2):
        box('wood_dark', (x, 0.9, 0.3), (0.08, 0.7, 0.3)); box('wood_dark', (x, 0.9, 0.62), (0.08, 0.5, 0.04))
    for k in range(9):
        t = (k - 4) / 4.0; x = t * 2.4; w = 0.55 * (1 - 0.65 * t * t)
        for sy in (-1, 1): box('wood_weathered', (x, 0.9 + sy * w, 0.95), (0.03, 0.025, 0.3), rx=sy * 0.35)
    for sy in (-1, 1):
        for j in range(3): box('wood_varnish', (0, 0.9 + sy * (0.35 + j * 0.06), 0.72 + j * 0.13), (2.2 - j * 0.3, 0.012, 0.05), rx=sy * 0.4)
    box('wood_weathered', (0, 0.9, 0.68), (2.5, 0.05, 0.03))

def flags_banners(txt, col='navy'):
    box(col, (0, 0.01, 0), (1.6, 0.01, 0.35)); box('white', (0, 0.02, 0), (1.56, 0.003, 0.31))
    box(col, (0, 0.025, 0), (1.5, 0.003, 0.25)); text(txt, (0, 0.03, 0), '+y', 0.2, 'white')

PROPS = {
    'pegboard': (2.0, 0.1, 2.5, lambda: pegboard()),
    'workbench': (2.0, 0.8, 1.5, lambda: workbench()),
    'workbench_peg': (2.0, 0.8, 2.5, lambda: (workbench(), pegboard())),
    'toolbox_red': (0.9, 0.6, 1.1, lambda: toolbox_roller('red')),
    'toolbox_blue': (0.9, 0.6, 1.1, lambda: toolbox_roller('blue')),
    'drawers': (1.0, 0.65, 1.7, drawer_cabinet),
    'compressor': (1.8, 1.3, 1.2, lambda: (compressor(), hose_reel())),
    'welding': (2.6, 1.4, 2.0, lambda: welding_corner()),
    'bottles': (1.0, 0.4, 1.6, gas_bottles),
    'drums4': (1.4, 1.6, 1.6, lambda: drums(4)),
    'drums2': (1.4, 1.0, 1.6, lambda: drums(2)),
    'shelving': (2.1, 0.65, 2.45, lambda: shelving()),
    'shelving_bins': (2.1, 0.65, 2.45, lambda: shelving(kind='bins')),
    'props': (2.0, 0.25, 2.2, prop_rack),
    'stand': (0.9, 0.9, 1.6, outboard_stand),
    'test_tank': (2.4, 1.3, 1.5, test_tank),
    'jack': (0.4, 1.0, 0.5, trolley_jack),
    'stands': (1.2, 1.1, 1.4, boat_stands),
    'ropes': (1.7, 1.1, 0.8, rope_fenders),
    'extinguisher': (0.4, 0.25, 1.8, extinguisher_sign),
    'coffee': (2.8, 0.65, 2.2, coffee_corner),
    'office': (3.4, 2.0, 2.7, lambda: office()),
    'cones': (1.3, 0.6, 1.4, cones_mop),
    'sanding': (2.4, 1.2, 1.2, sanding_station),
    'spray': (3.0, 0.9, 3.0, spray_booth_wall),
    'oars': (2.4, 0.2, 3.9, oars_wall),
    'steam': (4.4, 1.9, 1.6, steam_box),
    'dyno': (2.0, 0.6, 2.6, dyno_panel),
    'trophies': (1.7, 0.3, 2.7, trophies),
    'carbon': (1.8, 0.1, 2.4, carbon_parts),
    'varnish_room': (3.1, 2.1, 2.7, lambda: varnish_room()),
    'planks': (3.2, 0.9, 0.5, lambda: plank_stack()),
}


# ------------------------------------------------------------------ island props (free-standing on the quay)
def hull_on_stands(mesh='barchino', L=5.1):
    """a boat out of the water on keel blocks and stands, under repair: a game hull, sanded patches, a ladder"""
    for x in (-L * 0.3, 0.0, L * 0.3): box('wood_weathered', (x, 0.0, 0.25), (0.12, 0.35, 0.25))
    for x in (-L * 0.25, L * 0.25):
        for sy in (-1, 1):
            cyl('blue', (x, sy * 1.1, 0.0), (x, sy * 0.92, 0.9), 0.03, 6); box('rubber', (x, sy * 0.85, 0.95), (0.08, 0.05, 0.08))
    mesh_prop('app/src/main/assets/dealer/boats/%s.mesh' % mesh, cur_matrix() @ Matrix.Translation((0, 0, 0.55)) @ Matrix.Rotation(0.03, 4, 'X'))
    for sx in (-0.2, 0.2): cyl('alu', (L * 0.42 + sx, 1.1, 0.0), (L * 0.42 + sx, 0.85, 1.7), 0.02, 6)
    for k in range(5): cyl('alu', (L * 0.42 - 0.2, 1.08 - k * 0.05, 0.3 + k * 0.33), (L * 0.42 + 0.2, 1.08 - k * 0.05, 0.3 + k * 0.33), 0.012, 4)
    box('cloth_blue', (-L * 0.1, 0.0, 0.01), (0.9, 0.5, 0.005))

def pallet_boxes():
    box('wood_weathered', (0, 0.6, 0.07), (0.6, 0.4, 0.07))
    for k in range(5): box('wood_weathered', (0, 0.25 + k * 0.175, 0.145), (0.6, 0.05, 0.01))
    for (x, y, z, w, d, h) in ((-0.3, 0.4, 0.3, 0.28, 0.18, 0.15), (0.3, 0.4, 0.3, 0.28, 0.18, 0.15), (0.0, 0.8, 0.3, 0.55, 0.18, 0.15),
                              (-0.25, 0.6, 0.6, 0.25, 0.35, 0.15), (0.3, 0.55, 0.58, 0.22, 0.2, 0.13)):
        box('cardboard', (x, y, z), (w, d, h), rz=R.uniform(-0.05, 0.05))
        box('paper', (x, y - d - 0.002, z + 0.04), (0.06, 0.002, 0.04))
    box('white', (0, 0.6, 0.78), (0.4, 0.3, 0.004))

def parts_trolley():
    for z in (0.2, 0.55, 0.9): box('steel', (0, 0.4, z), (0.45, 0.3, 0.015))
    for sx in (-1, 1):
        for sy in (0.12, 0.68): cyl('steel', (sx * 0.43, sy, 0.08), (sx * 0.43, sy, 0.95), 0.015, 6); cyl('black', (sx * 0.43, sy - 0.03, 0.05), (sx * 0.43, sy + 0.03, 0.05), 0.04, 8)
    cyl('chrome', (-0.45, 0.12, 1.0), (-0.45, 0.68, 1.0), 0.015, 6)
    for k in range(4): cyl(R.choice(['red', 'black', 'brass', 'steel']), (-0.3 + k * 0.2, 0.4, 0.92), (-0.3 + k * 0.2, 0.4, 0.92 + R.uniform(0.05, 0.18)), R.uniform(0.03, 0.08), 10)
    box('blue', (0.0, 0.4, 0.62), (0.3, 0.2, 0.06)); box('cloth_orange', (0.2, 0.4, 0.23), (0.15, 0.15, 0.02))

def pallet_jack():
    for sy in (-0.18, 0.18): box('steel_dark', (0.0, 0.5 + sy, 0.05), (0.55, 0.08, 0.035))
    box('red', (-0.6, 0.5, 0.25), (0.1, 0.2, 0.2)); cyl('red', (-0.65, 0.5, 0.4), (-0.95, 0.5, 1.15), 0.02, 6)
    box('black', (-0.97, 0.5, 1.18), (0.04, 0.15, 0.03))

def engine_island():
    """two engines on stands side by side with a parts trolley between: the motor bay"""
    with place(-0.85, 0, 0, 0): outboard_stand()
    with place(0.85, 0, 0, 0): outboard_stand()
    with place(0.0, 1.0, 0, 0): parts_trolley()

def _shift(dy, fn):
    with place(0, dy, 0, 0): fn()

ISLANDS = {
    'hull_barchino': (5.6, 2.3, 1.9, lambda: _shift(1.15, lambda: hull_on_stands('barchino', 5.1))),
    'hull_topetta': (6.0, 2.3, 1.9, lambda: _shift(1.15, lambda: hull_on_stands('topetta', 5.6))),
    'engines': (2.6, 1.9, 1.8, engine_island),
    'pallet': (1.3, 1.0, 1.0, pallet_boxes),
    'trolley': (1.0, 0.8, 1.2, parts_trolley),
    'pallet_jack': (1.3, 0.7, 1.2, pallet_jack),
    'toolbox_red': (0.9, 0.6, 1.1, lambda: toolbox_roller('red')),
    'stand': (0.9, 0.9, 1.6, outboard_stand),
    'jack': (0.4, 1.0, 0.5, trolley_jack),
}
