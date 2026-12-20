"""The two new workshops, built in the same frame as the artist's three (water z = 0, the boat comes in from -x through
the door at x = -10, the berth at the origin, the quays at z = FZ either side of the basin, walls at y = +-8, the back
wall at x = +10)."""
import math
from lib import *
import props as P

FZ = 0.95
BW = 3.3              # half width of the basin

def shell(quay_m, wall_m, base_m, back_m, front_m, H, coping='istria'):
    """quays both sides with a stone coping, the basin walls down into the water, the basin floor, the walls and the
    front wall with the door opening"""
    for sy in (-1, 1):
        y0, y1 = (BW, 8.0) if sy > 0 else (-8.0, -BW)
        box(quay_m, (0.0, (y0 + y1) / 2, FZ / 2 - 0.5), (10.5, (y1 - y0) / 2, FZ / 2 + 0.5), grid=True, cell=0.8)
        box(coping, (-1.6, sy * (BW + 0.18), FZ + 0.02), (8.9, 0.18, 0.04))
        box('concrete_wall', (-1.6, sy * BW, -0.6), (8.9, 0.05, 0.6 + FZ / 2), grid=True)
    box('water_dark', (-2.0, 0.0, -1.3), (9.0, BW, 0.05))
    # the back quay across the head of the basin
    box(quay_m, (8.6, 0.0, FZ / 2 - 0.5), (1.4, BW, FZ / 2 + 0.5), grid=True, cell=0.8)
    # walls
    for sy in (-1, 1):
        box(base_m, (0.0, sy * 8.1, FZ + 0.6), (10.2, 0.12, 0.6), grid=True)
        box(wall_m, (0.0, sy * 8.15, FZ + 1.2 + (H - FZ - 1.2) / 2), (10.2, 0.15, (H - FZ - 1.2) / 2), grid=True, cell=0.9)
    box(back_m, (10.1, 0.0, H / 2), (0.15, 8.2, H / 2), grid=True, cell=0.9)
    # the front wall: either side of the door, and over it
    for sy in (-1, 1):
        box(front_m, (-10.1, sy * (BW + 0.6 + (8.2 - BW - 0.6) / 2), H / 2), (0.15, (8.2 - BW - 0.6) / 2, H / 2), grid=True, cell=0.9)
    box(front_m, (-10.1, 0.0, 5.6 + (H - 5.6) / 2), (0.15, BW + 0.6, (H - 5.6) / 2), grid=True)

