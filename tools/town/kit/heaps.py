"""The goods of the market as they lie in a crate, seen from straight above: real fruit and fish modelled and heaped here (some of the fruit: Poly Haven, CC0), a picture and how high it lies at every point. Usage: heaps.py MODELS OUT"""
import bpy, sys, math, numpy as np, os
from mathutils import Vector, Matrix, noise
MOD, OUT = sys.argv[-2:]; W, D = .56, .38; os.makedirs(OUT, exist_ok=True)
def start():
    bpy.ops.wm.read_factory_settings(use_empty=True); s = bpy.context.scene; s.render.engine = 'CYCLES'; s.cycles.samples = 48; s.cycles.use_denoising = False; s.render.resolution_x = s.render.resolution_y = 256; s.view_settings.view_transform = 'Standard'; w = bpy.data.worlds.new('w'); s.world = w; w.use_nodes = True; w.node_tree.nodes['Background'].inputs[0].default_value = (1, 1, 1, 1); w.node_tree.nodes['Background'].inputs[1].default_value = 1.05
    c = bpy.data.objects.new('c', bpy.data.cameras.new('c')); s.collection.objects.link(c); s.camera = c; c.data.type = 'ORTHO'; c.data.ortho_scale = W; c.location = (0, 0, 2); s.render.pixel_aspect_x = 1; s.render.pixel_aspect_y = 1; l = bpy.data.objects.new('l', bpy.data.lights.new('l', 'SUN')); l.data.energy = 1.1; l.data.angle = .6; l.rotation_euler = (.6, .3, 0); s.collection.objects.link(l); return s
def mat(c1, c2, scale=8, rough=.45, spots=None, coat=0., wave=None, bump=0.):
    m = bpy.data.materials.new('m'); m.use_nodes = True; t = m.node_tree; b = t.nodes['Principled BSDF']; b.inputs['Roughness'].default_value = rough; b.inputs['Coat Weight'].default_value = coat; co = t.nodes.new('ShaderNodeTexCoord'); n = t.nodes.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value = scale; n.inputs['Detail'].default_value = 5; r = t.nodes.new('ShaderNodeValToRGB'); r.color_ramp.elements[0].position = .35; r.color_ramp.elements[1].position = .65; r.color_ramp.elements[0].color = (*c1, 1); r.color_ramp.elements[1].color = (*c2, 1); t.links.new(co.outputs['Object'], n.inputs['Vector'])
    if wave: v = t.nodes.new('ShaderNodeTexWave'); v.inputs['Scale'].default_value = wave; v.inputs['Distortion'].default_value = 3; v.bands_direction = 'Z'; t.links.new(co.outputs['Object'], v.inputs['Vector']); t.links.new(v.outputs['Fac'], r.inputs['Fac'])
    else: t.links.new(n.outputs['Fac'], r.inputs['Fac'])
    t.links.new(r.outputs[0], b.inputs['Base Color'])
    if bump: q = t.nodes.new('ShaderNodeBump'); q.inputs['Strength'].default_value = bump; q.inputs['Distance'].default_value = .002; k = t.nodes.new('ShaderNodeTexNoise'); k.inputs['Scale'].default_value = scale * 14; t.links.new(co.outputs['Object'], k.inputs['Vector']); t.links.new(k.outputs['Fac'], q.inputs['Height']); t.links.new(q.outputs[0], b.inputs['Normal'])
    return m
