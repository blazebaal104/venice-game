"""The quays as the game draws them, on the CPU: the game's own shaders and files over the bare city (tools/town/ground.c's triangles). A quick look before a phone or an emulator sees them.
look_town.py DIR ASSETS OUT.jpg "x y z  tx ty tz  fov [night|low|shut|far] [walls|fast]" ...    (walls: the houses with the game's own shaders, full or fast, from baker.WallDump; needs /tmp/town/tris.bin from baker.TownDump)"""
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
AN = D.split('town-')[-1]; AX, AY, AW, AH = {m[0]: (float(m[1]), float(m[2]), int(m[3]), int(m[4])) for m in re.findall(r'Area\("(\w+)", (-?[\d.]+)f, (-?[\d.]+)f, (\d+), (\d+)\)', open('app/src/main/java/com/blazebaal/venice/core/TownAreas.kt').read())}[AN]
T = np.fromfile(D + '/tris.bin', np.dtype([('k', '<i4'), ('p', '<f4', (3, 3))])); mid = T['p'].mean(1); land = (lambda b: b.reshape(AH * 4, AW * 4)[2::4, 2::4])(np.fromfile(D + '/land.bin', np.uint8))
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
tk, gl = sheets(A + '/town/kit.etc', 0x9274, False); tg, _ = sheets(A + '/town/goods.etc', 0x9278, True); r_ = np.frombuffer(VB, np.dtype([('p', '<i2', 3), ('h', 'u1', 2), ('n', 'i1', 3), ('f', 'u1'), ('uv', '<i2', 2), ('c', 'u1', 4)])); vb = c.buffer(np.concatenate([r_['p'], r_['h'], r_['n'] / 127., r_['f'][:, None], r_['uv'], r_['c'] / 255.], 1).astype('f4').tobytes()); IA = np.concatenate([I['at'], I['r'] / 65535., I['t'] / 255., I['u'] / 255., I['m'] / 255.], 1).astype('f4')
def persp(f, a, n, r): z = 1 / math.tan(f / 2); return np.array([[z / a, 0, 0, 0], [0, z, 0, 0], [0, 0, (r + n) / (n - r), 2 * r * n / (n - r)], [0, 0, -1, 0]])
def lookat(e, t): f = t - e; f /= np.linalg.norm(f); s = np.cross(f, [0, 0, 1.]); s /= np.linalg.norm(s); u = np.cross(s, f); m = np.eye(4); m[0, :3] = s; m[1, :3] = u; m[2, :3] = -f; m[:3, 3] = -m[:3, :3] @ e; return m
def put(p, n, v):
    if n in p: p[n].value = v
import os; WL = {}
if os.path.exists(D + '/fac.bin'):
    LOW = fill(raw(src, r'internal val COMMON_LOW = ')); PLAN = raw(src, 'val WALL_PLAN = ')
    def make(vs, fsn, defs=()):
        a = raw(src, 'val ' + vs + ' = '); b = raw(src, 'val ' + fsn + ' = '); g = lambda t: fill(t.replace('$COMMON_LOW', LOW).replace('$COMMON', COMMON).replace('$WALL_PLAN', PLAN)).strip().replace('#version 300 es\n', '#version 300 es\n' + ''.join('#define %s\n' % d for d in defs) + 'precision mediump sampler2DArray;\n', 1)
        return c.program(vertex_shader=g(a), fragment_shader=g(b))
    WL = {'full': make('FACADE_VS', 'FACADE_FS', ('EAST',)), 'fast': make('WALL_VS', 'WALL_FS'), 'fastn': make('WALL_VS', 'WALL_FS', ('NIGHT',)), 'gen': make('STD_VS', 'GENERIC_FS'), 'gr': make('GROUND_VS', 'GROUND_FS'), 'grl': make('GROUND_VS', 'GROUND_LOW_FS')}
    fb_ = np.fromfile(D + '/fac.bin', 'f4').reshape(-1, 16); gb_ = np.fromfile(D + '/gen.bin', 'f4').reshape(-1, 12); FV = c.buffer(fb_.tobytes()); GV = c.buffer(gb_.tobytes())
    tex = [np.stack([np.array(Image.open(A + '/tex/%s_%02d.%s' % (q, i, x)).convert('RGBA')) for i in range(34)]) for q, x in (('c', 'png'), ('n', 'jpg'))]; TX = [c.texture_array((512, 512, 34), 4, t.tobytes()) for t in tex]
    for t in TX: t.build_mipmaps(); t.anisotropy = 8.
    NZ = c.texture((1024, 1024), 4, open(D + '/noise.bin', 'rb').read()); NZ.build_mipmaps(); BLK = c.depth_texture((4, 4))
