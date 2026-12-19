# Compile every GLSL ES shader the game holds as a Kotlin string with glslangValidator (GLES 3.0 rules).
#
# usage: python3 tools/audit/glsl_check.py      (from the repo root; needs glslangValidator: apt install glslang-tools)
# Finds `val NAME = <triple-quote>#version ...` strings in render/*.kt, expands $CONST / ${CONST} references to other strings in
# the same file (and Shaders.kt), and to Kotlin `const val` numbers; a ${...} it can't expand (a function call, such as
# Waves.glsl()) is expanded by calling the Kotlin source's string if it's a plain `fun x() = <triple-quoted string>`, else the shader
# is reported as SKIPPED (not failed). Exits non-zero if any shader fails to compile.
import re, sys, glob, os, subprocess, tempfile

ROOT = os.path.join(os.path.dirname(__file__), '..', '..')
RENDER = os.path.join(ROOT, 'app/src/main/java/com/blazebaal/venice/render')
CORE = os.path.join(ROOT, 'app/src/main/java/com/blazebaal/venice/core')

strings, consts, funs = {}, {}, {}
# built in Kotlin at run time: a stand-in with the same signatures (core/Waves.kt glsl())
funs['Waves.glsl()'] = 'float waveH(vec2 p, float t, float a) { return a * sin(p.x * 0.3 - t); }\nvec2 waveG(vec2 p, float t, float a) { return vec2(a * cos(p.x * 0.3 - t), 0.0); }\n'
for f in glob.glob(RENDER + '/*.kt') + glob.glob(CORE + '/*.kt'):
    t = open(f).read()
    for m in re.finditer(r'(?:private\s+)?(?:const\s+)?val\s+(\w+)\s*=\s*"""(.*?)"""', t, re.S):
        strings.setdefault(m.group(1), m.group(2))
    for m in re.finditer(r'const\s+val\s+(\w+)\s*=\s*(-?[0-9.]+)f?\b', t):
        consts.setdefault(m.group(1), m.group(2))
    obj = re.search(r'object\s+(\w+)', t)
    for m in re.finditer(r'fun\s+(\w+)\(\)\s*(?::\s*String)?\s*=\s*"""(.*?)"""', t, re.S):
        if obj: funs[obj.group(1) + '.' + m.group(1) + '()'] = m.group(2)
        funs[m.group(1) + '()'] = m.group(2)

def expand(s, depth=0):
    if depth > 6: return s, False
    ok = True
    def rep(m):
        nonlocal ok
        k = m.group(1) or m.group(2)
        k2 = k.split('.')[-1]
        if k in funs: return funs[k]
        if k.startswith('Waves.') and 'Waves.glsl()' in funs: return funs['Waves.glsl()']
        if k2 in strings: return strings[k2]
        if k2 in consts: return consts[k2]
        ok = False
        return m.group(0)
    out = re.sub(r'\$\{([^}]+)\}|\$([A-Za-z_]\w*)', rep, s)
    if out != s and '$' in out:
        out, ok2 = expand(out, depth + 1); ok = ok and ok2
    return out, ok

fails = skipped = checked = 0
for name, src in sorted(strings.items()):
    if not src.startswith('#version'): continue
    code, ok = expand(src)
    if not ok: skipped += 1; print('SKIPPED', name); continue
    stage = 'vert' if (name.endswith('VS') or 'gl_Position' in code) else 'frag'
    with tempfile.NamedTemporaryFile('w', suffix='.' + stage, delete=False) as fh:
        fh.write(code); path = fh.name
    r = subprocess.run(['glslangValidator', path], capture_output=True, text=True)
    os.unlink(path)
    checked += 1
    if r.returncode != 0:
        fails += 1
        print('FAIL', name); print('\n'.join('   ' + l for l in r.stdout.splitlines() if 'ERROR' in l)[:2000])
print('checked %d failed %d skipped %d' % (checked, fails, skipped))
sys.exit(1 if fails else 0)
