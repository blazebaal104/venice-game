"""Contact sheets of the boats as the game assembles them (hull + parts + paints of a catalogue line), without a GPU.
  python3 tools/boats/sheet.py OUT.jpg model [model ...]     front, side, top, three quarters, inside, low detail
  back faces that would show are magenta."""
import ctypes, math, os, struct, sys, zlib
import numpy as np
from PIL import Image, ImageDraw
HERE = os.path.dirname(os.path.abspath(__file__)); A = os.path.join(HERE, '../../app/src/main/assets/boats')
SO = '/tmp/raster.so'
if not os.path.exists(SO) or os.path.getmtime(SO) < os.path.getmtime(HERE + '/raster.c'): os.system('gcc -O3 -march=native -ffast-math -shared -fPIC %s/raster.c -o %s -lm' % (HERE, SO))
L = ctypes.CDLL(SO); P = ctypes.POINTER(ctypes.c_float)
def mesh(name):
    f = '%s/parts/%s.mesh' % (A, name)
    if not os.path.exists(f): return None
    d = zlib.decompress(open(f, 'rb').read()); n = struct.unpack('>i', d[:4])[0]
    return np.frombuffer(d, '>f4', offset=4, count=n * 12).astype('f4').reshape(-1, 12).copy()
SLOT = [(1, 0, 1), (0, 1, 1), (1, 1, 0), (0, 0, 1), (1, 0, 0), (0, 1, 0)]
def variants():
    o = {}
    for l in open(A + '/catalog.txt'):
        if l[0] == '#': continue
        s = l.split('|'); h = s[0].split(); m = h[1].split('/')[-1]
        o.setdefault(m, []).append(dict(id=int(h[0]), base=h[1].split('/')[0], model=m, len=float(h[2]), beam=float(h[3]), prop=h[5], paint=np.array([float(x) for q in s[1].split() for x in q.split(',')]).reshape(6, 4), parts=[p for p in s[2].split() if '@' in p]))
    return o
def painted(v, paint):
    v = v.copy()
    for i, s in enumerate(SLOT):
        k = (v[:, 8] < 0) & (np.abs(v[:, 9:12] - np.array(s, 'f4')).max(1) < 1e-3)
        v[k, 8:12] = paint[i] if paint[i][0] < 0 else (26, *paint[i][1:])
    return v
def boat(b, lod=False, under=False, only_hull=False):
    h = mesh('hull_' + b['model'] + ('_lod' if lod else ''))
    if h is None: h = mesh('hull_' + b['model'])
    out = [h]
    if not lod:
        for k in ('glass', 'wheel', 'lever', 'tiller', 'rudder', 'prop', 'flag', 'door'):
            q = mesh(k + '_' + b['model'])
            if q is not None: out.append(q)
    if not lod and not only_hull:
        for p in b['parts']:
            n, t = p.split('@'); x, y, z, a, e = [float(q) for q in t.split(',')]
            if under and n.split('_')[0] in ('line', 'fender', 'cover'): continue
            m = mesh(n)
            if m is None: continue
            if under and n.startswith('ob_'): e = 0
            ca, sa, ce, se = math.cos(a), math.sin(a), math.cos(e), math.sin(e)
            R = np.array([[ca * ce, -sa, ca * se], [sa * ce, ca, sa * se], [-se, 0, ce]], 'f4')
            m[:, :3] = m[:, :3] @ R.T + np.array([x, y, z], 'f4'); m[:, 3:6] = m[:, 3:6] @ R.T; out.append(m)
    return painted(np.concatenate(out), b['paint'])
def shot(v, w, h, yaw, pitch, at, span, dist=None, mark=1, ss=2, water=True, sky=(.70, .78, .85)):
    """orthographic when dist is None, else from dist metres with span metres across at the middle"""
    F = np.array([-math.cos(pitch) * math.cos(yaw), -math.cos(pitch) * math.sin(yaw), -math.sin(pitch)], 'f4')
    up = np.array([0, 0, 1.]) if abs(pitch) < 1.5 else np.array([-math.cos(yaw), -math.sin(yaw), 0]) 
    R = np.cross(F, up); R /= np.linalg.norm(R); U = np.cross(R, F); W, H = w * ss, h * ss; E = np.array(at) - F * (dist or 60)
    cam = np.array([*R, *U, *F, *E, span / W if dist is None else -W * dist / span], 'f4')
    rgb = np.empty((H, W, 3), 'f4'); rgb[:] = sky; z = np.full((H, W), 1e9, 'f4')
    v = np.ascontiguousarray(v, 'f4')
    if water:
        s = 40; q = np.array([[-s, -s], [s, -s], [s, s], [-s, -s], [s, s], [-s, s]], 'f4'); wv = np.zeros((6, 12), 'f4'); wv[:, :2] = q; wv[:, 5] = 1; wv[:, 8:12] = (-1.05, .10, .22, .22); wv[:, 2] = -0.002
        L.draw(wv.ctypes.data_as(P), 6, cam.ctypes.data_as(P), W, H, rgb.ctypes.data_as(P), z.ctypes.data_as(P), 1, 0)
        z += 0  # the boat hides it
    for ps in (1, 2): L.draw(v.ctypes.data_as(P), len(v), cam.ctypes.data_as(P), W, H, rgb.ctypes.data_as(P), z.ctypes.data_as(P), ps, mark)
    rgb = rgb.reshape(h, ss, w, ss, 3).mean((1, 3)); return Image.fromarray((np.clip(rgb, 0, 1) ** (1 / 2.2) * 255).astype('u1'))
def row(b, w=300, h=190, mark=1):
    v = boat(b); u = boat(b, under=True); l = boat(b, lod=True); n = b['len']; zc = .45 + n * .02
    a = [shot(v, w, h, 0.62, 0.30, (0, 0, zc), n * 1.02, n * 2.2, mark), shot(v, w, h, -math.pi / 2, 0.02, (0, 0, zc), n * 1.06, None, mark), shot(v, w, h, -math.pi / 2, 1.57, (0, 0, 0), n * 1.06, None, mark, water=False),
         shot(v, w // 2, h, 0, 0.08, (0, 0, zc), b['beam'] * 1.7, None, mark), shot(u, w, h, 2.55, 0.62, (-n * .08, 0, .4), n * .62, n * 1.2, mark), shot(l, w, h, 0.62, 0.30, (0, 0, zc), n * 1.02, n * 2.2, mark)]
    im = Image.new('RGB', (sum(i.width for i in a), h + 14), 'white'); x = 0
    for i in a: im.paste(i, (x, 14)); x += i.width
    ImageDraw.Draw(im).text((4, 1), '%s  %.1f x %.1f m  hull %d tri, all %d, low %d' % (b['model'], n, b['beam'], len(mesh('hull_' + b['model'])) // 3, len(u) // 3, len(l) // 3), fill='black'); return im
def sheet(names, out, **k):
    V = variants(); r = [row(V[n][0], **k) for n in names if n in V]; im = Image.new('RGB', (r[0].width, sum(i.height for i in r))); y = 0
    for i in r: im.paste(i, (0, y)); y += i.height
    im.save(out, quality=88); print(out, im.size)
if __name__ == '__main__': sheet(sys.argv[2:] if len(sys.argv) > 2 else list(variants()), sys.argv[1])
