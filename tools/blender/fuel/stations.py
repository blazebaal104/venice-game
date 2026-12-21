"""The fuel stations on the water (distributori per natanti): four kinds, all floating or on piles along a fondamenta the
way Venice's real ones are, so nothing is built on the city's land and no canal is narrowed past its berth.
  1 pontile   a small floating pontoon: one pump, a kiosk, a few bollards
  2 banchina  a medium fuel barge along the quay: three pumps under a canopy, a shop with a window, a price board
  3 marina    a large marina station: a long pontoon with six pumps under a big canopy, a convenience shop, a bar, a boat
              wash, an ice machine, a pump-out station and the office
  4 storica   an island station on piles: a timber dock, a small brick house with a hand-painted sign, an old pump
Exported as landmarks (assets/landmarks/fuel_<id>.mesh and fuel_<id>_lod.mesh) in the city's own material layers, like
the workshops' exteriors. Local frame: x along the quay, +y towards the quay (land), the origin in the middle of the
station and its berth, z = 0 the water. Also writes the landmark lines and the berths for assets/fuel/stations.txt.
  python3 stations.py OUTDIR [render]"""
import sys, os, math, struct, zlib, random
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, '..', 'workshops'))
import bpy, bmesh
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')); import zfight
import numpy as np
from mathutils import Vector, Matrix
bpy.ops.wm.read_factory_settings(use_empty=True)
import lib
from lib import box, boxp, cyl, tube, torus, disc, sphere, decal, text, poly, quad, place, gm, build_objects
OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else sys.argv[-1])
RENDER = 'render' in sys.argv
os.makedirs(OUT, exist_ok=True)
lib.base_materials()

# city material layers (assets/tex/c_NN): code = layer (>= 0) with a tint, or -1 - gloss flat, -0.5 a light
EXT = {}
def em(name, code, rgb):
    gm(name, rgb, emit=(2.0 if code == -0.5 else 0.0)); EXT[name] = (code, rgb)
em('x_brick', 11, (1.0, 0.95, 0.92)); em('x_plaster', 16, (1.0, 1.0, 1.0)); em('x_concrete', 10, (1.0, 1.0, 1.0))
em('x_istria', 16, (1.05, 1.05, 1.02)); em('x_roof', 19, (1.0, 1.0, 1.0)); em('x_metal', 31, (0.9, 0.92, 0.95))
em('x_metal_dark', 31, (0.35, 0.37, 0.4)); em('x_wood', 26, (1.0, 1.0, 1.0)); em('x_wood_dark', 28, (1.0, 1.0, 1.0)); em('x_rust', 33, (1.0, 1.0, 1.0))
em('x_red', -1.5, (0.72, 0.08, 0.06)); em('x_yellow', -1.45, (0.95, 0.68, 0.06)); em('x_black', -1.3, (0.05, 0.05, 0.06)); em('x_white', -1.4, (0.9, 0.9, 0.88))
em('x_dark', -1.1, (0.03, 0.035, 0.04)); em('x_glass', -1.9, (0.12, 0.2, 0.25)); em('x_steel', -1.7, (0.55, 0.58, 0.6))
em('x_weed', 26, (0.32, 0.42, 0.22)); em('x_wet', 17, (0.45, 0.45, 0.42)); em('x_stain', -1.6, (0.06, 0.06, 0.07))
em('x_green', -1.15, (0.18, 0.42, 0.16)); em('x_leaf', -1.1, (0.12, 0.32, 0.12)); em('x_terracotta', -1.1, (0.62, 0.3, 0.18))
em('x_orange', -1.4, (0.98, 0.42, 0.04)); em('x_blue', -1.45, (0.06, 0.22, 0.6)); em('x_navy', -1.4, (0.04, 0.08, 0.2))
em('x_rubber', -1.15, (0.06, 0.06, 0.06)); em('x_hose', -1.3, (0.04, 0.04, 0.05)); em('x_chrome', -1.85, (0.78, 0.8, 0.82))
em('x_pad', -1.05, (0.92, 0.92, 0.88)); em('x_cream', -1.15, (0.92, 0.86, 0.7)); em('x_rope', -1.05, (0.78, 0.68, 0.48))
em('x_light', -0.5, (1.0, 0.92, 0.75)); em('x_led', -0.5, (0.85, 0.95, 1.0)); em('x_screen', -0.5, (0.45, 1.0, 0.55))
em('x_screen_r', -0.5, (1.0, 0.45, 0.2)); em('x_sign_w', -0.5, (0.96, 0.96, 0.92)); em('x_lamp', -0.5, (1.0, 0.78, 0.45))
em('x_paint_red', -1.05, (0.66, 0.14, 0.1)); em('x_paint_green', -1.05, (0.12, 0.34, 0.22)); em('x_paint_ivory', -1.05, (0.93, 0.88, 0.74))

R = random.Random(7)
def ru(a, b): return a + (b - a) * R.random()
DET = [True]          # False: the light model (big shapes only)
def col(name, rgb, code=-1.3):
    if name not in EXT: em(name, code, rgb)
    return name

# ------------------------------------------------------------------ pieces (each in its own frame: x along, +y towards
# whoever uses it, z up), placed with lib.place
def pontoon(x0, x1, y0, y1, deck=0.5, wood=True, edge='x_rubber'):
    """a floating pontoon: dark steel floats under the deck, the deck boards, a rubber rubbing strip all round"""
    box('x_metal_dark', ((x0 + x1) / 2, (y0 + y1) / 2, deck / 2 - 0.25), ((x1 - x0) / 2 - 0.05, (y1 - y0) / 2 - 0.05, deck / 2 + 0.2), grid=True, cell=2.0)
    if wood:
        n = int((x1 - x0) / 0.16)
        box('x_wood', ((x0 + x1) / 2, (y0 + y1) / 2, deck - 0.02), ((x1 - x0) / 2, (y1 - y0) / 2, 0.03), grid=True, cell=1.5)
        if DET[0]:
            for k in range(1, n):
                box('x_wood_dark', (x0 + k * 0.16, (y0 + y1) / 2, deck + 0.012), (0.004, (y1 - y0) / 2 - 0.02, 0.002))
    else:
        box('x_concrete', ((x0 + x1) / 2, (y0 + y1) / 2, deck - 0.02), ((x1 - x0) / 2, (y1 - y0) / 2, 0.03), grid=True, cell=1.5)
    for (a, b) in (((x0, y0), (x1, y0)), ((x1, y0), (x1, y1)), ((x1, y1), (x0, y1)), ((x0, y1), (x0, y0))):
        cyl(edge, (a[0], a[1], deck - 0.12), (b[0], b[1], deck - 0.12), 0.07, 6, caps=False)
    # the waterline: weed and wet steel
    box('x_weed', ((x0 + x1) / 2, (y0 + y1) / 2, -0.04), ((x1 - x0) / 2 - 0.03, (y1 - y0) / 2 - 0.03, 0.06))

def cleat(x, y, z):
    box('x_steel', (x, y, z + 0.05), (0.04, 0.04, 0.05)); box('x_steel', (x, y, z + 0.11), (0.16, 0.035, 0.025))

def bollard(x, y, z, h=0.45, m='x_metal_dark'):
    cyl(m, (x, y, z), (x, y, z + h), 0.11, 10); sphere(m, (x, y, z + h), 0.14, 10, 5, 0.6)
    if DET[0]: torus('x_white', (x, y, z + h * 0.55), 0.115, 0.012, segs=(12, 4))

def fender(x, y, z, vertical=True, m='x_navy'):
    if vertical:
        cyl(m, (x, y, z - 0.75), (x, y, z - 0.1), 0.13, 10); sphere(m, (x, y, z - 0.1), 0.13, 10, 4, 0.5); sphere(m, (x, y, z - 0.75), 0.13, 10, 4, 0.5)
        if DET[0]: cyl('x_rope', (x, y, z - 0.05), (x, y + 0.15, z + 0.15), 0.01, 4)
    else:
        cyl(m, (x - 0.35, y, z), (x + 0.35, y, z), 0.12, 10)

