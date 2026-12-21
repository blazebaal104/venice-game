"""The workshops seen from the water: one building per yard, in the style of its interior, with the door opening the game
closes with its own roll-up shutter (GameRenderer.drawWorkshopDoors). Exported as landmarks (assets/landmarks/ws_<id>.mesh,
the city's own material layers so they sit in the city's light): local +x into the building from the door, the origin at
the middle of the building (x = 0 is 11 m in from the door), z = 0 the water.
  python3 exterior.py OUTDIR"""
import sys, os, math, struct, zlib
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import bpy, bmesh
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')); import zfight
import numpy as np
bpy.ops.wm.read_factory_settings(use_empty=True)
import lib
from lib import *
import props
from props import *
OUT = os.path.abspath(sys.argv[-1]); os.makedirs(OUT, exist_ok=True)
base_materials()
import random
RX = random.Random(11)

# city material layers (assets/tex/c_NN): code = layer (>= 0) with a tint, or -1 - gloss flat, -0.5 a light
EXT = {}
def em(name, code, rgb):
    gm(name, rgb); EXT[name] = (code, rgb)
em('x_brick', 11, (1.0, 0.95, 0.92)); em('x_brick2', 13, (1.0, 1.0, 1.0)); em('x_plaster', 16, (1.0, 1.0, 1.0))
em('x_plaster_petrol', 16, (0.35, 0.62, 0.66)); em('x_plaster_ochre', 16, (1.0, 0.80, 0.55)); em('x_concrete', 10, (1.0, 1.0, 1.0))
em('x_stone', 17, (1.0, 1.0, 1.0)); em('x_istria', 16, (1.05, 1.05, 1.02)); em('x_roof', 19, (1.0, 1.0, 1.0)); em('x_metal', 31, (0.9, 0.92, 0.95))
em('x_metal_dark', 31, (0.35, 0.37, 0.4)); em('x_wood', 26, (1.0, 1.0, 1.0)); em('x_wood_dark', 28, (1.0, 1.0, 1.0)); em('x_rust', 33, (1.0, 1.0, 1.0))
em('x_red', -1.5, (0.72, 0.08, 0.06)); em('x_yellow', -1.45, (0.95, 0.68, 0.06)); em('x_black', -1.3, (0.05, 0.05, 0.06)); em('x_white', -1.4, (0.9, 0.9, 0.88))
em('x_dark', -1.1, (0.03, 0.035, 0.04)); em('x_glass', -1.9, (0.12, 0.2, 0.25)); em('x_steel', -1.7, (0.55, 0.58, 0.6)); em('x_teal', -1.4, (0.05, 0.32, 0.34))
em('x_weed', 26, (0.32, 0.42, 0.22)); em('x_wet', 17, (0.45, 0.45, 0.42)); em('x_salt', 16, (1.1, 1.08, 1.02))
em('x_ivory_paint', -1.1, (0.93, 0.89, 0.78)); em('x_green_shutter', -1.3, (0.16, 0.32, 0.22)); em('x_brass', -1.6, (0.72, 0.6, 0.3))
em('x_tile', 19, (1.05, 0.95, 0.9)); em('x_neon_t', -0.5, (0.2, 0.95, 1.0)); em('x_neon_r', -0.5, (1.0, 0.15, 0.2))
em('x_light', -0.5, (1.0, 0.85, 0.6)); em('x_sign_w', -0.5, (0.95, 0.95, 0.92)); em('x_sign_r', -0.5, (1.0, 0.2, 0.15)); em('x_sign_y', -0.5, (1.0, 0.75, 0.2))

D0 = -11.0; D1 = 11.0; HW = 9.0     # the building: from the door (x = -11) back 22 m, 18 m wide