def floor_(opt, M, U, e):          # the paving: a tile of 256 m round the eye, its mask from the land as the game cuts it
    x0, y0 = round(e[0]) - 128, round(e[1]) - 128; from PIL import ImageFilter; m = np.zeros((258, 258), 'u1'); jj = (np.arange(258) - 1 + y0 - AY).astype(int); ii = (np.arange(258) - 1 + x0 - AX).astype(int); LL = np.fromfile(D + '/land.bin', np.uint8).reshape(land.shape[0] * 4, land.shape[1] * 4) if False else None
    ok = (jj >= 0) & (jj < land.shape[0]); ok2 = (ii >= 0) & (ii < land.shape[1]); m[np.ix_(ok, ok2)] = land[np.ix_(jj[ok], ii[ok2])]; im = Image.fromarray(m * 255).filter(ImageFilter.GaussianBlur(.6)); tm = c.texture((258, 258), 3, np.repeat(np.array(im)[..., None], 3, 2).copy().tobytes(), alignment=1); tm.write(np.stack([np.array(im), np.zeros_like(m), np.zeros_like(m)], -1).copy().tobytes(), alignment=1); tc = c.texture((258, 258), 1, bytes(258 * 258), alignment=1); tm.use(8); tc.use(9); tm.repeat_x = tm.repeat_y = tc.repeat_x = tc.repeat_y = False
    p = WL['gr' if 'walls' in opt else 'grl']; TX[0].use(1); TX[1].use(2); NZ.use(3); BLK.use(4); BLK.use(5); mo = np.eye(4); mo[:3, 3] = x0, y0, 1.10
    for n, m_ in (('uVP', M.T), ('uMirror', np.eye(4)), ('uModel', mo.T)): p[n].write(m_.astype('f4').tobytes())
    for n, v in U + [('uAlb', 1), ('uNrm', 2), ('uNoise', 3), ('uShadow', 4), ('uShadowB', 5), ('uMask', 8), ('uClass', 9), ('uFogDens', .0002), ('uGrassR', 0.), ('uMarshPass', 0.)]: put(p, n, v)
    c.vertex_array(p, [(c.buffer(np.array([[0, 0, 0], [256, 0, 0], [256, 256, 0], [0, 0, 0], [256, 256, 0], [0, 256, 0]], 'f4').tobytes()), '3f', 'aPos')]).render()
