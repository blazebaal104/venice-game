"""The insides of the two police stations. python3 stations.py hq|sl OUTDIR [--size 2048] [--samples 96]
Research: il Post, 10 June 2022, on the control room at the Tronchetto (first floor of the headquarters, dim tiled ceiling, a wall of screens half cameras half
maps, a glass partition, desks with three screens each); photos of Italian commissariati (counters, notice boards, flags, neon tubes, filing). The plans are ours."""
import sys, os, json, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import lib; from lib import *; from places import *; from real import *
SHEET.update({k: v for k, v in json.load(open(os.path.join(HERE, 'prints.json'))).items()})
def opt(n, d): return type(d)(sys.argv[sys.argv.index(n) + 1]) if n in sys.argv else d

def behind(doors, day=True):
    """the rooms behind the doors are built and lit by themselves: here only some light falls on the backs of their doors. (x, y, which way the room lies, floor)"""
    for x, y, nx, ny, z in doors:
        n = len(LAMPS); light('AREA', (x + nx * 1.6, y + ny * 1.6, z + 1.7), 46, (1.6, 1.6), (1, .95, .88), (x, y, z + 1.05)); day and light('AREA', (x + nx * 1.6, y + ny * 1.6, z + 1.7), 26, (1.6, 1.6), (.9, .95, 1.), (x, y, z + 1.05), 'day'); del LAMPS[n:]        # (not a lamp of the game's)
def hall_window(y, w, z1):
    """a tall pane of the glass front"""
    window(0, y, -90, w, .06, z1, n=3, power=5.0); [box('steel_dark', -.25, y - w / 2, z - .025, -.19, y + w / 2, z + .025, .004) for z in (2.5,)]

# ------------------------------------------------------------------ the headquarters: a hall of glass
DECK = 1.08
def hq():
    H = 5.2; piece('lobby'); room('lobby', 0, -6.5, 13, 6.5, H, 'terrazzo', 'p_white'); view(0, (-.22, 0, 1.65), (-2215.48, 967.85, 3.0), math.radians(59 - 180), 0., 1.05); view(1, (18., 6.72, 2.7), (-2229.19, 976.09, 6.0), math.radians(59 - 90), -2.0, 1.05)
    wall(0, 6.5, 0, -6.5, H, 'white', [(.25, 5.25, .06, 4.8), (5.6, 7.4, 0, 2.5), (5.6, 7.4, 2.6, 4.8), (7.75, 12.75, .06, 4.8)], skirt=None); hall_window(3.75, 5.0, 4.8); hall_window(-3.75, 5.0, 4.8)
    for s in (-1, 1): box('steel_dark', -.24, s * .9 - .03, 0, .0, s * .9 + .03, 4.86, .006)
    box('steel_dark', -.24, -.9, 2.44, 0, .9, 2.62, .006); quad('steel_dark', (-.22, .9, .003), (-.22, -.9, .003), (0, -.9, .003), (0, .9, .003)); box('carpet', .15, -.95, 0, 2.15, .95, .012, .004); light('AREA', (-.18, 0, 1.3), 30, (1.6, 2.2), (.86, .93, 1.), (4, 0, .2), 'day', 170)
    with at(-.2, 0, -90): WINDOWS.append(([tuple(W(p)) for p in ((.87, -.02, .02), (-.87, -.02, .02), (-.87, -.02, 2.44), (.87, -.02, 2.44))], 0)); WINDOWS.append(([tuple(W(p)) for p in ((.87, -.02, 2.62), (-.87, -.02, 2.62), (-.87, -.02, 4.8), (.87, -.02, 4.8))], 0))
    for i, s in enumerate((-1, 1)): door('main' + 'ab'[i], -.17, s * .435, -90, .87, 2.42, kind='glass', thick=.02, swing=s, to='out')
    wall(0, -6.5, 13, -6.5, H, 'concrete', skirt=None); wall(13, 6.5, 0, 6.5, H, 'white', skirt=None)
    # the back wall: timber behind the desk, the way into the office, and the bridge of glass over the hall
    wall(13, -6.5, 13, 6.5, H, 'blue', [(1.7, 3.3, 0, 2.4), (5.3, 13.0, DECK, 4.1)], skirt=None, gaps=[(5.95, 7.05)])
    with at(13, -4.0, 90): plate('s_comando', 3.6, 3.15, 'steel')
    door('staff', 13.15, -4.0, 90, 1.6, 2.4, kind='glass', thick=.3, sign='d_privato', to='hall'); link('lobby', 'hall'); link('lobby', 'operativa')
    for y0, y1 in ((-1.2, -.56), (.56, 6.5)): n = max(1, round((y1 - y0) / 1.5)); box('glass', 13.10, y0, DECK, 13.11, y1, 4.06); [box('steel_dark', 13.06, y0 + (y1 - y0) * k / n - .02, DECK, 13.15, y0 + (y1 - y0) * k / n + .02, 4.1, .004) for k in range(n + 1)]
    box('steel_dark', 13.0, -1.2, 4.04, 13.3, 6.5, 4.12, .006); box('steel_dark', 13.0, -1.2, DECK - .05, 13.3, 6.5, DECK + .02, .006); box('dim', 12.985, -1.2, DECK - .085, 13.0, 6.5, DECK - .055)
    with at(0, 0, 0, DECK): door('operativa', 13.15, 0, 90, 1.06, 2.2, kind='glass', thick=.3, sign='d_operativa', to='operativa')
    steps_solid(11.2, 13.0, -.95, .95, 0, DECK, 6, 'p_white', nose='p_blue'); stairs_at(12.98, -.6, 13.32, .6, DECK, DECK, 0)
    for s in (-1, 1): rail_glass(11.25, s * .95, 13.0, s * .95, .12, DECK); solid(11.2, min(s * .92, s * 1.0), 13.0, max(s * .92, s * 1.0), 2.)
    # light: three rings and a line along the walls
    for x, y, r, d in ((4.3, 2.6, 1.25, 1.0), (7.4, -1.0, 1.6, 1.35), (3.6, -3.3, .95, .8)): ring_light(x, y, H, r, 95 * r, d)
    for x in (1.2, 4.2, 7.2, 10.2): panel(x, 5.6, H, 1.8, .16, 11); panel(x, -5.7, H, 1.8, .16, 11)
    # what stands in it
    with at(4.6, 3.9, 180): boat_shown()
    with at(8.9, -2.7, 90):
        island()
        for x, u in ((.72, 'm_registro'), (-.72, 'm_verbale')): chair_task(x, -1.02); monitor(x, -.02, .74, 180, u, .52); keyboard(x, -.30, .74); mouse(x + .3, -.30, .74)
        spot('desk', .72, -1.02, z=.47); spot('desk2', -.72, -1.02, z=.47); spot('ask', .72, .98, -90); phone(.10, -.12, .74, 6); radio_base(-1.40, -.22, .74, 200); papers(1.28, -.26, .74, 0, 3, 10); cup(-.28, -.18, .74); lathe('ceramic', 1.45, .10, [(.05, 1.04), (.075, 1.12), (.05, 1.22), (.055, 1.24)], 16); [ball('p_blue', 1.45 + .05 * C(a), .10 + .05 * S(a), 1.29 + .02 * (k % 2), .035, 8, 6) for k, a in enumerate((0, 1.3, 2.6, 3.9, 5.2))]
    with at(12.99, -5.45, 90): slats(-.95, .0, 3.0); slats(0, .0, 3.0) if False else None
    with at(3.4, -4.55, 0): sofa_round(1.2, 3.4, 6.1)
    with at(5.35, -5.6): table_low(.30); stack(0, 0, .40, 6, 20)
    with at(6.2, 6.5, 180): bar_modern(2.8)
    with at(9.4, 6.5, 180): totem()
    with at(10.6, 6.5, 180): tap_wall()
    with at(11.6, 5.7): tree_pot(3.0)
    with at(.9, -1.75): tree_pot(2.7)
    with at(.9, 1.75): tree_pot(2.7)
    with at(2.6, -6.5): green_wall(4.0, 2.2, .6)
    with at(7.2, -6.5, 0, 1.2): frame('poster_piano', 1.1, 'steel')
    with at(9.0, -6.5, 0, 1.2): frame('squadra', 1.5, 'steel')
    with at(11.4, -6.5, 0, 2.6): clock(.32)
    for x in (4.9, 6.1, 7.3): stool(x, 5.05)
    camera_dome(1.0, 6.0, H); camera_dome(12.3, -6.0, H)
    with at(0, 0, -90): exit_sign(2.70)
    behind([(13.3, 0, 1, 0, DECK), (13.3, -4.0, 1, 0, 0)])