def shell(wall, H, door_hw, door_h=5.4, base=None, inside='x_dark'):
    """the walls with the door opening in the front; a dark hall behind the door (the city never sees in)"""
    for sy in (-1, 1): box(wall, (0, sy * (HW - 0.15), H / 2), (11.0, 0.15, H / 2), grid=True, cell=2.0)
    box(wall, (D1 - 0.15, 0, H / 2), (0.15, HW, H / 2), grid=True, cell=2.0)
    for sy in (-1, 1):
        w = (HW - door_hw) / 2; box(wall, (D0 + 0.15, sy * (door_hw + w), H / 2), (0.15, w, H / 2), grid=True, cell=2.0)
    box(wall, (D0 + 0.15, 0, door_h + (H - door_h) / 2), (0.15, door_hw, (H - door_h) / 2))
    if base:
        for sy in (-1, 1): box(base, (0, sy * (HW + 0.02), 0.6), (11.05, 0.05, 0.6))
        for sy in (-1, 1): w = (HW - door_hw) / 2; box(base, (D0 - 0.02, sy * (door_hw + w), 0.6), (0.05, w, 0.6))
    # a glimpse of a lit hall behind the open shutter (the hall itself is a place of its own): pale walls, a row of
    # light strips under the roof, racks against the back - so an open door reads as open, not as a grey shutter
    box('x_plaster', (D0 + 6.0, door_hw + 0.3, door_h / 2 + 0.5), (6.0, 0.05, door_h / 2 + 0.5))
    box('x_plaster', (D0 + 6.0, -(door_hw + 0.3), door_h / 2 + 0.5), (6.0, 0.05, door_h / 2 + 0.5))
    box('x_plaster', (D0 + 12.0, 0, door_h / 2 + 0.5), (0.05, door_hw + 0.3, door_h / 2 + 0.5))
    box('x_concrete', (D0 + 6.0, 0, door_h + 1.0), (6.0, door_hw + 0.3, 0.05))
    for k in range(4): box('x_light', (D0 + 1.5 + k * 2.8, 0, door_h + 0.92), (0.6, 0.08, 0.02))
    for sy in (-1, 1):
        box('x_concrete', (D0 + 6.0, sy * (door_hw - 0.4), 0.45), (6.0, 0.6, 0.5))       # the quays either side of the basin
        for k in range(3): box('x_metal_dark', (D0 + 11.6, sy * (1.0 + k * 0.4), 1.6), (0.25, 0.04, 1.1))
    box('x_light', (D0 + 11.9, 0, 3.0), (0.02, 1.2, 0.5))
    # the drum of the shutter over the door, the door's frame
    box('x_steel', (D0 - 0.25, 0, door_h + 0.35), (0.25, door_hw + 0.5, 0.35))
    for sy in (-1, 1): box('x_steel', (D0 - 0.08, sy * (door_hw + 0.25), door_h / 2), (0.08, 0.12, door_h / 2))
    for sy in (-1, 1):
        for k in range(8): box('x_yellow' if k % 2 else 'x_black', (D0 - 0.17, sy * (door_hw + 0.25), 0.3 + k * 0.6), (0.01, 0.12, 0.3))

def front(H, door_hw, accent, trim='x_istria', lamp_z=4.7):
    """the water front round the door: pilasters, a cornice, a stone band, windows with frames and bars, wall lamps
    either side of the door, rubber fenders along the base, downpipes and a vent - so it reads as a working yard"""
    side_c = lambda sy: sy * (door_hw + (HW - door_hw) / 2)
    side_w = (HW - door_hw) / 2
    box(accent, (D0 - 0.08, 0, H - 0.18), (0.1, HW + 0.12, 0.18))                       # cornice
    for sy in (-1, 1):
        box(trim, (D0 - 0.05, side_c(sy), 1.35), (0.06, side_w, 0.12))                  # stone band
        for y in (door_hw + 0.75, HW - 0.35):
            box(accent, (D0 - 0.07, sy * y, H / 2), (0.08, 0.22, H / 2))                 # pilasters
        # two windows a side
        for y in (abs(side_c(sy)),):
            box('x_white', (D0 - 0.05, sy * y, 3.1), (0.04, 0.72, 0.95)); box('x_glass', (D0 - 0.07, sy * y, 3.1), (0.02, 0.6, 0.83))
            box('x_white', (D0 - 0.09, sy * y, 3.1), (0.015, 0.03, 0.83)); box('x_white', (D0 - 0.09, sy * y, 3.25), (0.015, 0.6, 0.025))
            box(trim, (D0 - 0.1, sy * y, 2.1), (0.1, 0.82, 0.06))                         # sill
            box(trim, (D0 - 0.08, sy * y, 4.1), (0.08, 0.82, 0.07))                        # lintel
            for d in (-1, 1): box('x_green_shutter', (D0 - 0.12, sy * y + d * 1.02, 3.1), (0.02, 0.28, 0.92))   # shutters, open
            for b in range(4): box('x_metal_dark', (D0 - 0.12, sy * y - 0.45 + b * 0.3, 3.0), (0.012, 0.012, 0.75))  # bars
        # a wall lamp each side of the door, its arm and its glow
        y = sy * (door_hw + 0.95)
        box('x_metal_dark', (D0 - 0.25, y, lamp_z + 0.15), (0.25, 0.03, 0.03)); box('x_metal_dark', (D0 - 0.48, y, lamp_z), (0.1, 0.12, 0.12))
        box('x_light', (D0 - 0.48, y, lamp_z - 0.14), (0.08, 0.1, 0.02))
        # rubber fenders along the base, a downpipe at the corner
        for f in range(3): box('x_black', (D0 - 0.14, side_c(sy) - side_w * 0.6 + f * side_w * 0.6, 0.55), (0.14, 0.32, 0.12))
        box('x_metal_dark', (D0 - 0.09, sy * (HW - 0.12), H / 2), (0.06, 0.06, H / 2))
    box('x_metal_dark', (D0 - 0.05, 5.6, H - 1.2), (0.04, 0.55, 0.3))                    # vent
    for g in range(5): box('x_black', (D0 - 0.07, 5.6, H - 1.38 + g * 0.09), (0.01, 0.5, 0.012))

