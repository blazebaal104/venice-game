"""The LOD inventory: every landmark's triangles at full detail and at its far LOD, the fish meshes' three LODs
(from the LogicTests' numbers), written as docs/lod.md's table.  python3 tools/lod_report.py"""
import os, struct, zlib, glob
D = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'assets', 'landmarks')
def tris(p):
    raw = zlib.decompress(open(p, 'rb').read()); return struct.unpack('>i', raw[:4])[0] // 3
names = []
for line in open(os.path.join(D, 'landmarks.txt')):
    p = line.split()
    if not p or p[0].startswith('#') or p[0].startswith('z_'): continue
    names.append(p[0])
rows = []; tf = tl = 0
for n in sorted(set(names)):
    f = os.path.join(D, n + '.mesh'); l = os.path.join(D, n + '_lod.mesh')
    if not os.path.exists(f): continue
    a = tris(f); b = tris(l) if os.path.exists(l) else None
    tf += a; tl += b if b is not None else a
    rows.append('| %s | %d | %s | %s |' % (n, a, b if b is not None else '—', ('%.0f%%' % (100.0 * b / a)) if b else '—'))
print('| Landmark | Full | LOD | LOD / full |\n|---|---|---|---|')
print('\n'.join(rows))
print('| **all** | **%d** | **%d** | **%.0f%%** |' % (tf, tl, 100.0 * tl / tf))