def hq_ufficio():
    """the open office behind the hall: all the other rooms are off it"""
    h = 3.1; x0, y0, x1, y1 = 13.3, -6.5, 27., -1.5; piece('hall'); room('hall', x0, y0, x1, y1, h, 'carpet', 'concrete')
    L = [('comandante', 25.8, .95)]; Rr = [('spogliatoio', 15.7, .95), ('celle', 21.8, 1.0)]
    wall(x1, y1, x0, y1, h, 'white', [(x1 - x - w / 2, x1 - x + w / 2, 0, 2.1) for _, x, w in L], skirt='steel_dark'); wall(x0, y0, x1, y0, h, 'blue', [(x - x0 - w / 2, x - x0 + w / 2, 0, 2.1) for _, x, w in Rr], skirt='steel_dark'); wall(x1, y0, x1, y1, h, 'white', [(1.3, 2.3, 0, 2.1)], skirt='steel_dark'); wall(x0, y1, x0, y0, h, 'white', [(1.7, 3.3, 0, 2.4)], skirt='steel_dark')
    door('comandante', 25.8, -1.4, 180, .95, 2.1, 'oak', 'plain', 'd_comandante', to='comandante'); door('spogliatoio', 15.7, -6.6, 0, .95, 2.1, 'door_blue', 'plain', 'd_spogliatoio', to='spogliatoio'); door('celle', 21.8, -6.6, 0, 1.0, 2.1, 'p_grey', 'cell', 'd_celle', to='celle'); door('armeria', 27.1, -4.7, 90, 1.0, 2.1, 'p_grey', 'plain', 'd_armeria', to='armeria')
    behind([(25.8, -1.3, 0, 1, 0), (15.7, -6.7, 0, -1, 0), (21.8, -6.7, 0, -1, 0), (27.2, -4.7, 1, 0, 0)], False); light('AREA', (13.36, -4.0, 1.3), 120, (1.5, 2.2), (.92, .96, 1.), (20, -4.0, .9), 'day', 175)
    for y in (-2.6, -5.4): tube('steel', [(x0, y, h - .28), (x1, y, h - .28)], .13, 14)
    for x in (15.2, 18.2, 21.2, 24.2): neon(x, -4.0, h, 1.6, 80, .55, 90)
    for x in (14.6, 17.6, 20.6, 23.6, 26.2): panel(x, -1.85, h, 1.2, .16, 14)
    for i, x in enumerate((17.0, 19.6, 22.6)):
        with at(x, -3.6, 0): pod((('m_verbale', 'm_posta'), ('m_mappa', 'm_registro'), ('m_posta', 'm_chiamata'))[i], i)
    with at(18.8, y1, 180, 1.0): whiteboard(1.9, 0) ; spot('white', 0, 1.2, z=-1.0)
    with at(21.4, y1, 180, 1.15): board(1.6, 1.0, 'steel', [('n_turni', -.55, .3, .46), ('n_marea', -.15, .32, .42), ('ricercato', .22, .30, .44), ('carta1', .58, .33, .40)]); spot('board', 0, 1.4, z=-1.15)
    with at(23.7, y1, 180): cabinet(1.2, 1.05, .40, 'p_white', 4); printer(-.25, 0, 1.05); stack(.35, .18, 1.05, 45, 5)
    with at(18.6, y0): bar_modern(1.8)
    with at(24.6, y0): shelf_files(1.4, 2.1, .36, 'steel', 5)
    with at(26.4, -6.0): plant(0, 1.4)
    with at(14.0, -1.95): plant(1, 1.2)
    with at(20.4, y0, 0, 2.35): clock(.18)
    with at(x0, -1.95, -90): extinguisher()
    with at(16.55, y0): switch(0)

def hq_operativa():
    """the bridge: up six steps, a wall of glass over the hall behind you, a wall of screens in front, the lagoon beside"""
    with at(0, 0, 0, DECK):
        H = 3.0; x0, y0, x1, y1 = 13.3, -1.2, 23.3, 6.5; piece('operativa'); room('operativa', x0, y0, x1, y1, H, 'carpet', 'ceil_dark')
        wall(x0, y0, x1, y0, H, 'graph', skirt='steel_dark'); wall(x1, y0, x1, y1, H, 'graph', skirt='steel_dark'); wall(x1, y1, x0, y1, H, 'graph', [(1.0, 4.4, .8, 2.5), (5.4, 8.8, .8, 2.5)], skirt='steel_dark'); solid(x0 - .1, .56, x0, y1, H); solid(x0 - .1, y0, x0, -.56, H)
        for x in (x1 - 2.7, x1 - 7.1):
            window(x, y1, 180, 3.4, .8, 2.5, n=3, power=7.5, view=1)
            with at(x, y1, 180): blind(3.36, 2.5, .5)
        for x, y in ((15.0, .7), (15.0, 4.6), (17.8, 2.7), (20.6, .7), (20.6, 4.6)): panel(x, y, H, power=24)
        with at(x1, .95, 90): screen_wall(3.30, 1.86, .92, 2, 1.25); spot('bigmap', 0, 1.9)
        with at(x1, 4.45, 90): screen_wall(3.30, 1.86, .92, 3, 1.15); spot('cams', 0, 1.9)
        with at(x1, 2.7, 90): box('steel_dark', -3.55, 0, .55, 3.55, .30, .60, .006); [box('steel_dark', s * 3.2 - .02, 0, 0, s * 3.2 + .02, .28, .55, .004) for s in (-1, 0, 1)]; light('AREA', (0, .35, 1.9), 16, (6.6, 1.5), (.55, .75, 1.), (0, 4, 1.0)); light('AREA', (0, .16, .52), 9, (6.4, .06), (.35, .6, 1.), (0, .16, 0)); solid(-3.6, 0, 3.6, .30, .6)
        with at(19.4, 1.35, -90): ops_desk(1, ('m_radio', 'm_chiamata', 'm_mappa')); cup(-.42, .02, .74, 'ceramic'); papers(-.35, .30, .74, 0, 2, 12)
        with at(19.4, 4.35, -90): ops_desk(0, ('m_mappa', 'm_registro', 'm_radio')); pens(.36, .34, .74)
        with at(16.2, 1.95, -90): ops_desk(2, ('m_radio', 'm_mappa', 'm_posta')); folder(-.40, .20, .74, 'p_red', 8); cup(.38, .28, .74)
        with at(16.2, 4.75, -90): ops_desk(3, ('m_verbale', 'm_mappa', 'm_radio')); papers(-.36, .18, .74, 1, 4, -10)
        with at(20.5, y0): rack()
        with at(21.2, y0): rack()
        with at(16.0, y0): coat_hooks(5, 2)
        with at(18.4, y0, 0, 2.1): clock(.19)
        with at(18.4, y0): cabinet(1.2, .92, .42, 'steel_dark', 3); stack(.35, .2, .92, 60, 4)
        with at(14.6, y0): switch(0); sockets(.5)
        with at(13.7, 6.05, 180): plant(1, 1.2)
        camera_dome(13.8, 5.9, H); vent(16.6, 3.2, H); vent(19.6, 2.7, H)