# ------------------------------------------------------------------ the dressing every yard shares
def weather(H, wall_m, tints, brick_under=None):
    """no wall one flat colour: panels of the wall's own material in shifted tints, plaster peeling off to brick where
    there is brick under it, streaks under the sills, the waterline (green weed, then the pale salt line)"""
    for face in ('front', 'l', 'r'):
        for k in range(7):
            w = RX.uniform(0.8, 2.6); h = RX.uniform(0.7, 2.2); z = RX.uniform(1.2, H - 1.4)
            t = RX.choice(tints)
            nm = 'x_tint_%d' % (abs(hash((wall_m, t))) % 100000)
            if nm not in EXT: em(nm, EXT[wall_m][0], t)
            if face == 'front':
                y = RX.choice((-1, 1)) * RX.uniform(4.9, HW - 0.6 - w / 2)
                box(nm, (D0 - 0.012, y, z), (0.01, w / 2, h / 2))
            else:
                sy = 1 if face == 'l' else -1; x = RX.uniform(D0 + 1.0 + w / 2, D1 - 1.0 - w / 2)
                box(nm, (x, sy * (HW + 0.012), z), (w / 2, 0.01, h / 2))
        if brick_under:
            for k in range(4):
                w = RX.uniform(0.4, 1.1); h = RX.uniform(0.3, 0.8); z = RX.uniform(1.6, H - 2)
                if face == 'front': box(brick_under, (D0 - 0.016, RX.choice((-1, 1)) * RX.uniform(5.2, HW - 0.8), z), (0.01, w / 2, h / 2))
                else:
                    sy = 1 if face == 'l' else -1; box(brick_under, (RX.uniform(D0 + 1.5, D1 - 1.5), sy * (HW + 0.016), z), (w / 2, 0.01, h / 2))
    # the waterline all round: weed, wet dark stone, the salt line
    for (z, h, m) in ((0.22, 0.22, 'x_weed'), (0.58, 0.14, 'x_wet'), (0.84, 0.05, 'x_salt')):
        for sy in (-1, 1):
            box(m, (D0 - 0.02, sy * (HW + 4.4) / 2, z), (0.012, (HW - 4.4) / 2, h))
            box(m, (0, sy * (HW + 0.02), z), (11.0, 0.012, h))

def roofline(H, gutter=True, chimney=True, extractor=True, skylights=0, roof_z=None):
    rz = roof_z if roof_z is not None else H
    if gutter:
        for sy in (-1, 1):
            cyl('x_metal', (D0 - 0.3, sy * (HW + 0.18), H - 0.05), (D1 + 0.3, sy * (HW + 0.18), H - 0.05), 0.09, 8)
            for x in (D0 + 0.2, D1 - 0.3): cyl('x_metal', (x, sy * (HW + 0.18), 0.9), (x, sy * (HW + 0.18), H - 0.05), 0.055, 8)
    if chimney:
        box('x_brick', (D1 - 3.0, -HW + 2.2, rz + 1.1), (0.4, 0.4, 1.4)); box('x_istria', (D1 - 3.0, -HW + 2.2, rz + 2.55), (0.5, 0.5, 0.06))
        cyl('x_metal_dark', (D1 - 3.0, -HW + 2.2, rz + 2.6), (D1 - 3.0, -HW + 2.2, rz + 3.0), 0.12, 8)
    if extractor:
        cyl('x_steel', (2.0, 2.5, rz + 0.2), (2.0, 2.5, rz + 0.9), 0.32, 12); cyl('x_steel', (2.0, 2.5, rz + 0.9), (2.0, 2.5, rz + 1.25), 0.42, 12, r1=0.1)
    for k in range(skylights):
        box('x_glass', (-6 + k * 5, 0, rz + 0.55), (1.0, 0.7, 0.12)); box('x_steel', (-6 + k * 5, 0, rz + 0.45), (1.08, 0.78, 0.05))

def services(H, door_hw):
    """pipes and cables along the front, a fuse box, a camera over the door, the intercom by the side door"""
    zc = min(4.55, H - 1.6)
    cyl('x_metal_dark', (D0 - 0.08, door_hw + 0.6, zc), (D0 - 0.08, HW - 0.3, zc), 0.045, 6)
    cyl('x_black', (D0 - 0.06, -(door_hw + 0.6), zc - 0.15), (D0 - 0.06, -(HW - 0.3), zc - 0.15), 0.02, 5)
    cyl('x_metal_dark', (D0 - 0.08, HW - 0.3, zc), (D0 - 0.08, HW - 0.3, 0.9), 0.045, 6)
    box('x_white', (D0 - 0.12, door_hw + 1.6, 2.2), (0.1, 0.3, 0.4)); box('x_yellow', (D0 - 0.225, door_hw + 1.6, 2.35), (0.005, 0.08, 0.06))
    box('x_white', (D0 - 0.16, -(door_hw + 0.7), 5.0 if H > 7 else H - 1.8), (0.12, 0.07, 0.07))
    cyl('x_black', (D0 - 0.28, -(door_hw + 0.7), 5.0 if H > 7 else H - 1.8), (D0 - 0.36, -(door_hw + 0.7), 4.94 if H > 7 else H - 1.86), 0.04, 8)
    # the door's controls: a yellow box with a mushroom stop, a key switch; the rails' anchor plates
    box('x_yellow', (D0 - 0.15, -(door_hw + 0.75), 1.6), (0.12, 0.18, 0.25)); cyl('x_red', (D0 - 0.27, -(door_hw + 0.75), 1.72), (D0 - 0.33, -(door_hw + 0.75), 1.72), 0.05, 10)
    for sy in (-1, 1):
        for z in (0.95, 2.6, 4.2): box('x_steel', (D0 - 0.2, sy * (door_hw + 0.25), z), (0.04, 0.2, 0.1))