def rope_coil(x, y, z):
    if not DET[0]: return
    torus('x_rope', (x, y, z + 0.03), 0.2, 0.03, segs=(14, 4)); torus('x_rope', (x, y, z + 0.08), 0.16, 0.03, segs=(12, 4))

def ladder(x, y, z, depth=1.2):
    for d in (-0.2, 0.2): cyl('x_steel', (x + d, y, z - depth), (x + d, y, z + 0.6), 0.022, 6)
    if DET[0]:
        for k in range(int((depth + 0.5) / 0.3)): cyl('x_steel', (x - 0.2, y, z - depth + 0.15 + k * 0.3), (x + 0.2, y, z - depth + 0.15 + k * 0.3), 0.016, 5)

def lamp_post(x, y, z, h=3.6, arm=0.6, sy=-1):
    cyl('x_metal_dark', (x, y, z), (x, y, z + h), 0.05, 8); cyl('x_metal_dark', (x, y, z + h), (x, y + sy * arm, z + h + 0.1), 0.03, 6)
    box('x_metal_dark', (x, y + sy * arm, z + h + 0.08), (0.16, 0.12, 0.05)); box('x_lamp', (x, y + sy * arm, z + h + 0.025), (0.13, 0.09, 0.01))

def extinguisher(x, y, z):
    cyl('x_red', (x, y, z), (x, y, z + 0.5), 0.08, 10); sphere('x_red', (x, y, z + 0.5), 0.08, 10, 4, 0.6)
    if DET[0]:
        cyl('x_black', (x, y, z + 0.56), (x, y, z + 0.62), 0.02, 6); tube('x_hose', [(x, y, z + 0.58), (x + 0.1, y + 0.05, z + 0.4), (x + 0.09, y + 0.07, z + 0.2)], 0.012, 5)
        box('x_white', (x, y - 0.081, z + 0.3), (0.05, 0.002, 0.08))

def hazard_sign(x, y, z, face='-y', kind='fire', base=None):
    """a sign on its own post (from the deck at [base]) or on a wall: a white plate, the yellow triangle or the red
    no-smoking roundel on it"""
    if not DET[0]: return
    fy = -1 if face == '-y' else 1
    if base is not None:
        cyl('x_metal_dark', (x, y - fy * 0.04, base), (x, y - fy * 0.04, z + 0.05), 0.025, 6)
    box('x_white', (x, y, z), (0.2, 0.012, 0.2))
    yy = y + fy * 0.025
    if kind == 'fire':
        tri = [(x - 0.17, yy, z - 0.14), (x + 0.17, yy, z - 0.14), (x, yy, z + 0.16)]
        poly('x_yellow', tri if fy < 0 else tri[::-1])
        yy2 = y + fy * 0.04; tri2 = [(x - 0.09, yy2, z - 0.09), (x + 0.09, yy2, z - 0.09), (x, yy2, z + 0.07)]
        poly('x_black', tri2 if fy < 0 else tri2[::-1])
    else:
        ring = [(x + 0.16 * math.cos(2 * math.pi * k / 18), yy, z + 0.16 * math.sin(2 * math.pi * k / 18)) for k in range(18)]
        poly('x_red', ring if fy > 0 else ring[::-1])
        yy2 = y + fy * 0.04
        inner = [(x + 0.12 * math.cos(2 * math.pi * k / 18), yy2, z + 0.12 * math.sin(2 * math.pi * k / 18)) for k in range(18)]
        poly('x_white', inner if fy > 0 else inner[::-1])
        box('x_black', (x, y + fy * 0.055, z), (0.08, 0.004, 0.018))
        box('x_red', (x, y + fy * 0.07, z), (0.115, 0.004, 0.016), ry=0.785)

def spill_kit(x, y, z, rz=0.0):
    """the yellow spill-kit bin with absorbent pads and a sack of sand"""
    with place(x, y, z, rz):
        box('x_yellow', (0, 0, 0.35), (0.38, 0.28, 0.35)); box('x_yellow', (0, 0.02, 0.73), (0.4, 0.3, 0.04))
        if DET[0]:
            text('SPILL KIT', (0, -0.285, 0.45), '-y', 0.12, 'x_black', depth=0.004)
            for k in range(4): box('x_pad', (0.62 + k * 0.012, ru(-0.05, 0.05), 0.02 + k * 0.012), (0.22, 0.22, 0.006))
            cyl('x_cream', (-0.62, 0, 0.0), (-0.62, 0, 0.32), 0.18, 8, r1=0.14)

def drip_tray(x, y, z, w=0.7, d=0.5):
    box('x_metal_dark', (x, y, z + 0.03), (w / 2, d / 2, 0.03))
    if DET[0]: decal('x_stain', (x + ru(-0.1, 0.1), y + ru(-0.1, 0.1)), min(w, d) * 0.35, z + 0.065, seed=R.randint(0, 999))

def bench(x, y, z, rz=0.0):
    with place(x, y, z, rz):
        box('x_wood', (0, 0, 0.44), (0.75, 0.2, 0.03)); box('x_wood', (0, 0.19, 0.7), (0.75, 0.025, 0.14))
        for d in (-0.62, 0.62): box('x_metal_dark', (d, 0, 0.22), (0.03, 0.2, 0.22)); box('x_metal_dark', (d, 0.19, 0.55), (0.03, 0.02, 0.3))

def bin_(x, y, z):
    cyl('x_green', (x, y, z), (x, y, z + 0.8), 0.22, 12); cyl('x_metal_dark', (x, y, z + 0.8), (x, y, z + 0.84), 0.24, 12)

def planter(x, y, z, big=False):
    r = 0.32 if big else 0.22
    cyl('x_terracotta', (x, y, z), (x, y, z + r * 1.6), r * 0.8, 10, r1=r)
    if DET[0]:
        for k in range(3 if big else 2):
            sphere('x_leaf' if k % 2 else 'x_green', (x + ru(-0.08, 0.08), y + ru(-0.08, 0.08), z + r * 1.6 + 0.15 + k * 0.15), r * (0.9 - 0.15 * k), 8, 6, 0.85)

def jerry_can(x, y, z, s=1.0, m='x_red', rz=0.0):
    with place(x, y, z, rz, s):
        box(m, (0, 0, 0.17), (0.17, 0.08, 0.17))
        if DET[0]:
            cyl(m, (0.1, 0, 0.34), (0.13, 0, 0.4), 0.03, 6); box(m, (-0.04, 0, 0.36), (0.09, 0.012, 0.02))
            box('x_black', (0, -0.081, 0.17), (0.12, 0.002, 0.012), ry=0.6); box('x_black', (0, -0.081, 0.17), (0.12, 0.002, 0.012), ry=-0.6)

def oil_bottle(x, y, z, m):
    box(m, (x, y, z + 0.1), (0.05, 0.03, 0.1)); cyl('x_black', (x + 0.02, y, z + 0.2), (x + 0.02, y, z + 0.24), 0.015, 6)

def shop_shelves(x0, x1, y, z, h=1.7, rows=4, face_y=-1):
    """the shelves behind the shop window, stocked: jerry cans, oil, coiled ropes, fenders, snacks and drinks"""
    box('x_metal', ((x0 + x1) / 2, y, z + h / 2), ((x1 - x0) / 2, 0.02, h / 2))
    if not DET[0]: return
    prods = ['x_red', 'x_yellow', 'x_blue', 'x_green', 'x_orange', 'x_white', 'x_navy']
    for r in range(rows):
        zz = z + 0.15 + r * (h - 0.2) / rows
        box('x_metal', ((x0 + x1) / 2, y + face_y * 0.18, zz), ((x1 - x0) / 2, 0.18, 0.012))
        xx = x0 + 0.08
        while xx < x1 - 0.12:
            kind = (r * 5 + int(xx * 7)) % 6
            if r == 0 and kind < 3:
                jerry_can(xx + 0.1, y + face_y * 0.18, zz + 0.012, 0.75, R.choice(['x_red', 'x_red', 'x_yellow']), 0.0); xx += 0.32
            elif kind == 3:
                torus('x_rope' if R.random() < 0.6 else 'x_blue', (xx + 0.1, y + face_y * 0.2, zz + 0.05), 0.09, 0.025, segs=(10, 4)); xx += 0.24
            elif kind == 4:
                for k in range(3): oil_bottle(xx + k * 0.09, y + face_y * 0.18, zz + 0.012, R.choice(['x_black', 'x_red', 'x_yellow', 'x_blue'])); xx += 0.3
            else:
                for k in range(4): box(R.choice(prods), (xx + k * 0.06, y + face_y * 0.16, zz + 0.012 + 0.08), (0.025, 0.06, 0.08)); xx += 0.28

