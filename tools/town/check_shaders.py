"""Do the town's shaders compile and link (Mesa, as GLSL ES 3.00)? Both the full ones and Semplice's."""
import re, moderngl
K = 'app/src/main/java/com/blazebaal/venice/render/'; src = open(K + 'Shaders.kt').read(); tw = open(K + 'TownShaders.kt').read()
raw = lambda s, n: re.search(n + r'[^"]*"""(.*?)"""', s, re.S).group(1); fill = lambda t: re.sub(r'\$\{[^}]*\}|\$\w+', '1.0', t)
C = {False: fill(raw(src, r'val COMMON = ')), True: fill(raw(src, r'val COMMON_LOW = '))}; c = moderngl.create_standalone_context(backend='egl', require=430)
lit = re.findall(r'"(o = vec4\(.*?\);)"', tw)
VS = raw(tw, 'const val VS = '); FS = raw(tw, 'private const val FS = '); TV = raw(tw, 'const val THING_VS = '); TF = raw(tw, 'const val THING_FS = '); BV = raw(tw, 'const val BIRD_VS = '); BF = raw(tw, 'const val BIRD_FS = ')
for low in (False, True):
    pr = 'mediump' if low else 'highp'; h = f'#version 300 es\nprecision {pr} float;\n'; L = lit[0:2] if low else lit
    a, b = [l for l in lit if 'uShop' in l], [l for l in lit if 'own' in l]; d = [l for l in lit if 'uShop' not in l and 'own' not in l]; i = 0 if low else 1
    for n, v, f in (('people', VS, FS.replace('LIT', a[i])), ('far', VS.replace('#version 300 es\n', '#version 300 es\n#define FAR\n'), FS.replace('LIT', a[i])), ('things carried', VS.replace('#version 300 es\n', '#version 300 es\n#define PROP\n'), FS.replace('LIT', a[i])), ('shops', TV, TF.replace('LAMPK', 'uEmisK' if low else '1.0').replace('LIT', b[i])), ('pigeons', BV, BF.replace('LIT', d[i]))):
        hh = h + ('precision mediump sampler2DArray;\n' if n == 'shops' else ''); p = c.program(vertex_shader=v.strip(), fragment_shader=hh + C[low] + f); print('ok', 'low ' if low else 'full', n)