def side_door(y, H):
    """a side door onto the apron: frame, step, plate with the hours, the intercom, a lamp"""
    sy = 1 if y > 0 else -1
    box('x_istria', (D0 - 0.05, y, 1.15), (0.06, 0.62, 1.12)); box('x_wood_dark', (D0 - 0.07, y, 1.12), (0.03, 0.5, 1.05))
    box('x_istria', (D0 - 0.25, y, 0.98), (0.25, 0.7, 0.04))
    box('x_white', (D0 - 0.09, y - sy * 0.85, 1.5), (0.01, 0.17, 0.24))
    text('ORARIO', (D0 - 0.1, y - sy * 0.85, 1.65), '-x', 0.06, 'x_black', depth=0.003)
    text('8-12 14-18', (D0 - 0.1, y - sy * 0.85, 1.54), '-x', 0.05, 'x_black', depth=0.003)
    text('041 528 1907', (D0 - 0.1, y - sy * 0.85, 1.42), '-x', 0.045, 'x_black', depth=0.003)
    box('x_steel', (D0 - 0.08, y + sy * 0.78, 1.3), (0.02, 0.06, 0.1))
    box('x_metal_dark', (D0 - 0.2, y, 2.55), (0.15, 0.1, 0.06)); box('x_light', (D0 - 0.2, y, 2.48), (0.1, 0.08, 0.01))

def apron(sy, door_hw, items):
    """a timber apron on piles each side of the water door, 3 m out: kerb, bollards, a ladder, tyres as fenders, and
    what the yard keeps there"""
    y0 = door_hw + 0.9; y1 = HW; yc = sy * (y0 + y1) / 2; hw = (y1 - y0) / 2
    box('x_wood', (D0 - 1.5, yc, 0.9), (1.5, hw, 0.05))
    for k in range(int(hw * 2 / 0.25)): box('x_wood_dark', (D0 - 1.5, sy * (y0 + 0.12 + k * 0.25), 0.952), (1.48, 0.005, 0.002))
    for x in (D0 - 2.85, D0 - 1.5):
        for yy in (y0 + 0.15, (y0 + y1) / 2, y1 - 0.15):
            cyl('x_wood_dark', (x, sy * yy, -0.6), (x, sy * yy, 0.88), 0.11, 8); cyl('x_weed', (x, sy * yy, -0.6), (x, sy * yy, 0.25), 0.115, 8)
    box('x_istria', (D0 - 2.95, yc, 1.0), (0.08, hw, 0.08)); box('x_istria', (D0 - 1.5, sy * (y0 + 0.06), 1.0), (1.5, 0.06, 0.08))
    for yy in (y0 + 0.7, y1 - 0.7):
        cyl('x_metal_dark', (D0 - 2.7, sy * yy, 0.95), (D0 - 2.7, sy * yy, 1.4), 0.13, 10); sphere('x_metal_dark', (D0 - 2.7, sy * yy, 1.42), 0.16, 10, 6)
    for yy in (y0 + 1.4, y1 - 1.6):
        torus('x_black', (D0 - 3.08, sy * yy, 0.6), 0.32, 0.11, axis='x', segs=(14, 6))
    # the ladder down to the water
    for d in (-0.22, 0.22): cyl('x_steel', (D0 - 3.04, sy * ((y0 + y1) / 2 + d), -0.8), (D0 - 3.04, sy * ((y0 + y1) / 2 + d), 1.6), 0.025, 6)
    for k in range(7): cyl('x_steel', (D0 - 3.04, sy * ((y0 + y1) / 2 - 0.22), -0.6 + k * 0.32), (D0 - 3.04, sy * ((y0 + y1) / 2 + 0.22), -0.6 + k * 0.32), 0.018, 5)
    # a coil of rope by a bollard, a puddle
    torus('rope', (D0 - 2.2, sy * (y0 + 0.75), 1.0), 0.22, 0.04, segs=(16, 5)); torus('rope', (D0 - 2.2, sy * (y0 + 0.75), 1.06), 0.17, 0.04, segs=(14, 5))
    box('x_wet', (D0 - 1.2, sy * (y0 + 1.6), 0.953), (0.5, 0.35, 0.001))
    # the yard's things, in the prop library's frame (x along the wall, y out of it): here the wall is the front (+y out
    # of it = -x in the building's frame), so turn by -pi/2 and stand them on the deck
    for (name, along) in items:
        with place(D0 - 0.05, sy * along, 0.955, math.pi / 2): PROPS[name][3]() if len(PROPS[name]) > 3 else PROPS[name][2]()

