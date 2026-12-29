"""The quays as the game draws them, on the CPU: the game's own shaders and files over the bare city (tools/town/ground.c's triangles). A quick look before a phone or an emulator sees them.
look_town.py DIR ASSETS OUT.jpg "x y z  tx ty tz  fov [night|low|shut|far]" ...    (needs /tmp/town/tris.bin from baker.TownDump)"""
import sys, re, struct, zlib, math, numpy as np, moderngl; from PIL import Image
D, A, OUT, *IN = sys.argv[1:]; K = 'app/src/main/java/com/blazebaal/venice/render/'; W, H = 1280, 720
src = open(K + 'Shaders.kt').read(); tw = open(K + 'TownShaders.kt').read()
def raw(s, name): return re.search(name + r'[^"]*"""(.*?)"""', s, re.S).group(1)
def fill(t): return re.sub(r'\$\{[^}]*\}|\$\w+', '1.0', t)
COMMON = fill(raw(src, r'val COMMON = ')); THING_VS = raw(tw, 'const val THING_VS = '); THING_FS = raw(tw, 'const val THING_FS = ')
c = moderngl.create_standalone_context(backend='egl', require=430)
fs = '#version 300 es\nprecision highp float; precision mediump sampler2DArray;\n' + COMMON + THING_FS.replace('LAMPK', '1.0').replace('LIT', 'o = vec4(fog(light(alb, n, vW, rough, ao, f0) + own + lampGlow(alb, vW, 0.16) + alb * boatRad(vW, n), vW), 1.0);')
P = c.program(vertex_shader=THING_VS.strip(), fragment_shader=fs)
CV = '#version 330\nin vec3 p; in vec3 c; uniform mat4 M; out vec3 X; flat out vec3 C; void main(){ gl_Position=M*vec4(p,1); X=p; C=c; }'
CF = '#version 330\nin vec3 X; flat in vec3 C; uniform vec3 E, L, S, Y; out vec4 o; float h(vec2 p){ return fract(sin(dot(p, vec2(12.9,78.2)))*43758.5); } void main(){ vec3 n=normalize(cross(dFdx(X),dFdy(X))); if(dot(n,E-X)<0.) n=-n; vec3 a=C; if(n.z>.8&&X.z<2.){ vec2 q=X.xy*vec2(1.6,2.4); q.x+=.5*mod(floor(q.y),2.); vec2 f=abs(fract(q)-.5); a=vec3(.30,.29,.27)*(.85+.3*h(floor(q)))*(max(f.x,f.y)>.47?.6:1.); } o=vec4(a*(S*max(dot(n,L),0.)+Y*(n.z*.35+.65)),1); }'
CP = c.program(vertex_shader=CV, fragment_shader=CF)
T = np.fromfile(D + '/tris.bin', np.dtype([('k', '<i4'), ('p', '<f4', (3, 3))])); mid = T['p'].mean(1)
# the kit and what stands where
k = zlib.decompress(open(A + '/town/kit.bin', 'rb').read()); nm, nv, ni = struct.unpack_from('<3i', k, 4); MD = []; o = 16
for _ in range(nm): MD.append((k[o:o + 20].split(b'\0')[0].decode(), *struct.unpack_from('<2f', k, o + 20), struct.unpack_from('<9i', k, o + 32))); o += 68
VB = k[o:o + nv * 20]; IX = np.frombuffer(k, '<u4', ni, o + nv * 20); t = zlib.decompress(open(A + '/town/things.bin', 'rb').read()); ns = struct.unpack_from('<i', t, 4)[0]; q = [struct.unpack_from('<3if', t, 8 + i * 16) for i in range(ns)]; DT = np.dtype([('m', 'u1'), ('cat', 'u1'), ('room', 'u1'), ('long', 'u1'), ('x', '<i2'), ('y', '<i2'), ('z', '<i2'), ('yaw', '<i2'), ('t', 'u1', 3), ('u', 'u1', 3), ('l', 'u1'), ('o', 'u1'), ('r', '<u2', 4)]); th = np.frombuffer(t, DT, -1, 8 + ns * 16); own = np.repeat(np.array([a[:2] for a in q]), [a[2] for a in q], 0); X = own[:, 0] * 64 + th['x'] / 256.; Y = own[:, 1] * 64 + th['y'] / 256.
I = np.zeros(len(th), np.dtype([('at', '<f4', 4), ('r', '<u2', 4), ('t', 'u1', 4), ('u', 'u1', 4), ('m', 'u1', 4)])); I['at'] = np.stack([X, Y, th['z'] / 1024., th['yaw'] / 32767. * math.pi], 1); I['r'] = th['r']; I['t'][:, :3] = th['t']; I['t'][:, 3] = th['cat']; I['u'][:, :3] = th['u']; I['u'][:, 3] = th['l']; I['m'][:, 0] = th['room']; I['m'][:, 1] = th['long']
def sheets(path, fmt, alpha):
    import ctypes; d = open(path, 'rb').read(); w, h, n, l = struct.unpack_from('>4i', d, 4) if alpha else (lambda a: (a[0], a[0], a[1], a[2]))(struct.unpack_from('>3i', d, 4)); at = 20 if alpha else 16; gl = ctypes.CDLL('libGL.so.1'); tx = ctypes.c_uint(); gl.glGenTextures(1, ctypes.byref(tx)); gl.glBindTexture(0x8C1A, tx)
    f3 = gl.glCompressedTexImage3D
    for i in range(l): a, b = max(1, w >> i), max(1, h >> i); s = ((a + 3) // 4) * ((b + 3) // 4) * (16 if alpha else 8) * n; f3(0x8C1A, i, fmt, a, b, n, 0, s, d[at:at + s]); at += s
    gl.glTexParameteri(0x8C1A, 0x813D, l - 1); gl.glTexParameteri(0x8C1A, 0x2801, 0x2703); gl.glTexParameteri(0x8C1A, 0x2800, 0x2601); e = gl.glGetError(); assert e == 0, hex(e); return tx, gl
tk, gl = sheets(A + '/town/kit.etc', 0x9274, False); tg, _ = sheets(A + '/town/goods.etc', 0x9278, True); vb = c.buffer(VB)
def persp(f, a, n, r): z = 1 / math.tan(f / 2); return np.array([[z / a, 0, 0, 0], [0, z, 0, 0], [0, 0, (r + n) / (n - r), 2 * r * n / (n - r)], [0, 0, -1, 0]])
def lookat(e, t): f = t - e; f /= np.linalg.norm(f); s = np.cross(f, [0, 0, 1.]); s /= np.linalg.norm(s); u = np.cross(s, f); m = np.eye(4); m[0, :3] = s; m[1, :3] = u; m[2, :3] = -f; m[:3, 3] = -m[:3, :3] @ e; return m
def put(p, n, v):
    if n in p: p[n].value = v
out = []
for line in IN:
    w = line.split(); e = np.array([float(v) for v in w[:3]]); g = np.array([float(v) for v in w[3:6]]); f = float(w[6]); opt = w[7:]; night = 'night' in opt; M = persp(math.radians(f), W / H, .1, 600) @ lookat(e, g); sun = np.array([-.45, -.62, .55]); sun /= np.linalg.norm(sun); S = (.05, .06, .09) if night else (2.6, 2.3, 1.85); YY = (.05, .07, .12) if night else (.55, .66, .85); fog = (.03, .04, .07) if night else (.75, .82, .92)
    fb = c.framebuffer([c.texture((W, H), 4, dtype='f2', samples=0)], c.depth_texture((W, H))); fb.use(); fb.clear(*fog, 1); c.enable(moderngl.DEPTH_TEST)
    near = np.hypot(mid[:, 0] - e[0], mid[:, 1] - e[1]) < 230; s = T[near]; rg = np.random.default_rng(1); pal = {1: (.62, .48, .36), 2: (.50, .47, .42), 3: (.45, .43, .40), 4: (.12, .20, .08), 5: (.45, .43, .38), 6: (.55, .50, .44), 7: (.6, .57, .52), 8: (.5, .5, .5)}; col = np.array([pal.get(int(i), (.5, .5, .5)) for i in s['k']], 'f4'); a = np.concatenate([s['p'].reshape(-1, 3), np.repeat(col, 3, 0)], 1).astype('f4'); CP['M'].write(M.T.astype('f4').tobytes()); CP['E'].value = tuple(e); CP['L'].value = tuple(sun); CP['S'].value = S; CP['Y'].value = YY; c.vertex_array(CP, [(c.buffer(a.tobytes()), '3f 3f', 'p', 'c')]).render()
    P['uVP'].write(M.T.astype('f4').tobytes()); P['uMirror'].write(np.eye(4, dtype='f4').tobytes()); [put(P, n, v) for n, v in (('uSunDir', tuple(sun)), ('uSunCol', S), ('uSkyAmb', YY), ('uGroundAmb', tuple(.45 * v for v in YY)), ('uFogCol', fog), ('uSkyZenith', (.02, .03, .07) if night else (.22, .40, .78)), ('uCam', tuple(e)), ('uFogStart', 900.), ('uFogEnd', 2000.), ('uClipZ', -1e3), ('uScale', 1 / 4096), ('uOpen', (0., 0., 0., 1.) if 'shut' in opt else (1., 1., 1., 1.)), ('uRainy', 0.), ('uWind', (.2, .1, .4)), ('uClock', 3.), ('uDark', 1. if night else 0.), ('uShadowOn', 0.), ('uPic', 12), ('uGoods', 11), ('uLamp', 0.), ('uTime', 0.))]
    for u, n in enumerate(('uAlb', 'uNrm', 'uNoise', 'uShadow', 'uShadowB')): put(P, n, u + 1)
    gl.glActiveTexture(0x84C0 + 12); gl.glBindTexture(0x8C1A, tk); gl.glActiveTexture(0x84C0 + 11); gl.glBindTexture(0x8C1A, tg); d = np.hypot(X - e[0], Y - e[1]); tri = 0; calls = 0
    for lv, (lo, hi) in enumerate(((-1, 13), (13, 42), (42, 280)) if 'far' not in opt else ((-2, -1), (-2, -1), (-1, 280))):
        for m in range(nm):
            z = (th['m'] == m) & (d > lo) & (d <= hi)
            if not z.any(): continue
            b = c.buffer(I[z].tobytes()); fi, cnt, _ = MD[m][3][lv * 3:lv * 3 + 3]; va = c.vertex_array(P, [(vb, '3i2 2u1 3i1 1u1 2i2 4u1', *['aPos', 'aHow', 'aNrm', 'aFlag', 'aUv', 'aCol']), (b, '4f 4u2 4u1 4u1 4u1/i', 'iAt', 'iRect', 'iTint', 'iTint2', 'iMore')], c.buffer(IX[fi:fi + cnt].astype('<u4').tobytes()), skip_errors=True) if False else None
            va = c.vertex_array(P, [(vb, '3i2 2u1 3nf1 1u1 2i2 4f1' if False else '3i2 2u1 3ni1 1u1 2i2 4f1', 'aPos', 'aHow', 'aNrm', 'aFlag', 'aUv', 'aCol'), (b, '4f 4nu2 4f1 4f1 4f1/i', 'iAt', 'iRect', 'iTint', 'iTint2', 'iMore')], c.buffer(IX[fi:fi + cnt].astype('<u4').tobytes())); va.render(instances=int(z.sum())); tri += cnt // 3 * int(z.sum()); calls += 1
    p = np.frombuffer(fb.read(components=4, dtype='f2'), 'f2').reshape(H, W, 4)[::-1, :, :3].astype(float) * (2.2 if night else .62); p = np.clip(p * (2.51 * p + .03) / (p * (2.43 * p + .59) + .14), 0, 1) ** (1 / 2.2); out.append(np.uint8(p * 255)); print(line, tri, 'triangles', calls, 'draws')
Image.fromarray(np.concatenate(out)).save(OUT, quality=90)