# ------------------------------------------------------------------ San Lorenzo: a house round a court
STAIR = 1.62; CELLAR = -.90
def sl():
    H = 3.45; piece('lobby'); room('lobby', 0, -2.7, 6.3, 2.7, H, 'terrazzo_ven', None); view(0, (-1.2, 0, 1.65), (409.6, 317.8, 2.6), .04 - math.pi, 0.); view(1, (19., 2.5, 3.2), (409.6, 317.8, 5.5), .9, -1.35); view(2, (10.5, 0, 7.2), (409.6, 317.8, 24.), 0., -15.); view(3, (9.9, 8.9, 1.6), (409.6, 317.8, 2.9), -.9 - math.pi / 2, -.3)
    quad('beam', (0, 2.7, H), (6.3, 2.7, H), (6.3, -2.7, H), (0, -2.7, H))
    for k in range(12): x = .30 + k * .52; box('beam', x - .075, -2.7, H - .20, x + .075, 2.7, H, .012, 'Z')
    for s in (-1, 1): box('beam', 0, s * 2.62 - .08, H - .30, 6.3, s * 2.62 + .08, H - .19, .01)
    kw = dict(low='cream', low_h=1.25, skirt='istria', rail='walnut'); wn = [(.55, 1.55, 1.0, 2.75), (3.85, 4.85, 1.0, 2.75)]
    wall(0, 2.7, 0, -2.7, H, 'cream_hi', [wn[0], (1.95, 3.45, 0, 2.6), wn[1]], **kw); wall(0, -2.7, 6.3, -2.7, H, 'cream_hi', **kw); wall(6.3, 2.7, 0, 2.7, H, 'cream_hi', **kw); wall(6.3, -2.7, 6.3, 2.7, H, 'cream_hi', [(1.0, 2.4, 0, 2.5)], **kw)
    window(0, 1.65, -90, 1., 1.0, 2.75, 'old', 2, .34, 34, True); window(0, -1.65, -90, 1., 1.0, 2.75, 'old', 2, .34, 34, True)
    for s in (-1, 1): box('istria', -.30, s * .75 - .06, 0, .02, s * .75 + .06, 2.6, .01)
    box('istria', -.30, -.81, 2.55, .02, .81, 2.68, .01); quad('istria', (-.3, .75, .004), (-.3, -.75, .004), (.02, -.75, .004), (.02, .75, .004)); box('walnut', -.24, -.70, 2.08, -.18, .70, 2.14, .006); box('carpet', .15, -.7, 0, 1.25, .7, .012, .004)
    with at(-.2, 0, -90): WINDOWS.append(([tuple(W(p)) for p in ((.69, -.02, 2.14), (-.69, -.02, 2.14), (-.69, -.02, 2.55), (.69, -.02, 2.55))], 0)); box('walnut', -.02, -.03, 2.14, .02, .03, 2.55)
    light('AREA', (-.18, 0, 2.34), 22, (1.3, .36), (.86, .93, 1.), (4, 0, .2), 'day', 170); light('AREA', (6.5, -1.0, 1.4), 60, (1.3, 2.2), (.90, .95, 1.), (3, -1.0, .6), 'day', 170)
    for i, s in enumerate((-1, 1)): door('main' + 'ab'[i], -.19, s * .345, -90, .69, 2.08, 'walnut', 'plain', thick=.02, swing=s, to='out', style='old')
    for x in (1.6, 4.4): pendant(x, -.35, H - .2, .75, 58)
    # the porter's counter, his keys, his typewriter
    with at(4.35, 1.62, 90):
        counter_old(2.12); chair_wood(.10, -.75, 0, False); spot('desk', .10, -.75, z=.465); spot('ask', .10, 1.22, -90); crt(.52, .04, .74, .40, 196, ui='m_registro', m='cream_hi'); keyboard(.10, -.30, .74); phone(-.34, -.14, .74, 10); papers(-.68, -.20, .74, 1, 3, -8); pens(-.50, .02, .74); lamp_desk(.86, -.22, .74, 190); cup(-.12, .02, .74); stack(.55, .20, 1.05, 10, 175); boxc('brass', -.55, .22, 1.05, .09, .09, .012, .003); ball('brass', -.55, .22, 1.075, .036, 14, 8, .8); spot('bell', -.55, 1.05, -90)
    with at(6.3, 1.0, 90, 1.35): key_board(.8, .55)
    with at(6.3, 2.05, 90): books(1.1, 2.3, .32, 'walnut', 6)
    with at(4.6, 2.7, 180, 2.1): plate('s_commiss', 1.75, 0, 'brass')
    with at(2.75, 2.7, 180): bench_wood(1.7)
    with at(2.75, 2.7, 180, 1.42): board(1.45, .95, 'walnut', [('n_gatto', -.52, .40, .40), ('n_orari', -.18, .42, .40), ('n_ordin', .16, .40, .40), ('n_marea', .50, .41, .40), ('carta1', -.40, .03, .34), ('n_oggetti', .02, .02, .35), ('n_limiti', .42, .02, .35)]); spot('board', 0, 1.45, z=-1.42)
    with at(1.55, -2.7): bench_wood(1.5)
    with at(1.55, -2.7, 0, 1.5): picture('quadro_marieschi', 1.0)
    with at(4.4, -2.7): stove()
    with at(5.75, -2.7, 0, 1.45): frame('poster_nodi', .55, 'walnut')
    with at(6.3, .25, 90, 2.45): clock(.19)
    with at(.02, -2.42, -90): umbrella_stand()
    with at(.35, 2.35, -90): plant(1, 1.05)
    # ---- the court, open to the sky
    h = 7.0; x0, y0, x1, y1 = 6.5, -4.2, 14.5, 4.2; piece('hall'); room('hall', x0, y0, x1, y1, h, 'masegno', None)
    for a, b, c, d in ((x0, 0, x1, 0),): pass
    [box('istria', x0, y - .05, 0, x1, y + .05, .006) for y in (-2.1, 2.1)]; [box('istria', x - .05, y0, 0, x + .05, y1, .006) for x in (8.5, 12.4)]
    iron_gate('staff', 6.4, -1.0, 90, 1.4, 2.5, 'hall'); link('lobby', 'hall')
    N = [('operativa', 9.7, .9)]; So = [('spogliatoio', 7.9, .9), ('celle', 12.5, .95)]
    wall(x1, y1, x0, y1, h, 'stucco_red', [(x1 - x - w / 2, x1 - x + w / 2, 0, 2.1) for _, x, w in N], low='brick', low_h=1.1, skirt='istria'); wall(x0, y0, x1, y0, h, 'stucco_ochre', [(x - x0 - w / 2, x - x0 + w / 2, 0, 2.1) for _, x, w in So], low='brick', low_h=1.4, skirt='istria')
    wall(x1, y0, x1, y1, h, 'brick', [(.85, 1.75, 0, 2.1), (6.45, 7.35, STAIR, STAIR + 2.1)], skirt='istria', gaps=[(6.45, 7.35)]); wall(x0, y1, x0, y0, h, 'cream_hi', [(4.5, 5.9, 0, 2.5)], low='brick', low_h=.9, skirt='istria')
    for q in ((x1, y1, x0, y1), (x0, y0, x1, y0), (x1, y0, x1, y1), (x0, y1, x0, y0)):
        a = math.degrees(math.atan2(q[3] - q[1], q[2] - q[0])); l = math.hypot(q[2] - q[0], q[3] - q[1])
        with at(q[0], q[1], a): box('istria', 0, 0, 3.95, l, .07, 4.07, .01); box('istria', 0, 0, h - .22, l, .16, h - .06, .02); box('terracotta', -.1, -.05, h - .06, l + .1, .30, h, .02)
    WINDOWS.append(([(x0 + .1, y0 + .1, h + .02), (x1 - .1, y0 + .1, h + .02), (x1 - .1, y1 - .1, h + .02), (x0 + .1, y1 - .1, h + .02)], 2)); light('AREA', ((x0 + x1) / 2, 0, h + .05), 400, (7.8, 8.2), (.90, .95, 1.), ((x0 + x1) / 2, 0, 0), 'day', 180)
    door('operativa', 9.7, 4.3, 180, .9, 2.1, 'shutter', 'plain', 'd_operativa', to='operativa', style='old'); door('spogliatoio', 7.9, -4.3, 0, .9, 2.1, 'shutter', 'plain', 'd_spogliatoio', to='spogliatoio', style='old'); door('celle', 12.5, -4.3, 0, .95, 2.1, 'rust', 'cell', 'd_celle', to='scala', style='new'); door('armeria', 14.6, -2.9, 90, .9, 2.1, 'rust', 'plain', 'd_armeria', to='armeria', style='old')
    with at(0, 0, 0, STAIR): door('comandante', 14.6, 2.7, 90, .9, 2.1, 'walnut', 'plain', 'd_comandante', to='comandante', style='old')
    behind([(9.7, 4.4, 0, 1, 0), (7.9, -4.4, 0, -1, 0), (12.5, -4.4, 0, -1, -.2), (14.7, -2.9, 1, 0, 0), (14.7, 2.7, 1, 0, STAIR)])
    # the outside stair, up along the brick
    steps_solid(13.35, 14.5, -1.0, 2.0, 0, STAIR, 10, 'istria', 1); box('istria', 13.35, 2.0, 0, 14.5, 3.45, STAIR, .006); stairs_at(13.35, 2.0, 14.5, 3.45, STAIR, STAIR, 1); box('brick', 13.27, -1.0, 0, 13.35, 3.45, .10); stairs_at(14.48, 2.2, 14.72, 3.2, STAIR, STAIR, 0)
    solid(13.22, -1.0, 13.34, 3.5, 3.); solid(13.3, 3.45, 14.5, 3.55, 3.)
    for a, b in (((13.38, -1.0, .1), (13.38, 2.0, STAIR)), ((13.38, 2.0, STAIR), (13.38, 3.42, STAIR)), ((13.38, 3.42, STAIR), (14.46, 3.42, STAIR))):
        L = math.dist(a, b); n = max(2, int(L / .14)); [tube('p_black', [(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n, a[2] + (b[2] - a[2]) * k / n), (a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n, a[2] + (b[2] - a[2]) * k / n + .92)], .008, 5) for k in range(n + 1)]; tube('p_black', [(a[0], a[1], a[2] + .92), (b[0], b[1], b[2] + .92)], .018, 8)
    # the well, the cat, the rest of the court's life
    with at(10.1, .15):
        well()
        with at(.12, .05, 25, .895): cat()
        spot('cat', .12, .05, z=1.0)
    with at(x0, 2.2, -90): fountain()
    with at(x0, 3.45, -90): pots(3, 1.0)
    with at(11.6, y1, 180): bench_wood(1.6)
    with at(10.1, y0): pots(5, 1.9); solid(-1.0, 0, 1.0, .4, .5)
    with at(13.0, y1, 180): pots(2, .7)
    for x, z, l in ((8.0, 4.5, 0), (10.6, 4.5, 1), (12.9, 4.5, 0), (12.2, 1.45, 1)):
        with at(x, y1, 180): finta(.95, z, 1.55 if z > 2 else 1.3, 'shutter', lit=bool(l))
    for x, z, l in ((8.4, 4.5, 1), (11.0, 4.5, 0), (13.3, 4.5, 0), (10.1, 1.75, 0)):
        with at(x, y0): finta(.95, z, 1.55 if z > 2 else 1.2, 'walnut', lit=bool(l))
    for y, l in ((-2.6, 0), (.4, 1), (2.7, 0)):
        with at(x0, y, -90): finta(.9, 4.5, 1.5, 'shutter', lit=bool(l))
        with at(x1, y, 90): finta(.9, 4.6, 1.45, 'p_green', lit=l == 0 and y > 0)
    with at(x1, -1.0, 90): prop('salvagente', -.55, .10, 1.35, 180, .85)
    with at(12.9, y0, 0): prop('telecamera', 1.2, .30, 3.3, 180, 1)
    lantern(x0, .35, 2.6, -90, 90); lantern(8.75, y1, 2.6, 180, 80); lantern(14.5, -1.6, 2.7, 90, 90); lantern(11.3, y0, 2.6, 0, 80); lantern(14.5, 3.75, STAIR + 2.3, 90, 45); light('AREA', (10.5, 0, 6.6), 40, (6., 6.), (1, .78, .55), (10.5, 0, 0))
    # the washing, out over the court
    tube('p_white', [(x0 + (x1 - x0) * k / 12, 1.5, 5.6 - .22 * S(math.pi * k / 12)) for k in range(13)], .006, 5)
    for k, (m, w, l) in enumerate((('p_white', .55, .75), ('p_blue', .35, .5), ('p_white', .5, .8), ('p_red', .3, .42), ('p_yellow', .38, .5), ('p_blue', .55, .7))): x = x0 + 1.2 + k * 1.05; z = 5.6 - .22 * S(math.pi * (x - x0) / (x1 - x0)); q = [(x, 1.5, z), (x + w, 1.5, z), (x + w, 1.56, z - l * .5), (x, 1.44, z - l * .5)]; r = [q[3], q[2], (x + w, 1.47, z - l), (x, 1.53, z - l)]; [(face(p, m), face(p[::-1], m)) for p in (q, r)]
    [tube('p_black', [(x, y, 0), (x, y, 7.)], .045, 10) for x, y in ((x0 + .12, y1 - .12), (x1 - .12, y0 + .12))]
    with at(6.9, -3.6, 60): crate(.6, .42, .34); [boxc('terracotta', -.1 + k * .14, 0, .36, .12, .25, .06) for k in range(2)]