def life(sy, door_hw, flag_cols, boat=True):
    """the bits of life on the left apron's water edge: a bench looking at the lagoon, potted plants, a bicycle on its
    stand, a flagpole; an awning over the workbench; a small boat under a tarp on trestles"""
    y0 = door_hw + 0.9
    # the awning over the workbench (canvas on two arms)
    box('cloth_orange', (D0 - 0.75, sy * (y0 + 1.2), 2.75), (0.75, 1.15, 0.02), ry=-0.25)
    for d in (-1.0, 1.0): cyl('x_steel', (D0 - 0.05, sy * (y0 + 1.2 + d), 2.9), (D0 - 1.45, sy * (y0 + 1.2 + d), 2.55), 0.02, 5)
    # a bench and two planters by the edge
    bx = D0 - 2.35; by = sy * (HW - 0.9)
    box('x_wood', (bx, by, 1.4), (0.22, 0.75, 0.04)); box('x_wood', (bx + 0.2, by, 1.65), (0.03, 0.75, 0.15))
    for d in (-0.6, 0.6): box('x_metal_dark', (bx, by + d, 1.17), (0.2, 0.03, 0.22))
    for (dx, dy) in ((-0.4, -1.2), (0.3, -1.35)):
        cyl('x_tile', (bx + dx, by + sy * dy, 0.95), (bx + dx, by + sy * dy, 1.35), 0.2, 10, r1=0.24)
        sphere('green', (bx + dx, by + sy * dy, 1.6), 0.3, 8, 6, 0.9)
    # a bicycle leaning on its stand by the door post
    cx_ = D0 - 0.6; cy_ = sy * (y0 + 0.1)
    for d in (-0.5, 0.5): torus('x_black', (cx_, cy_ + sy * d, 1.3), 0.33, 0.02, axis='x', segs=(16, 4))
    cyl('x_red', (cx_, cy_ - sy * 0.5, 1.3), (cx_, cy_ + sy * 0.05, 1.75), 0.02, 5); cyl('x_red', (cx_, cy_ + sy * 0.05, 1.75), (cx_, cy_ + sy * 0.5, 1.3), 0.02, 5)
    cyl('x_red', (cx_, cy_ + sy * 0.05, 1.75), (cx_, cy_ - sy * 0.55, 1.85), 0.02, 5); box('x_black', (cx_, cy_ - sy * 0.05, 1.83), (0.06, 0.12, 0.03))
    # the flagpole at the corner, the yard's colours
    fx = D0 - 2.8; fy = sy * (HW - 0.15)
    cyl('x_white', (fx, fy, 0.95), (fx, fy, 6.5), 0.04, 6)
    for k, c in enumerate(flag_cols):
        nm = 'x_flag_%d_%d' % (k, abs(hash(c)) % 1000)
        if nm not in EXT: em(nm, -1.1, c)
        box(nm, (fx, fy - sy * (0.45 + k * 0.0), 6.2 - k * 0.27), (0.01, 0.45, 0.135))
    if boat:
        # a little sandolo upside down on two trestles under a tarp, at the outer edge
        tx = D0 - 1.9; ty = sy * (y0 + 1.9)
        for d in (-1.0, 1.0):
            box('x_wood_dark', (tx, ty + sy * d, 1.15), (0.5, 0.05, 0.2)); box('x_wood_dark', (tx, ty + sy * d, 1.37), (0.55, 0.06, 0.03))
        for k in range(9):
            u = (k - 4) / 4.0; w = 0.42 * (1 - 0.7 * u * u)
            box('cloth_blue', (tx, ty + sy * u * 1.5, 1.52), (w, 0.19, 0.12 * (1 - 0.5 * u * u)))
        for d in (-0.7, 0.0, 0.7): cyl('rope', (tx - 0.6, ty + sy * d, 1.45), (tx + 0.6, ty + sy * d, 1.45), 0.012, 4)

def briccole():
    """two groups of three poles tied at the head either side of the way in, worn and weedy at the water"""
    for sy in (-1, 1):
        x0 = D0 - 13.5; y0 = sy * 7.2
        heads = (x0, y0, 3.2)
        for k, (dx, dy) in enumerate(((0.0, 0.0), (0.55, 0.32 * sy), (-0.1, 0.62 * sy))):
            cyl('x_wood_dark', (x0 + dx, y0 + dy, -1.2), (x0 + dx * 0.3, y0 + dy * 0.3, 3.4 - k * 0.15), 0.14, 8)
            cyl('x_weed', (x0 + dx, y0 + dy, -1.2), (x0 + dx * 0.97, y0 + dy * 0.97, 0.3), 0.145, 8)
            cyl('x_wet', (x0 + dx * 0.97, y0 + dy * 0.97, 0.3), (x0 + dx * 0.92, y0 + dy * 0.92, 0.9), 0.142, 8)
        torus('x_steel', (x0 + 0.13, y0 + 0.28 * sy, 2.7), 0.36, 0.03, segs=(12, 4))
        box('x_white', (x0 + 0.15, y0 + 0.3 * sy, 3.55), (0.06, 0.06, 0.2))

def mural(sy, H, title, sub, col):
    """an old painted advertisement on the side wall, faded, its corners flaking"""
    x = 3.0; w = 4.2; h = 2.0; z = H * 0.55
    nm = 'x_mural_%d' % (abs(hash(title)) % 1000)
    if nm not in EXT: em(nm, -1.05, col)
    box(nm, (x, sy * (HW + 0.03), z), (w / 2, 0.01, h / 2))
    text(title, (x, sy * (HW + 0.05), z + 0.25), '+y' if sy > 0 else '-y', 0.42, 'x_ivory_paint', depth=0.004)
    text(sub, (x, sy * (HW + 0.05), z - 0.45), '+y' if sy > 0 else '-y', 0.2, 'x_ivory_paint', depth=0.004)
    for k in range(5): box('x_plaster', (x + RX.uniform(-w / 2, w / 2), sy * (HW + 0.045), z + RX.uniform(-h / 2, h / 2)), (RX.uniform(0.08, 0.25), 0.01, RX.uniform(0.06, 0.2)))

