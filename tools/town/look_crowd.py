"""People of assets/town/people.bin as the game bends them, for contact sheets: look_crowd.py ASSETS OUT.png "body fit lod clip phase yaw thing,thing tint" ... ; or film: every clip in a row of phases. Drawn on the CPU (EGL)."""
import sys, struct, zlib, numpy as np, moderngl, io
from PIL import Image, ImageDraw
A, OUT, *IN = sys.argv[1:]; d = zlib.decompress(open(A + '/town/people.bin', 'rb').read()); at = 4
def rd(f): global at; v = struct.unpack_from('<' + f, d, at); at += struct.calcsize('<' + f); return v if len(v) > 1 else v[0]
assert d[:4] == b'TWN2'; NJ, NF, NC = rd('3i'); clip = {}
for _ in range(NC): n, a, c, l, s, m0, m1 = rd('12s3i3f'); q = rd('i'); at += 8 * q; clip[n.rstrip(b'\0').decode()] = (a, c, s)
bones = np.frombuffer(d, '<f2', 2 * NF * NJ * 8, at).reshape(2, NF, NJ, 8).astype('f4'); at += 2 * NF * NJ * 16; BODY = [rd('8si7f') for _ in range(rd('i'))]; names = [b[0].rstrip(b'\0').decode() for b in BODY]
def raw(t):
    global at; nv, ni = rd('2i'); v = np.frombuffer(d, t, nv, at); at += nv * t.itemsize; i = np.frombuffer(d, '<u2', ni, at); at += ni * 2 + ni % 2 * 2; return v, i
B = np.dtype([('p', '<i2', 3), ('k', '<i2'), ('n', 'i1', 3), ('s', 'u1'), ('uv', '<u2', 2), ('j', 'u1', 2), ('w', 'u1'), ('x', 'u1')]); P = np.dtype([('p', '<i2', 4), ('n', 'i1', 4), ('c', 'u1', 4)])
near = [raw(B) for _ in range(len(BODY) * 9)]; far = [raw(B) for _ in range(6)]; things = {}
for _ in range(rd('i')): n, j, up, *h = rd('16s2i6f'); things[n.rstrip(b'\0').decode()] = (j, up, h, raw(P), raw(P))
from_etc = None
sys.path.insert(0, __file__.rsplit('/', 1)[0] + '/../textures')
FOLK = '/tmp/folk/'; sheets = [np.load(f'{FOLK}{n}.npz')['sheet'] for n in names]
qr = lambda q, v: v + 2 * np.cross(q[..., 1:], np.cross(q[..., 1:], v) + q[..., :1] * v)
c = moderngl.create_standalone_context(backend='egl'); VS = '#version 330\nin vec3 p; in vec3 n; in vec2 uv; in vec4 t; uniform mat4 M; out vec3 N; out vec2 U; out vec4 C; void main(){ gl_Position = M*vec4(p,1); N=n; U=uv; C=t; }'
FS = '#version 330\nin vec3 N; in vec2 U; in vec4 C; uniform sampler2D T; out vec4 o; void main(){ vec3 n = normalize(N); if(!gl_FrontFacing) n=-n; vec3 a = C.a > .5 ? texture(T,U).rgb : vec3(1); a *= a; a *= C.rgb; float d = max(dot(n, normalize(vec3(-.5,-.8,.75))), 0.); o = vec4(pow(a*(vec3(1.5,1.4,1.25)*d + mix(vec3(.25,.22,.2), vec3(.5,.58,.7), n.z*.5+.5)), vec3(1/2.2)), 1); }'
PR = c.program(vertex_shader=VS, fragment_shader=FS); W, H = 300, 440; tex = {}
def person(b, fit, lod, cl, ph, up, low, th=()):
    sk = BODY[b][1]; a, n, s = clip[cl]; f = a + ph * (n - 1); i = int(min(f, a + n - 2)); t = f - i; R = bones[sk, i] * (1 - t) + bones[sk, i + 1] * t; out = []
    v, ix = near[b * 9 + fit * 3 + lod] if lod < 3 else far[sk * 3 + fit]; p = v['p'] / 8192.; nn = v['n'] / 127.; w = (v['w'] / 255.)[:, None]; pos = np.zeros_like(p); nr = np.zeros_like(p)
    for k, ww in ((0, w), (1, 1 - w)): q = R[v['j'][:, k]]; qq = q[:, :4] / np.linalg.norm(q[:, :4], axis=1, keepdims=True); pos += ww * (qr(qq, p) + q[:, 4:7]); nr += ww * qr(qq, nn)
    kd = v['k']; col = np.ones((len(p), 4)); sh = np.maximum(v['s'] / 255., .05)[:, None]
    for k, cc in ((1, up), (2, low), (5, up)): m = kd == k; col[m, :3] = np.array(cc) ** 2 / sh[m] ** 2 * 1.0
    m = kd == 4; col[m, :3] = np.array(BODY[b][6:9]) / .23
    if lod == 3: col[:, 3] = 0; m = kd == 0; col[m, :3] = BODY[b][3:6]; m = kd == 4; col[m, :3] = BODY[b][6:9]; col[kd == 3, :3] = .035; [col.__setitem__((kd == k, slice(0, 3)), np.array(cc) ** 2) for k, cc in ((1, up), (2, low), (5, up))]
    out.append((pos, nr, v['uv'] / 65535., col, ix))
    for t_ in th:
        j, u, h, *g = things[t_]; v, ix = g[sk]; p = v['p'][:, :3] / 8192.; nn = v['n'][:, :3] / 127.; cc = (v['c'] / 255.)
        if j >= 0:
            q = R[j]; qq = q[:4] / np.linalg.norm(q[:4])
            if u: p = p + qr(qq, np.array(h[sk * 3:sk * 3 + 3])) + q[4:7]
            else: p = qr(np.tile(qq, (len(p), 1)), p) + q[4:7]; nn = qr(np.tile(qq, (len(nn), 1)), nn)
        cl_ = np.where(cc[:, 3:] > .5, cc[:, :3] ** 2, np.array([.25, .06, .06]) * cc[:, :1] * 2); out.append((p, nn, np.zeros((len(p), 2)), np.concatenate([cl_, np.zeros((len(p), 1))], 1), ix))
    return out