# ================================================================== the squero (Giudecca): timber, brick and stone
def squero(d, add_light):
    H = 7.2
    shell('wood_dark', 'brick', 'istria', 'brick', 'brick', H)
    # wooden decking over the quays (the squero's floor), a slipway up the head of the basin
    for sy in (-1, 1):
        for k in range(26):
            x = -9.9 + k * 0.78
            box('wood_weathered', (x, sy * 5.65, FZ + 0.03), (0.37, 2.3, 0.03))
    for k in range(14):
        x = 1.0 + k * 0.62; z = -0.55 + k * 0.11
        box('wood_dark', (x, 0.0, z), (0.29, BW - 0.15, 0.06), ry=-0.17)
    for sy in (-1, 1): box('steel_dark', (4.9, sy * 1.2, 0.25), (4.2, 0.06, 0.05), ry=-0.17)
    # arched windows in the long walls, Istrian stone surrounds, glazing lit from outside
    for sy in (-1, 1):
        for k in range(5):
            x = -7.0 + k * 3.6
            box('istria', (x, sy * 7.98, 4.55), (0.75, 0.06, 0.08)); box('istria', (x, sy * 7.98, 2.2), (0.75, 0.08, 0.06))
            for sx in (-1, 1): box('istria', (x + sx * 0.72, sy * 7.98, 3.4), (0.07, 0.06, 1.2))
            box('glass_frost', (x, sy * 7.95, 3.35), (0.62, 0.01, 1.1))
            for j in range(4): box('steel_dark', (x, sy * 7.94, 2.45 + j * 0.55), (0.62, 0.01, 0.012))
            add_light('AREA', (x, sy * 7.4, 3.4), 140, size=1.2, color=(1.0, 0.86, 0.66), aim=(x, sy * 2.0, 1.0))
            P.SHAFT_LIST.append(((x, sy * 7.9, 3.6), (x + 0.6, sy * 4.6, FZ), 0.9, 0.9))
    # the roof: king-post trusses every 3 m, purlins, boarded ceiling, a ridge skylight
    for k in range(8):
        x = -9.5 + k * 2.7
        for sy in (-1, 1): box('wood_dark', (x, sy * 4.1, H + 1.6), (0.1, 4.4, 0.13), rx=sy * 0.38)
        box('wood_dark', (x, 0.0, H), (0.11, 8.1, 0.14)); box('wood_dark', (x, 0.0, H + 1.75), (0.1, 0.12, 1.75))
        for sy in (-1, 1): box('wood_dark', (x, sy * 2.0, H + 0.9), (0.06, 0.07, 1.1), rx=sy * 0.9)
    for sy in (-1, 1):
        for j in range(4): box('wood_dark', (0.0, sy * (1.5 + j * 1.8), H + 3.1 - j * 0.68 - 0.2), (10.2, 0.08, 0.09))
        quad_grid('wood_weathered', (-10.2, sy * 0.4, H + 3.35), (20.4, 0, 0), (0, sy * 7.8, -3.1), cell=0.9)
    box('glass', (0.0, 0.0, H + 3.45), (10.0, 0.4, 0.02))
    for x in (-7.0, -1.0, 5.0): P.SHAFT_LIST.append(((x, 0.0, H + 3.4), (x + 0.8, 1.5, FZ), 1.2, 0.8))
    # lanterns: warm enamel shades under the tie beams
    for k in range(0, 8, 2):
        x = -9.5 + k * 2.7 + 1.35
        for sy in (-1, 1):
            P.bell_lamp(x, sy * 5.3, H, 1.6)
            add_light('AREA', (x, sy * 5.3, H - 2.0), 160, size=0.6, color=(1.0, 0.8, 0.55), aim=(x, sy * 5.3, 0))
    # the big signs
    text('SQUERO DELLA GIUDECCA', (9.93, 0.0, 5.4), '-x', 0.55, 'paper')
    text('dal 1873 · restauro barche in legno', (9.93, 0.0, 4.8), '-x', 0.24, 'yellow_clean')
    # the dressing
    N = (-9.9, 7.96), (9.9, 7.96); S = (9.9, -7.96), (-9.9, -7.96)
    d.run(*N, (0, -1), ['steam', 'workbench_peg', 'planks', 'ropes'])
    d.run(*S, (0, 1), ['varnish_room', 'workbench', 'drawers', 'toolbox_red', 'extinguisher'])
    d.run((9.95, 7.8), (9.95, 3.5), (-1, 0), ['coffee'])
    d.run((9.95, -3.5), (9.95, -7.8), (-1, 0), ['shelving'])
    d.run((-9.95, -7.8), (-9.95, -3.5), (1, 0), ['drums2'])
    d.run((-9.95, 3.5), (-9.95, 7.8), (1, 0), ['cones'])
    d.run(*N, (0, -1), ['oars', 'toolbox_blue', 'planks'])
    d.island(-9.5, 3.6, 9.5, 7.6, ['hull_topetta', 'pallet'])
    d.island(-9.5, -7.6, 9.5, -3.6, ['trolley', 'stand'])
    d.hang(*N, (0, -1), [P.clock, lambda: P.sign('fumo'), P.calendar, P.radio], 2.6, every=4.4)
    d.hang(*S, (0, 1), [lambda: P.sign('vernice'), lambda: P.sign('uscita'), lambda: P.sign('dpi')], 2.6, every=5.0)
    for sy in (-1, 1): d.edge_line(-9.5, 0.5, sy * 3.55)
    d.floor_marks(-9.5, 3.6, 9.5, 7.6, n=8, puddles=1, seed=44); d.floor_marks(-9.5, -7.6, 9.5, -3.6, n=8, puddles=1, seed=48)