def plates(H, door_hw, trade=True, cantiere='CANTIERE NAUTICO'):
    """the trade, the yard's name plate, the berth number on the door posts"""
    if trade:
        box('x_white', (D0 - 0.04, door_hw + 2.9, 4.55 if H > 7 else H - 2.2), (0.02, 1.9, 0.2))
        text('RIPARAZIONI · VERNICIATURA · MOTORI', (D0 - 0.07, door_hw + 2.9, 4.55 if H > 7 else H - 2.2), '-x', 0.15, 'x_black', depth=0.004)
    box('x_brass', (D0 - 0.04, -(door_hw + 2.9), 2.9), (0.015, 0.55, 0.16))
    text(cantiere, (D0 - 0.06, -(door_hw + 2.9), 2.9), '-x', 0.09, 'x_black', depth=0.003)
    for sy in (-1, 1):
        box('x_white', (D0 - 0.2, sy * (door_hw + 0.25), 3.3), (0.005, 0.14, 0.2))
        text('01', (D0 - 0.21, sy * (door_hw + 0.25), 3.27), '-x', 0.2, 'x_black', depth=0.003)

def sign(txt, z, size, m, x=D0 - 0.02, panel=None, pw=None):
    if panel: box(panel, (x + 0.04, 0, z), (0.06, pw or (len(txt) * size * 0.36 + 0.5), size * 0.9))
    text(txt, (x - 0.04, 0, z), '-x', size, m, depth=0.04)

def pitched(H, rise, m, over=0.5):
    for sy in (-1, 1):
        a = (D0 - over, sy * (HW + over), H); b = (D1 + over, sy * (HW + over), H); c = (D1 + over, 0, H + rise); d = (D0 - over, 0, H + rise)
        poly(m, [a, b, c, d] if sy < 0 else [d, c, b, a])
    for x in (D0, D1):
        poly('x_plaster', [(x, -HW, H), (x, HW, H), (x, 0, H + rise)] if x == D1 else [(x, HW, H), (x, -HW, H), (x, 0, H + rise)])

def colombuola():
    H = 7.5
    shell('x_plaster_petrol', H, 3.9, base='x_brick')
    # a barrel vault of corrugated sheet, glazed strips
    n = 14
    for k in range(n):
        a0 = math.pi * k / n; a1 = math.pi * (k + 1) / n
        y0 = -HW * math.cos(a0); y1 = -HW * math.cos(a1); z0 = H + 3.2 * math.sin(a0); z1 = H + 3.2 * math.sin(a1)
        m = 'x_glass' if k in (3, 10) else 'x_metal'
        poly(m, [(D0 - 0.4, y0, z0), (D1 + 0.4, y0, z0), (D1 + 0.4, y1, z1), (D0 - 0.4, y1, z1)][::-1])
    for x in (D0, D1):
        pts = [(x, -HW * math.cos(math.pi * k / n), H + 3.2 * math.sin(math.pi * k / n)) for k in range(n + 1)]
        poly('x_plaster_petrol', pts if x == D1 else pts[::-1])
    for k in range(5): box('x_yellow', (-8 + k * 4, HW + 0.05, 5.0), (0.15, 0.04, 2.0))      # the crane's columns showing
    front(H, 3.9, 'x_plaster', 'x_istria')
    sign('COLOMBUOLA', 8.4, 0.75, 'x_sign_y', panel='x_dark', pw=4.8)
    sign('OFFICINA NAUTICA', 7.65, 0.28, 'x_white')
    dress(H, 3.9, 'x_plaster_petrol', [(0.30, 0.56, 0.60), (0.40, 0.66, 0.68), (0.33, 0.58, 0.58), (0.28, 0.50, 0.55)], 'x_brick',
          [(0.95, 0.68, 0.06), (0.05, 0.32, 0.34)], cantiere='CANTIERE COLOMBUOLA dal 1958',
          mural_txt=('OLIO MARINO LAGUNA', 'per motori fuoribordo  ·  Venezia', (0.62, 0.15, 0.1)), skylights=0)

