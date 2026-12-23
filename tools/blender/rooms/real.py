"""The rooms' things that are real models now (props.py): the same names and places as before, so the rooms' plans do not change."""
from places import *
def plant(kind=0, s=1.0): prop('pianta_grande' if kind == 0 else 'pianta_media', 0, 0, 0, s * 137 % 360, s if kind == 0 else s * 1.05); solid(-.22 * s, -.22 * s, .22 * s, .22 * s, 1.2)
def flags():
    prop('bandiera_it', -.26, .30, 0, 0); prop('bandiera_rossa', .26, .30, 0, 0); solid(-.46, .06, .46, .54, 2)
def ship_model(x, y, z, rz=0, L=.62): boxc('walnut', x, y, z, L * .62, L * .20, .022, .005); [boxc('brass', x + s * L * .16, y, z + .022, .012, .05, .018, .002) for s in (-1, 1)]; prop('veliero', x, y, z + .034, rz, L / .62)
def carton(x, y, z, w=.38, d=.32, h=.26, tag=0, rz=0):
    prop('scatolone', x, y, z, rz + 90, min(w / .52, h / .34)); k = min(w / .52, h / .34)
    with at(x, y, rz, z): decal(f'tag{tag % 3}', 0, .39 * k / 2 + .006, .34 * k * .30, w=.13)
def basin(w=.55, old=False):
    if old: prop('lavabo_pietra', 0, .235, .62, 0, .82); [box('istria', s * .27 - .04, 0, 0, s * .27 + .04, .30, .62, .01) for s in (-1, 1)]; solid(-.42, 0, .42, .44, .9)
    else: prop('lavabo', 0, .30, 0, 0, .82); solid(-w / 2, 0, w / 2, .56, .9)
def towel(x, z, m='p_white'):
    if m == 'p_blue': prop('asciugamano_blu', x, .045, z - .46, 0, .62)
    else: ball('chrome', x, .03, z + .01, .014, 8, 6); tube('chrome', [(x, 0, z + .01), (x, .05, z + .01)], .006, 6); prop('asciugamano', x, .075, z - .60, 0, 1)
def pots(n=4, w=1.4):
    for k in range(n): x = -w / 2 + w * (k + .5) / n; R.random() < .55 and prop('pianta_media', x, .20, 0, k * 97, R.uniform(.42, .52)) or prop('pianta_piccola', x, .17, 0, k * 71, R.uniform(1.1, 1.35))
def picture(n, w=.95, rz=0):
    """a painting in its frame, hung with its lower edge at z = 0; its light over it"""
    a = {'quadro_guardi': .77, 'quadro_marieschi': .77, 'quadro_monet': .77}[n]; prop(n, 0, .045, 0, 180, w / .60)
    tube('brass', [(0, 0, w * a + .04), (0, .20, w * a + .13)], .006, 7); tube('brass', [(-w * .24, .20, w * a + .13), (w * .24, .20, w * a + .13)], .013, 9); light('AREA', (0, .62, w * a + .30), 17, (w * .6, .08), (1, .90, .74), (0, .04, w * a * .45), spread=95)
def cat(): pass     # Mosè is alive now (render/Cat.kt); his place is the spot 'cat'
def goods(where):
    """what was seized: each by itself, there only while the police hold it (item_NAME). None of it stands in the bake: no shadow of a thing that isn't there"""
    F = dict(motore=lambda: prop('motore', 0, 0, 0, 200, 1.05), cassa=lambda: prop('cassetta', 0, 0, 0, 180, 1.25), reti=lambda: prop('reti', 0, 0, 0, 0, .78), chiavi=lambda: (prop('chiavi', 0, .02, 0, 60, 1.3), prop('taccuino', -.16, 0, 0, 100, .8)),
             stereo=lambda: prop('radio_vecchia', 0, 0, 0, 180, .74), bottiglie=lambda: prop('bottiglie', 0, 0, 0, 176, .82), pistola=lambda: prop('pistola', 0, 0, .004, 78, 1.0), documenti=lambda: (prop('cartellina', 0, 0, 0, 172, .85), prop('taccuino', .22, .02, 0, 80, .85)))
    for n, x, y, z, rz in where:
        with at(x, y, rz, z):
            with own('item_' + n): F[n]()
            spot('item_' + n, 0, 0, z=.12)
def seized(z, w):
    """what is always on the shelves of what was found and never asked for"""
    pass
def tree_pot(h=2.6):
    lathe('p_dark', 0, 0, [(.24, 0), (.31, .50), (.33, .52), (.33, .56), (.295, .56), (.28, .50)], 28); disc('soil', 0, 0, .51, .29, 20); prop('albero', 0, 0, .50, h * 211 % 360, (h - .5) / 1.9); prop('felce', .10, .06, .50, 40, .62); prop('felce', -.11, -.05, .50, 200, .55); solid(-.33, -.33, .33, .33, 1.4)
def green_wall(w, h, z=.4):
    """plants in rows out of a wall"""
    box('p_dark', -w / 2 - .04, 0, z - .04, w / 2 + .04, .07, z + h + .04, .006); quad('soil', (w / 2, .072, z), (-w / 2, .072, z), (-w / 2, .072, z + h), (w / 2, .072, z + h)); light('AREA', (0, .75, z + h + .35), 60, (w * .8, .1), (1, .96, .90), (0, .1, z + h * .45), spread=120); tube('p_dark', [(-w * .4, .70, z + h + .36), (w * .4, .70, z + h + .36)], .02, 10); [tube('p_dark', [(s_ * w * .3, 0, z + h + .2), (s_ * w * .3, .70, z + h + .36)], .008, 6) for s_ in (-1, 1)]; q = random.Random(9); ny = max(2, round(h / .42)); nx = max(3, round(w / .46))
    for j in range(ny):
        for i in range(nx): prop(('felce', 'calatea', 'anturio')[q.choice((0, 0, 1, 1, 2))], -w / 2 + (i + .5 + .5 * (j % 2) * .6) * w / (nx + .3), .07, z + (j + .35) * h / ny, q.uniform(-25, 25), q.uniform(.85, 1.15), rx=-58)
def mirror(w, h, z):
    """what it shows is the room itself, drawn again from behind it by the game: only its frame and where it is"""
    box('chrome', -w / 2 - .015, 0, z - .015, w / 2 + .015, .010, z + h + .015, .003); spot('mirror', 0, .0125, z=z, w=w, h=h, dark=0)
def jacket(x, y, z, m='p_blue', w=.40, h=.72): prop('giacca' if m == 'p_blue' else 'giacca_scura', x, y, z - .66, 180, .62)
def typewriter(x, y, z, rz=0): prop('macchina_scrivere', x, y, z, rz + 180, 1)
def boots(x, y, z=0, rz=0): prop('stivali', x, y, z, rz, .92)
import things2, things3
things2.jacket = things3.jacket = jacket
