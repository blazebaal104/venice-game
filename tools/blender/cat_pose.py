"""Mosè: the poses, by hand on the model's own skeleton; the lids and ears it lacks; and what the game reads (assets/jobs/station/mose.bin, mose.jpg)
Units of the model: 100 = 46 cm; he looks along -y, x to his left, the ground at z = -48.3"""
import numpy as np, math
D = np.load('/tmp/md/cat.npz', allow_pickle=True); N = [n.replace('Character1_', '').rsplit('_', 1)[0] for n in D['names']]; ix = {n: i for i, n in enumerate(N)}; par = list(D['par']); rest = D['rest'].copy(); GZ = -48.28
# bones as frames without a scale
def ortho(M): U, _, V = np.linalg.svd(M[:3, :3]); R = np.eye(4); R[:3, :3] = U @ V; R[:3, 3] = M[:3, 3]; return R
rest = np.array([ortho(m) for m in rest]); sit = np.array([ortho(m) for m in D['sit']])
V = {}; 
for k in ('Object_8', 'Object_45', 'Object_47'): V[k] = (D[k + '_v'] + (0, 0, GZ), D[k + '_w'].copy(), D[k + '_t'], D[k + '_uv'], D[k + '_n'])
# ---- bones that are missing: the ears, the lids. Each hangs on the head
def add(name, p, at): global rest, sit; M = np.eye(4); M[:3, 3] = at; rel = np.linalg.inv(rest[ix[p]]) @ M; ix[name] = len(N); N.append(name); par.append(ix[p]); rest = np.concatenate([rest, M[None]]); sit = np.concatenate([sit, (sit[ix[p]] @ rel)[None]])
v, w, *_ = V['Object_8']; head = w[:, ix['Head']] > .5
EYE = {s: V[o][0].mean(0) for s, o in (('L', 'Object_45'), ('R', 'Object_47'))}; RAD = float(np.linalg.norm(V['Object_45'][0] - EYE['L'], axis=1).max())
for s, x in (('L', 1), ('R', -1)):
    m = head & (v[:, 0] * x > 1.5) & (v[:, 2] > 40.5); print('ear', s, m.sum(), v[m].min(0), v[m].max(0)); add('ear' + s, 'Head', (x * 7.2, v[m][:, 1].mean(), 39.5))
for s in 'LR': add('lid' + s, 'Head', EYE[s]); add('low' + s, 'Head', EYE[s])
nb = len(N)
for k in V: a, b, t, u, n = V[k]; V[k] = (a, np.hstack([b, np.zeros((len(a), nb - b.shape[1]), np.float32)]), t, u, n)
v, w, t, u, n = V['Object_8']
for s, x in (('L', 1), ('R', -1)):
    k = np.clip((v[:, 2] - 38.8) / 3.2, 0, 1) * (head & (v[:, 0] * x > 1.2)); k = k * k * (3 - 2 * k); w[:, ix['ear' + s]] += w[:, ix['Head']] * k; w[:, ix['Head']] *= 1 - k
NOTAIL = w[:, [ix[b] for b in ('Tail', 'Tail1', 'Tail2', 'Tail3', 'Tail4', 'Tail5', 'TailEnd')]].sum(1) < .3
# ---- poses: turns in the model's own axes, from the hips outwards. A pose is a dict bone -> 3x3 turn (about its own head, everything beyond it follows), and where the hips go
def rot(ax, deg): a = math.radians(deg); c, s = math.cos(a), math.sin(a); x, y, z = np.array(ax, float) / np.linalg.norm(ax); return np.array([[c + x * x * (1 - c), x * y * (1 - c) - z * s, x * z * (1 - c) + y * s], [y * x * (1 - c) + z * s, c + y * y * (1 - c), y * z * (1 - c) - x * s], [z * x * (1 - c) - y * s, z * y * (1 - c) + x * s, c + z * z * (1 - c)]])
X = lambda d: rot((1, 0, 0), d); Y = lambda d: rot((0, 1, 0), d); Z = lambda d: rot((0, 0, 1), d)
def between(a, b): a = a / np.linalg.norm(a); b = np.array(b, float); b /= np.linalg.norm(b); c = np.cross(a, b); s = np.linalg.norm(c); return np.eye(3) if s < 1e-6 else rot(c, math.degrees(math.atan2(s, a @ b)))
kids = {i: [j for j in range(nb) if par[j] == i] for i in range(nb)}
def under(i): r = [i]; [r.extend(under(j)) for j in kids[i]]; return r
class Pose:
    def __init__(s, base=None): s.M = (rest if base is None else base).copy()
    def turn(s, b, R):
        i = ix[b]; p = s.M[i][:3, 3].copy(); T = np.eye(4); T[:3, :3] = R; T[:3, 3] = p - R @ p
        for j in under(i): s.M[j] = T @ s.M[j]
        return s
    def aim(s, b, c, d): """b's own line to c's head goes along d"""; s.turn(b, between(s.M[ix[c]][:3, 3] - s.M[ix[b]][:3, 3], d)); return s
    def shift(s, d):
        for m in s.M: m[:3, 3] += d
        return s
    def at(s, b): return s.M[ix[b]][:3, 3]
    def skin(s, k):
        v, w, *_ = V[k]; A = np.einsum('bij,bjk->bik', s.M, np.linalg.inv(rest)); h = np.hstack([v, np.ones((len(v), 1))]); return np.einsum('vb,bij,vj->vi', w, A, h)[:, :3]
    def floor(s, soft=0.):
        """down until he lies on the ground"""
        q = s.skin('Object_8'); s.shift((0, 0, GZ - soft - np.percentile(q[NOTAIL, 2], .3))); return s