def sl_operativa():
    """the radio room: a sloping switchboard, a paper chart with pins, six old sets on a rack, a fan in the beams"""
    with at(.5, 5.0):
        H = 3.2; x0, y0, x1, y1 = 6.7, -.6, 12.0, 3.6; piece('operativa'); room('operativa', x0, y0, x1, y1, H, 'oak', None); quad('beam', (x0, y1, H), (x1, y1, H), (x1, y0, H), (x0, y0, H))
        for k in range(9): x = x0 + .35 + k * .575; box('beam', x - .07, y0, H - .18, x + .07, y1, H, .012, 'Z')
        kw = dict(low='walnut', low_h=1.0, skirt='walnut', rail='walnut')
        wall(x0, y0, x1, y0, H, 'sage', [(9.2 - x0 - .45, 9.2 - x0 + .45, 0, 2.1)], **kw); wall(x1, y0, x1, y1, H, 'sage', **kw); wall(x1, y1, x0, y1, H, 'sage', [(1.0, 2.0, 1.0, 2.5), (3.3, 4.3, 1.0, 2.5)], **kw); wall(x0, y1, x0, y0, H, 'sage', **kw)
        for x in (x1 - 1.5, x1 - 3.8): window(x, y1, 180, 1., 1.0, 2.5, 'old', 2, .32, 26, True, view=3)
        # the chart: paper in a frame, lit from above; the pins are the game's
        with at(x1, 1.55, 90): box('walnut', -1.18, 0, .98, 1.18, .035, 2.36, .012); live(2, 0, .036, 1.03, 2.26, 1.27, .62); spot('bigmap', 0, 1.65); tube('brass', [(-.9, .36, 2.55), (.9, .36, 2.55)], .022, 9); [tube('brass', [(s * .7, 0, 2.48), (s * .7, .36, 2.55)], .008, 6) for s in (-1, 1)]; light('AREA', (0, .36, 2.52), 14, (1.7, .05), (1, .86, .62), (0, .02, 1.5))
        with at(x1, 1.55, 90): switchboard(2.0)
        # six old sets, one camera each
        with at(x0, 2.45, -90):
            box('steel_dark', -.86, 0, .60, .86, .46, .63, .004); box('steel_dark', -.86, 0, 1.12, .86, .46, 1.15, .004); [box('steel_dark', x, y, 0, x + .03, y + .03, 1.65, .003) for x in (-.86, .83) for y in (0, .43)]; solid(-.86, 0, .86, .5, 1.6)
            for k in range(6): c = k % 3; r = k // 3; crt(-.56 + c * .56, .36, .63 + r * .52, .50, 0, 3, CAM_UV[k], m=('p_grey', 'p_dark', 'cream_hi')[k % 3])
            spot('cams', 0, 1.35)
        with at(9.9, 2.55, -90): desk(1.3, .72, 'walnut', 'walnut'); chair_wood(0, -.62, 0, False); headset(.45, .10, .74, 20); phone(-.42, .05, .74, 12); lamp_desk(-.45, .40, .74, 160); papers(.05, .12, .74, 0, 3, 4); spot('disp', 0, -.62, z=.465, n=0)
        with at(9.9, .55, -90): desk(1.3, .72, 'walnut', 'walnut'); chair_wood(0, -.62, 0, False); typewriter(0, .16, .74); phone(.42, .05, .74, -12); pens(-.40, .25, .74); cup(-.30, .02, .74); spot('disp', 0, -.62, z=.465, n=1)
        with at(x0, .45, -90): books(1.1, 2.1, .30, 'walnut', 5)
        with at(10.75, y0): coat_hooks(4, 2)
        with at(7.75, y0, 0, 2.2): clock(.17)
        with at(10.5, y1, 180): radiator(.8)
        with at(7.15, 3.2, 180): plant(0, 1.0)
        fan_ceiling('op', 9.0, 1.6, H - .18)
        for x, y in ((8.0, 2.6), (8.2, .3)): pendant(x, y, H - .18, .55, 40)
CAM_UV = [(2 / 1024, 2 / 576, 680 / 1024, 382 / 576), (684 / 1024, 2 / 576, 1022 / 1024, 190 / 576), (684 / 1024, 194 / 576, 1022 / 1024, 382 / 576), (684 / 1024, 386 / 576, 1022 / 1024, 574 / 576), (2 / 1024, 386 / 576, 339 / 1024, 574 / 576), (343 / 1024, 386 / 576, 680 / 1024, 574 / 576)]

# ------------------------------------------------------------------ the other rooms, each put where its house has it
def moved(f, x, y, rz=0, z=0):
    with at(x, y, rz, z): f()
def hq_spogliatoio(): moved(_hq_spogliatoio, 3.8, -3.45)
def hq_celle(): moved(_hq_celle, 3.9, -3.45)
def hq_comandante(): moved(_hq_comandante, 2.9, .25)
def hq_armeria(): moved(_hq_armeria, 23.95, -28.7, 90)
def sl_spogliatoio(): moved(_sl_spogliatoio, -.3, -2.1)
def sl_celle():
    # down five steps between walls of brick, into the vault
    piece('scala'); h = 2.5; x0, x1, y0, y1 = 12.02, 12.98, -5.9, -4.4; ROOMS.append(('scala', x0, y0, x1, y1, h, 0.)); steps_solid(x0, x1, y0, y1, CELLAR, 0, 5, 'istria', 1); wall(x0, y1, x0, y0, h, 'brick', skirt=None, z0=CELLAR); wall(x1, y0, x1, y1, h, 'brick', skirt=None, z0=CELLAR); quad('cream', (x0, y1, h), (x1, y1, h), (x1, y0, h - .55), (x0, y0, h - .55)); link('scala', 'celle'); lantern(x1, -5.65, 1.25, 90, 16)
    [quad('istria', *p) for p in (((x0, -5.9, CELLAR), (x0, -6.1, CELLAR), (x0, -6.1, CELLAR + 2.1), (x0, -5.9, CELLAR + 2.1)), ((x1, -6.1, CELLAR), (x1, -5.9, CELLAR), (x1, -5.9, CELLAR + 2.1), (x1, -6.1, CELLAR + 2.1)), ((x0, -6.1, CELLAR + .002), (x1, -6.1, CELLAR + .002), (x1, -5.9, CELLAR + .002), (x0, -5.9, CELLAR + .002)))]; stairs_at(x0, -6.12, x1, -5.88, CELLAR, CELLAR, 1)
    moved(_sl_celle, -.4, -3.8, 0, CELLAR)
def sl_comandante(): moved(_sl_comandante, 15.3, 17.5, -90, STAIR)
def sl_armeria(): moved(_sl_armeria, 12.4, -19.9, 90)

