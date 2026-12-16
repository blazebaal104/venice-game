"""Shader link audit: uniforms shared by a vertex/fragment pair must agree on
precision, and no stage may redeclare a uniform (both are link errors on some
drivers, silent black on others).

usage: cd app/src/main/java/com/blazebaal/venice && python3 ../../../../../tools/audit/shader_link_check.py
Covers Shaders.kt programs plus the character/studio shaders that live as
consts in render/Characters.kt (and MenuScene/Rain), which the old version
never checked — the character program is exactly the one the creator uses.
Exits non-zero when it finds a problem, so CI/a hook can gate on it.
"""
import re, sys, glob

src = open('render/Shaders.kt').read()
common = re.search(r'val COMMON = """(.*?)"""', src, re.S).group(1)
shaders = {}
for m in re.finditer(r'val (\w+) = """(.*?)"""', src, re.S):
    shaders[m.group(1)] = m.group(2).replace('$COMMON', common)


def uniforms(code):
    out = {}
    for m in re.finditer(r'uniform\s+((?:lowp|mediump|highp)\s+)?(\w+)\s+([^;]+);', code):
        for name in m.group(3).split(','):
            name = name.strip().split('[')[0].strip()
            if name:
                out[name] = ((m.group(1) or '').strip(), m.group(2))
    return out


def defprec(code, stage):
    m = re.search(r'precision\s+(lowp|mediump|highp)\s+float', code)
    return m.group(1) if m else ('highp' if stage == 'v' else None)


# (label, vertex source, fragment source)
programs = []
for f in glob.glob('render/*.kt'):
    t = open(f).read()
    for m in re.finditer(r'Program\(Shaders\.(\w+),\s*Shaders\.(\w+)', t):
        programs.append((f + ':' + m.group(1) + '/' + m.group(2),
                         shaders.get(m.group(1)), shaders.get(m.group(2))))
    # shaders declared as consts in the same file: Program(VS, FS), Program(Shaders.POST_VS, BACK_FS)
    local = {m.group(1): m.group(2) for m in
             re.finditer(r'(?:const\s+)?val (\w+) = """(.*?)"""', t, re.S)}
    for m in re.finditer(r'Program\((?:Shaders\.)?(\w+),\s*(?:Shaders\.)?(\w+)', t):
        vs = shaders.get(m.group(1)) or local.get(m.group(1))
        fs = shaders.get(m.group(2)) or local.get(m.group(2))
        if m.group(1) in local or m.group(2) in local:
            programs.append((f + ':' + m.group(1) + '/' + m.group(2), vs, fs))
    # Driver reuses the studio program: Program(CharacterStudio.VS, CharacterStudio.FS)
    if 'CharacterStudio.VS' in t:
        chars = open('render/Characters.kt').read()
        local = {m.group(1): m.group(2) for m in
                 re.finditer(r'(?:const\s+)?val (\w+) = """(.*?)"""', chars, re.S)}
        programs.append((f + ':CharacterStudio.VS/FS', local.get('VS'), local.get('FS')))

bad = 0
seen = set()
for label, v, fr in sorted(programs):
    if (v, fr) in seen:
        continue
    seen.add((v, fr))
    if v is None or fr is None:
        print('missing', label)
        bad += 1
        continue
    uv, uf = uniforms(v), uniforms(fr)
    dv, df = defprec(v, 'v'), defprec(fr, 'f')
    for n in set(uv) & set(uf):
        fl = ('float', 'vec2', 'vec3', 'vec4', 'mat4', 'mat3', 'mat2')
        pv = uv[n][0] or (dv if uv[n][1] in fl else 'int/sampler')
        pf = uf[n][0] or (df if uf[n][1] in fl else 'int/sampler')
        if pv != pf:
            print('MISMATCH', label, n, pv, pf)
            bad += 1
        if uv[n][1] != uf[n][1]:
            print('TYPE MISMATCH', label, n, uv[n][1], uf[n][1])
            bad += 1
    # uniforms redeclared twice in the same stage
    for code, nm in ((v, label + ' (vertex)'), (fr, label + ' (fragment)')):
        names = re.findall(r'uniform\s+(?:\w+\s+)?\w+\s+(\w+)\s*[;\[]', code)
        d = [x for x in set(names) if names.count(x) > 1]
        if d:
            print('DUPLICATE uniform', nm, d)
            bad += 1
print('checked', len(seen), 'programs, problems:', bad)
sys.exit(1 if bad else 0)