def legs(p, side, thigh=None, shin=None, foot=None, arm=None, fore=None, paw=None):
    n = 'Left' if side > 0 else 'Right'; m = lambda d: (d[0] * side, d[1], d[2])
    if thigh: p.aim(n + 'UpLeg', n + 'Leg', m(thigh))
    if shin: p.aim(n + 'Leg', n + 'Foot', m(shin))
    if foot: p.aim(n + 'Foot', n + 'ToeBase', m(foot))
    if arm: p.aim(n + 'Shoulder', n + 'Arm', m(arm))
    if fore: p.aim(n + 'Arm', n + 'ForeArm', m(fore))
    if paw: p.aim(n + 'ForeArm', n + 'Hand', m(paw))
TAIL = ['Tail', 'Tail1', 'Tail2', 'Tail3', 'Tail4']
def tail(p, dirs):
    for (a, b), d in zip(zip(TAIL, TAIL[1:] + ['TailEnd']), dirs): p.aim(a, b, d)
def lie(yaw=0, headx=0, neck=(0, -1, .55), hyaw=0, paws=0):
    p = Pose(); p.turn('Hips', X(-8.5))
    for b, a in (('Spine', .34), ('Spine1', .36), ('Spine2', .30)): p.turn(b, Z(yaw * a))
    c, s = math.cos(math.radians(yaw)), math.sin(math.radians(yaw)); f = lambda d: (d[0] * c - d[1] * s, d[0] * s + d[1] * c, d[2])
    for q in (1, -1):
        n = 'Left' if q > 0 else 'Right'; legs(p, q, thigh=(.42, -1, .34), shin=(.10, 1, -.28), foot=(0, -1, -.10))
        for a, b, d in ((n + 'Shoulder', n + 'Arm', (.24 * q, .95, -.12)), (n + 'Arm', n + 'ForeArm', (-.12 * q, -1, -.33)), (n + 'ForeArm', n + 'Hand', (-.12 * q, -1, -.05))): p.aim(a, b, f(tuple(Z(paws) @ np.array(d, float))))
    p.aim('Neck', 'Neck1', f(neck)); p.aim('Neck1', 'Head', f((neck[0], neck[1], neck[2] - .15))); p.turn('Head', rot(f((1, 0, 0)), headx)); p.turn('Head', Z(hyaw)); return p
def lids(p, shut):
    for s in 'LR': i = ix['Head']; R = p.M[i][:3, :3] @ rest[i][:3, :3].T; a = R @ np.array((1., 0, 0)); p.turn('lid' + s, rot(a, 100 * shut)); p.turn('low' + s, rot(a, -84 * shut))
    return p
def poses():
    P = {}
    p = lie(neck=(0, -1, .62)); tail(p, [(.35, 1, -.62), (1, .7, -.45), (1, -.2, -.22), (.7, -1, -.12), (.1, -1, -.05)]); P['sveglio'] = p.floor(2.5)
    p = lie(neck=(0, -1, -.02), headx=9); tail(p, [(.35, 1, -.62), (1, .7, -.45), (1, -.4, -.22), (.3, -1, -.12), (-.1, -1, -.05)]); P['dorme'] = lids(p.floor(2.5), 1)
    p = lie(yaw=165, neck=(.75, -.65, -.20), headx=8, hyaw=50, paws=20); tail(p, [(.5, 1, -.62), (1, .6, -.45), (1, -.3, -.22), (.8, -.9, -.12), (.2, -1, -.05)]); p.turn('Hips', Y(0)); P['ciambella'] = lids(p.floor(2.5), 1)
    p = Pose(sit); P['seduto'] = p.floor()
    p = Pose(); p.turn('Hips', X(30))
    for b, a in (('Spine', 4), ('Spine1', -8), ('Spine2', -10)): p.turn(b, X(a))
    for q in (1, -1): legs(p, q, thigh=(.1, -.45, -1), shin=(.05, .75, -1), foot=(0, -.30, -1), arm=(.25, .35, -.6), fore=(.05, -1, -.28), paw=(0, -1, -.06))
    p.aim('Neck', 'Neck1', (0, -1, .35)); p.aim('Neck1', 'Head', (0, -1, .55)); p.turn('Head', X(-14)); tail(p, [(0, .7, .7), (0, .5, 1), (0, .1, 1), (0, -.3, 1), (0, -.5, 1)]); P['stira'] = p.floor()
    return P