# ------------------------------------------------------------------ the changing rooms
def _hq_spogliatoio():
    H = 2.8; x0, y0, x1, y1 = 9.4, -7.6, 14.6, -3.25; piece('spogliatoio'); room('spogliatoio', x0, y0, x1, y1, H, 'lino', 'ceil')
    wall(x1, y1, x0, y1, H, 'white', [(x1 - 11.9 - .475, x1 - 11.9 + .475, 0, 2.1)], skirt='steel_dark'); wall(x0, y1, x0, y0, H, 'white', skirt='steel_dark'); wall(x0, y0, x1, y0, H, 'blue', skirt='steel_dark'); wall(x1, y0, x1, y1, H, 'white', skirt='steel_dark')
    for x in (10.7, 13.3): [panel(x, y, H, power=15) for y in (-4.4, -6.4)]
    for k in range(9):
        with at(10.1 + k * .43, y0): locker(k + 1 if k < 4 else 0 if k == 4 else k, open_='armadietto' if k == 4 else None); k == 4 and kit()
    solid(9.88, y0, 11.60, y0 + .5, 1.9); solid(12.04, y0, 13.76, y0 + .5, 1.9); solid(11.60, y0, 12.04, y0 + .30, 1.9); spot('locker', 11.82, y0 + 1.15, -90)
    with at(12.0, -5.75): bench_slat(2.2)
    with at(x0, -4.6, -90): basin(); mirror(.60, .80, 1.15); towel(.55, 1.35, 'p_blue')
    with at(x0, -5.7, -90): basin(); mirror(.60, .80, 1.15); towel(.55, 1.35)
    with at(x1, -5.2, 90): coat_hooks(6, 2); mirror(.62, 1.6, .25) if False else None
    with at(x1, -6.6, 90): mirror(.7, 1.65, .25)
    with at(13.4, y1, 180, 1.2): board(1.0, .75, 'steel', [('n_turni', -.25, .15, .46), ('n_marea', .22, .17, .42)]); spot('board', 0, 1.35, z=-1.2)
    with at(10.4, y1, 180): cabinet(.8, .9, .4, 'p_white', 3); [folder(.1, .2, .9 + k * .022, 'p_blue', k * 5) for k in range(3)]
    with at(12.75, y1, 180): switch(0)
    with at(x1, -3.75, 90): prop('giubbotto', 0, .10, 1.05, 180, .72)
    with at(11.9, y1, 180): exit_sign(2.32, .32)
    boots(13.9, -7.0, .0, 10) if False else None; boots(14.2, -3.9, 0, 80); boots(10.6, -5.2, 0, 190)
    with at(14.25, -7.25): bin_(0, 0)
    vent(12.0, -5.4, H)
def _sl_spogliatoio():
    H = 3.0; x0, y0, x1, y1 = 6.7, -5.7, 10.6, -2.3; piece('spogliatoio'); room('spogliatoio', x0, y0, x1, y1, H, 'terrazzo_ven', 'cream_hi'); kw = dict(low='sage', low_h=1.5, skirt='istria', rail='walnut')
    wall(x1, y1, x0, y1, H, 'cream_hi', [(x1 - 8.2 - .45, x1 - 8.2 + .45, 0, 2.1)], **kw); wall(x0, y1, x0, y0, H, 'cream_hi', **kw); wall(x0, y0, x1, y0, H, 'cream_hi', **kw); wall(x1, y0, x1, y1, H, 'cream_hi', **kw)
    neon(8.65, -4.6, H, 1.25, 30, .35); neon(8.65, -3.1, H, 1.25, 22, .35)
    for k in range(7):
        with at(7.25 + k * .46, y0): locker(k + 2 if k < 3 else 0 if k == 3 else k, .45, 1.85, .48, 'walnut', open_='armadietto' if k == 3 else None); k == 3 and kit()
    solid(7.02, y0, 8.40, y0 + .5, 1.9); solid(8.86, y0, 10.24, y0 + .5, 1.9); solid(8.40, y0, 8.86, y0 + .30, 1.9); spot('locker', 8.63, y0 + 1.15, -90)
    with at(8.6, -4.05): bench_slat(1.7)
    with at(x0, -3.4, -90): basin(.5, True); mirror(.62, .58, 1.56); towel(.5, 1.35)
    with at(x1, -3.3, 90): coat_hooks(4, 2)
    with at(x1, -4.5, 90): mirror(.55, 1.5, .3)
    with at(9.8, y1, 180): radiator(.8)
    with at(9.8, y1, 180, 1.35): frame('squadra', .55, 'walnut')
    with at(8.95, y1, 180): switch(0)
    with at(x1, -2.72, 90): prop('giubbotto', 0, .10, 1.10, 180, .68)
    with at(8.2, y1, 180): exit_sign(2.32, .30)
    boots(7.0, -2.7, 0, -80); boots(10.2, -2.6, 0, 170)

# ------------------------------------------------------------------ the cells, and where one is asked
def _hq_celle():
    H = 2.8; x0, y0, x1, y1 = 14.8, -7.7, 18.7, -3.25; piece('celle'); room('celle', x0, y0, x1, y1, H, 'lino', 'ceil')
    wall(x1, y1, x0, y1, H, 'white', [(x1 - 17.9 - .5, x1 - 17.9 + .5, 0, 2.1)], low='sage', low_h=1.2); wall(x0, y1, x0, y0, H, 'white', low='sage', low_h=1.2); wall(x0, y0, x1, y0, H, 'white', low='sage', low_h=1.2); wall(x1, y0, x1, y1, H, 'white', [(.35, 1.25, 0, 2.1), (1.55, 2.95, 1.05, 1.95)], low='sage', low_h=1.05)
    panel(17.9, -4.3, H, power=13); panel(17.9, -6.6, H, power=13); neon(15.8, -4.4, H, 1.0, 11, .06); neon(15.8, -6.6, H, 1.0, 11, .06)
    # two cells: bars along x = 17.0, a wall between
    with at(17.0, -5.5, 90):
        gate(1.05, 1.95); bars(.12, 1.05, 2.8); bars(1.95, 2.25, 2.8); gate(-1.25, -.35); bars(-2.2, -1.25, 2.8); bars(-.35, -.12, 2.8); box('steel_dark', -2.2, -.03, 2.74, 2.25, .03, 2.8)
    box('sage', x0, -5.56, 0, 17.0, -5.44, H, 0); solid(x0, -5.6, 17.0, -5.4, H)
    with at(x0, -4.35, -90): bunk(1.9); spot('held', 0, .50, z=.47, n=0)
    with at(x0, -6.65, -90): bunk(1.9); spot('held', 0, .50, z=.47, n=1)
    with at(16.4, y1, 180): wc()
    with at(16.4, y0): wc()
    with at(17.0, -4.0, -90): pass
    spot('bars', 17.65, -4.0, 180, n=0); spot('bars', 17.65, -6.3, 180, n=1)
    with at(18.7, -3.95, 90): cabinet(.7, 1.0, .34, 'steel_dark', 3); cup(-.2, .18, 1.0); folder(.12, .17, 1.0, 'p_red', 86)
    with at(18.7, -3.95, 90, 1.35): frame('diritti', .30, 'steel_dark')
    with at(17.0, y1, 180): switch(-.25)
    with at(17.9, y1, 180): exit_sign(2.32, .30)
    with at(18.35, y0, 0): fan = None; extinguisher()
    camera_dome(17.4, -5.5, H); camera_dome(18.4, -7.4, H)
    # ---- the room where one is asked
    X0, Y0, X1, Y1 = 18.9, -7.7, 21.2, -4.3; piece('interrogatori'); room('interrogatori', X0, Y0, X1, Y1, H, 'carpet', 'ceil')
    wall(X1, Y1, X0, Y1, H, 'graph'); wall(X0, Y1, X0, Y0, H, 'graph', [(.45, 1.85, 1.05, 1.95), (2.15, 3.05, 0, 2.1)]); wall(X0, Y0, X1, Y0, H, 'graph'); wall(X1, Y0, X1, Y1, H, 'graph')
    door('interrogatori', 18.8, -6.9, -90, .9, 2.1, 'p_grey', 'plain', None, to='interrogatori')
    box('steel_dark', 18.70, -6.17, 1.0, 18.90, -4.73, 1.05, .004); box('steel_dark', 18.70, -6.17, 1.95, 18.90, -4.73, 2.0, .004); [box('steel_dark', 18.70, y - .02, 1.05, 18.90, y + .02, 1.95, .003) for y in (-6.15, -4.75)]; box('glass', 18.795, -6.15, 1.05, 18.805, -4.75, 1.95); link('celle', 'interrogatori')
    with at(18.905, -5.45, -90, 1.05): spot('mirror', 0, 0, w=1.40, h=.90, dark=1)
    pendant(20.05, -5.9, H, .75, 85)
    with at(20.05, -5.9, 90): table_steel(1.3, .75); recorder(-.42, -.05, .74, 10); papers(.25, -.18, .74, 0, 2, 5); cup(.45, .15, .74, 'p_white')
    with at(20.05 + .78, -5.9, 90): chair_wood(0, 0, 0, False); spot('asked', 0, 0, z=.465)
    with at(20.05 - .78, -5.9, -90): chair_wood(0, 0, 0, False); spot('asker', 0, 0, z=.465)
    with at(X1, -7.0, 90, .55): decal('altezza', 0, .002, 0, h=1.7)
    with at(20.0, Y0, 0, 2.15): clock(.15)
    camera_dome(21.0, -4.5, H)
