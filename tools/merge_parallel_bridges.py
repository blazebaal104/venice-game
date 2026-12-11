"""Merge parallel bridges that are really one bridge.

OSM maps a big bridge as several parallel ways (each carriageway, the pavements, the cycle lane, the People Mover
beside the road), and they share no node, so tools/place_bridges.py (which merges bridge ways that TOUCH) placed a
bridge model for each: bridges inside bridges, worst at Piazzale Roma and the Tronchetto. Same criteria as that
script, one step further: bridges whose spans run the same way (within 12 deg), side by side (their edges less than
3 m apart) and over the same stretch (overlap > 50 % of the shorter) are one physical bridge. The most important one
is kept (road over bowstring over cycleway over footway, then the longest), moved to the middle of the group and
widened to cover it; the others become comment lines, so every line keeps its number (the map editor's hb:<line> ids).

usage: python3 merge_parallel_bridges.py bridges.txt bridge_types.txt   (rewrites bridges.txt in place)"""
import math, sys, collections

bf, tf = sys.argv[1:3]
types = {}
for ln in open(tf):
    if ln.startswith('#') or not ln.strip(): continue
    p = ln.split(); types[p[0]] = dict(L=float(p[1]), W=float(p[2]))
lines = open(bf).read().split('\n')
RANK = {'liberta': 5, 'girder': 4, 'bowstring': 3, 'ribbon': 2, 'timber': 1}
MAXSY = {'liberta': 1.0, 'girder': 1.4, 'ribbon': 1.4, 'timber': 1.3, 'bowstring': 1.4}
SKIP = ('scalzi', 'guglie', 'costituzione', 'accademia')

# ---- group the lines into bridges: a modular chain _a .. _z, or one model
groups = []; cur = None
for i, l in enumerate(lines):
    if not l.startswith('bridge_'): continue
    p = l.split(); name = p[0][7:]
    x, y, rot, sx, sy, sz = map(float, p[1:7])
    fam, part = (name.rsplit('_', 1) if name.rsplit('_', 1)[-1] in ('a', 'm', 'z') and name.rsplit('_', 1)[0] in RANK else (name, None))
    if part == 'a' or part is None or cur is None or cur['fam'] != fam or abs(cur['rot'] - rot) > 0.01:
        cur = dict(fam=fam, rot=rot, idx=[], pts=[], sy=sy, sx=sx); groups.append(cur)
    cur['idx'].append(i); cur['pts'].append((x, y))
    if part in ('z', None): cur = None

def geom(g):
    fam = g['fam']; base = fam if fam in types else None
    r = math.radians(g['rot']); ux, uy = math.cos(r), math.sin(r)
    t = types.get(fam) or types.get(fam.rsplit('_', 1)[0]) or dict(L=10, W=3)
    # span: the chain's pieces sit along the axis; ends at the first/last piece +- half a nominal length
    proj = [x * ux + y * uy for x, y in g['pts']]
    half = t['L'] / 2 * g['sx'] if len(g['pts']) == 1 else t['L'] / 2 * g['sx'] * 0.5
    a, b = min(proj) - half, max(proj) + half
    c = sum(-x * uy + y * ux for x, y in g['pts']) / len(g['pts'])      # lateral position
    return dict(ux=ux, uy=uy, a=a, b=b, c=c, w=t['W'] * g['sy'], rank=RANK.get(fam, 0), len=b - a)
for g in groups: g.update(geom(g))

# ---- clusters of parallel, overlapping, side-by-side bridges
par = list(range(len(groups)))
def find(i):
    while par[i] != i: par[i] = par[par[i]]; i = par[i]
    return i
for i, g in enumerate(groups):
    if g['fam'] in SKIP: continue
    for j in range(i + 1, len(groups)):
        h = groups[j]
        if h['fam'] in SKIP: continue
        if math.dist(g['pts'][0], h['pts'][0]) > 200: continue
        dot = g['ux'] * h['ux'] + g['uy'] * h['uy']
        if abs(dot) < math.cos(math.radians(12)): continue
        # h in g's frame
        hp = [(x * g['ux'] + y * g['uy'], -x * g['uy'] + y * g['ux']) for x, y in h['pts']]
        ha = min(p[0] for p in hp) - (h['b'] - h['a'] - (max(p[0] for p in hp) - min(p[0] for p in hp))) / 2
        hb = max(p[0] for p in hp) + (h['b'] - h['a'] - (max(p[0] for p in hp) - min(p[0] for p in hp))) / 2
        hc = sum(p[1] for p in hp) / len(hp)
        ov = min(g['b'], hb) - max(g['a'], ha)
        if ov < 0.5 * min(g['len'], hb - ha): continue
        if abs(hc - g['c']) - (g['w'] + h['w']) / 2 > 3.0: continue
        par[find(j)] = find(i)
cl = collections.defaultdict(list)
for i in range(len(groups)): cl[find(i)].append(i)

merged = 0
for k, members in cl.items():
    if len(members) < 2: continue
    keep = max(members, key=lambda i: (groups[i]['rank'], groups[i]['len']))
    g = groups[keep]
    # union across the kept one's axis
    lo, hi = [], []
    for i in members:
        h = groups[i]
        hc = sum(-x * g['uy'] + y * g['ux'] for x, y in h['pts']) / len(h['pts'])
        lo.append(hc - h['w'] / 2); hi.append(hc + h['w'] / 2)
    mid = (min(lo) + max(hi)) / 2; width = max(hi) - min(lo)
    shift = mid - g['c']
    t = types.get(g['fam'])
    sy = g['sy']
    if t: sy = min(MAXSY.get(g['fam'], 1.5), max(g['sy'], width / t['W']))
    for li in g['idx']:
        p = lines[li].split()
        x, y = float(p[1]) - g['uy'] * shift, float(p[2]) + g['ux'] * shift
        lines[li] = '%s %.2f %.2f %s %s %.4f %s' % (p[0], x, y, p[3], p[4], sy, p[6])
    for i in members:
        if i == keep: continue
        for li in groups[i]['idx']:
            lines[li] = '# merged into the bridge on line %d (parallel OSM way of the same bridge): %s' % (g['idx'][0], lines[li])
            merged += 1
    print('kept %-10s line %4d at (%.0f, %.0f): %d parallel bridges merged, %.1f m wide' % (g['fam'], g['idx'][0], g['pts'][0][0], g['pts'][0][1], len(members) - 1, width))
open(bf, 'w').write('\n'.join(lines))
print('lines commented out:', merged)
