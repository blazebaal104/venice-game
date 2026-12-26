"""Builds the boats of fleet.py: the meshes of every part, both levels of detail, the lid over the open hull and the layout line.
  python3 tools/boats/make.py [model ...]        (all of them without names)"""
import sys, os, math
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import kit, fit
from kit import *
OUT = os.path.join(HERE, '../../app/src/main/assets/boats/parts'); LAY = os.path.join(HERE, 'layout')
MOVING = ('wheel', 'lever', 'tiller', 'rudder', 'prop', 'flag', 'door')
class Lay:
    """where people and things are aboard (the format agreed on the agents' board)"""
    def __init__(s): s.k = []; s.max = None
    def f(s, *a): return ','.join(('%.3f' % x).rstrip('0').rstrip('.') if isinstance(x, (int, float)) else str(x) for x in a)
    def add(s, k, *a): s.k.append('%s=%s' % (k, s.f(*a)))
    def helm(s, kind, p, yaw=0.): s.add('helm', kind, *p, yaw)
    def wheel(s, p, R, tilt): s.add('wheel', *p, R, tilt)
    def tiller(s, a, b): s.add('tiller', *a, *b)
    def oar(s): s.add('oar', 1)
    def row(s, q, k, floor, dy=.55, dx=.22):
        """whoever rows, on his feet: the floor under him and the mouth of the forcola (its foot at q, size k) his oar turns in. Without it the boat never leaves its mooring"""
        px, py, pz = q[0] + .12 * k, q[1], q[2] + .19 * k; s.add('row', px - dx, py + dy, floor, px, py, pz)
    def lever(s, p): s.add('lever', *p)
    def horn(s, p): s.add('horn', *p)
    def seat(s, x, y, z, zf, yaw=0., kind='bench'): s.add('seat', x, y, z, zf, yaw, kind)
    def stand(s, x, y, z, yaw=0.): s.add('stand', x, y, z, yaw)
    def board(s, x, y, z): s.add('board', x, y, z)
    def walk(s, x0, y0, x1, y1): s.add('walk', x0, y0, x1, y1)
    def motor(s, p): s.add('motor', *p)
    def prop(s, p): s.add('prop', *p)
    def line(s, model): return '%s max=%d %s' % (model, s.max or 1 + sum(k.startswith(('seat', 'stand')) for k in s.k), ' '.join(s.k))
def lid(h, s0, s1, dz=.03):
    m = Made(); S = h.st(s0, s1, 14); m.grid([[h.pt(s, 1., ins=h.th, side=-1) - v(0, 0, dz), h.pt(s, 1., ins=h.th, side=1) - v(0, 0, dz)] for s in S], BLACK); return m
def make(name, fn, paints=None, out=OUT):
    r = {}; os.makedirs(out, exist_ok=True); os.makedirs(LAY, exist_ok=True)
    for lod in (0, 1, 2):
        kit.LOD = lod; m = Made(); lay = Lay(); info = fn(m, lay) or {}
        if lod: 
            m.t = {'hull': [t for k in ('hull', 'glass') + MOVING for t in m.t.get(k, [])]}
            r['low' if lod == 1 else 'far'] = save('%s/hull_%s_%s.mesh' % (out, name, 'lod' if lod == 1 else 'far'), m.verts('hull', rays=48, grime=info.get('grime', .25)))
            c = info.get('cover')
            if c and lod == 1: q = Made(); c(q); r['cover_low'] = save('%s/cover_%s.mesh' % (out, name), q.verts('hull', rays=24))
        else:
            sh = m.soup([k for k in m.t if k not in ('glass', 'prop')])
            for k in ('hull', 'glass') + MOVING:
                f = '%s/%s_%s.mesh' % (out, k, name)
                if m.t.get(k): r[k] = save(f, m.verts(k, sh, grime=info.get('grime', .25) if k == 'hull' else 0))
                elif os.path.exists(f): os.remove(f)
            if info.get('lid'): save('%s/deck_%s.mesh' % (out, name), lid(*info['lid']).verts('hull', rays=1))
            # the floor under the feet of who sits at the helm: read off the finished boat
            q = m.soup([k for k in m.t if k not in ('glass', 'prop', 'wheel', 'lever', 'tiller')]).reshape(-1, 9).astype('f4').copy(order='C'); kit.AO.setup(fp(q), len(q))
            for i, a in enumerate(lay.k):
                w = a.split('=')[1].split(',')
                if a.startswith('helm=sit') and len(w) == 5:
                    x, y, z = (float(t) for t in w[1:4]); best = []
                    for dx in (.42, .50, .58):
                        o = np.array([[x + dx, y, z + .05]], 'f4'); d = np.array([[0, 0, -1]], 'f4'); t = np.zeros(1, 'f4'); h_ = np.zeros(1, 'i4'); kit.AO.cast(fp(o), fp(d), 1, 5., fp(t), h_.ctypes.data_as(kit.IP)); best.append(z + .05 - float(t[0]))
                    lay.k[i] = a + ',%.3f' % sorted(best)[1]
            open('%s/%s.txt' % (LAY, name), 'w').write(lay.line(name) + '\n')
    kit.LOD = 0; print(name, r); return r
if __name__ == '__main__':
    import fleet
    for n in sys.argv[1:] or fleet.BOATS: make(n, fleet.BOATS[n])
    # one file for the game: our lines, and whatever else is in it already
    f = os.path.join(OUT, '../layout.txt'); old = open(f).read().splitlines() if os.path.exists(f) else ['# where everything is aboard, a line a model (tools/boats/README.md)']
    ours = {n: open('%s/%s.txt' % (LAY, n)).read().strip() for n in fleet.BOATS if os.path.exists('%s/%s.txt' % (LAY, n))}; keep = [l for l in old if l.split(' ')[0] not in ours]; open(f, 'w').write('\n'.join(keep + [ours[n] for n in sorted(ours)]) + '\n')