def _sl_celle():
    H = 3.0; x0, y0, x1, y1 = 10.8, -4.4, 15.2, -2.3; piece('celle'); room('celle', x0, y0, x1, y1, H, 'terrazzo_ven', 'cream_hi'); kw = dict(low='sage', low_h=1.3, skirt='istria')
    wall(x1, y1, x0, y1, H, 'cream_hi', [(x1 - 12.9 - .475, x1 - 12.9 + .475, 0, 2.1)], **kw); wall(x0, y1, x0, y0, H, 'cream_hi', **kw); wall(x0, y0, x1, y0, H, 'brick', [(.35, 2.15, 0, 2.4), (2.45, 3.35, 0, 2.1)], skirt='istria'); wall(x1, y0, x1, y1, H, 'cream_hi', **kw)
    neon(13.0, -3.3, H, 1.25, 30, .4)
    # the cell: a vault behind bars
    cx0, cx1, cy0, cy1 = 10.9, 13.0, -6.7, -4.6; quad('istria', (cx0, cy0, 0), (cx1, cy0, 0), (cx1, cy1 + .2, 0), (cx0, cy1 + .2, 0)); quad('cream', (cx0, cy1 + .2, 2.7), (cx1, cy1 + .2, 2.7), (cx1, cy0, 2.7), (cx0, cy0, 2.7)); wall(cx0, cy1, cx0, cy0, 2.7, 'brick', skirt=None); wall(cx0, cy0, cx1, cy0, 2.7, 'cream', skirt=None); wall(cx1, cy0, cx1, cy1, 2.7, 'brick', skirt=None); wall(cx1, cy1, cx0, cy1, 2.7, 'cream', [(.05, 1.85, 0, 2.4)], skirt=None)
    for s, x in ((1, 11.15), (-1, 12.95)): quad('istria', *[(x, y, z) for y, z in (((-4.4, 0), (-4.6, 0), (-4.6, 2.4), (-4.4, 2.4)) if s < 0 else ((-4.6, 0), (-4.4, 0), (-4.4, 2.4), (-4.6, 2.4)))])
    quad('istria', (11.15, -4.4, 2.4), (12.95, -4.4, 2.4), (12.95, -4.6, 2.4), (11.15, -4.6, 2.4)); solid(11.05, -4.6, 13.05, -4.38, 2.4)
    with at(12.05, -4.5): gate(-.05, .85); bars(-.90, -.05, 2.4)
    with at(cx0, -5.7, -90): bunk(1.8, .7); spot('held', 0, .48, z=.47, n=0)
    with at(12.6, cy0): wc()
    ball('warm', 12.0, -5.6, 2.62, .05, 10, 6); light('POINT', (12.0, -5.6, 2.5), 14, (.06, .06), (1, .82, .6)); spot('bars', 12.05, -3.75, -90, n=0)
    with at(14.75, y1, 180): cabinet(.7, 1.0, .34, 'walnut', 3); cup(-.2, .18, 1.0); stack(.15, .17, 1.0, 20, 88)
    with at(x1, -3.35, 90): bench_wood(1.3)
    with at(x1, -3.35, 90, 1.5): frame('diritti', .34, 'walnut')
    with at(x0, -3.3, -90, 1.4): frame('squadra', .5, 'walnut')
    with at(11.8, y1, 180): switch(0); radiator(.7) if False else None
    with at(12.9, y1, 180): exit_sign(2.32, .30)
    X0, Y0, X1, Y1 = 13.2, -6.7, 15.2, -4.6; piece('interrogatori'); room('interrogatori', X0, Y0, X1, Y1, H, 'lino_warm', 'cream_hi')
    wall(X1, Y1, X0, Y1, H, 'cream', [(1.05, 1.95, 0, 2.1)], skirt='walnut'); wall(X0, Y1, X0, Y0, H, 'cream', skirt='walnut'); wall(X0, Y0, X1, Y0, H, 'cream', skirt='walnut'); wall(X1, Y0, X1, Y1, H, 'cream', skirt='walnut')
    door('interrogatori', 13.7 + .4, -4.5, 0, .9, 2.1, 'walnut', 'plain', None, to='interrogatori', style='old') if False else door('interrogatori', 14.1 - .4, -4.5, 0, .9, 2.1, 'walnut', 'plain', None, to='interrogatori', style='old')
    pendant(14.3, -5.85, H, .95, 34)
    with at(14.3, -5.85, 90): table_steel(1.1, .62); recorder(-.35, -.02, .74, 10); papers(.2, -.12, .74, 0, 2, 5); lamp_desk(.42, .12, .74, 200)
    with at(14.3 + .62, -5.85, 90): chair_wood(0, 0, 0, False); spot('asked', 0, 0, z=.465)
    with at(14.3 - .68, -5.85, -90): chair_wood(0, 0, 0, False); spot('asker', 0, 0, z=.465)
    with at(14.4, Y0, 0, 2.2): clock(.14)

# ------------------------------------------------------------------ the commander's
def _hq_comandante():
    H = 2.9; x0, y0, x1, y1 = 20.6, -1.55, 27.0, 4.0; piece('comandante'); room('comandante', x0, y0, x1, y1, H, 'carpet', 'ceil')
    wall(x0, y0, x1, y0, H, 'white', [(22.9 - x0 - .475, 22.9 - x0 + .475, 0, 2.1)], skirt='walnut'); wall(x1, y0, x1, y1, H, 'blue', skirt='walnut'); wall(x1, y1, x0, y1, H, 'white', [(1.2, 5.0, .75, 2.4)], skirt='walnut'); wall(x0, y1, x0, y0, H, 'white', skirt='walnut')
    window(x1 - 3.1, y1, 180, 3.8, .75, 2.4, n=4, power=8.5, view=1)
    for x, y in ((22.2, .2), (25.2, .2), (22.2, 2.6), (25.2, 2.6)): panel(x, y, H, power=11)
    with at(25.15, 1.3, 90): desk_big(); chair_task(0, -.68, 0, 'leather'); spot('chief', 0, -.68, z=.47); spot('visit', 0, 1.65, -90); monitor(-.55, .30, .765, 205, 'm_posta', .50); keyboard(-.42, .02, .768, 12); phone(.72, .10, .765, -14); lamp_desk(.74, .48, .765, 200); folder(.12, .22, .768, 'kraft', 6); pens(.42, .50, .765); ship_model(-.05, .56, .765, 0, .5)
    with at(23.1, 1.95, -90): armchair()
    with at(23.1, .55, -90): armchair()
    with at(x1, 1.3, 90): books(1.9, 2.2)
    with at(x1, 3.2, 90): flags()
    with at(x1, -.55, 90, 1.35): picture('quadro_guardi', .95)
    with at(x1, -.55, 90): cabinet(1.2, .85, .42, 'walnut', 3); ship_model(0, .2, .85, 0, .7)
    with at(x0, 1.2, -90): medal_case(1.2); spot('medals', 0, 1.25)
    for k, y in enumerate((2.55, 3.15, 3.7)):
        with at(x0, y - .1, -90): award(k, .42, 1.35)
    with at(x0, -.45, -90): safe(); plant(1, .7) if False else None; cup(0, .25, .78, 'brass', .05, .16)
    with at(x0, -.45, -90, 1.35): frame('squadra', .72, 'walnut')
    with at(21.3, 3.55, 180): plant(0, 1.35)
    with at(24.6, y0): cabinet(1.3, .78, .45, 'walnut', 2); stack(-.3, .2, .78, 45, 5); folder(.25, .2, .78, 'kraft', 8); folder(.27, .2, .80, 'p_blue', -6); spot('files', 0, 1.0, -90)
    with at(24.6, y0, 0, 1.25): frame('mappa_carta', 1.25, 'walnut')
    with at(23.65, y0): switch(0)
    with at(26.2, y0, 0, 2.05): clock(.17)
    with at(21.6, y0): coat_hooks(3, 1)
