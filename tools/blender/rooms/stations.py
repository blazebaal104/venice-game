"""The insides of the two police stations. python3 stations.py hq|sl OUTDIR [--size 2048] [--samples 96]
Research: il Post, 10 June 2022, on the control room at the Tronchetto (first floor of the headquarters, dim tiled ceiling, a wall of screens half cameras half
maps, a glass partition, desks with three screens each); photos of Italian commissariati (counters, notice boards, flags, neon tubes, filing). The plans are ours."""
import sys, os, json, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import lib; from lib import *; from things import *
SHEET.update({k: v for k, v in json.load(open(os.path.join(HERE, 'prints.json'))).items()})
def opt(n, d): return type(d)(sys.argv[sys.argv.index(n) + 1]) if n in sys.argv else d

def hq():
    """Comando della Polizia locale, Tronchetto: large, light, new"""
    H = 3.3; piece('lobby'); room('lobby', 0, -4.6, 9, 4.6, H, 'terrazzo', 'ceil')
    wall(0, 4.6, 0, -4.6, H, 'white', [(.4, 3.3, .12, 2.9), (3.7, 5.5, 0, 2.5), (5.9, 8.8, .12, 2.9)], skirt='steel_dark'); wall(0, -4.6, 9, -4.6, H, 'white', skirt='steel_dark'); wall(9, 4.6, 0, 4.6, H, 'white', skirt='steel_dark'); wall(9, -4.6, 9, 4.6, H, 'blue', [(1.55, 2.85, 0, 2.3)], skirt='steel_dark')
    window(0, 2.75, -90, 2.9, .12, 2.9, power=8.5); window(0, -2.75, -90, 2.9, .12, 2.9, power=8.5)
    # the entrance: two glass leaves, a mat, the light over the door
    for s in (-1, 1): box('steel_dark', -.24, s * .9 - .03, 0, .0, s * .9 + .03, 2.5, .006)
    box('steel_dark', -.24, -.9, 2.44, 0, .9, 2.5, .006); quad('steel_dark', (-.22, .9, .003), (-.22, -.9, .003), (0, -.9, .003), (0, .9, .003)); box('carpet', .15, -.95, 0, 1.75, .95, .012, .004); light('AREA', (-.18, 0, 1.3), 30, (1.6, 2.2), (.86, .93, 1.), (4, 0, .2), 'day', 170)
    with at(-.2, 0, -90): WINDOWS.append(([tuple(W(p)) for p in ((.87, -.02, .02), (-.87, -.02, .02), (-.87, -.02, 2.44), (.87, -.02, 2.44))], 0))
    for i, s in enumerate((-1, 1)): door('main' + 'ab'[i], -.17, s * .435, -90, .87, 2.42, kind='glass', thick=.02, swing=s, to='out')
    with at(.0, 0, -90): exit_sign(2.62)
    for x in (1.5, 3.3, 5.1, 6.9): [panel(x, y, H, power=10) for y in (-3., -1.2, 1.2, 3.)]
    camera_dome(1.0, 4.1, H); camera_dome(8.5, -4.2, H); vent(4.2, 0, H); vent(7.8, 0, H)
    # the desk
    with at(7.0, 2.0, 90):
        counter_modern(3.6); chair_task(.75, -.62); chair_task(-.85, -.55, 24); spot('desk', .75, -.62, z=.47); spot('desk2', -.85, -.55, 114, z=.47); spot('ask', .75, 1.35, -90)
        monitor(.75, .30, .74, 180, 'm_registro'); keyboard(.75, .05, .74); mouse(1.05, .06, .74); phone(.28, .22, .74, 8); papers(1.42, .16, .74, 0, 3, 6); pens(1.18, .42, .74); monitor(-.85, .32, .74, 172, 'm_verbale'); keyboard(-.85, .06, .74); mouse(-.55, .06, .74); radio_base(-1.42, .30, .74, 170); cup(-.30, .20, .74, 'ceramic'); folder(-.25, .42, .74, 'p_blue', 12); folder(-.24, .42, .76, 'p_red', -4)
        papers(1.3, .62, 1.10, 2, 2, 170); pens(-1.45, .62, 1.10); ticket = 0; stack(-1.15, .60, 1.10, 14, 175)
        with at(0, .705): boxc('p_white', -.75, .008, .50, 1.5, .012, .26, .004); decal('d_info', -.75, .015, .51, w=1.28)
    with at(9, 2.0, 90): plate('s_comando', 3.3, 1.95, 'steel'); queue_h = 0
    with at(9, 3.95, 90, 1.25): queue_display(.62)
    for y in (-.05, 4.25):
        with at(8.62, y, 90): plant(0, 1.15)
    with at(8.99, .25, 90): cabinet(.8, .78, .42, 'p_white', 3); stack(-.2, .2, .78, 40); printer(.12, -.12, .78)
    # waiting: seats, the board, water and coffee, the numbers
    with at(3.3, -4.6): bench_modern(5)
    with at(3.1, -4.6, 0, 1.18): board(2.5, 1.15, 'steel', [('n_orari', -1.02, .62, .40), ('n_limiti', -.62, .60, .42), ('n_gatto', -.20, .63, .40), ('n_marea', .22, .60, .40), ('n_ordin', .62, .62, .40), ('n_turni', 1.02, .60, .40), ('n_oggetti', -.95, .12, .40), ('carta1', -.45, .13, .38), ('giornale', .05, .12, .40), ('carta2', .55, .14, .38), ('calendario', 1.0, .10, .42)]); spot('board', 0, 1.5, z=-1.18)
    with at(6.35, -4.6): coffee_machine()
    with at(7.25, -4.6): water_cooler()
    with at(7.8, -4.6): bin_(0, .2)
    with at(8.4, -4.6): extinguisher()
    with at(2.2, 4.6, 180): bench_modern(3)
    with at(2.2, 4.6, 180, 1.35): frame('poster_piano', .85, 'steel_dark')
    with at(4.1, 4.6, 180, 1.35): frame('poster_nodi', .85, 'steel_dark')
    with at(.9, 4.35, 180): plant(0, 1.3)
    with at(.45, -4.2): plant(1, 1.2)
    with at(.35, 1.35, -90): umbrella_stand()
    with at(2.3, 1.55, 90): ticket_machine()
    with at(5.0, -4.6, 0, 2.45): clock(.2)
    with at(5.7, 4.6, 180): switch(.3); sockets(-.6); sockets(1.2)
    # ---- the corridor with every room's door
    h = 2.8; x0 = 9.2; x1 = 27.; ya = -3.05; yb = -1.75; piece('hall'); room('hall', x0, ya, x1, yb, h, 'lino', 'ceil')
    L = [('operativa', 14.2, 1.0), ('comandante', 22.9, .95)]; Rr = [('spogliatoio', 11.9, .95), ('celle', 17.9, 1.0), ('armeria', 24.0, 1.0)]
    wall(x1, yb, x0, yb, h, 'white', [(x1 - x - w / 2, x1 - x + w / 2, 0, 2.1) for _, x, w in L], low='sage', low_h=1.05, rail='oak'); wall(x0, ya, x1, ya, h, 'white', [(x - x0 - w / 2, x - x0 + w / 2, 0, 2.1) for _, x, w in Rr], low='sage', low_h=1.05, rail='oak'); wall(x1, ya, x1, yb, h, 'white', skirt='p_dark'); wall(x0, yb, x0, ya, h, 'white', [(0, 1.3, 0, 2.3)])
    door('staff', 9.1, -2.4, 90, 1.3, 2.3, kind='glass', thick=.2, sign='d_privato', to='hall')
    for n, x, w in L: door(n, x, yb + .1, 180, w, 2.1, 'door_blue', 'window' if n == 'operativa' else 'plain', 'd_' + n, to=n)
    for n, x, w in Rr: door(n, x, ya - .1, 0, w, 2.1, 'p_grey' if n != 'spogliatoio' else 'door_blue', 'cell' if n == 'celle' else 'plain', 'd_' + n, to=n)
    for x in (10.6, 13.6, 16.6, 19.6, 22.6, 25.6): panel(x, -2.4, h, 1.2, .3, 9)
    with at(20.4, ya, 0, 1.3): frame('quadro', .95, 'oak')
    with at(15.0, ya, 0, 1.25): board(1.1, .8, 'steel', [('n_turni', -.32, .25, .42), ('n_marea', .02, .26, .40), ('carta1', .36, .24, .42)])
    with at(18.6, yb, 180): extinguisher()
    with at(20.6, yb, 180): cabinet(1.0, 1.05, .30, 'p_white', 4); stack(.2, .16, 1.05, 34, 90)
    with at(26.6, -2.4, 90): plant(0, 1.2)
    with at(11.0, yb, 180): switch(.3)
    with at(9.2, -2.4, -90): exit_sign(2.45, .36)