def fuel_pump(cols, labels=('BENZINA', 'GASOLIO'), retro=False):
    """one dispenser in its own frame, its face to -y: the cabinet in the station's colours, the price displays, a nozzle
    on a hook each side with its hose, a drip tray, a hazard sticker and the extinguisher at its foot"""
    a, b = cols
    if retro:
        # the old round-top pump of an island station: cream body, a red hood, a glass globe
        box('x_cream', (0, 0, 0.75), (0.24, 0.2, 0.75)); cyl(a, (0, 0, 1.5), (0, 0, 1.62), 0.26, 16)
        sphere('x_lamp', (0, 0, 1.86), 0.2, 12, 8); cyl(a, (0, 0, 1.62), (0, 0, 1.68), 0.12, 10)
        if DET[0]:
            box('x_dark', (0, -0.205, 1.12), (0.15, 0.004, 0.17)); box('x_screen_r', (0, -0.209, 1.16), (0.11, 0.002, 0.04))
            text(labels[0], (0, -0.21, 0.6), '-y', 0.075, a, depth=0.003)
            cyl('x_chrome', (0.25, 0, 1.05), (0.31, 0, 1.0), 0.02, 6); tube('x_hose', [(0.25, 0, 1.2), (0.38, -0.05, 0.6), (0.33, -0.1, 0.12), (0.3, 0.05, 1.0)], 0.022, 6)
        box('x_metal_dark', (0, 0, 0.03), (0.32, 0.28, 0.03))
        return
    box('x_concrete', (0, 0, 0.08), (0.55, 0.38, 0.08))             # the island
    box(a, (0, 0, 1.0), (0.4, 0.24, 0.85))
    box(b, (0, -0.241, 1.62), (0.4, 0.003, 0.12)); box(b, (0, 0.241, 1.62), (0.4, 0.003, 0.12))
    box('x_white', (0, 0, 1.9), (0.42, 0.26, 0.04))
    for sy in (-1, 1):
        box('x_dark', (0, sy * 0.242, 1.25), (0.3, 0.004, 0.2))
        box('x_screen', (0, sy * 0.247, 1.34), (0.24, 0.002, 0.045)); box('x_screen', (0, sy * 0.247, 1.2), (0.24, 0.002, 0.03))
        if DET[0]:
            box('x_screen_r', (0, sy * 0.247, 1.1), (0.12, 0.002, 0.02))
            text(labels[0], (-0.2, sy * 0.25, 0.78), '-y' if sy < 0 else '+y', 0.06, 'x_white', depth=0.003)
            text(labels[1], (0.2, sy * 0.25, 0.78), '-y' if sy < 0 else '+y', 0.06, 'x_white', depth=0.003)
            box('x_dark', (0, sy * 0.243, 0.95), (0.07, 0.003, 0.06))                    # card reader / keypad
            for k in range(9): box('x_steel', (-0.03 + (k % 3) * 0.03, sy * 0.246, 0.92 + (k // 3) * 0.025), (0.009, 0.002, 0.008))
            poly('x_yellow', [(0.3, sy * 0.245, 0.4), (0.38, sy * 0.245, 0.4), (0.34, sy * 0.245, 0.47)][:: (1 if sy < 0 else -1)])
    # nozzles on their hooks at the ends, hoses looping down and up into the cabinet top
    for sx, ncol in ((-1, 'x_green'), (1, 'x_yellow' if labels[1] == 'GASOLIO' else 'x_black')):
        x = sx * 0.42
        box('x_steel', (x + sx * 0.03, -0.1, 1.15), (0.03, 0.05, 0.08))
        cyl(ncol, (x + sx * 0.07, -0.12, 1.2), (x + sx * 0.07, -0.12, 1.05), 0.03, 8)
        if DET[0]:
            cyl('x_chrome', (x + sx * 0.07, -0.12, 1.05), (x + sx * 0.07, -0.18, 0.95), 0.012, 6)
            tube('x_hose', [(x - sx * 0.05, 0.0, 1.88), (x + sx * 0.2, -0.05, 1.7), (x + sx * 0.26, -0.15, 0.9), (x + sx * 0.18, -0.2, 0.4),
                            (x + sx * 0.12, -0.16, 0.55), (x + sx * 0.08, -0.12, 1.22)], 0.018, 6)
    drip_tray(0, -0.55, 0.0, 1.0, 0.35)
    extinguisher(0.62, 0.15, 0.16)

def canopy(x0, x1, y0, y1, h, fascia, under='x_white', posts=None, thick=0.45):
    """a flat canopy on posts: the white soffit with LED panels, the fascia band in the brand's colour"""
    xc = (x0 + x1) / 2; yc = (y0 + y1) / 2; hx = (x1 - x0) / 2; hy = (y1 - y0) / 2
    box(under, (xc, yc, h + 0.02), (hx, hy, 0.02), grid=True, cell=2.0)
    box('x_white', (xc, yc, h + thick - 0.03), (hx, hy, 0.03))
    for (cx, cy, ex, ey) in ((xc, y0, hx, 0.03), (xc, y1, hx, 0.03), (x0, yc, 0.03, hy), (x1, yc, 0.03, hy)):
        box(fascia, (cx, cy, h + thick / 2), (ex, ey, thick / 2))
    # the LED panels underneath (the light at night)
    nx = max(1, int((x1 - x0) / 2.4)); ny = max(1, int((y1 - y0) / 2.4))
    for i in range(nx):
        for j in range(ny):
            box('x_led', (x0 + (i + 0.5) * (x1 - x0) / nx, y0 + (j + 0.5) * (y1 - y0) / ny, h - 0.005), (0.35, 0.35, 0.008))
    for (px, py) in (posts or ((x0 + 0.4, yc), (x1 - 0.4, yc))):
        box('x_white', (px, py, h / 2), (0.14, 0.14, h / 2)); box('x_concrete', (px, py, 0.12), (0.2, 0.2, 0.12))
        if DET[0]: box(fascia, (px, py, 0.6), (0.145, 0.145, 0.04))

def kiosk(x, y, z, w, d, h, wall, roof, sign_txt=None, sign_m='x_sign_w', sign_bg='x_blue', door_side=1, shelves=True):
    """a small building on the deck: walls, the shop window to -y with stocked shelves behind it, a door, the roof"""
    with place(x, y, z, 0.0):
        hw = w / 2; hd = d / 2
        box(wall, (0, hd - 0.06, h / 2), (hw, 0.06, h / 2), grid=True, cell=1.0)
        for sx in (-1, 1): box(wall, (sx * (hw - 0.06), 0, h / 2), (0.06, hd, h / 2), grid=True, cell=1.0)
        # the front: a low wall, the big window, the door
        box(wall, (0, -hd + 0.06, 0.4), (hw, 0.06, 0.4)); box(wall, (0, -hd + 0.06, h - 0.2), (hw, 0.06, 0.2))
        box('x_glass', (0, -hd + 0.05, (0.8 + h - 0.4) / 2), (hw - 0.1, 0.012, (h - 1.2) / 2))
        for k in range(int(w / 1.2) + 1): box('x_metal_dark', (-hw + 0.06 + k * (w - 0.12) / max(1, int(w / 1.2)), -hd + 0.04, (0.8 + h - 0.4) / 2), (0.03, 0.03, (h - 1.2) / 2))
        dxd = door_side * (hw - 0.6)
        box('x_dark', (dxd, -hd + 0.02, 1.05), (0.45, 0.02, 1.05)); box('x_glass', (dxd, -hd + 0.0, 1.2), (0.35, 0.012, 0.75))
        box('x_chrome', (dxd - door_side * 0.28, -hd - 0.03, 1.05), (0.012, 0.03, 0.2))
        # inside: the floor, a light, the shelves seen through the glass
        box('x_white', (0, 0, 0.02), (hw - 0.1, hd - 0.1, 0.02)); box('x_light', (0, 0, h - 0.05), (hw * 0.6, 0.15, 0.01))
        if shelves: shop_shelves(-hw + 0.25, hw - 0.25, hd - 0.2, 0.05, min(1.8, h - 0.5), 4, -1)
        if DET[0]: box('x_white', (dxd + door_side * 0.0, -hd - 0.001, 1.6), (0.12, 0.002, 0.16)); text('APERTO\n7-20', (dxd, -hd - 0.004, 1.6), '-y', 0.045, 'x_black', depth=0.002)
        # the roof, a little overhang
        box(roof, (0, 0, h + 0.08), (hw + 0.25, hd + 0.25, 0.08))
        if sign_txt:
            sw = min(w - 0.2, len(sign_txt) * 0.17 + 0.4)
            box(sign_bg, (0, -hd - 0.27, h + 0.38), (sw / 2, 0.04, 0.22))
            text(sign_txt, (0, -hd - 0.32, h + 0.38), '-y', 0.22, sign_m, depth=0.02)

def price_board(x, y, z, cols, brand, fuels=('BENZINA', 'GASOLIO'), h=2.6, rz=0.0):
    """the price totem: the brand on top, a line per fuel with its lit digits, the opening hours under it"""
    a, b = cols
    with place(x, y, z, rz):
        box('x_concrete', (0, 0, 0.1), (0.42, 0.18, 0.1))
        box(a, (0, 0, h / 2 + 0.1), (0.36, 0.1, h / 2))
        box('x_white', (0, -0.101, h - 0.15), (0.34, 0.002, 0.22)); text(brand, (0, -0.104, h - 0.15), '-y', 0.12, a, depth=0.004)
        for i, f in enumerate(fuels):
            zz = h - 0.62 - i * 0.42
            box('x_dark', (0, -0.101, zz), (0.32, 0.003, 0.17))
            if DET[0]: text(f, (-0.16, -0.106, zz), '-y', 0.065, 'x_white', depth=0.002)
            box('x_screen_r', (0.13, -0.106, zz), (0.15, 0.002, 0.09))
            if DET[0]:
                for k in range(4): box('x_dark', (0.03 + k * 0.07, -0.108, zz), (0.006, 0.002, 0.07))
        box('x_white', (0, -0.101, 0.6), (0.3, 0.002, 0.16))
        if DET[0]: text('SELF 24H\nSERVITO 7-20', (0, -0.104, 0.6), '-y', 0.055, 'x_black', depth=0.002)

def boom(x0, x1, y, segs=None):
    """an oil-spill boom on the water: orange floats with a yellow skirt, chained"""
    n = segs or max(2, int(abs(x1 - x0) / 1.4))
    for k in range(n):
        xa = x0 + (x1 - x0) * k / n; xb = x0 + (x1 - x0) * (k + 1) / n
        cyl('x_orange', (xa + 0.06, y + 0.05 * math.sin(k), 0.06), (xb - 0.06, y + 0.05 * math.sin(k + 1), 0.06), 0.12, 8)
        if DET[0]: box('x_yellow', ((xa + xb) / 2, y, -0.12), (abs(xb - xa) / 2 - 0.05, 0.01, 0.12))

def moored_boat(x, y, rz, L=5.2, hull='x_white', trim='x_blue', cover=None):
    """a small open boat tied up alongside: hull, gunwale, console, outboard (low detail is enough at the berth)"""
    with place(x, y, 0.0, rz):
        hw = L * 0.19
        for k in range(10):
            u0 = -L / 2 + L * k / 10; u1 = u0 + L / 10
            uc = (u0 + u1) / 2; t = (uc + L / 2) / L
            w = hw * (1 - (max(0, t - 0.72) / 0.28) ** 1.6 * 0.85)
            box(hull, (uc, 0, 0.32), (L / 20 + 0.005, w, 0.3 + 0.08 * t))
            box(trim, (uc, 0, 0.64 + 0.08 * t), (L / 20 + 0.005, w + 0.01, 0.025))
        box('x_wood', (0, 0, 0.5), (L * 0.36, hw * 0.85, 0.02))
        box('x_white', (-L * 0.05, 0, 0.85), (0.25, 0.3, 0.33)); box('x_glass', (0.0, 0, 1.25), (0.02, 0.32, 0.1), ry=-0.6)
        box('x_dark', (-L / 2 - 0.15, 0, 0.75), (0.2, 0.18, 0.35)); box('x_dark', (-L / 2 - 0.15, 0, 0.1), (0.06, 0.05, 0.35))
        if cover: box(cover, (L * 0.15, 0, 0.75), (L * 0.22, hw * 0.8, 0.06))

def gangway(x, y0, y1, z0, z1, w=1.1):
    """the hinged bridge from the quay down to the floating deck, with handrails"""
    L = abs(y1 - y0); s = 1 if y1 > y0 else -1
    a = math.atan2(z1 - z0, L)
    box('x_metal', (x, (y0 + y1) / 2, (z0 + z1) / 2), (w / 2, L / 2, 0.04), rx=s * a)
    for sx in (-1, 1):
        cyl('x_steel', (x + sx * w / 2, y0, z0 + 1.0), (x + sx * w / 2, y1, z1 + 1.0), 0.025, 6)
        for k in range(int(L / 1.0) + 1):
            yy = y0 + s * min(L, k * 1.0); zz = z0 + (z1 - z0) * min(L, k * 1.0) / L
            cyl('x_steel', (x + sx * w / 2, yy, zz), (x + sx * w / 2, yy, zz + 1.0), 0.02, 5)

def piles(xs, ys, top, m='x_wood_dark'):
    for x in xs:
        for y in ys:
            cyl(m, (x, y, -1.5), (x, y, top), 0.13, 8)
            cyl('x_weed', (x, y, -1.5), (x, y, 0.3), 0.135, 8)

def pump_out(x, y, z):
    """the grey pump-out post for holding tanks, its hose on a reel"""
    box('x_metal', (x, y, z + 0.55), (0.25, 0.2, 0.55)); box('x_blue', (x, y - 0.201, z + 0.85), (0.2, 0.002, 0.15))
    if DET[0]:
        text('PUMP OUT', (x, y - 0.205, z + 0.85), '-y', 0.06, 'x_white', depth=0.002)
        torus('x_hose', (x + 0.35, y, z + 0.6), 0.25, 0.03, axis='x', segs=(14, 5)); cyl('x_metal_dark', (x + 0.27, y, z + 0.6), (x + 0.43, y, z + 0.6), 0.05, 8)

def ice_machine(x, y, z):
    box('x_white', (x, y, z + 0.9), (0.55, 0.45, 0.9)); box('x_blue', (x, y - 0.451, z + 1.55), (0.5, 0.003, 0.2))
    text('GHIACCIO', (x, y - 0.455, z + 1.55), '-y', 0.13, 'x_white', depth=0.004)
    box('x_chrome', (x, y - 0.46, z + 0.8), (0.4, 0.01, 0.02)); box('x_screen', (x + 0.3, y - 0.453, z + 1.2), (0.08, 0.002, 0.05))

def boat_wash(x, y, z, L=2.6):
    """a wash station: a frame with the jet lance on its hose and a soap dispenser"""
    for sx in (-1, 1): cyl('x_steel', (x + sx * L / 2, y, z), (x + sx * L / 2, y, z + 2.6), 0.05, 8)
    cyl('x_steel', (x - L / 2, y, z + 2.6), (x + L / 2, y, z + 2.6), 0.05, 8)
    box('x_blue', (x, y, z + 2.85), (L / 2, 0.04, 0.2)); text('LAVAGGIO', (x, y - 0.05, z + 2.85), '-y', 0.18, 'x_white', depth=0.01)
    box('x_white', (x - L / 2 + 0.25, y + 0.1, z + 1.1), (0.2, 0.15, 0.4)); box('x_screen', (x - L / 2 + 0.25, y - 0.051, z + 1.3), (0.08, 0.002, 0.05))
    if DET[0]:
        torus('x_hose', (x + L / 2 - 0.1, y, z + 1.6), 0.3, 0.025, axis='x', segs=(14, 4)); cyl('x_yellow', (x + L / 2 - 0.25, y - 0.05, z + 1.2), (x + L / 2 - 0.25, y - 0.05, z + 1.8), 0.025, 6)
        decal('x_wet', (x, y - 0.6), 0.9, z + 0.004, seed=3, squash=0.6)

def cafe_table(x, y, z):
    cyl('x_metal_dark', (x, y, z), (x, y, z + 0.72), 0.03, 6); cyl('x_white', (x, y, z + 0.72), (x, y, z + 0.75), 0.35, 14)
    for a in (0.3, 0.3 + math.pi):
        cx = x + 0.55 * math.cos(a); cy = y + 0.55 * math.sin(a)
        box('x_metal_dark', (cx, cy, z + 0.44), (0.2, 0.2, 0.02))
        if DET[0]: box('x_metal_dark', (cx + 0.18 * math.cos(a), cy + 0.18 * math.sin(a), z + 0.68), (0.02, 0.2, 0.22), rz=a)
    if DET[0]:
        cyl('x_white', (x + 0.05, y, z + 0.75), (x + 0.05, y, z + 0.83), 0.035, 8)

def umbrella(x, y, z, m):
    cyl('x_white', (x, y, z), (x, y, z + 2.4), 0.03, 6); cyl(m, (x, y, z + 2.1), (x, y, z + 2.45), 1.3, 12, r1=0.05)

def stains(x0, x1, y0, y1, z, n=6):
    if not DET[0]: return
    for k in range(n): decal('x_stain', (ru(x0, x1), ru(y0, y1)), ru(0.15, 0.45), z + 0.004 + k * 0.0003, seed=R.randint(0, 9999), squash=ru(0.5, 1))

def hours_sign(x, y, z, face='-y'):
    box('x_white', (x, y, z), (0.25, 0.01, 0.18))
    if DET[0]: text('ORARIO\nLUN-SAB 7-20\nDOM 8-13', (x, y - 0.013, z), face, 0.045, 'x_black', depth=0.002)

# ------------------------------------------------------------------ the four kinds
# each returns (L, D): length along the quay and depth of the structure out on the water, the berth is 3.6 m beyond it.
# The local frame here: x along the quay, the quay edge at y = QY (set per station), the berth on the -y side.

def kind1(st):
    """pontile: a small floating pontoon with one pump, a kiosk, bollards"""
    L, D = 12.0, 4.0
    qy = st['qy']; y1 = qy - 0.5; y0 = y1 - D; z = 0.5
    pontoon(-L / 2, L / 2, y0, y1, z, wood=True)
    gangway(-L / 2 + 1.6, qy + 0.3, y1 - 0.3, 1.0, z + 0.03)
    for xx in (-L / 2 + 0.4, L / 2 - 0.4):
        cyl('x_metal_dark', (xx, y1 + 0.2, -1.5), (xx, y1 + 0.2, 2.2), 0.14, 10)          # the guide piles that hold it
        torus('x_steel', (xx, y1 + 0.2, z + 0.1), 0.2, 0.03, segs=(10, 4))
    cols = st['cols']
    with place(0.6, y0 + 1.3, z, math.pi * 0): fuel_pump(cols, st['fuels'])
    kiosk(-2.8, y1 - 1.3, z, 2.6, 2.0, 2.4, st.get('wall', 'x_white'), 'x_metal_dark', st['short'], 'x_sign_w', cols[0], door_side=1)
    # a small canopy over the pump
    canopy(-0.9, 2.1, y0 + 0.2, y1 - 0.2, 3.0, cols[0], posts=((-0.6, y1 - 0.5), (1.8, y1 - 0.5)), thick=0.35)
    for xx in (-L / 2 + 0.35, -1.0, 3.2, L / 2 - 0.35): cleat(xx, y0 + 0.2, z)
    for xx in (-4.5, -2.0, 1.5, 4.2): fender(xx, y0 - 0.05, z)
    bollard(L / 2 - 0.5, y1 - 0.5, z); bollard(-L / 2 + 0.5, y0 + 0.6, z)
    spill_kit(3.6, y1 - 0.6, z, math.pi); extinguisher(-1.15, y0 + 0.5, z)
    with place(4.8, y0 + 1.2, z, 0): planter(0, 0, 0);
    bin_(2.7, y1 - 0.5, z); rope_coil(-4.8, y0 + 0.9, z); rope_coil(4.9, y1 - 0.8, z)
    ladder(L / 2 - 1.2, y0 - 0.02, z - 0.1, 1.0)
    lamp_post(-L / 2 + 0.4, y0 + 0.4, z, 3.2, 0.5, 1)
    hazard_sign(2.1, y0 + 0.15, z + 1.4, base=z, kind='fire'); hazard_sign(-0.75, y0 + 0.21, z + 1.4, base=z, kind='nosmoke')
    price_board(-L / 2 + 1.0, y0 + 0.5, z, cols, st['brand'], st['fuels'], 2.3)
    boom(-L / 2 - 1.5, L / 2 + 1.5, y1 + 0.05)
    stains(-1.0, 2.0, y0 + 0.4, y1 - 0.5, z, 5)
    box('x_pad', (1.6, y0 + 0.65, z + 0.006), (0.25, 0.25, 0.004)); box('x_pad', (-0.4, y0 + 0.55, z + 0.006), (0.25, 0.25, 0.004), rz=0.3)
    st['pumps'] = [(0.6, y0 + 0.3)]; st['y0'] = y0
    return L, D

def kind2(st):
    """banchina: a fuel barge along the quay, three pumps under a canopy, a shop, a price board, fenders"""
    L, D = 20.0, 6.5
    qy = st['qy']; y1 = qy - 0.4; y0 = y1 - D; z = 0.6
    pontoon(-L / 2, L / 2, y0, y1, z, wood=False)
    cols = st['cols']
    gangway(L / 2 - 2.0, qy + 0.4, y1 - 0.2, 1.0, z + 0.03, 1.4)
    gangway(-L / 2 + 2.0, qy + 0.4, y1 - 0.2, 1.0, z + 0.03, 1.4)
    # the shop at one end, the pumps along the water edge under the canopy
    kiosk(-L / 2 + 3.2, y1 - 2.0, z, 5.6, 3.6, 2.8, st.get('wall', 'x_plaster'), 'x_metal_dark', st['short'], 'x_sign_w', cols[0], door_side=1)
    canopy(-3.2, L / 2 - 0.6, y0 + 0.4, y1 - 0.3, 4.2, cols[0], posts=((-2.8, y1 - 0.8), (L / 2 - 1.0, y1 - 0.8), (3.5, y1 - 0.8)))
    text(st['brand'], (3.4, y0 + 0.36, 4.2 + 0.22), '-y', 0.3, 'x_sign_w', depth=0.02)
    st['pumps'] = []; st['y0'] = y0
    for i, xx in enumerate((-0.8, 3.4, 7.6)):
        with place(xx, y0 + 1.5, z, 0): fuel_pump(cols, st['fuels'])
        st['pumps'].append((xx, y0 + 0.3))
    price_board(L / 2 - 0.7, y1 - 1.8, z, cols, st['brand'], st['fuels'], 3.0, math.pi / 2)
    # the quay side: oil drums in a bund, a spill kit, the hose reel for the servito, a bench and plants for the staff
    box('x_concrete', (L / 2 - 2.4, y1 - 0.7, z + 0.12), (0.9, 0.45, 0.12))
    for k in range(3): cyl('x_blue' if k % 2 else 'x_red', (L / 2 - 3.0 + k * 0.6, y1 - 0.7, z + 0.24), (L / 2 - 3.0 + k * 0.6, y1 - 0.7, z + 1.1), 0.28, 12)
    spill_kit(1.4, y1 - 0.6, z, math.pi); spill_kit(6.0, y1 - 0.6, z, math.pi)
    bench(-L / 2 + 6.8, y1 - 0.5, z, math.pi); planter(-L / 2 + 6.0, y1 - 0.5, z, True); planter(-L / 2 + 7.7, y1 - 0.5, z, True)
    bin_(-L / 2 + 0.5, y0 + 1.0, z)
    for xx in (-L / 2 + 0.3, -4.0, 1.0, 5.5, L / 2 - 0.3): cleat(xx, y0 + 0.2, z)
    for xx in (-8.0, -5.0, -2.0, 1.2, 4.4, 7.6): fender(xx, y0 - 0.06, z, m='x_navy' if xx < 0 else 'x_white')
    for xx in (-L / 2 + 0.6, L / 2 - 0.6): bollard(xx, y0 + 0.6, z)
    for xx in (-L / 2 + 0.4, 0.0, L / 2 - 0.4):
        cyl('x_metal_dark', (xx, y1 + 0.25, -1.5), (xx, y1 + 0.25, 2.6), 0.16, 10); torus('x_steel', (xx, y1 + 0.25, z + 0.1), 0.22, 0.03, segs=(10, 4))
    for xx in (-6.4, 2.2, 9.4): extinguisher(xx, y1 - 0.4, z)
    hazard_sign(-3.15, y0 + 0.66, z + 1.5, base=z); hazard_sign(L / 2 - 1.15, y0 + 0.66, z + 1.5, base=z, kind='nosmoke')
    hours_sign(-L / 2 + 0.9, y1 - 3.812, z + 1.6)
    rope_coil(-8.6, y0 + 0.7, z); rope_coil(9.2, y0 + 0.7, z); rope_coil(-1.5, y1 - 0.6, z)
    ladder(-L / 2 + 1.0, y0 - 0.02, z - 0.1, 1.2); ladder(L / 2 - 1.6, y0 - 0.02, z - 0.1, 1.2)
    lamp_post(-L / 2 + 0.4, y0 + 0.4, z, 3.6, 0.6, 1)
    boom(-L / 2 - 2, L / 2 + 2, y1 + 0.1)
    stains(-3.0, L / 2 - 1, y0 + 0.4, y1 - 0.4, z, 9)
    for k in range(4): box('x_pad', (ru(-2, 9), y0 + ru(0.5, 1.0), z + 0.006), (0.25, 0.25, 0.004), rz=ru(0, 1))
    return L, D

def kind3(st):
    """marina: a long pontoon complex with six pumps under a big canopy, a convenience shop, a bar, a wash, ice, pump-out
    and the office; a finger pier with a boat moored on it"""
    L, D = 30.0, 12.0
    qy = st['qy']; y1 = qy - 0.4; y0 = y1 - D; z = 0.6
    pontoon(-L / 2, L / 2, y0, y1, z, wood=True)
    cols = st['cols']
    for xx in (-L / 2 + 3, 0.0, L / 2 - 3): gangway(xx, qy + 0.4, y1 - 0.2, 1.0, z + 0.03, 1.6)
    # buildings on the land side of the pontoon: office, shop, bar in one low pavilion with a flat roof
    kiosk(-9.0, y1 - 2.4, z, 8.0, 4.4, 3.0, 'x_white', 'x_metal_dark', 'MARKET', 'x_sign_w', cols[0], door_side=1)
    kiosk(-1.2, y1 - 2.4, z, 5.0, 4.4, 3.0, 'x_white', 'x_metal_dark', 'BAR', 'x_sign_w', cols[1], door_side=-1, shelves=False)
    kiosk(4.6, y1 - 2.4, z, 4.4, 4.4, 3.0, 'x_white', 'x_metal_dark', 'UFFICIO', 'x_sign_w', 'x_navy', door_side=1, shelves=False)
    # the bar inside: a counter, bottles, the coffee machine; outside: tables with umbrellas
    box('x_wood', (-1.2, y1 - 2.4 + 0.6, z + 0.55), (2.0, 0.3, 0.55)); box('x_chrome', (-1.8, y1 - 2.4 + 0.65, z + 1.25), (0.3, 0.2, 0.15))
    for k in range(10): cyl(R.choice(['x_green', 'x_glass', 'x_terracotta']), (-2.9 + k * 0.4, y1 - 0.4, z + 1.5), (-2.9 + k * 0.4, y1 - 0.4, z + 1.8), 0.04, 6)
    for (xx, m) in ((-2.8, cols[1]), (0.4, cols[1])):
        cafe_table(xx, y1 - 5.6, z); umbrella(xx, y1 - 5.6, z, m)
    # the office: a desk, a screen, a chart on the wall
    box('x_wood', (4.6, y1 - 1.0, z + 0.4), (1.2, 0.4, 0.4)); box('x_screen', (4.6, y1 - 1.1, z + 1.0), (0.3, 0.02, 0.2))
    # the big canopy over the pump line along the water edge
    canopy(-6.0, L / 2 - 1.0, y0 + 0.4, y0 + 5.0, 5.0, cols[0], posts=((-5.6, y0 + 4.6), (2.0, y0 + 4.6), (L / 2 - 1.4, y0 + 4.6)), thick=0.6)
    text(st['brand'], (4.5, y0 + 0.36, 5.0 + 0.3), '-y', 0.42, 'x_sign_w', depth=0.02)
    st['pumps'] = []; st['y0'] = y0
    for i in range(6):
        xx = -4.4 + i * 3.4
        with place(xx, y0 + 1.6, z, 0): fuel_pump(cols, st['fuels'])
        st['pumps'].append((xx, y0 + 0.3))
    price_board(-L / 2 + 1.2, y0 + 1.0, z, cols, st['brand'], st['fuels'], 3.4)
    boat_wash(L / 2 - 4.0, y1 - 1.2, z, 2.8)
    ice_machine(9.5, y1 - 0.8, z); pump_out(L / 2 - 1.2, y0 + 5.8, z)
    for k, xx in enumerate((-13.5, -7.0, 2.6, 11.5)): spill_kit(xx, y0 + 5.6, z, math.pi)
    for xx in (-12.0, -6.4, 0.6, 7.8): extinguisher(xx, y0 + 5.4, z)
    for xx in range(-14, 15, 3): cleat(xx, y0 + 0.2, z)
    for xx in range(-13, 14, 3): fender(xx + 0.5, y0 - 0.06, z, m='x_white')
    bench(-13.5, y1 - 5.4, z, 0.0); bench(9.0, y0 + 6.2, z, math.pi)
    for xx in (-14.2, -5.2, 2.8, 7.2, 14.2): planter(xx, y1 - 4.9, z, True)
    for xx in (-14.5, 8.0): bin_(xx, y0 + 6.0, z)
    for xx in (-L / 2 + 0.5, -7.5, 7.5, L / 2 - 0.5):
        cyl('x_metal_dark', (xx, y1 + 0.25, -1.5), (xx, y1 + 0.25, 3.0), 0.18, 10); torus('x_steel', (xx, y1 + 0.25, z + 0.1), 0.24, 0.03, segs=(10, 4))
    for xx in (-L / 2 + 0.4, L / 2 - 0.4, -8.0, 8.0): lamp_post(xx, y0 + 0.4, z, 4.0, 0.7, 1)
    hours_sign(-5.0, y1 - 4.612, z + 1.7); hazard_sign(-5.75, y0 + 4.85, z + 1.6, base=z); hazard_sign(L / 2 - 1.55, y0 + 4.85, z + 1.6, base=z, kind='nosmoke')
    rope_coil(-13.0, y0 + 0.8, z); rope_coil(13.0, y0 + 0.8, z); rope_coil(5.5, y0 + 6.0, z)
    for xx in (-L / 2 + 1.0, L / 2 - 2.0): ladder(xx, y0 - 0.02, z - 0.1, 1.2)
    boom(-L / 2 - 3, L / 2 + 3, y1 + 0.1)
    stains(-5, 14, y0 + 0.5, y0 + 4.5, z, 14)
    for k in range(6): box('x_pad', (ru(-5, 14), y0 + ru(0.5, 1.2), z + 0.006), (0.25, 0.25, 0.004), rz=ru(0, 1))
    # the finger pier off the west end with a moored boat on each side
    pontoon(-L / 2 - 1.6, -L / 2, y0 + 1.0, y1 - 1.0, z * 0.9, wood=True)
    moored_boat(-L / 2 - 2.9, y1 - 3.4, math.pi / 2, 5.6, 'x_white', 'x_navy', 'x_navy')
    st['extra'] = [(-L / 2 - 2.9, y1 - 3.4, 1.2, 3.0)]
    # flags on the office roof
    for k, m in enumerate((cols[0], cols[1], 'x_white')):
        cyl('x_white', (3.0 + k * 1.2, y1 - 0.6, z + 3.1), (3.0 + k * 1.2, y1 - 0.6, z + 6.5), 0.035, 6)
        box(m, (3.0 + k * 1.2 + 0.45, y1 - 0.6, z + 6.15), (0.45, 0.01, 0.3))
    return L, D

def kind4(st):
    """storica: an island station on piles - a timber dock, a small brick house with a hand-painted sign, an old pump"""
    L, D = 16.0, 5.0
    qy = st['qy']; y1 = qy - 0.2; y0 = y1 - D; z = 0.95
    xs = [-L / 2 + 0.3 + k * 2.5 for k in range(7)]
    piles(xs, (y0 + 0.2, y1 - 0.2, (y0 + y1) / 2), z - 0.05)
    box('x_wood_dark', (0, (y0 + y1) / 2, z - 0.12), (L / 2, D / 2, 0.06))
    n = int(L / 0.22)
    for k in range(n):
        xx = -L / 2 + (k + 0.5) * L / n
        box('x_wood' if k % 5 else 'x_wood_dark', (xx, (y0 + y1) / 2, z - 0.03), (L / n / 2 - 0.012, D / 2, 0.03))
    # the brick house at one end, its roof of coppi, a hand-painted sign under the eaves
    hx = -L / 2 + 2.4; hy = y1 - 2.0
    box('x_brick', (hx, hy, z + 1.4), (2.2, 1.8, 1.4), grid=True, cell=0.7)
    box('x_istria', (hx, hy - 1.81, z + 0.1), (2.25, 0.03, 0.1)); box('x_istria', (hx, hy - 1.81, z + 2.75), (2.3, 0.05, 0.07))
    box('x_dark', (hx + 0.9, hy - 1.79, z + 1.05), (0.5, 0.02, 1.05)); box('x_green_door' if 'x_green_door' in EXT else 'x_paint_green', (hx + 0.9, hy - 1.81, z + 1.05), (0.46, 0.02, 1.0))
    box('x_glass', (hx - 0.8, hy - 1.79, z + 1.5), (0.55, 0.012, 0.5)); box('x_istria', (hx - 0.8, hy - 1.82, z + 0.95), (0.62, 0.04, 0.05))
    for sx in (-1, 1): box('x_paint_green', (hx - 0.8 + sx * 0.82, hy - 1.83, z + 1.5), (0.26, 0.02, 0.55))
    shop_shelves(hx - 1.3, hx - 0.3, hy - 0.8, z, 1.6, 3, -1)
    for sy in (-1, 1):
        a = (hx - 2.5, hy + sy * 2.1, z + 2.8); b = (hx + 2.5, hy + sy * 2.1, z + 2.8); c = (hx + 2.5, hy, z + 3.6); d = (hx - 2.5, hy, z + 3.6)
        poly('x_roof', [a, b, c, d] if sy < 0 else [d, c, b, a])
    for sx in (-1, 1): poly('x_brick', [(hx + sx * 2.2, hy - 1.8, z + 2.8), (hx + sx * 2.2, hy + 1.8, z + 2.8), (hx + sx * 2.2, hy, z + 3.55)][:: (1 if sx > 0 else -1)])
    cyl('x_brick', (hx + 1.2, hy + 0.8, z + 3.0), (hx + 1.2, hy + 0.8, z + 4.2), 0.25, 8, r1=0.3)
    box('x_paint_ivory', (hx, hy - 1.86, z + 2.35), (2.0, 0.02, 0.28))
    text(st['short'], (hx, hy - 1.89, z + 2.38), '-y', 0.2, 'x_paint_red', depth=0.004)
    text(st.get('sub', 'BENZINA · MISCELA · GASOLIO'), (hx, hy - 1.89, z + 2.17), '-y', 0.09, 'x_paint_green', depth=0.003)
    lamp_post(hx + 2.1, hy - 1.9, z + 2.4, 0.3, 0.4, -1)
    # the pumps: an old one kept for show, a modern one that works
    with place(1.0, y0 + 1.2, z, 0): fuel_pump(('x_paint_red', 'x_paint_ivory'), st['fuels'], retro=True)
    with place(3.6, y0 + 1.3, z, 0): fuel_pump(st['cols'], st['fuels'])
    st['pumps'] = [(3.6, y0 + 0.3)]; st['y0'] = y0 - 0.1
    # a painted price board on an easel, oil cans, a barrel with geraniums, a wooden bench, a lantern
    with place(6.3, y0 + 1.0, z, 0):
        box('x_wood', (0, 0, 0.9), (0.45, 0.03, 0.55)); box('x_dark', (0, -0.031, 0.95), (0.4, 0.002, 0.45))
        text('BENZINA\nGASOLIO\nMISCELA', (0, -0.034, 0.98), '-y', 0.1, 'x_white', depth=0.002)
        for sx in (-1, 1): cyl('x_wood_dark', (sx * 0.35, 0, 0), (sx * 0.4, -0.05, 1.4), 0.025, 5)
        cyl('x_wood_dark', (0, 0.35, 0), (0, 0.03, 1.4), 0.025, 5)
    for k in range(5): oil_bottle(-1.0 + k * 0.14, y1 - 0.4, z, R.choice(['x_red', 'x_yellow', 'x_green']))
    for k in range(3): jerry_can(-2.2 + k * 0.45, y0 + 0.5, z, 1.0, 'x_red' if k != 1 else 'x_green')
    cyl('x_wood_dark', (5.8, y1 - 0.6, z), (5.8, y1 - 0.6, z + 0.6), 0.3, 12); torus('x_metal_dark', (5.8, y1 - 0.6, z + 0.15), 0.3, 0.015, segs=(14, 4)); torus('x_metal_dark', (5.8, y1 - 0.6, z + 0.5), 0.3, 0.015, segs=(14, 4))
    if DET[0]:
        for k in range(5): sphere('x_red' if k % 2 else 'x_leaf', (5.8 + ru(-0.15, 0.15), y1 - 0.6 + ru(-0.15, 0.15), z + 0.7 + ru(0, 0.15)), 0.14, 6, 4)
    bench(1.6, y1 - 0.5, z, math.pi)
    for xx in (-L / 2 + 0.3, L / 2 - 0.3): bollard(xx, y0 + 0.35, z, 0.5, 'x_wood_dark')
    for xx in (-5.5, -1.0, 2.5, 6.5): torus('x_black', (xx, y0 - 0.12, z - 0.4), 0.3, 0.1, axis='y', segs=(12, 5))        # old tyres as fenders
    for xx in (-L / 2 + 0.6, 0.0, L / 2 - 0.6): cleat(xx, y0 + 0.2, z)
    extinguisher(-2.8, y1 - 0.3, z); spill_kit(7.2, y1 - 0.5, z, math.pi); hazard_sign(3.0, y0 + 0.9, z + 1.6, base=z, kind='nosmoke')
    rope_coil(-6.8, y0 + 0.6, z); rope_coil(4.6, y0 + 0.6, z)
    ladder(L / 2 - 1.0, y0 - 0.05, z - 0.1, 1.5)
    boom(-L / 2 - 1, L / 2 + 1, y1 + 0.05)
    stains(2.5, 5.0, y0 + 0.3, y0 + 2.0, z, 5)
    # a sandolo tied up at the far end
    moored_boat(L / 2 + 1.4, y1 - 2.0, math.pi / 2, 4.2, 'x_wood_dark', 'x_paint_green')
    st['extra'] = [(L / 2 + 1.4, y1 - 2.0, 1.0, 2.5)]
    return L, D

KINDS = {1: kind1, 2: kind2, 3: kind3, 4: kind4}
FOOT = {1: (12.0, 4.0), 2: (20.0, 6.5), 3: (30.0, 12.0), 4: (16.0, 5.0)}
BERTH = 3.6

# ------------------------------------------------------------------ the stations (the quay point and the way out to the water
# from tools/fuel scan: the nearest straight quay to the real address where the station fits on open water and a
# channel stays free beyond its berth). real: a verified real fuel station for boats at or by that address.
STATIONS = [
    dict(id='vulcano', kind=1, real=True, name='Carburanti Vulcano', short='CARBURANTI', brand='VULCANO', where='Cannaregio · Fondamente Nove',
         qx=-157.3, qy_=1229.9, out=52.5, cols=('x_blue', 'x_yellow'), fuels=('BENZINA', 'GASOLIO'), price=1.06),
    dict(id='sanpietro', kind=1, real=True, name='Cantiere Motonautico S. Pietro', short='CARBURANTI', brand='S.PIETRO', where='Castello · San Pietro di Castello',
         qx=1668.5, qy_=151.1, out=67.5, cols=('x_red', 'x_white'), fuels=('BENZINA', 'GASOLIO'), price=1.04),
    dict(id='brussa', kind=2, real=True, name='TotalErg Brussa', short='SHOP', brand='TOTALERG', where='Cannaregio · Sacca San Girolamo',
         qx=-1604.6, qy_=1449.1, out=157.5, cols=('x_red', 'x_blue'), fuels=('BENZINA', 'GASOLIO'), price=1.0),
    dict(id='bunker', kind=2, real=True, name='Veneziana Bunkeraggi', short='BUNKERAGGI', brand='VENEZIANA', where='Santa Marta · Marittima',
         qx=-2342.4, qy_=-226.9, out=240.0, cols=('x_navy', 'x_orange'), fuels=('BENZINA', 'GASOLIO'), price=0.97),
    dict(id='gasparini', kind=4, real=True, name='Carburanti Gasparini', short='CARBURANTI GASPARINI', brand='GASPARINI', where='Murano · Fondamenta Serenella',
         qx=701.3, qy_=1990.3, out=180.0, cols=('x_green', 'x_white'), fuels=('BENZINA', 'GASOLIO'), price=1.1, sub='MURANO · BENZINA · GASOLIO'),
    dict(id='fisola', kind=2, real=False, name='Fisola Carburanti', short='SHOP', brand='FISOLA', where='Giudecca · Sacca Fisola',
         qx=-2152.4, qy_=-873.6, out=157.5, cols=('x_green', 'x_yellow'), fuels=('BENZINA', 'GASOLIO'), price=1.0),
    dict(id='lido', kind=3, real=False, name='Marina del Lido', short='MARKET', brand='MARINA DEL LIDO', where='Lido · Riviera Santa Maria Elisabetta',
         qx=2233.1, qy_=-1948.7, out=150.0, cols=('x_navy', 'x_red'), fuels=('BENZINA', 'GASOLIO'), price=1.08),
]

def build(st, detail):
    DET[0] = detail; R.seed(hash(st['id']) % 1000)
    L, D = FOOT[st['kind']]
    total = D + BERTH + 0.8
    st['qy'] = total / 2          # the quay edge in the local frame (the origin in the middle of station + berth)
    KINDS[st['kind']](st)
    return L, D, total

def write_ext(path, objs):
    bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get()
    chunks = []
    for ob in objs:
        mname = ob['mat']
        code, rgb = EXT[mname] if mname in EXT else (-1.0 - min(0.9, lib.MAT[mname]['gloss']), lib.MAT[mname]['srgb'])
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg), depsgraph=dg); me.transform(ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles(); n = len(me.loop_triangles)
        if n == 0: continue
        arr = np.zeros((n * 3, 12), np.float32); k = 0
        for t in me.loop_triangles:
            nr = t.normal
            for vi in t.vertices:
                arr[k, 0:3] = me.vertices[vi].co; arr[k, 3:6] = nr; arr[k, 8] = code; arr[k, 9:12] = rgb; k += 1
        chunks.append(arr)
    a = np.concatenate(chunks)
    a = zfight.fix_all(a)          # no coplanar faces left to flicker (tools/blender/zfight.py)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    print('EXPORT', os.path.basename(path), len(a) // 3, 'tris', flush=True)
    return a

lm_lines = []; st_lines = []
for st in STATIONS:
    for detail in (True, False):
        lib.ACC.clear(); lib.TEXTS.clear(); lib.OBJS.clear()
        coll = bpy.data.collections.new(st['id'] + ('' if detail else '_lod')); bpy.context.scene.collection.children.link(coll)
        lib.GAME[0] = coll
        L, D, total = build(st, detail)
        build_objects(coll)
        write_ext(os.path.join(OUT, f"fuel_{st['id']}{'' if detail else '_lod'}.mesh"), lib.OBJS)
        if not (RENDER and detail):
            for o in list(coll.objects): bpy.data.objects.remove(o)
        else: st['coll'] = coll; st['objs'] = list(lib.OBJS)
    # where it goes: the origin is total/2 out from the quay point; local +y (to the quay) is the way back
    f = math.radians(st['out'])
    ox = st['qx'] + math.cos(f) * total / 2; oy = st['qy_'] + math.sin(f) * total / 2
    rot = st['out'] + 90.0
    st['ox'] = ox; st['oy'] = oy; st['rot'] = rot; st['L'] = L; st['total'] = total
    xl = max([L / 2 + 1.5] + [abs(e[0]) + e[2] + 0.5 for e in st.get('extra', [])])
    lm_lines.append('fuel_%s %.2f %.2f %.2f %.1f %.1f' % (st['id'], ox, oy, rot, xl, total / 2 + 0.3))
    # the berth: alongside the pontoon on the water side, the bow to +x; the pump the boat lies at
    by = st['y0'] - 1.45
    px = st['pumps'][len(st['pumps']) // 2][0]
    st_lines.append('%s|%d|%s|%s|%s|%s|%.2f|%.2f|%.2f|%.2f|%.2f|%.2f|%.2f|%.3f|%s' % (st['id'], st['kind'], 'real' if st['real'] else 'fittizio', st['name'], st['brand'], st['where'],
                    ox, oy, rot, L, total, px, by, st['price'], ','.join(f.lower() for f in st['fuels'])) + '|' + ';'.join('%.2f,%.2f,%.2f,%.2f' % e for e in st.get('extra', [])))
open(os.path.join(OUT, 'landmark_lines.txt'), 'w').write('\n'.join(lm_lines) + '\n')
open(os.path.join(OUT, 'stations_lines.txt'), 'w').write('\n'.join(st_lines) + '\n')
print('\n'.join(lm_lines)); print('\n'.join(st_lines))