# ================================================================== Misericordia Corse (Cannaregio): the racing shop
def corse(d, add_light):
    H = 7.6
    shell('epoxy_grey', 'panel_anthracite', 'black', 'panel_anthracite', 'panel_anthracite', H, coping='steel')
    # the floor: a checker band along the basin, red stripes, drains
    for sy in (-1, 1):
        for k in range(36):
            x = -9.8 + k * 0.5; c = 'white' if (k % 2) else 'black'
            box(c, (x + 0.25, sy * 3.75, FZ + 0.004), (0.25, 0.16, 0.004))
        box('red', (0.0, sy * 7.55, FZ + 0.004), (10.0, 0.06, 0.004))
        box('red', (0.0, sy * 8.0, 3.2), (10.1, 0.02, 0.06)); box('white', (0.0, sy * 8.0, 3.0), (10.1, 0.02, 0.03))
        for k in range(6): box('steel_dark', (-8.0 + k * 3.2, sy * 5.0, FZ + 0.003), (0.08, 0.6, 0.003))
    # the roof: steel girders, a white ceiling, a grid of LED panels
    for k in range(7):
        x = -9.0 + k * 3.0
        box('steel_dark', (x, 0.0, H - 0.25), (0.1, 8.1, 0.25)); box('steel_dark', (x, 0.0, H - 0.5), (0.18, 8.1, 0.02))
    box('white', (0.0, 0.0, H + 0.02), (10.2, 8.2, 0.02), grid=True, cell=1.0)
    for k in range(6):
        for j in (-1, 0, 1):
            x = -7.5 + k * 3.0; y = j * 4.6
            box('alu', (x, y, H - 0.62), (0.62, 0.62, 0.03)); box('lamp_cool', (x, y, H - 0.66), (0.58, 0.58, 0.006))
        add_light('AREA', (x, 0.0, H - 0.8), 520, size=3.0, color=(0.95, 0.97, 1.0), aim=(x, 0.0, 0))
    # the back wall: a big lit sign, banners
    text('MISERICORDIA CORSE', (9.93, 0.0, 5.6), '-x', 0.65, 'sign_white')
    box('red', (9.95, 0.0, 5.6), (0.02, 5.2, 0.6)); box('black', (9.97, 0.0, 5.6), (0.02, 5.4, 0.7))
    text('PREPARAZIONE MOTORI · OFFSHORE · BANCO PROVA', (9.93, 0.0, 4.75), '-x', 0.22, 'red')
    for sy in (-1, 1):
        with place(-3.0, sy * 7.96, 5.1, math.pi if sy > 0 else 0.0): P.flags_banners('RACING · VENEZIA', 'red_dark')
        with place(5.5, sy * 7.96, 5.1, math.pi if sy > 0 else 0.0): P.flags_banners('OFFSHORE 2027', 'navy')
    # the dyno tank: a deep steel tank in the north quay, an outboard on its transom beam, screens
    with place(2.0, 7.96, FZ, math.pi): P.test_tank()
    with place(5.0, 7.96, FZ, math.pi): P.dyno_panel()
    # the dressing
    N = (-9.9, 7.96), (9.9, 7.96); S = (9.9, -7.96), (-9.9, -7.96)
    d.reserve(0.5, 6.0, 6.4, 8.0)
    d.run(*N, (0, -1), ['toolbox_red', 'toolbox_red', 'drawers', 'carbon', 'trophies'])
    d.run(*S, (0, 1), ['workbench_peg', 'toolbox_blue', 'compressor', 'stand', 'stand', 'shelving_bins', 'extinguisher', 'drums2'])
    d.run((9.95, 7.8), (9.95, 3.5), (-1, 0), ['office'])
    d.run((9.95, -3.5), (9.95, -7.8), (-1, 0), ['coffee'])
    d.run((-9.95, -7.8), (-9.95, -3.5), (1, 0), ['drums2'])
    d.run((-9.95, 3.5), (-9.95, 7.8), (1, 0), ['cones'])
    d.island(-9.5, 3.6, 9.5, 7.6, ['engines', 'trolley', 'pallet_jack'])
    d.island(-9.5, -7.6, 9.5, -3.6, ['engines', 'trolley', 'jack'])
    d.hang(*S, (0, 1), [P.clock, lambda: P.sign('fumo'), lambda: P.sign('dpi'), lambda: P.sign('uscita'), lambda: P.sign('alta')], 2.4, every=3.8)
    d.hang(*N, (0, -1), [P.calendar, lambda: P.sign('carichi'), P.radio], 2.4, every=3.0)
    for sy in (-1, 1): d.edge_line(-9.5, 6.0, sy * 3.55)
    d.floor_marks(-9.5, 3.6, 9.5, 7.6, n=5, puddles=1, seed=54); d.floor_marks(-9.5, -7.6, 9.5, -3.6, n=5, puddles=1, seed=58)