def sl():
    """Commissariato San Marco, Fondamenta San Lorenzo: an old house's ground floor, low light, wood"""
    H = 3.45; piece('lobby'); room('lobby', 0, -2.7, 6.3, 2.7, H, 'terrazzo_ven', None)
    # the ceiling: boards on beams
    quad('beam', (0, 2.7, H), (6.3, 2.7, H), (6.3, -2.7, H), (0, -2.7, H))
    for k in range(12): x = .30 + k * .52; box('beam', x - .075, -2.7, H - .20, x + .075, 2.7, H, .012, 'Z')
    for s in (-1, 1): box('beam', 0, s * 2.62 - .08, H - .30, 6.3, s * 2.62 + .08, H - .19, .01)
    wn = [(.55, 1.55, 1.0, 2.75), (3.85, 4.85, 1.0, 2.75)]
    wall(0, 2.7, 0, -2.7, H, 'cream_hi', [wn[0], (1.95, 3.45, 0, 2.6), wn[1]], low='cream', low_h=1.25, skirt='istria', rail='walnut'); wall(0, -2.7, 6.3, -2.7, H, 'cream_hi', low='cream', low_h=1.25, skirt='istria', rail='walnut'); wall(6.3, 2.7, 0, 2.7, H, 'cream_hi', low='cream', low_h=1.25, skirt='istria', rail='walnut'); wall(6.3, -2.7, 6.3, 2.7, H, 'cream_hi', [(.75, 1.75, 0, 2.15)], low='cream', low_h=1.25, skirt='istria', rail='walnut')
    window(0, 1.65, -90, 1., 1.0, 2.75, 'old', 2, .34, 34, True); window(0, -1.65, -90, 1., 1.0, 2.75, 'old', 2, .34, 34, True)
    # the street door: a stone frame, two old leaves, a fanlight
    for s in (-1, 1): box('istria', -.30, s * .75 - .06, 0, .02, s * .75 + .06, 2.6, .01)
    box('istria', -.30, -.81, 2.55, .02, .81, 2.68, .01); quad('istria', (-.3, .75, .004), (-.3, -.75, .004), (.02, -.75, .004), (.02, .75, .004)); box('walnut', -.24, -.70, 2.08, -.18, .70, 2.14, .006); box('carpet', .15, -.7, 0, 1.25, .7, .012, .004)
    with at(-.2, 0, -90): WINDOWS.append(([tuple(W(p)) for p in ((.69, -.02, 2.14), (-.69, -.02, 2.14), (-.69, -.02, 2.55), (.69, -.02, 2.55))], 0)); box('walnut', -.02, -.03, 2.14, .02, .03, 2.55)
    light('AREA', (-.18, 0, 2.34), 22, (1.3, .36), (.86, .93, 1.), (4, 0, .2), 'day', 170)
    for i, s in enumerate((-1, 1)): door('main' + 'ab'[i], -.19, s * .345, -90, .69, 2.08, 'walnut', 'plain', thick=.02, swing=s, to='out', style='old')
    with at(0.02, 0, -90): exit_sign(2.76, .36)
    for x in (1.6, 4.4): pendant(x, -.35, H - .2, .75, 58)
    neon(5.45, 1.6, H - .2, 1.2, 26, .45, 90)
    # the counter, across the back left corner
    with at(4.35, 1.62, 90):
        counter_old(2.12); chair_wood(.10, -.75, 0, False); spot('desk', .10, -.75, z=.465); spot('ask', .10, 1.22, -90)
        monitor(.22, -.08, .74, 180, 'm_registro', .48); keyboard(.15, -.30, .74); mouse(.42, -.28, .74); phone(-.40, -.14, .74, 10); papers(-.72, -.20, .74, 1, 3, -8); pens(-.52, .02, .74); lamp_desk(.80, -.10, .74, 190); radio_base(-.85, .02, .74, 165); cup(.62, -.30, .74); stack(.55, .20, 1.05, 10, 175); boxc('brass', -.55, .22, 1.05, .09, .09, .012, .003); ball('brass', -.55, .22, 1.075, .036, 14, 8, .8); spot('bell', -.55, 1.05, -90)
    with at(6.3, 1.35, 90): shelf_files(.95, 2.15, .34, 'walnut', 5)
    with at(6.3, 2.30, 90): cabinet(.62, 1.05, .40, 'steel_dark', 4); stack(0, .2, 1.05, 50, 88)
    with at(4.6, 2.7, 180, 2.1): plate('s_commiss', 1.75, 0, 'brass')
    with at(2.75, 2.7, 180): bench_wood(1.7)
    with at(2.75, 2.7, 180, 1.42): board(1.45, .95, 'walnut', [('n_gatto', -.52, .40, .40), ('n_orari', -.18, .42, .40), ('n_ordin', .16, .40, .40), ('n_marea', .50, .41, .40), ('carta1', -.40, .03, .34), ('n_oggetti', .02, .02, .35), ('n_limiti', .42, .02, .35)]); spot('board', 0, 1.45, z=-1.42)
    with at(1.55, -2.7): bench_wood(1.5)
    with at(1.55, -2.7, 0, 1.5): frame('quadro', 1.05, 'brass')
    with at(3.25, -2.7): radiator(1.0)
    with at(3.25, -2.7, 0, 1.45): frame('poster_nodi', .62, 'walnut')
    with at(4.75, -2.7): coffee_machine()
    with at(5.65, -2.7): water_cooler()
    with at(6.3, -.05, 90, 2.35): clock(.19)
    with at(6.3, -.38, 90): switch(0)
    with at(.35, 2.35, -90): plant(1, 1.15)
    with at(.02, -2.42, -90): umbrella_stand()
    with at(4.0, -2.7): bin_(.05, .2)
    with at(6.3, -.05, 90): sockets(0)
    with at(6.05, .25, 90): flags()
    # ---- the corridor: narrow, a dado of dark plaster, old doors
    h = 3.0; x0 = 6.5; x1 = 19.; ya = -2.1; yb = -.8; piece('hall'); room('hall', x0, ya, x1, yb, h, 'terrazzo_ven', 'cream_hi')
    L = [('operativa', 9.2, .9), ('comandante', 14.8, .9)]; Rr = [('spogliatoio', 8.2, .9), ('celle', 12.9, .95), ('armeria', 17.0, .9)]
    wall(x1, yb, x0, yb, h, 'cream_hi', [(x1 - x - w / 2, x1 - x + w / 2, 0, 2.1) for _, x, w in L], low='cream', low_h=1.25, skirt='istria', rail='walnut'); wall(x0, ya, x1, ya, h, 'cream_hi', [(x - x0 - w / 2, x - x0 + w / 2, 0, 2.1) for _, x, w in Rr], low='cream', low_h=1.25, skirt='istria', rail='walnut'); wall(x1, ya, x1, yb, h, 'brick', skirt='istria'); wall(x0, yb, x0, ya, h, 'cream_hi', [(.15, 1.15, 0, 2.15)], low='cream', low_h=1.25, skirt='istria')
    door('staff', 6.4, -1.45, 90, 1.0, 2.15, 'walnut', 'glass', thick=.2, sign='d_privato', to='hall', style='old')
    for n, x, w in L: door(n, x, yb + .1, 180, w, 2.1, 'walnut', 'plain', 'd_' + n, to=n, style='old')
    for n, x, w in Rr: door(n, x, ya - .1, 0, w, 2.1, 'walnut' if n != 'celle' else 'steel_dark', 'cell' if n == 'celle' else 'plain', 'd_' + n, to=n, style='new' if n == 'celle' else 'old')
    for x in (8.6, 12.0, 15.4, 18.2): pendant(x, -1.45, h, .5, 26)
    with at(11.2, yb, 180): radiator(.8)
    with at(11.9, yb, 180, 1.5): frame('attestato', .42, 'walnut')
    with at(10.4, ya, 0, 1.45): board(.9, .7, 'walnut', [('n_turni', -.20, .15, .42), ('carta2', .20, .14, .42)])
    with at(15.0, ya, 0, 1.45): frame('quadro', .8, 'walnut')
    with at(16.6, yb, 180): extinguisher()
    with at(18.85, -1.45, 90): cabinet(.8, 1.1, .30, 'steel_dark', 4); plant(1, .8)