def mercato():
    H = 8.5
    shell('x_concrete', H, 3.9)
    box('x_concrete', (0, 0, H + 0.1), (11.2, HW + 0.2, 0.1))
    for k in range(6):
        x = D0 + 1 + k * 4
        for sy in (-1, 1): box('x_red', (x, sy * (HW + 0.12), H / 2), (0.15, 0.1, H / 2))
    for sy in (-1, 1): box('x_red', (0, sy * (HW + 0.12), H - 0.3), (11, 0.1, 0.18))
    for sy in (-1, 1): box('x_glass', (0, sy * (HW + 0.02), 6.9), (10.5, 0.02, 0.8))
    box('x_concrete', (-6.5, -5.5, H + 1.8), (2.6, 2.3, 1.8))         # the tower
    front(H, 3.9, 'x_red', 'x_concrete')
    sign('OFFICINA MERCATO', 7.55, 0.62, 'x_sign_w', panel='x_red', pw=5.4)
    for sy in (-1, 1): box('x_brick', (D0 - 0.03, sy * (3.9 + 0.35 + (HW - 3.9 - 0.35) / 2), 0.9), (0.02, (HW - 3.9 - 0.35) / 2, 0.9))   # a brick base course, either side of the door (not across it)
    dress(H, 3.9, 'x_concrete', [(0.92, 0.9, 0.86), (1.05, 1.02, 0.96), (0.85, 0.84, 0.82), (1.0, 0.95, 0.88)], None,
          [(0.72, 0.08, 0.06), (1, 1, 1)], cantiere='OFFICINA MERCATO srl', skylights=3,
          mural_txt=('VERNICI NAUTICHE', 'antivegetative  ·  smalti  ·  teak', (0.08, 0.2, 0.42)))

def darsena():
    H = 7.4
    shell('x_metal_dark', H, 3.3)
    # the sawtooth roof: three teeth with glazing facing north
    for k in range(3):
        y0 = -HW + k * 6; y1 = y0 + 6
        poly('x_metal_dark', [(D0, y0, H), (D1, y0, H), (D1, y1, H + 2.0), (D0, y1, H + 2.0)][::-1])
        poly('x_glass', [(D0, y1, H), (D1, y1, H), (D1, y1, H + 2.0), (D0, y1, H + 2.0)])
        for x in (D0, D1): poly('x_metal_dark', [(x, y0, H), (x, y1, H), (x, y1, H + 2.0)] if x == D1 else [(x, y1, H), (x, y0, H), (x, y1, H + 2.0)])
    for sy in (-1, 1): box('x_glass', (0, sy * (HW + 0.02), 6.0), (10.5, 0.02, 0.6))
    for sy in (-1, 1): box('x_teal', (0, sy * (HW + 0.05), 4.6), (11.0, 0.03, 0.12))
    front(H, 3.3, 'x_teal', 'x_steel')
    sign('DARSENA 27', 6.75, 0.72, 'x_sign_w', panel='x_dark', pw=4.2)
    cladding('x_metal_dark', H, 3.3)
    text('DIAGNOSI ELETTRONICA', (D0 - 0.56, 0, 6.3), '-x', 0.18, 'x_neon_t', depth=0.01)
    dress(H, 3.3, 'x_metal_dark', [(0.32, 0.34, 0.38), (0.4, 0.42, 0.46), (0.3, 0.33, 0.35)], None,
          [(0.05, 0.32, 0.34), (1, 1, 1)], cantiere='DARSENA 27 · CASTELLO', chimney=False, skylights=0,
          left=(('workbench', 5.4), ('bottles', 7.3)), right=(('stand', 4.8), ('drums2', 6.2)))

def squero():
    H = 7.0
    shell('x_brick2', H, 3.9, base='x_istria')
    pitched(H, 3.4, 'x_roof')
    for sy in (-1, 1):
        for k in range(5):
            x = -7 + k * 3.6
            box('x_istria', (x, sy * (HW + 0.03), 3.4), (0.75, 0.05, 1.25)); box('x_dark', (x, sy * (HW + 0.06), 3.4), (0.62, 0.02, 1.1))
    box('x_wood_dark', (D0 - 0.1, 0, 5.9), (0.1, 4.4, 0.25))
    front(H, 3.9, 'x_istria', 'x_istria')
    sign('SQUERO DELLA GIUDECCA', 7.7, 0.44, 'x_white')
    text('dal 1873', (D0 - 0.06, 0, 7.15), '-x', 0.24, 'x_sign_y', depth=0.03)
    # timber: the gable boarded over the door, beams, the old slipway's rails running into the water at the side
    for k in range(10): box('x_wood' if k % 2 else 'x_wood_dark', (D0 - 0.03, -4.5 + k * 1.0, 7.0 + 1.4), (0.02, 0.48, 1.2))
    for z in (5.6, 6.95): box('x_wood_dark', (D0 - 0.12, 0, z), (0.1, HW, 0.12))
    for sy in (-1, 1): box('x_wood_dark', (D0 - 5.5, sy * 6.6, -0.4), (2.6, 0.09, 0.09), ry=0.22)
    dress(H, 3.9, 'x_brick2', [(1.0, 0.92, 0.86), (0.9, 0.82, 0.76), (1.08, 0.96, 0.9), (0.95, 0.88, 0.8)], 'x_plaster_ochre',
          [(0.72, 0.08, 0.06), (0.95, 0.68, 0.06)], trade=True, cantiere='SQUERO · GONDOLE E SANDOLI',
          mural_txt=('REMI E FORCOLE', 'su misura  ·  Giudecca', (0.42, 0.22, 0.1)), extractor=False)