def _sl_comandante():
    H = 3.2; x0, y0, x1, y1 = 12.2, -.6, 17.5, 3.4; piece('comandante'); room('comandante', x0, y0, x1, y1, H, 'oak', None); kw = dict(low='walnut', low_h=1.05, skirt='walnut', rail='walnut')
    quad('beam', (x0, y1, H), (x1, y1, H), (x1, y0, H), (x0, y0, H))
    for k in range(9): x = x0 + .35 + k * .575; box('beam', x - .07, y0, H - .18, x + .07, y1, H, .012, 'Z')
    wall(x0, y0, x1, y0, H, 'sage', [(14.8 - x0 - .45, 14.8 - x0 + .45, 0, 2.1)], **kw); wall(x1, y0, x1, y1, H, 'sage', **kw); wall(x1, y1, x0, y1, H, 'sage', [(.8, 1.9, 1.05, 2.6), (3.2, 4.3, 1.05, 2.6)], **kw); wall(x0, y1, x0, y0, H, 'sage', **kw)
    for x in (x1 - 1.35, x1 - 3.75): window(x, y1, 180, 1.1, 1.05, 2.6, 'old', 2, .32, 24, True, view=1)
    for x, y in ((13.7, 1.4), (16.0, 1.4)): pendant(x, y, H - .18, .45, 46)
    with at(15.9, 1.55, 90): desk_big(1.7, .85); chair_task(0, -.68, 0, 'leather'); spot('chief', 0, -.68, z=.47); spot('visit', 0, 1.55, -90); lamp_desk(.62, .40, .765, 200); phone(.62, .05, .765, -14); folder(.05, .20, .768, 'kraft', 6); pens(.32, .46, .765); monitor(-.50, .28, .765, 205, 'm_posta', .44); ship_model(-.05, .52, .765, 0, .42)
    with at(14.0, 2.15, -90): armchair()
    with at(14.0, .95, -90): armchair()
    with at(x1, 1.55, 90): books(1.6, 2.3)
    with at(x1, .2, 90): flags()
    with at(x1, 2.9, 90): safe()
    with at(x0, 1.5, -90): medal_case(1.1, 1.25); spot('medals', 0, 1.25)
    for k, y in enumerate((2.55, 3.0)):
        with at(x0, y - .05, -90): award(k, .38, 1.4)
    with at(x0, .55, -90): award(2, .38, 1.4)
    with at(x0, 0, -90): plant(1, .9) if False else None; umbrella_stand()
    with at(16.2, y0): cabinet(1.1, .85, .42, 'walnut', 3); stack(-.25, .2, .85, 45, 5); folder(.2, .2, .85, 'kraft', 8); folder(.22, .2, .87, 'p_blue', -6); spot('files', 0, 1.0, -90)
    with at(16.2, y0, 0, 1.35): frame('mappa_carta', 1.05, 'walnut')
    with at(13.2, y0): coat_hooks(3, 1)
    with at(15.45, y0): switch(0)
    with at(13.95, y0, 0, 2.2): clock(.16) if False else None
    with at(x0, 1.5, -90, 2.35): clock(.16)
    with at(12.6, 3.0, 180): plant(0, 1.1)

# ------------------------------------------------------------------ the armoury's window and what was seized
def _hq_armeria():
    H = 2.8; x0, y0, x1, y1 = 21.4, -5.6, 27.0, -3.25; piece('armeria'); room('armeria', x0, y0, x1, y1, H, 'lino', 'ceil')
    wall(x1, y1, x0, y1, H, 'white', [(x1 - 24.0 - .5, x1 - 24.0 + .5, 0, 2.1)], low='p_grey', low_h=1.0, skirt='steel_dark'); wall(x0, y1, x0, y0, H, 'white', low='p_grey', low_h=1.0, skirt='steel_dark'); wall(x0, y0, x1, y0, H, 'white', [(.45, 2.25, 1.0, 2.0), (3.95, 4.85, 0, 2.1)], low='p_grey', low_h=1.0, skirt='steel_dark'); wall(x1, y0, x1, y1, H, 'white', low='p_grey', low_h=1.0, skirt='steel_dark')
    panel(22.8, -4.4, H, power=12); panel(25.6, -4.4, H, power=12)
    with at(22.75, y0): hatch(-.90, .90); decal('d_armadio', 0, .003, 2.10, w=.9); spot('hatch', 0, .85, -90); decal('registro', .45, .10, 1.003, w=.30, h=.21, flat=True); pens(.72, .12, 1.0)
    with at(x1, -4.4, 90): bench_modern(2)
    with at(22.2, y1, 180, 1.2): board(1.0, .75, 'steel', [('n_ordin', -.25, .15, .46), ('n_oggetti', .22, .17, .42)]); spot('board', 0, 1.3, z=-1.2)
    with at(x0, -4.4, -90): extinguisher()
    with at(24.75, y1, 180): switch(0)
    with at(24.0, y1, 180): exit_sign(2.32, .30)
    # behind the window
    panel(22.9, -7.2, H, power=11)
    a0, b0, a1, b1 = 21.4, -8.4, 24.4, -5.8; quad('lino', (a0, b0, 0), (a1, b0, 0), (a1, b1, 0), (a0, b1, 0)); quad('ceil', (a0, b1, H), (a1, b1, H), (a1, b0, H), (a0, b0, H)); wall(a0, b1, a0, b0, H, 'graph'); wall(a0, b0, a1, b0, H, 'graph'); wall(a1, b0, a1, b1, H, 'graph'); wall(a1, b1, a0, b1, H, 'graph', [(1.65 - .9 - .0, 1.65 + .9, 1.0, 2.0)])
    for z in (1.0, 2.0): quad('steel_dark', *(((21.85, -5.8, z), (21.85, -5.6, z), (23.65, -5.6, z), (23.65, -5.8, z)) if z > 1.5 else ((21.85, -5.6, .955), (21.85, -5.8, .955), (23.65, -5.8, .955), (23.65, -5.6, .955))))
    quad('steel_dark', (21.85, -5.8, 1), (21.85, -5.6, 1), (21.85, -5.6, 2), (21.85, -5.8, 2)); quad('steel_dark', (23.65, -5.6, 1), (23.65, -5.8, 1), (23.65, -5.8, 2), (23.65, -5.6, 2)); panel(22.9, -7.0, H, power=12)
    for x in (22.1, 23.05, 24.0 - .05):
        with at(x, b0): weapon_cab(.9)
    with at(a0, -6.9, -90): z = shelf_steel(1.2, 2.0, .36); [carton(-.35 + k * .4, .18, z[1 + k % 2], .3, .26, .22, k) for k in range(3)]; boxc('p_dark', .3, .18, z[1], .34, .22, .12, .02)
    spot('keeper', 22.75, -6.42, 90)
    # ---- what was seized
    X0, Y0, X1, Y1 = 24.6, -9.2, 27.0, -5.8; piece('reperti'); room('reperti', X0, Y0, X1, Y1, H, 'lino', 'ceil')
    wall(X1, Y1, X0, Y1, H, 'white', [(X1 - 25.8 - .45, X1 - 25.8 + .45, 0, 2.1)], skirt='steel_dark'); wall(X0, Y1, X0, Y0, H, 'white', skirt='steel_dark'); wall(X0, Y0, X1, Y0, H, 'white', skirt='steel_dark'); wall(X1, Y0, X1, Y1, H, 'white', skirt='steel_dark')
    door('reperti', 25.8, -5.7, 0, .9, 2.1, 'p_grey', 'plain', None, to='reperti'); neon(25.8, -7.4, H, 1.25, 34, .06, 90)
    with at(X0, -7.6, -90):
        z = shelf_steel(2.8, 2.05, .46); goods([('stereo', -.95, .22, z[1], 0), ('bottiglie', .0, .22, z[1], 0), ('pistola', .95, .22, z[1], 0), ('chiavi', -.3, .24, z[2], 0), ('documenti', .65, .22, z[2], 0), ('reti', .9, .23, z[0], 0)])
        prop('orologio_mensola', .48, .22, z[1], 180); prop('registratore', .20, .20, z[2], 170); prop('bombolette', 1.15, .20, z[2], 160); prop('tanica', .48, .23, z[0], 200); prop('valigia', -.55, .24, z[2], 184, .66)
        [carton(q, .23, z[k], .40, .34, .28, k + i, R.uniform(-6, 6)) for i, (q, k) in enumerate(((-1.1, 0), (-.5, 0), (.1, 0), (-1.05, 2), (-1.1, 3), (-.45, 3), (.3, 3), (1.05, 3)))]
    with at(X1, -7.0, 90): goods([('cassa', 0, .32, 0, 0)]); 
    with at(26.45, -8.6, 180): goods([('motore', 0, 0, 0, 0)])
    with at(X1, -7.95, 90, 1.3): frame('ricercato', .34, 'steel_dark') if False else board(.9, .7, 'steel', [('ricercato', -.20, .12, .44), ('carta1', .20, .14, .42)])
    spot('goods', 25.75, -7.4, 180)