def walls(opt, M, U, night):
    TX[0].use(1); TX[1].use(2); NZ.use(3); BLK.compare_func = '<='; BLK.use(4); BLK.use(5); c.enable(moderngl.DEPTH_TEST); w = WL['full' if 'walls' in opt else 'fastn' if night else 'fast']
    for p, b, f, a in ((w, FV, '3f 3f 2f 4f 4f', ('aPos', 'aNrm', 'aUv', 'aAttr', 'aStyle')), (WL['gen'], GV, '3f 3f 2f 4f', ('aPos', 'aNrm', 'aUv', 'aAttr'))):
        for n, m in (('uVP', M.T), ('uMirror', np.eye(4)), ('uModel', np.eye(4)), ('uBoatInv', np.zeros((4, 4)))):
            if n in p: p[n].write(m.astype('f4').tobytes())
        for n, v in U: put(p, n, v)
        for n, v in (('uAlb', 1), ('uNrm', 2), ('uNoise', 3), ('uShadow', 4), ('uShadowB', 5), ('uAtlas', 6), ('uSign', 7), ('uFadeDist', 0.), ('uWinLit', .4 if night else 0.), ('uShopLit', .5 if night else 0.), ('uLodSplit', 0.), ('uFogDens', .0002), ('uWet', 0.), ('uWetK', 0.), ('uNightSeed', 3.), ('uEmisK', 1.)): put(p, n, v)
        have = [(x, n) for x, n in zip(f.split(), a)]; c.vertex_array(p, [(b, ' '.join(x if n in p else str(int(x[0]) * 4) + 'x' for x, n in have), *[n for x, n in have if n in p])]).render()