def corse():
    H = 8.0
    shell('x_metal_dark', H, 3.7)
    box('x_black', (0, 0, H + 0.1), (11.2, HW + 0.2, 0.1))
    for sy in (-1, 1): box('x_red', (0, sy * (HW + 0.05), 3.0), (11.0, 0.03, 0.18)); box('x_white', (0, sy * (HW + 0.05), 2.7), (11.0, 0.03, 0.06))
    for sy in (-1, 1): box('x_glass', (0, sy * (HW + 0.02), 6.2), (10.5, 0.02, 0.7))
    for k in range(12): box('x_white' if k % 2 else 'x_black', (D0 - 0.05, -2.4 + k * 0.4, H - 0.4), (0.02, 0.2, 0.2))
    front(H, 3.7, 'x_red', 'x_steel')
    sign('MISERICORDIA CORSE', 6.85, 0.58, 'x_sign_r', panel='x_black', pw=6.2)
    cladding('x_metal_dark', H, 3.7, 0.28)
    text('ELABORAZIONI · CARBONIO · BANCO PROVA', (D0 - 0.56, 0, 6.28), '-x', 0.16, 'x_neon_r', depth=0.01)
    dress(H, 3.7, 'x_metal_dark', [(0.22, 0.22, 0.24), (0.3, 0.3, 0.32), (0.26, 0.24, 0.24)], None,
          [(0.05, 0.05, 0.06), (1, 1, 1), (0.85, 0.1, 0.1)], cantiere='MISERICORDIA CORSE · RACING', chimney=False,
          mural_txt=('TROFEO DELLA LAGUNA', 'Venezia  ·  Chioggia  ·  Venezia', (0.1, 0.1, 0.12)))

def cladding(m, H, door_hw, step=0.32):
    """corrugated cladding: ribs down the panels, a rivet line at each sheet joint"""
    for sy in (-1, 1):
        y = door_hw + 0.6
        while y < HW - 0.25:
            box(m, (D0 - 0.035, sy * y, H / 2 + 0.45), (0.025, 0.035, H / 2 - 0.45)); y += step
        for z in (2.4, 4.8):
            if z > H - 0.5: continue
            box('x_steel', (D0 - 0.05, sy * (door_hw + HW) / 2, z), (0.012, (HW - door_hw) / 2 - 0.4, 0.025))
        x = D0 + 0.5
        while x < D1 - 0.3:
            box(m, (x, sy * (HW + 0.035), H / 2 + 0.45), (0.035, 0.025, H / 2 - 0.45)); x += step * 1.6

def dress(H, door_hw, wall, tints, brick_under, flags, trade=True, cantiere='CANTIERE NAUTICO', mural_txt=None, boat=True,
          left=(('workbench', 6.1), ('bottles', 7.9)), right=(('stand', 5.4), ('drums2', 6.75)), skylights=0, chimney=True, extractor=True):
    weather(H, wall, tints, brick_under)
    roofline(H, chimney=chimney, extractor=extractor, skylights=skylights)
    services(H, door_hw)
    plates(H, door_hw, trade, cantiere)
    side_door(-8.2, H)
    # the aprons stay bare (bollards, ladder, tyres, a coil of rope): no furniture or stray boats parked into each other
    apron(1, door_hw, ()); apron(-1, door_hw, ())
    briccole()
    if mural_txt: mural(1, H, mural_txt[0], mural_txt[1], mural_txt[2])

def write_ext(path, objs):
    bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get()
    chunks = []
    for ob in objs:
        mname = ob['mat']
        if mname in EXT: code, rgb = EXT[mname]
        else:
            mm = lib.MAT[mname]
            code = -0.5 if mm['emit'] else (-1.9 if mm['glass'] else -1.0 - min(0.9, mm['gloss']))
            rgb = mm['srgb']
        me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg), depsgraph=dg); me.transform(ob.matrix_world)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces[:]); bm.to_mesh(me); bm.free()
        me.calc_loop_triangles(); n = len(me.loop_triangles)
        if n == 0: continue
        arr = np.zeros((n * 3, 12), np.float32); k = 0
        vc = me.color_attributes.get('col')
        for t in me.loop_triangles:
            nr = t.normal
            for li, vi in zip(t.loops, t.vertices):
                co = me.vertices[vi].co
                arr[k, 0:3] = co; arr[k, 3:6] = nr; arr[k, 8] = code
                if vc is not None:
                    c = vc.data[li].color; arr[k, 9:12] = (c[0] ** (1 / 2.2), c[1] ** (1 / 2.2), c[2] ** (1 / 2.2))
                else: arr[k, 9:12] = rgb
                k += 1
        chunks.append(arr)
    a = np.concatenate(chunks)
    a = zfight.fix_all(a)          # no coplanar faces left to flicker (tools/blender/zfight.py)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    print('EXPORT', os.path.basename(path), len(a), flush=True)

for nm, fn in (('colombuola', colombuola), ('mercato', mercato), ('darsena27', darsena), ('squero', squero), ('corse', corse)):
    lib.ACC.clear(); lib.TEXTS.clear(); lib.OBJS.clear()
    coll = bpy.data.collections.new(nm); bpy.context.scene.collection.children.link(coll)
    lib.GAME[0] = coll
    fn()
    build_objects(coll)
    write_ext(os.path.join(OUT, f'ws_{nm}.mesh'), lib.OBJS)
    for o in list(coll.objects): bpy.data.objects.remove(o)
