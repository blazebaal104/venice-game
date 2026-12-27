#!/usr/bin/env python3
"""The game's shaders as files, as the phone's driver gets them: reads the Kotlin sources, puts the shared parts in, and
writes name.vert / name.frag for every program made with Program(vs, fs, "name"). usage: extract.py repo-root out-dir"""
import glob, os, re, sys
root, out = sys.argv[1], sys.argv[2]; os.makedirs(out, exist_ok=True)
R = root + '/app/src/main/java/com/blazebaal/venice/render/'
consts = {}
for f in glob.glob(R + '*.kt'):
    s = open(f).read(); obj = os.path.basename(f)[:-3]
    for m in re.finditer(r'val (\w+)(?:\s*:\s*String)?\s*=\s*"""(.*?)"""(\.trimIndent\(\))?', s, re.S):
        consts.setdefault(m.group(1), m.group(2)); consts[obj + '.' + m.group(1)] = m.group(2)
    for m in re.finditer(r'const val (\w+)\s*=\s*(-?[\d.]+)f?\b', s): consts.setdefault(m.group(1), m.group(2))
def waves():          # core/Waves.glsl(), from the same table
    import math
    w = [[float(x.strip().rstrip('f')) for x in m.split(',')] for m in re.findall(r'floatArrayOf\((.*?)\)', re.search(r'val W = arrayOf\((.*?)\n    \)', open(R + '../core/Waves.kt').read(), re.S).group(1))]
    h = 'float waveH(vec2 p, float t, float a) { float h = 0.0;\n'; g = 'vec2 waveG(vec2 p, float t, float a) { vec2 g = vec2(0.0);\n'
    for x, y, l, a in w:
        k = 2 * math.pi / l; s = f'(dot(p, vec2({x:.5f}, {y:.5f})) * {k:.5f} - {math.sqrt(9.81 * k):.5f} * t)'
        h += f'  h += a * {a:.5f} * sin{s};\n'; g += f'  g += a * {a:.5f} * {k:.5f} * cos{s} * vec2({x:.5f}, {y:.5f});\n'
    return h + '  return h; }\n' + g + '  return g; }\n'
def fill(t):
    t = t.replace('${Waves.glsl()}', waves())
    for _ in range(5): t = re.sub(r'\$\{([\w.]+)\}|\$(\w+)', lambda m: consts.get(m.group(1) or m.group(2), m.group(0)), t)
    return t
def src(e, f):
    e = e.strip(); m = re.match(r'Shaders\.opaque\((.*)\)$', e)
    if m: a = src(m.group(1), f); return a and a.replace('#version 300 es\n', '#version 300 es\n#define OPAQUE\n', 1)
    n = e.split('.')[-1]; t = consts.get(f + '.' + n) or consts.get('Shaders.' + n) if '.' not in e or e.startswith('Shaders.') else consts.get(e) or consts.get(n)
    return fill(t) if t else None
done = 0
for f in sorted(glob.glob(R + '*.kt')):
    s = open(f).read(); b = os.path.basename(f)[:-3]
    for m in re.finditer(r'Program\(([\w.]+), ((?:Shaders\.opaque\()?[\w.]+\)?), "([^"]+)"\)', s):
        v, g = src(m.group(1), b), src(m.group(2), b); n = re.sub(r'\W+', '-', m.group(3))
        if not v or not g or '$' in v + g: print('left out', b, m.group(3)); continue
        open(f'{out}/{n}.vert', 'w').write(v); open(f'{out}/{n}.frag', 'w').write(g); done += 1
for d in ('', 'NIGHT', 'FAR', 'FAR NIGHT', 'MIRROR'):          # the fast walls, made with Shaders.with
    if 'WALL_VS' not in consts: break
    h = '#version 300 es\n' + ''.join(f'#define {q}\n' for q in d.split()); n = 'walls' + ''.join('-' + q.lower() for q in d.split())
    for e, k in (('vert', 'WALL_VS'), ('frag', 'WALL_FS')): open(f'{out}/{n}.{e}', 'w').write(fill(consts[k]).replace('#version 300 es\n', h, 1))
def made(n, v, f, *d):
    if v not in consts or f not in consts: return
    h = '#version 300 es\n' + ''.join(f'#define {q}\n' for q in d)
    for e, k in (('vert', v), ('frag', f)): open(f'{out}/{n}.{e}', 'w').write(fill(consts[k]).replace('#version 300 es\n', h, 1))
made('sky-fast', 'SKY_FAST_VS', 'SKY_FAST_FS'); made('water-fast', 'WATER_FLAT_VS', 'WATER_FAST_FS'); made('mobile-ldr', 'POST_VS', 'MOBILE_LDR_FS')
made('generic-low-whole-day', 'STD_VS', 'GENERIC_LOW_FS', 'DAY', 'OPAQUE'); made('generic-low-day', 'STD_VS', 'GENERIC_LOW_FS', 'DAY'); made('ground-low-day', 'GROUND_VS', 'GROUND_LOW_FS', 'DAY')
made('facade-east', 'FACADE_VS', 'FACADE_FS', 'OPAQUE', 'EAST'); made('facade-low-whole-day', 'FACADE_VS', 'FACADE_LOW_FS', 'DAY', 'OPAQUE')
print(done, 'programs')