def props():
    """what they hold: the hand's hold at the origin, z along the thing from the little finger to the index, y into the palm"""
    piece('prop_cup'); cup(0, .036, -.045, 'ceramic', .036, .085)
    piece('prop_phone'); box('p_black', -.022, .0, -.095, .022, .030, .095, .012); box('p_black', -.026, .012, .055, .026, .045, .105, .012); box('p_black', -.026, .012, -.105, .026, .045, -.058, .012)
    piece('prop_pen'); tube('p_blue', [(0, .01, -.03), (0, .01, .10)], .0045, 6); tube('p_black', [(0, .01, -.045), (0, .01, -.03)], [.001, .004], 6)
    piece('prop_paper'); quad('paper', (.0, .012, -.10), (.0, .012, .20), (-.215, .012, .20), (-.215, .012, -.10)); quad('paper', (-.215, .0125, -.10), (-.215, .0125, .20), (.0, .0125, .20), (.0, .0125, -.10))

if __name__ == '__main__':
    name, out = sys.argv[1], sys.argv[2]; os.makedirs(out, exist_ok=True); size = opt('--size', 2048); samples = opt('--samples', 96); t0 = time.time()
    import bpy; bpy.ops.wm.read_factory_settings(use_empty=True); reset(); dict(hq=hq, sl=sl)[name]()
    props(); ob, back = blender_mesh(); print('faces', len(back), 'at', round(time.time() - t0), 's', flush=True); unwrap(ob, size); print('unwrapped', round(time.time() - t0), flush=True)
    export(ob, back, f'{out}/{name}')
    with open(f'{out}/{name}.txt', 'w') as f:
        f.write('# made by tools/blender/rooms/stations.py\n')
        for r in ROOMS: f.write('room ' + r[0] + ' ' + ' '.join(f'{v:.3f}' for v in r[1:]) + '\n')
        for d in DOORS: f.write(f'door {d[0]} {d[1]:.3f} {d[2]:.3f} {d[3]:.2f} {d[4]:.3f} {d[5]:.3f} {d[6]} {d[7] or "-"}\n')
        for q, v in WINDOWS: f.write(f'window {v} ' + ' '.join(f'{c:.3f}' for p in q for c in p) + '\n')
        for s in LAMPS: f.write('lamp ' + ' '.join(f'{v:.3f}' for v in s) + '\n')
        for s in SOLID: f.write('solid ' + ' '.join(f'{v:.3f}' for v in s) + '\n')
        for s in SPOTS: f.write(f'spot {s[0]} {s[1]:.3f} {s[2]:.3f} {s[3]:.3f} {s[4]:.1f}' + ''.join(f' {k}={v}' for k, v in s[5].items()) + '\n')
    if '--nobake' in sys.argv: sys.exit()
    import cv2
    a = {}
    for l, sky in (('lamp', (0, 0, 0)), ('day', (0, 0, 0))): a[l] = bake(ob, size, samples, l, sky); print('baked', l, round(time.time() - t0), 's, mean', a[l].mean(), 'max', np.percentile(a[l], 99.5), flush=True)
    np.savez_compressed(f'/tmp/fx/lm_{name}.npz', **{k: v.astype(np.float16) for k, v in a.items()})
    from lightmap import save; save(a, f'{out}/{name}')