out = []
for line in IN:
    w = line.split(); e = np.array([float(v) for v in w[:3]]); g = np.array([float(v) for v in w[3:6]]); f = float(w[6]); opt = w[7:]; night = 'night' in opt; M = persp(math.radians(f), W / H, .1, 600) @ lookat(e, g); sun = np.array([-.45, -.62, .55]); sun /= np.linalg.norm(sun); S = (.05, .06, .09) if night else (2.6, 2.3, 1.85); YY = (.05, .07, .12) if night else (.55, .66, .85); fog = (.03, .04, .07) if night else (.75, .82, .92)
    fb = c.framebuffer([c.texture((W, H), 4, dtype='f2', samples=0)], c.depth_texture((W, H))); fb.use(); fb.clear(*fog, 1); c.enable(moderngl.DEPTH_TEST)
    WLK = 'walls' in opt or 'fast' in opt; near = np.hypot(mid[:, 0] - e[0], mid[:, 1] - e[1]) < 230; near &= ~(WLK & (np.isin(T['k'], (1, 2, 3, 5)) | (T['k'] == 6) & (np.hypot(mid[:, 0] + 290, mid[:, 1] - 520) < 260))); s = T[near]; rg = np.random.default_rng(1); pal = {1: (.62, .48, .36), 2: (.50, .47, .42), 3: (.45, .43, .40), 4: (.12, .20, .08), 5: (.45, .43, .38), 6: (.55, .50, .44), 7: (.6, .57, .52), 8: (.5, .5, .5)}; col = np.array([pal.get(int(i), (.5, .5, .5)) for i in s['k']], 'f4'); jj, ii = np.nonzero(land); gx, gy = ii + AX, jj + AY; kk = np.hypot(gx - e[0], gy - e[1]) < 180; gx, gy = gx[kk], gy[kk]; Q = np.stack([np.stack([gx + a_, gy + b_, np.full_like(gx, 1.098)], 1) for a_, b_ in ((0, 0), (1, 0), (1, 1), (0, 0), (1, 1), (0, 1))], 1).reshape(-1, 3); wq = np.array([[-900, -900, 0], [900, -900, 0], [900, 900, 0], [-900, -900, 0], [900, 900, 0], [-900, 900, 0]], float) + [e[0], e[1], 0]; a = np.concatenate([np.concatenate([s['p'].reshape(-1, 3), Q * (0 if WLK else 1), wq]), np.concatenate([np.repeat(col, 3, 0), np.full((len(Q), 3), .3), np.full((6, 3), (.10, .17, .15))])], 1).astype('f4'); CP['M'].write(M.T.astype('f4').tobytes()); CP['E'].value = tuple(e); CP['L'].value = tuple(sun); CP['S'].value = S; CP['Y'].value = YY; c.vertex_array(CP, [(c.buffer(a.tobytes()), '3f 3f', 'p', 'c')]).render()
    P['uVP'].write(M.T.astype('f4').tobytes()); P['uMirror'].write(np.eye(4, dtype='f4').tobytes()); [put(P, n, v) for n, v in (('uSunDir', tuple(sun)), ('uSunCol', S), ('uSkyAmb', YY), ('uGroundAmb', tuple(.45 * v for v in YY)), ('uFogCol', fog), ('uSkyZenith', (.02, .03, .07) if night else (.22, .40, .78)), ('uCam', tuple(e)), ('uFogStart', 900.), ('uFogEnd', 2000.), ('uClipZ', -1e3), ('uScale', 1 / 4096), ('uOpen', (0., 0., 0., 1.) if 'shut' in opt else (1., 1., 1., 1.)), ('uRainy', 0.), ('uWind', (.2, .1, .4)), ('uClock', 3.), ('uDark', 1. if night else 0.), ('uShadowOn', 0.), ('uPic', 12), ('uGoods', 11), ('uLamp', 0.), ('uTime', 0.))]
    if WLK: UU = [('uSunDir', tuple(sun)), ('uSunCol', S), ('uSkyAmb', YY), ('uGroundAmb', tuple(.45 * v for v in YY)), ('uFogCol', fog), ('uSkyZenith', (.02, .03, .07) if night else (.22, .40, .78)), ('uCam', tuple(e)), ('uFogStart', 900.), ('uFogEnd', 2000.), ('uClipZ', -1e3)]; floor_(opt, M, UU, e); walls(opt, M, UU, night)
    for u, n in enumerate(('uAlb', 'uNrm', 'uNoise', 'uShadow', 'uShadowB')): put(P, n, u + 1)
    gl.glActiveTexture(0x84C0 + 12); gl.glBindTexture(0x8C1A, tk); gl.glActiveTexture(0x84C0 + 11); gl.glBindTexture(0x8C1A, tg); d = np.hypot(X - e[0], Y - e[1]); tri = 0; calls = 0; by = {}; cp = np.stack([X, Y, th['z'] / 1024. + 1, np.ones(len(X))], 1) @ M.T; rr = np.array([a[1] for a in MD])[th['m']] + 1.2; sx = 1 / math.tan(math.radians(f) / 2); vis = (cp[:, 3] > -rr) & (np.abs(cp[:, 0]) < cp[:, 3] + rr * 1.6) & (np.abs(cp[:, 1]) < cp[:, 3] + rr * 2.2)
    for lv, (lo, hi) in enumerate(((-1, 9), (9, 27), (27, 280)) if 'far' not in opt else ((-2, -1), (-2, -1), (-1, 280))):
        for m in range(nm):
            z = vis & (th['m'] == m) & (d > lo) & (d <= hi)
            if not z.any(): continue
            b = c.buffer(IA[z].tobytes()); fi, cnt, _ = MD[m][3][lv * 3:lv * 3 + 3]; va = c.vertex_array(P, [(vb, '3f 2f 3f 1f 2f 4f', 'aPos', 'aHow', 'aNrm', 'aFlag', 'aUv', 'aCol'), (b, '4f 4f 4f 4f 4f/i', 'iAt', 'iRect', 'iTint', 'iTint2', 'iMore')], c.buffer(IX[fi:fi + cnt].astype('<u4').tobytes())); va.render(instances=int(z.sum())); tri += cnt // 3 * int(z.sum()); calls += 1; by[(MD[m][0], lv)] = cnt // 3 * int(z.sum())
    p = np.frombuffer(fb.read(components=4, dtype='f2'), 'f2').reshape(H, W, 4)[::-1, :, :3].astype(float) * (2.2 if night else .62); p = np.clip(p * (2.51 * p + .03) / (p * (2.43 * p + .59) + .14), 0, 1) ** (1 / 2.2); out.append(np.uint8(p * 255)); print(line, tri, 'triangles', calls, 'draws', sorted(by.items(), key=lambda a: -a[1])[:9])
Image.fromarray(np.concatenate(out)).save(OUT, quality=90)