def persp(f, a, n, r): k = 1 / np.tan(f / 2); return np.array([[k / a, 0, 0, 0], [0, k, 0, 0], [0, 0, (r + n) / (n - r), 2 * r * n / (n - r)], [0, 0, -1, 0]])
def lookat(e, t): f = t - e; f /= np.linalg.norm(f); s = np.cross(f, [0, 0, 1.]); s /= np.linalg.norm(s); u = np.cross(s, f); m = np.eye(4); m[0, :3] = s; m[1, :3] = u; m[2, :3] = -f; m[:3, 3] = -m[:3, :3] @ e; return m
def shot(b, parts, yaw, dist=4.0, z=.95):
    if b not in tex: im = sheets[b]; tex[b] = c.texture((1024, 512), 3, im.tobytes()); tex[b].build_mipmaps()
    fb = c.framebuffer([c.texture((W * 2, H * 2), 4)], c.depth_texture((W * 2, H * 2))); fb.use(); fb.clear(.62, .68, .74, 1); c.enable(moderngl.DEPTH_TEST); t = np.array([0, -.05, z]); e = t + dist * np.array([np.sin(yaw), -np.cos(yaw), .14]); PR['M'].write((persp(.56, W / H, .1, 30) @ lookat(e, t)).T.astype('f4').tobytes()); tex[b].use(0)
    for p, n, uv, col, ix in parts: a = np.concatenate([p, n, uv, col], 1).astype('f4'); va = c.vertex_array(PR, [(c.buffer(a.tobytes()), '3f 3f 2f 4f', 'p', 'n', 'uv', 't')], c.buffer(ix.astype('i4').tobytes())); va.render(); va.release()
    im = Image.frombytes('RGBA', fb.size, fb.read(components=4)).transpose(Image.FLIP_TOP_BOTTOM).convert('RGB').resize((W, H), Image.LANCZOS); fb.release(); return im
if __name__ == '__main__':
    UPS = [(.35, .13, .12), (.14, .15, .17), (.55, .44, .30), (.18, .28, .20), (.13, .18, .28), (.72, .69, .62), (.48, .18, .16), (.28, .27, .25)]; ims = []
    for k, s in enumerate(IN):
        q = s.split(); b = names.index(q[0]); im = shot(b, person(b, int(q[1]), int(q[2]), q[3], float(q[4]), UPS[k % 8], (.16, .20, .30), [t for t in (q[6].split(',') if len(q) > 6 else []) if t != '-']), float(q[5])); ImageDraw.Draw(im).text((4, 4), s, fill=(255, 255, 255)); ims.append(im)
    n = min(8, len(ims)); o = Image.new('RGB', (n * W, -(-len(ims) // n) * H)); [o.paste(m, (i % n * W, i // n * H)) for i, m in enumerate(ims)]; o.save(OUT)
