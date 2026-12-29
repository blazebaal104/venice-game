"""Pictures of what folk.py made, drawn on the CPU (EGL). Usage: look_folk.py OUT.png a.npz [b.npz...]"""
import sys, numpy as np, moderngl
from PIL import Image
OUT, *IN = sys.argv[1:]; c = moderngl.create_standalone_context(backend='egl'); H = 640; W = 300
VS = '''#version 330
in vec3 p; in vec3 n; in vec2 uv; in vec3 t; uniform mat4 M; out vec3 N; out vec2 U; out vec3 C; out vec3 X; void main(){ gl_Position = M*vec4(p,1); N=n; U=uv; C=t; X=p; }'''
FS = '''#version 330
in vec3 N; in vec2 U; in vec3 C; in vec3 X; uniform sampler2D T; uniform vec3 E; out vec4 o; void main(){ vec3 n = normalize(N); vec3 a = texture(T, U).rgb; a *= a; a *= C; vec3 L = normalize(vec3(-.5,-.8,.75)); float d = max(dot(n,L),0.); vec3 v = normalize(E-X); vec3 r = a*(1.+.0*v.x)*(vec3(1.5,1.4,1.25)*d + mix(vec3(.25,.22,.2),vec3(.5,.58,.7),n.z*.5+.5)); o = vec4(pow(r, vec3(1/2.2)),1); }'''
P = c.program(vertex_shader=VS, fragment_shader=FS); S = 3
TINT = {0: (1, 1, 1), 1: (1, 1, 1), 2: (.10, .13, .22), 3: (1, 1, 1), 4: (1, 1, 1), 5: (.55, .12, .10), 6: (.2, .2, .2)}
def persp(f, a, n, r): k = 1 / np.tan(f / 2); return np.array([[k / a, 0, 0, 0], [0, k, 0, 0], [0, 0, (r + n) / (n - r), 2 * r * n / (n - r)], [0, 0, -1, 0]])
def lookat(e, t): f = t - e; f /= np.linalg.norm(f); s = np.cross(f, [0, 0, 1.]); s /= np.linalg.norm(s); u = np.cross(s, f); m = np.eye(4); m[0, :3] = s; m[1, :3] = u; m[2, :3] = -f; m[:3, 3] = -m[:3, :3] @ e; return m
rows = []
for q, f in enumerate(IN):
    z = np.load(f)
    for fit in (0, 1, 2):
        im = Image.fromarray(z['sheet']); tx = c.texture(im.size, 3, im.tobytes()); tx.build_mipmaps(); row = []
        for lod, ang, near in ((0, 0.45, 0), (0, 2.6, 0), (0, 0.5, 1), (1, 0.45, 0), (2, 0.45, 0)):
            fb = c.framebuffer([c.texture((W * S // 2, H * S // 2), 4)], c.depth_texture((W * S // 2, H * S // 2))); fb.use(); fb.clear(.62, .68, .74, 1); c.enable(moderngl.DEPTH_TEST); t = np.array([0, 0, .92]) if not near else np.array([0, -.02, 1.55]); d = 3.1 if not near else 1.05; e = t + d * np.array([np.sin(-ang), -np.cos(ang), .12]); M = persp(.66, W / H, .1, 20) @ lookat(e, t); P['M'].write(M.T.astype('f4').tobytes()); ('E' in P) and setattr(P['E'], 'value', tuple(e)); k = z[f'{fit}{lod}k']; tint = np.array([TINT[int(i)] for i in k])
            tint[k == 4] = np.maximum(z['mane'], .004) / .23; tint[k == 1] = (.6, .62, .55)
            if fit == 2: tint[k == 5] = (.16, .17, .20)
            d_ = np.concatenate([z[f'{fit}{lod}p'], z[f'{fit}{lod}n'], z[f'{fit}{lod}uv'], tint], 1).astype('f4'); tx.use(0); va = c.vertex_array(P, [(c.buffer(d_.tobytes()), '3f 3f 2f 3f', 'p', 'n', 'uv', 't')], c.buffer(z[f'{fit}{lod}t'].astype('i4').tobytes())); va.render(); row.append(Image.frombytes('RGBA', fb.size, fb.read(components=4)).transpose(Image.FLIP_TOP_BOTTOM).convert('RGB').resize((W, H), Image.LANCZOS))
        row.append(im.resize((H * 2, H))); o = Image.new('RGB', (sum(r.width for r in row), H)); x = 0
        for r in row: o.paste(r, (x, 0)); x += r.width
        rows.append(o)
o = Image.new('RGB', (rows[0].width, H * len(rows))); [o.paste(r, (0, H * i)) for i, r in enumerate(rows)]; o.save(OUT)
