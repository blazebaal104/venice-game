#!/usr/bin/env python3
"""The bullets' holes as the game draws them (its own shader, render/ArmedScene.kt), on the launch's own mesh, without a phone.
   HOLES=/tmp/holes.txt <run the logic tests, "bullet holes">, then: look.py /tmp/holes.txt out_folder   (needs moderngl, numpy, pillow)"""
import sys, re, zlib, struct, os
import numpy as np, moderngl
from PIL import Image
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/src/main/')
src = open(R + 'java/com/blazebaal/venice/render/ArmedScene.kt').read()
sh = lambda n: re.search(r'const val ' + n + r' = """(.*?)"""', src, re.S).group(1).replace('#version 300 es', '#version 330 core')
def mesh(f):
    b = zlib.decompress(open(R + 'assets/' + f, 'rb').read()); n = struct.unpack('>i', b[:4])[0]; return np.frombuffer(b[4:4 + n * 48], '>f4').reshape(-1, 12).astype('f4')
c = moderngl.create_standalone_context(backend='egl'); W, H = 1100, 760
body = np.concatenate([mesh('boats/police/launch_0.mesh'), mesh('boats/police/door_0.mesh')]); bp = c.program(vertex_shader='#version 330 core\nlayout(location=0) in vec3 p; layout(location=1) in vec3 n; layout(location=2) in vec4 a; uniform mat4 uVP; out vec3 N; out vec4 A; void main(){N=n;A=a;gl_Position=uVP*vec4(p,1.0);}',
    fragment_shader='#version 330 core\nin vec3 N; in vec4 A; uniform vec3 S; out vec4 o; void main(){ vec3 n=normalize(N); if(!gl_FrontFacing) n=-n; vec3 k = A.x < 0.0 ? A.yzw : vec3(0.62); o=vec4(k*(vec3(0.42,0.46,0.52)+vec3(1.0,0.92,0.8)*max(0.0,dot(n,S))*0.55),1.0);}')
bv = c.vertex_array(bp, [(c.buffer(np.concatenate([body[:, :6], body[:, 8:12]], 1).tobytes()), '3f 3f 4f', 0, 1, 2)]); hp = c.program(vertex_shader=sh('HVS'), fragment_shader=sh('HFS'))
sun = np.array([0.35, 0.62, 0.70]); sun /= np.linalg.norm(sun)
def look(e, t, f=38, near=0.02):
    z = e - t; z /= np.linalg.norm(z); x = np.cross([0, 0, 1], z); x /= np.linalg.norm(x); y = np.cross(z, x); v = np.eye(4); v[0, :3] = x; v[1, :3] = y; v[2, :3] = z; v[:3, 3] = -v[:3, :3] @ e
    q = 1 / np.tan(np.radians(f) / 2); far = 60.; p = np.zeros((4, 4)); p[0, 0] = q * H / W; p[1, 1] = q; p[2, 2] = (far + near) / (near - far); p[2, 3] = 2 * far * near / (near - far); p[3, 2] = -1; return (p @ v).T.astype('f4')
rows = [np.array(l.split(), 'f4') for l in open(sys.argv[1])]; os.makedirs(sys.argv[2], exist_ok=True)
def part(row, i, kind, k=1.0):
    long, p, a, t = row[0], row[4:7], row[10:13], row[13:].reshape(-1, 8); n = len(t); o = np.zeros((n, 13), 'f4'); o[:, :3] = t[:, :3] if k == 1 else p + (t[:, :3] - p) * k; o[:, 3:6] = t[:, 5:8]; o[:, 6:9] = a; o[:, 9] = t[:, 3] * long; o[:, 10] = t[:, 4]; o[:, 11] = kind; o[:, 12] = (i * 1.73) % 6.28 + (8 if long > 1.25 else 0); return o
ms = c.framebuffer([c.renderbuffer((W, H), samples=4)], c.depth_renderbuffer((W, H), samples=4)); fb = c.simple_framebuffer((W, H))
def shot(name, e, t, holes, f=38):
    ms.use(); ms.clear(0.55, 0.65, 0.75); c.enable(moderngl.DEPTH_TEST); c.disable(moderngl.BLEND); vp = look(np.array(e, float), np.array(t, float), f); bp['uVP'].write(vp.tobytes()); bp['S'].value = tuple(sun); bv.render()
    c.enable(moderngl.BLEND); c.blend_func = moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA; ms.depth_mask = False
    for k, v in dict(uVP=vp.tobytes(), uM=np.eye(4, dtype='f4').tobytes(), uSun=sun.astype('f4').tobytes(), uSunCol=np.array([1, .92, .8], 'f4').tobytes(), uSky=np.array([.42, .46, .52], 'f4').tobytes(), uCam=np.array(e, 'f4').tobytes()).items(): hp[k].write(v)
    c.vertex_array(hp, [(c.buffer(np.concatenate(holes).tobytes()), '3f 3f 3f 4f', 0, 1, 2, 3)]).render(); ms.depth_mask = True; c.copy_framebuffer(fb, ms); Image.frombytes('RGB', (W, H), fb.read()).transpose(Image.FLIP_TOP_BOTTOM).save(f'{sys.argv[2]}/{name}.png')
every = [part(r, i, 0) for i, r in enumerate(rows)]
shot('left', (1.5, 7.5, 2.6), (0, 0, .7), every); shot('right', (-1.5, -7.5, 2.6), (0, 0, .7), every)
near = [i for i, r in enumerate(rows) if abs(r[9]) < 0.6][:6]
for j, i in enumerate(near):
    r = rows[i]; p = r[4:7].astype(float); n = r[7:10].astype(float); kind = [0, 0, 1, 2, 0, 1][j]; d = 0.30 if kind != 1 else 0.7; e = p + (n + np.array([0.35, 0.1, 0.35])) * d; shot(f'close{j}_{["hull", "glass", "metal"][kind]}', e, p, [part(r, i, kind, 1 if kind != 1 else 2.8)] if kind == 1 else [part(x, q, kind) for q, x in enumerate(rows)])