def _sl_armeria():
    H = 3.0; x0, y0, x1, y1 = 15.4, -4.2, 19.0, -2.3; piece('armeria'); room('armeria', x0, y0, x1, y1, H, 'terrazzo_ven', 'cream_hi'); kw = dict(low='cream', low_h=1.0, skirt='istria')
    wall(x1, y1, x0, y1, H, 'cream_hi', [(x1 - 17.0 - .45, x1 - 17.0 + .45, 0, 2.1)], **kw); wall(x0, y1, x0, y0, H, 'cream_hi', **kw); wall(x0, y0, x1, y0, H, 'cream_hi', [(.35, 1.55, 1.0, 1.95), (2.45, 3.35, 0, 2.1)], **kw); wall(x1, y0, x1, y1, H, 'cream_hi', **kw)
    neon(17.2, -3.25, H, 1.25, 28, .4)
    with at(16.35, y0): hatch(-.60, .60, 1.0, 1.95); decal('d_armadio', 0, .003, 2.05, w=.8); spot('hatch', 0, .80, -90); decal('registro', .28, .10, 1.003, w=.28, h=.20, flat=True)
    with at(x1, -2.90, 90): bench_wood(.9)
    with at(x0, -3.2, -90, 1.4): frame('attestato', .42, 'walnut')
    with at(17.75, y1, 180): switch(0)
    with at(17.0, y1, 180): exit_sign(2.32, .30)
    a0, b0, a1, b1 = 15.4, -6.6, 17.3, -4.4; quad('lino_warm', (a0, b0, 0), (a1, b0, 0), (a1, b1, 0), (a0, b1, 0)); quad('cream_hi', (a0, b1, H), (a1, b1, H), (a1, b0, H), (a0, b0, H)); wall(a0, b1, a0, b0, H, 'cream'); wall(a0, b0, a1, b0, H, 'cream'); wall(a1, b0, a1, b1, H, 'cream'); wall(a1, b1, a0, b1, H, 'cream', [(.35, 1.55, 1.0, 1.95)])
    quad('istria', (15.75, -4.2, 1.0), (15.75, -4.4, 1.0), (16.95, -4.4, 1.0), (16.95, -4.2, 1.0)); quad('istria', (15.75, -4.4, 1.95), (15.75, -4.2, 1.95), (16.95, -4.2, 1.95), (16.95, -4.4, 1.95)); quad('istria', (15.75, -4.4, 1), (15.75, -4.2, 1), (15.75, -4.2, 1.95), (15.75, -4.4, 1.95)); quad('istria', (16.95, -4.2, 1), (16.95, -4.4, 1), (16.95, -4.4, 1.95), (16.95, -4.2, 1.95)); pendant(16.35, -5.6, H, .6, 30)
    for x in (15.9, 16.82):
        with at(x, b0): weapon_cab(.86)
    spot('keeper', 16.35, -5.02, 90)
    X0, Y0, X1, Y1 = 17.5, -7.6, 19.0, -4.4; piece('reperti'); room('reperti', X0, Y0, X1, Y1, H, 'lino_warm', 'cream_hi'); neon(18.25, -6.0, H, 1.25, 26, .06, 90)
    wall(X1, Y1, X0, Y1, H, 'cream', [(X1 - 18.3 - .45, X1 - 18.3 + .45, 0, 2.1)], skirt='walnut'); wall(X0, Y1, X0, Y0, H, 'cream', skirt='walnut'); wall(X0, Y0, X1, Y0, H, 'cream', skirt='walnut'); wall(X1, Y0, X1, Y1, H, 'brick', skirt='walnut')
    door('reperti', 18.3, -4.3, 0, .9, 2.1, 'walnut', 'plain', None, to='reperti', style='old'); pendant(18.4, -6.0, H, .7, 34)
    with at(X0, -6.42, -90):
        z = shelf_steel(2.2, 2.05, .42); goods([('stereo', -.8, .21, z[1], 0), ('bottiglie', -.02, .21, z[1], 0), ('pistola', .75, .21, z[1], 0), ('chiavi', -.1, .22, z[2], 0), ('documenti', .65, .20, z[2], 0), ('reti', .75, .21, z[0], 0), ('cassa', -.1, .21, z[0], 0)])
        prop('orologio_mensola', .37, .21, z[1], 176); prop('registratore', .27, .20, z[2], 190); prop('bombolette', .98, .20, z[2], 200); prop('tanica', .35, .21, z[0], 170)
        [carton(q, .21, z[k], .38, .32, .26, k + i, R.uniform(-6, 6)) for i, (q, k) in enumerate(((-.8, 0), (-.8, 2), (-.85, 3), (-.2, 3), (.5, 3)))]
    with at(18.5, -7.15, 180): goods([('motore', 0, 0, 0, 0)])
    spot('goods', 18.45, -6.0, 180)

def props():
    """what they hold: the hand's hold at the origin, z along the thing from the little finger to the index, y into the palm"""
    piece('prop_cup'); cup(0, .036, -.045, 'ceramic', .036, .085)
    piece('prop_phone'); box('p_black', -.022, .0, -.095, .022, .030, .095, .012); box('p_black', -.026, .012, .055, .026, .045, .105, .012); box('p_black', -.026, .012, -.105, .026, .045, -.058, .012)
    piece('prop_pen'); tube('p_blue', [(0, .01, -.03), (0, .01, .10)], .0045, 6); tube('p_black', [(0, .01, -.045), (0, .01, -.03)], [.001, .004], 6)
    piece('prop_paper'); quad('paper', (.0, .012, -.10), (.0, .012, .20), (-.215, .012, .20), (-.215, .012, -.10)); quad('paper', (-.215, .0125, -.10), (-.215, .0125, .20), (.0, .0125, .20), (.0, .0125, -.10))

if __name__ == '__main__':
    name, out = sys.argv[1], sys.argv[2]; os.makedirs(out, exist_ok=True); size = opt('--size', 2048); samples = opt('--samples', 96); t0 = time.time()
    import bpy; bpy.ops.wm.read_factory_settings(use_empty=True); reset(); globals()[name.replace('-', '_')]()
    '-' in name or props(); ob, back = blender_mesh(); print('faces', len(back), 'at', round(time.time() - t0), 's', flush=True); unwrap(ob, size); print('unwrapped', round(time.time() - t0), flush=True)
    export(ob, back, f'{out}/{name}', size)
    with open(f'{out}/{name}.txt', 'w') as f:
        f.write('# made by tools/blender/rooms/stations.py\n')
        for r in ROOMS: f.write('room ' + r[0] + ' ' + ' '.join(f'{v:.3f}' for v in r[1:]) + '\n')
        for d in DOORS: f.write(f'door {d[0]} {d[1]:.3f} {d[2]:.3f} {d[3]:.2f} {d[4]:.3f} {d[5]:.3f} {d[6]} {d[7] or "-"}\n')
        for a in LINKS: f.write(f'link {a[0]} {a[1]}\n')
        for a in STEPS: f.write('step ' + ' '.join(f'{v:.3f}' for v in a) + '\n')
        for a in VIEWS: f.write(f'view {a[0]} ' + ' '.join(f'{v:.4f}' for v in a[1:]) + '\n')
        for q, v in WINDOWS: f.write(f'window {v} ' + ' '.join(f'{c:.3f}' for p in q for c in p) + '\n')
        for s in LAMPS: f.write('lamp ' + ' '.join(f'{v:.3f}' for v in s) + '\n')
        for s in SOLID: f.write('solid ' + ' '.join(f'{v:.3f}' for v in s) + '\n')
        for s in SPOTS: f.write(f'spot {s[0]} {s[1]:.3f} {s[2]:.3f} {s[3]:.3f} {s[4]:.1f}' + ''.join(f' {k}={v}' for k, v in s[5].items()) + '\n')
    def put_props(cube):
        with open(f'{out}/{name}.txt', 'a') as f:
            for i, (n, tag, M) in enumerate(PROPS): f.write(f'prop {n} {tag} ' + ' '.join(f'{M[r][c]:.4f}' for r in range(3) for c in range(4)) + ' ' + ' '.join(f'{v:.3f}' for v in cube[i].ravel()) + '\n')
    def quiet(a, ob):
        from lightmap import calm; me = ob.data; uv = me.uv_layers['lm'].data; q = [np.array([uv[l].uv[:] for l in p.loop_indices]) for p in me.polygons if me.materials[p.material_index].name.split('.')[0].endswith('_r')]; print(len(q), 'faces beside a window calmed'); [calm(v, q) for v in a.values()]
    if '--again' in sys.argv: # the light as it was baked, only its picture made anew
        z = np.load(sys.argv[sys.argv.index('--again') + 1]); a = {k: z[k].astype(np.float32) for k in z}; from lightmap import save; quiet(a, ob); save(a, f'{out}/{name}'); sys.exit()
    if '--nobake' in sys.argv: put_props([np.tile(np.array((.5, .48, .44, .4)), (5, 1))] * len(PROPS)); sys.exit()
    import cv2
    a = {}; pl = props_in(); cube = np.zeros((len(PROPS), 5, 4))
    for l, sky in (('lamp', (0, 0, 0)), ('day', (0, 0, 0))):
        if pl: pl.hide_render = True
        a[l] = bake(ob, size, samples, l, sky)
        if pl: # the light round the models, on its own little picture; never quite black: what stands against a wall still gets what goes round it
            pl.hide_render = False; k = pl['k']; b = bake(pl, k * 10, 160, l, sky); v = plates_read(b, k, len(PROPS) * 5).reshape(-1, 5, 3); v = np.maximum(v, v.max(1, keepdims=True) * .22); cube[..., :3] = v if l == 'lamp' else cube[..., :3]; cube[..., 3] = cube[..., 3] if l == 'lamp' else v @ np.array((.3, .5, .2))
        print('baked', l, round(time.time() - t0), 's, mean', a[l].mean(), 'max', np.percentile(a[l], 99.5), flush=True)
    put_props(cube)
    np.savez_compressed(f'/tmp/fx/lm_{name}.npz', **{k: v.astype(np.float16) for k, v in a.items()})
    from lightmap import save; quiet(a, ob); save(a, f'{out}/{name}')