def mesh(V, F, m): me = bpy.data.meshes.new('q'); me.from_pydata(V, [], F); me.polygons.foreach_set('use_smooth', [True] * len(me.polygons)); me.materials.append(m); return me
def ball(r, sq, m, f=None, n=20):
    V = [(0, 0, -r * sq)]; 
    for i in range(1, n // 2): a = -math.pi / 2 + math.pi * i / (n // 2); V += [(r * math.cos(a) * math.cos(2 * math.pi * j / n), r * math.cos(a) * math.sin(2 * math.pi * j / n), r * sq * math.sin(a)) for j in range(n)]
    V.append((0, 0, r * sq)); k = n // 2 - 1; F = [(0, 1 + (j + 1) % n, 1 + j) for j in range(n)] + [(1 + i * n + j, 1 + i * n + (j + 1) % n, 1 + (i + 1) * n + (j + 1) % n, 1 + (i + 1) * n + j) for i in range(k - 1) for j in range(n)] + [(1 + (k - 1) * n + j, 1 + (k - 1) * n + (j + 1) % n, len(V) - 1) for j in range(n)]
    return mesh([f(*v) for v in V] if f else V, F, m)
def leafy(r, m, n=26, curl=.5, seed=0, wide=.8, up=1.):        # a head of leaves, opening outwards
    R = np.random.default_rng(seed); V = []; F = []
    for k in range(n):
        u = k / n; a = k * 2.39996; tilt = .15 + 1.25 * u; L = r * (.55 + .6 * u); b = len(V)
        for i in range(6):
            for j in range(5): s = i / 5; w = (j - 2) / 2 * L * wide * math.sin(math.pi * min(1, .18 + s * .75)) ** .7 * .55; th = tilt * (.4 + .9 * s); x = L * s * math.sin(th); z = L * s * math.cos(th) * up; rf = .10 * L * curl * math.sin(6 * j + 9 * s + k) * s; p = Vector((x + rf * .6, w, z + rf - abs(j - 2) * .03 * L * s)); p.rotate(Matrix.Rotation(a, 3, 'Z')); V.append(tuple(p))
        F += [(b + i * 5 + j, b + i * 5 + j + 1, b + i * 5 + j + 6, b + i * 5 + j + 5) for i in range(5) for j in range(4)]
    return mesh(V, F, m)
def fish(L, h, w, m, tail=1., belly=None):
    n = 14; V = []; F = []; rows = 15
    for i in range(rows): s = i / (rows - 1); t = math.sin(math.pi * min(1, s ** .72 * .94 + .03)) ** .75; V += [(L * (s - .5), w * t * math.cos(2 * math.pi * j / n), h * t * math.sin(2 * math.pi * j / n)) for j in range(n)]
    F = [(i * n + j, i * n + (j + 1) % n, (i + 1) * n + (j + 1) % n, (i + 1) * n + j) for i in range(rows - 1) for j in range(n)] + [tuple(range(n))[::-1]]; b = len(V); x = L * .47
    V += [(x, 0, 0), (x + L * .17 * tail, .001, h * .95), (x + L * .10 * tail, .001, 0), (x + L * .17 * tail, .001, -h * .95), (-L * .05, 0, h * .9), (L * .12, 0, h * 1.35), (L * .22, 0, h * .62), (L * .08, 0, -h * .9), (L * .18, 0, -h * 1.2), (L * .24, 0, -h * .55), (-L * .22, w * 1.03, -h * .1), (-L * .08, w * 1.5, -h * .35), (-L * .10, w * 1.0, h * .05)]; F += [(b, b + 1, b + 2), (b, b + 2, b + 3), (b + 4, b + 5, b + 6), (b + 7, b + 9, b + 8), (b + 10, b + 11, b + 12)]
    me = mesh(V, F, m); return me
def fishmat(back, side, sp=None):
    m = bpy.data.materials.new('f'); m.use_nodes = True; t = m.node_tree; b = t.nodes['Principled BSDF']; b.inputs['Roughness'].default_value = .22; b.inputs['Metallic'].default_value = .35; b.inputs['Coat Weight'].default_value = .8; co = t.nodes.new('ShaderNodeTexCoord'); x = t.nodes.new('ShaderNodeSeparateXYZ'); t.links.new(co.outputs['Generated'], x.inputs[0]); r = t.nodes.new('ShaderNodeValToRGB'); e = r.color_ramp.elements; e[0].position = .30; e[0].color = (.75, .75, .72, 1); e[1].position = .78; e[1].color = (*back, 1); k = e.new(.52); k.color = (*side, 1); n = t.nodes.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value = 60; ad = t.nodes.new('ShaderNodeMath'); ad.operation = 'ADD'; mu = t.nodes.new('ShaderNodeMath'); mu.operation = 'MULTIPLY'; mu.inputs[1].default_value = .16; t.links.new(co.outputs['Object'], n.inputs['Vector']); t.links.new(n.outputs['Fac'], mu.inputs[0]); t.links.new(x.outputs[2], ad.inputs[0]); t.links.new(mu.outputs[0], ad.inputs[1]); t.links.new(ad.outputs[0], r.inputs['Fac']); t.links.new(r.outputs[0], b.inputs['Base Color']); return m
def ph(n, part=None):
    before = set(bpy.data.objects); bpy.ops.import_scene.gltf(filepath=f'{MOD}/{n}.glb'); o = [q for q in bpy.data.objects if q not in before and q.type == 'MESH']; o = o[part or 0]; me = o.data.copy(); me.transform(o.matrix_world); v = np.array([q.co for q in me.vertices]); c = (v.min(0) + v.max(0)) / 2; me.transform(Matrix.Translation(-Vector(c))); [bpy.data.objects.remove(q) for q in list(bpy.data.objects) if q not in before]; return me
def heap(meshes, step, top=.10, turn='any', jitter=.18, layers=2, scale=(.9, 1.1), seed=1, ice=False, rows=None):
    R = np.random.default_rng(seed); sc = bpy.context.scene.collection
    for l in range(layers):
        dx, dy = step if np.ndim(step) else (step, step); ny = int(D * W / D / dy) + 2; nx = int(W / dx) + 2
        for j in range(-1, ny + 1):
            for i in range(-1, nx + 1):
                x = -W / 2 + dx * (i + .5 * ((j + l) % 2)) + R.normal(0, jitter * dx * .5); y = -W / 2 + dy * (j + .5 * l) + R.normal(0, jitter * dy * .5); o = bpy.data.objects.new('g', meshes[R.integers(len(meshes))]); dome = 1 - .35 * ((x / W * 2) ** 2 + (y / W * 2) ** 2); o.location = (x, y, top * dome - (layers - 1 - l) * min(dx, dy) * .62 + R.normal(0, .004)); o.scale = [R.uniform(*scale)] * 3
                o.rotation_euler = (R.uniform(0, 6.28), R.uniform(0, 6.28), R.uniform(0, 6.28)) if turn == 'any' else (R.normal(0, .25), R.normal(0, .25), R.uniform(0, 6.28)) if turn == 'up' else (math.pi / 2 + R.normal(0, .12), R.normal(0, .06), turn + R.normal(0, .07)); sc.objects.link(o)
    bpy.ops.mesh.primitive_plane_add(size=2, location=(0, 0, top - .10)); bpy.context.object.data.materials.append(mat((.10, .07, .04), (.16, .11, .07)) if not ice else ICE())
def ICE():
    m = mat((.62, .72, .80), (.92, .95, .97), 60, .15, bump=1.); return m
def shoot(n):
    s = bpy.context.scene; s.render.filepath = f'{OUT}/{n}.png'; s.render.image_settings.file_format = 'PNG'; bpy.ops.render.render(write_still=True); dg = bpy.context.evaluated_depsgraph_get(); h = np.zeros((33, 33), np.float32)
    for j in range(33):
        for i in range(33):
            ok, p, *_ = s.ray_cast(dg, Vector((-W / 2 + W * i / 32 * .998 + .0003, -W / 2 + W * j / 32 * .998 + .0003, 1.9)), Vector((0, 0, -1))); h[j, i] = p.z if ok else 0
    np.save(f'{OUT}/{n}.npy', h - np.percentile(h, 3)); print('##', n, h.min().round(3), h.max().round(3), flush=True)
def rough(a, sc, sd=0): return lambda x, y, z: tuple(Vector((x, y, z)) * (1 + a * noise.noise(Vector((x, y, z)) * sc + Vector((sd, 0, 0)))))
def ribs(k, d, dip=.3): return lambda x, y, z: (lambda a, r: (math.cos(a) * r * (1 + d * abs(math.sin(k * a / 2)) - d), math.sin(a) * r * (1 + d * abs(math.sin(k * a / 2)) - d), z - (dip * abs(z) * max(0, 1 - r / (abs(z) + 1e-6))) * (1 if z > 0 else -1)))(math.atan2(y, x), math.hypot(x, y))
ALL = {}
def goods(f): ALL[f.__name__] = f; return f
@goods
def arance(): m = mat((.86, .22, .01), (.95, .33, .02), 20, .42, bump=.6); heap([ball(.040, .96, m)], .077, .12)
@goods
def mandarini():
    m = mat((.90, .20, .005), (.95, .30, .01), 20, .38, bump=.5); g = mat((.03, .14, .02), (.08, .25, .04), 14, .4); heap([ball(.030, .78, m)] * 6 + [leafy(.045, g, 4, .3)], .057, .11)
@goods
def mele(): heap([ph('food_apple_01')], .078, .12)
@goods
def limoni(): heap([ph('lemon')], .068, .11)
@goods
def pere(): m = mat((.42, .45, .06), (.62, .55, .12), 9, .45); heap([ball(.036, 1.15, m, lambda x, y, z: (x * (1 - .45 * max(0, z) / .041), y * (1 - .45 * max(0, z) / .041), z * (1.35 if z > 0 else 1)))], .073, .12)
@goods
def melograni(): heap([ph('food_pomegranate_01')], .092, .13)
@goods
def kiwi(): heap([ph('food_kiwi_01')], .062, .10)
@goods
def cipolle(): heap([ph('yellow_onion')], .068, .11)
@goods
def patate(): m = mat((.42, .28, .13), (.62, .45, .25), 14, .7, bump=.4); heap([ball(.034, 1.4, m, rough(.35, 22, k)) for k in range(4)], .066, .11)
@goods
def pomodori(): m = mat((.70, .015, .008), (.85, .05, .015), 7, .18, coat=.6); g = mat((.05, .16, .02), (.09, .24, .04)); heap([ball(.032, .82, m, ribs(5, .10))] * 7 + [leafy(.028, g, 6, .1, wide=.3)], .062, .11)
@goods
def radicchio():
    m = bpy.data.materials.new('r'); m.use_nodes = True; t = m.node_tree; b = t.nodes['Principled BSDF']; b.inputs['Roughness'].default_value = .35; co = t.nodes.new('ShaderNodeTexCoord'); n = t.nodes.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value = 45; n.inputs['Distortion'].default_value = 2.2; r = t.nodes.new('ShaderNodeValToRGB'); r.color_ramp.elements[0].position = .48; r.color_ramp.elements[0].color = (.16, .008, .035, 1); r.color_ramp.elements[1].position = .66; r.color_ramp.elements[1].color = (.80, .62, .62, 1); t.links.new(co.outputs['Object'], n.inputs[0]); t.links.new(n.outputs[0], r.inputs[0]); t.links.new(r.outputs[0], b.inputs['Base Color']); heap([leafy(.075, m, 30, .35, k, .95) for k in range(3)], .115, .08, 'up', .12, 1)
@goods
def tardivo():
    m = mat((.18, .008, .04), (.85, .78, .76), 9, .3, wave=5); heap([leafy(.12, m, 16, .5, k, .26, 1.1) for k in range(3)], (.075, .15), .07, math.pi / 2 * 0 + 1.3, .2, 2)
@goods
def insalata(): m = mat((.10, .24, .02), (.42, .55, .10), 16, .4); heap([leafy(.10, m, 34, 1.1, k, 1.0) for k in range(3)], .135, .08, 'up', .12, 1)
@goods
def carciofi():
    m = mat((.12, .16, .07), (.24, .16, .16), 12, .5); heap([leafy(.052, m, 34, .1, k, .75, 1.25) for k in range(3)], .080, .10, 'up', .16, 2)
@goods
def zucche(): m = mat((.60, .20, .03), (.70, .30, .06), 8, .5, bump=.5); g = mat((.08, .13, .06), (.16, .22, .11), 10, .6); heap([ball(.10, .55, m, ribs(10, .09, .3)), ball(.095, .55, g, ribs(10, .09, .3))], .19, .09, 'up', .1, 1)
@goods
def melanzane(): m = mat((.018, .004, .022), (.04, .008, .045), 5, .12, coat=1.); heap([ball(.036, 1.9, m, lambda x, y, z: (x * (1 + .3 * z / .07), y * (1 + .3 * z / .07), z))], (.066, .135), .11, .2)
@goods
def zucchine(): m = mat((.03, .11, .015), (.12, .26, .05), 26, .3); heap([ball(.019, 4.4, m)], (.036, .16), .10, .1, .15, 3)
@goods
def carote(): m = mat((.80, .20, .015), (.90, .30, .03), 12, .5); g = mat((.06, .22, .02), (.12, .32, .04)); heap([ball(.014, 5.5, m, lambda x, y, z: (x * (1 - .5 * z / .08), y * (1 - .5 * z / .08), z))], (.027, .15), .09, .05, .2, 3)
@goods
def finocchi(): m = mat((.62, .72, .48), (.90, .92, .82), 7, .35, wave=3); heap([ball(.042, 1.0, m, ribs(6, .18, 0)), leafy(.06, m, 9, .2, 2, .4)], .085, .10, 'any', .15, 2)
@goods
def banane(): heap([ph('bananas', 0), ph('bananas', 1)], (.15, .10), .09, .3, .15, 2)
@goods
def branzini(): heap([fish(.30, .038, .020, fishmat((.10, .13, .15), (.45, .50, .53)))], (.30, .052), .06, .15, .10, 1, ice=True)
@goods
def orate(): heap([fish(.24, .055, .018, fishmat((.14, .16, .15), (.55, .56, .52)))], (.235, .078), .06, .2, .10, 1, ice=True)
@goods
def triglie(): heap([fish(.16, .024, .014, fishmat((.45, .08, .05), (.72, .30, .22)))], (.155, .034), .06, .1, .16, 2, ice=True)
@goods
def sarde(): heap([fish(.15, .017, .009, fishmat((.03, .07, .13), (.50, .56, .62)))], (.13, .024), .06, .1, .2, 2, ice=True)
@goods
def gamberi():
    m = mat((.55, .24, .18), (.75, .45, .38), 40, .25, coat=.7); heap([ball(.011, 4.2, m, lambda x, y, z: (x + 9 * z * z, y, z * .95))], (.032, .055), .06, 'any', .4, 3, ice=True)
@goods
def vongole(): m = mat((.30, .27, .22), (.68, .62, .50), 55, .35, wave=30); heap([ball(.018, .55, m, lambda x, y, z: (x * 1.2, y, z))], .029, .08, 'any', .3, 3)
@goods
def seppie(): m = mat((.32, .24, .20), (.80, .76, .72), 18, .2, coat=.8); k = mat((.75, .72, .70), (.88, .86, .84), 14, .2, coat=.8); heap([ball(.040, 1.7, m, lambda x, y, z: (x, y * .45, z)), ball(.026, 1.2, k, rough(.7, 55))], (.085, .12), .06, 'any', .3, 2, ice=True)
@goods
def salmone(): m = mat((.85, .22, .08), (.95, .45, .28), 9, .25, wave=14, coat=.5); heap([ball(.06, .32, m, lambda x, y, z: (x * 1.0, y * .72, z))], (.10, .085), .06, 'up', .1, 1, ice=True)
@goods
def ghiaccio(): heap([ball(.012, .8, ICE(), rough(.6, 90, k)) for k in range(4)], .021, .05, 'any', .5, 2, ice=True)
@goods
def fiori(): 
    g = mat((.03, .13, .02), (.10, .28, .06), 14, .5); a = mat((.75, .04, .14), (.90, .25, .40), 16, .5); b = mat((.85, .78, .80), (.95, .92, .92), 16, .5); heap([leafy(.05, g, 12, .5, 3, .9), leafy(.035, a, 9, .6, 4, 1.1), leafy(.035, b, 9, .6, 5, 1.1), leafy(.05, g, 12, .5, 6, .9)], .055, .10, 'up', .3, 2)
@goods
def pane(): m = mat((.42, .20, .06), (.75, .48, .20), 12, .6, bump=.8); heap([ball(.05, .6, m, rough(.2, 18, k)) for k in range(3)], .098, .10, 'up', .15, 2)
if __name__ == '__main__':
    ONLY = os.environ.get('ONLY', '').split()
    for n, f in ALL.items():
        if not ONLY or n in ONLY: start(); f(); shoot(n)
    from PIL import Image, ImageDraw
    o = Image.new('RGB', (8 * 200, -(-len(ALL) // 8) * 200))
    for i, n in enumerate(ALL): im = Image.open(f'{OUT}/{n}.png').convert('RGB').resize((198, 198)); ImageDraw.Draw(im).text((4, 4), n, fill=(255, 255, 255)); o.paste(im, (i % 8 * 200, i // 8 * 200))
    o.save(OUT + '/all.jpg')
