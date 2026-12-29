"""The movements of tools/town/clips.py laid on the two skeletons of the crowd (Rocketbox man and woman): every frame as 22 turns and places, the feet where the clip had them.
Used by crowd.py. The clips give the movement; what is fitted here: the length of the limbs, the steps of the bridges (lower and longer than the clip's: the feet follow, by IK), the seat's height."""
import numpy as np
J = ['Pelvis', 'Spine', 'Spine1', 'Spine2', 'Neck', 'Head'] + [s + b for s in ('L ', 'R ') for b in ('Clavicle', 'UpperArm', 'Forearm', 'Hand', 'Thigh', 'Calf', 'Foot', 'Toe0')]
PAR = [-1, 0, 1, 2, 3, 4] + [3, 6, 7, 8, 0, 10, 11, 12] + [3, 14, 15, 16, 0, 18, 19, 20]
MIX = ['Hips', 'Spine', 'Spine1', 'Spine2', 'Neck', 'Head'] + [s + b for s in ('Left', 'Right') for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase')]
N = len(J); FPS = 15.0; SEAT = 0.46; RISE = 0.15; TREAD = 0.287
qn = lambda q: q / np.maximum(1e-9, np.linalg.norm(q, axis=-1, keepdims=True))
def qm(a, b): w, x, y, z = np.moveaxis(a, -1, 0); W, X, Y, Z = np.moveaxis(b, -1, 0); return np.stack([w*W-x*X-y*Y-z*Z, w*X+x*W+y*Z-z*Y, w*Y-x*Z+y*W+z*X, w*Z+x*Y-y*X+z*W], -1)
def qc(a): return a * np.array([1, -1, -1, -1.0])
def qr(q, v): t = 2 * np.cross(q[..., 1:], v); return v + q[..., :1] * t + np.cross(q[..., 1:], t)
def between(a, b): a = qn(a); b = qn(b); c = np.cross(a, b); return qn(np.concatenate([1 + (a * b).sum(-1, keepdims=True), c], -1))
def axis(a, ang): a = np.asarray(a, float); ang = np.asarray(ang, float)[..., None]; return np.concatenate([np.cos(ang / 2), np.sin(ang / 2) * a], -1)
def slerp(a, b, t): d = (a * b).sum(-1, keepdims=True); b = np.where(d < 0, -b, b); return qn(a + (b - a) * np.asarray(t)[..., None] if np.ndim(t) else a + (b - a) * t)
class Body:
    def __init__(s, rest): s.rest = rest; s.leg = np.linalg.norm(rest[10] - rest[11]) + np.linalg.norm(rest[11] - rest[12]); s.ankle = rest[12][2]
class Clip:
    def __init__(s, z, name, a=0, b=None, body=None):
        k = name.replace(' ', '_'); names = list(z['bones']); ix = [names.index(m) for m in MIX]; q = z[k + '.q'].astype(float)[a:b][:, ix]; p = z[k + '.p'].astype(float)[a:b][:, ix]; r = z[k + '.rest'].astype(float)[ix]; s.B = body
        rb = body.rest; al = np.tile([1.0, 0, 0, 0], (N, 1))
        for i, c in ((7, 8), (8, 9), (15, 16), (16, 17), (10, 11), (11, 12), (18, 19), (19, 20)): al[i] = between(rb[c] - rb[i], r[c] - r[i])
        al[9] = al[8]; al[17] = al[16]
        s.q = qn(qm(q, al[None])); leg = np.linalg.norm(r[10] - r[11]) + np.linalg.norm(r[11] - r[12]); k = body.leg / leg; s.k = k
        o = p[0, 0].copy(); o[2] = 0; s.root = (p[:, 0] - o) * k; s.root[:, 2] = rb[0][2] + (p[:, 0, 2] - r[0][2]) * k; s.foot = (p[:, [12, 20]] - o) * k; s.foot[..., 2] = rb[12][2] + (p[:, [12, 20], 2] - r[12][2]) * k
        s.fps = 30.0
    n = property(lambda s: len(s.q))
    def fk(s):
        P = np.zeros((s.n, N, 3)); P[:, 0] = s.root
        for j in range(1, N): P[:, j] = P[:, PAR[j]] + qr(s.q[:, PAR[j]], np.broadcast_to(s.B.rest[j] - s.B.rest[PAR[j]], (s.n, 3)))
        return P
    def legs(s, target, keep=True):
        """both ankles brought to [target] (frames, 2, 3), the knees bending the way they did"""
        for side, (t, c, f) in enumerate(((10, 11, 12), (18, 19, 20))):
            P = s.fk(); h, k, a = P[:, t], P[:, c], P[:, f]; g = target[:, side]; l1 = np.linalg.norm(s.B.rest[t] - s.B.rest[c]); l2 = np.linalg.norm(s.B.rest[c] - s.B.rest[f]); d = g - h; D = np.linalg.norm(d, axis=-1); D = np.minimum(D, (l1 + l2) * 0.9995); u = qn(d)
            pole = k - (h + a) / 2; pole = pole - (pole * qn(a - h)).sum(-1, keepdims=True) * qn(a - h); fwd = qr(s.q[:, 0], np.broadcast_to([0, -1.0, 0], (s.n, 3))); pole = qn(pole + fwd * 0.02); pole = qn(pole - (pole * u).sum(-1, keepdims=True) * u)
            x = (l1 * l1 - l2 * l2 + D * D) / (2 * D); y = np.sqrt(np.maximum(0, l1 * l1 - x * x)); K = h + u * x[:, None] + pole * y[:, None]; G = h + u * D[:, None]
            s.q[:, t] = qn(qm(between(k - h, K - h), s.q[:, t])); P = s.fk(); s.q[:, c] = qn(qm(between(P[:, f] - P[:, c], G - P[:, c]), s.q[:, c]))
    def arm(s, side, hand, elbow=(0.3, 0.2, -1.0), w=1.0, frame=None, palm=None):
        """a hand held at [hand] (from the chest's middle, in the way the hips face), [w] of the way there"""
        a, f, h = (7, 8, 9) if side == 0 else (15, 16, 17); P = s.fk(); hd = np.array([1.0, 0, 0, 0]); base = (P[:, 7] + P[:, 15]) / 2; yaw = s.q[:, 0].copy(); yaw[:, 1:3] = 0; yaw = qn(yaw)
        g = base + qr(yaw, np.broadcast_to(np.asarray(hand, float), (s.n, 3))) if np.ndim(hand) == 1 else base + qr(yaw, hand); q0 = s.q[:, [a, f, h]].copy(); S = P[:, a]; d = g - S; l1 = np.linalg.norm(s.B.rest[a] - s.B.rest[f]); l2 = np.linalg.norm(s.B.rest[f] - s.B.rest[h]); D = np.clip(np.linalg.norm(d, axis=-1), 0.05, (l1 + l2) * 0.99); u = qn(d)
        e = np.asarray(elbow, float) * ([1, 1, 1] if side == 0 else [-1, 1, 1]); pole = qr(yaw, np.broadcast_to(e, (s.n, 3))); pole = qn(pole - (pole * u).sum(-1, keepdims=True) * u); x = (l1 * l1 - l2 * l2 + D * D) / (2 * D); y = np.sqrt(np.maximum(0, l1 * l1 - x * x)); K = S + u * x[:, None] + pole * y[:, None]; G = S + u * D[:, None]
        s.q[:, a] = qn(qm(between(P[:, f] - S, K - S), s.q[:, a])); P = s.fk(); s.q[:, f] = qn(qm(between(P[:, h] - P[:, f], G - P[:, f]), s.q[:, f])); s.q[:, h] = s.q[:, f]
        w = np.broadcast_to(np.asarray(w, float), (s.n,)); 
        for i, j in enumerate((a, f, h)): s.q[:, j] = slerp(q0[:, i], s.q[:, j], w)
    def resample(s, seconds=None, loop=False, fps=FPS):
        T = (s.n - 1) / s.fps; n = max(2, int(round(T * fps)) + 1); t = np.linspace(0, s.n - 1, n); i = np.minimum(t.astype(int), s.n - 2); f = t - i; r = Clip.__new__(Clip); r.B = s.B; r.k = s.k; r.fps = (n - 1) / T
        r.q = np.stack([slerp(s.q[i, j], s.q[i + 1, j], f) for j in range(N)], 1); L = lambda v: v[i] + (v[i + 1] - v[i]) * f.reshape((-1,) + (1,) * (v.ndim - 1)); r.root = L(s.root); r.foot = L(s.foot); return r
    def close(s, m):
        """the end led back into the beginning over the last [m] frames: a loop without a jump"""
        for i in range(m): t = (i + 1) / m; t = t * t * (3 - 2 * t); k = s.n - m + i; s.q[k] = slerp(s.q[k], s.q[0], t); s.root[k] += (s.root[0] - s.root[k]) * t; s.foot[k] += (s.foot[0] - s.foot[k]) * t
        return s
    def face(s, yaw):
        q = np.tile(axis([0, 0, 1], yaw), (s.n, 1)) if np.ndim(yaw) == 0 else axis([0, 0, 1], yaw); s.q = qm(np.repeat(q[:, None], N, 1), s.q); s.root = qr(q, s.root); s.foot = np.stack([qr(q, s.foot[:, 0]), qr(q, s.foot[:, 1])], 1); return s
def heading(c):
    f = qr(c.q[:, 0], np.broadcast_to([0, -1.0, 0], (c.n, 3))); return np.unwrap(np.arctan2(f[:, 0], -f[:, 1]))
def build(z, body):
    """name -> (Clip in place, loop, travel of the root per frame or None, metres (cycles) of a cycle)"""
    out = {}
    def cycle(name, src, sx=1.0, sz=None):
        c = Clip(z, src, body=body); T = c.n - 1; d = c.root[-1] - c.root[0]; r = np.linspace(0, 1, c.n)[:, None]; rr = r * d
        if sz is not None:   # the bridges' steps
            run = -d[1]; up = d[2]; kx = 2 * TREAD / run; kz = np.sign(up) * 2 * RISE / up
            h0 = body.rest[0][2]; a0 = body.ankle
            base = np.minimum(c.foot[:, 0, 2], c.foot[:, 1, 2]).min() - a0
            c.foot[..., 1] *= kx; c.root[:, 1] *= kx; ramp = (r * up)[:, 0]; c.foot[..., 2] = a0 + (c.foot[..., 2] - a0 - base) * kz; c.root[:, 2] = c.root[:, 2] - ramp - base * 0.5 + ramp * kz
            dn = c.root[:, 2] - ramp * kz; c.root[:, 2] = ramp * kz + dn - dn.mean() + h0 * 0.965
            c.legs(c.foot); d = np.array([0, d[1] * kx, 2 * RISE * np.sign(up)]); rr = r * d
        c.root -= rr; c.foot -= rr[:, None]; c.root[:, :2] -= c.root[:, :2].mean(0); c.close(3) if sz is None else None; c = c.resample(); ground(c) if sz is None and name != 'run' else None; out[name] = (c, 1, None, abs(d[1])); return c
    def like(c, w, name):
        """another walk brought to the first one's stride and frames, the feet on the ground"""
        n = w.n; t = np.linspace(0, c.n - 1, n); i = np.minimum(t.astype(int), c.n - 2); f = t - i; c.q = np.stack([slerp(c.q[i, j], c.q[i + 1, j], f) for j in range(N)], 1); L = lambda v: v[i] + (v[i + 1] - v[i]) * f.reshape((-1,) + (1,) * (v.ndim - 1)); c.root = L(c.root); c.foot = L(c.foot); c.fps = w.fps
        P = c.fk(); mine = P[:, [12, 20]].copy(); his = w.fk()[:, [12, 20]]
        # the same moment of the step: by the left foot's way
        k = min(range(n - 1), key=lambda s: ((np.roll(mine[:-1, 0, 1], s) - his[:-1, 0, 1]) ** 2).sum()); roll = lambda v: np.concatenate([np.roll(v[:-1], k, 0), np.roll(v[:-1], k, 0)[:1]]); c.q = roll(c.q); c.root = roll(c.root); c.foot = his.copy(); c.foot[..., 0] = his[..., 0] * .72; c.legs(c.foot); out[name] = (c, 1, None, out['walk'][3]); return c
    def ground(c):
        P = c.fk(); m = np.minimum(np.minimum(P[:, 12, 2], P[:, 20, 2]) - body.ankle, np.minimum(P[:, 13, 2], P[:, 21, 2]) - body.rest[13][2]); c.root[:, 2] -= m
    def still(name, src, a=0, b=None, loop=1, m=12, slow=1.0, feet=True):
        c = Clip(z, src, a, b, body); c.fps *= slow; c.root[:, :2] -= c.root[:, :2].mean(0) if loop else c.root[0, :2]; 
        if loop: c.close(m)
        c = c.resample(); ground(c) if feet else None; out[name] = (c, loop, None, 0.0); return c
    cycle('walk', 'Standard Walk'); cycle('run', 'Running'); cycle('up', 'Ascending Stairs', sz=1); cycle('down', 'Descending Stairs', sz=1)
    like(cycle('walkf', 'Female Walk'), out['walk'][0], 'walkf')
    still('idle', 'Idle', 0, 300); still('bored', 'Bored', 0, 240); still('look', 'Look Around'); still('talk', 'Talking'); still('argue', 'Standing Arguing', 0, 260); still('phone', 'Talking On A Cell Phone', 300, 480); still('text', 'Texting While Standing', 120, 300); still('think', 'Thinking')
    still('wave', 'Waving Gesture', loop=0); still('nod', 'Acknowledging', loop=0); still('hold', 'Holding Idle'); still('shrug', 'Shrugging', loop=0); still('pick', 'Picking Up', 0, 288, 0); still('dismiss', 'Dismissing Gesture', loop=0)
    still('turnl', 'Left Turn', loop=0); still('turnr', 'Right Turn', loop=0)
    for n in ('turnl', 'turnr'):       # the turn itself is the instance's: here only what the feet do meanwhile
        c = out[n][0]; h = heading(c); c.face(-(h - h[0]))
        P = c.fk(); c.root[:, :2] -= np.linspace(0, 1, c.n)[:, None] * (c.root[-1, :2] - c.root[0, :2]); out[n] = (c, 0, (h - h[0]), float(h[-1] - h[0]))
    # sitting: the hips on the seat, the feet on the ground
    def seat(name, src, a=0, b=None, loop=1, move=False):
        c = Clip(z, src, a, b, body); sitf = -1 if src == 'Stand To Sit' else 0; o = c.root[sitf].copy()
        if loop: c.close(12)
        want = SEAT + 0.105; c = c.resample(); dz = c.root[sitf, 2] - want; h0 = c.root[:, 2].copy(); st = out['idle'][0].root[0, 2]
        k = np.clip((st - c.root[:, 2]) / max(0.05, st - c.root[sitf, 2]), 0, 1) if move else np.ones(c.n); g = c.fk()[:, [12, 20]].copy(); g[..., 2] = np.maximum(g[..., 2], body.ankle); g[..., 2] -= np.minimum(g[..., 2].min(1, keepdims=True) - body.ankle, 9); c.root[:, 2] -= dz * k; g[..., 1] += 0
        c.legs(g); s = c.root[sitf, :2].copy(); c.root[:, :2] -= s; out[name] = (c, loop, None, 0.0); return c
    seat('sitdown', 'Stand To Sit', loop=0, move=True); seat('situp', 'Sit To Stand', loop=0, move=True); seat('sit', 'Sitting Idle'); seat('sit2', 'Sitting'); seat('sitpoint', 'Sitting And Pointing')
    # from standing into the walk and back: with how far they have come at every frame
    for name, src in (('start', 'Female Start Walking'), ('stop', 'Female Stop Walking')):
        c = Clip(z, src, body=body); tr = -(c.root[:, 1] - c.root[0, 1]); tr = np.maximum.accumulate(tr); c.root[:, 1] += tr; c.foot[..., 1] += tr[:, None]; e = 0 if name == 'start' else -1; c.root[:, 0] -= c.root[e, 0]; r = np.interp(np.linspace(0, c.n - 1, max(2, int(round((c.n - 1) / 30 * FPS)) + 1)), np.arange(c.n), tr); c = c.resample(); ground(c); out[name] = (c, 0, r, float(tr[-1]))
    import copy
    def also(name, src, f):
        c, l, r, d = out[src]; c = copy.deepcopy(c)
        if src == 'idle' and name in ('idleu', 'idlet', 'idlep', 'idlev', 'idlec'): m = 61; c.q = c.q[:m]; c.root = c.root[:m]; c.foot = c.foot[:m]; c.close(12)
        f(c); out[name] = (c, l, r, d)
    um = lambda c: c.arm(1, (-0.17, -0.27, -0.13), (0.35, 0.35, -1)); 
    for a in ('walk', 'up', 'down', 'idle', 'start', 'stop', 'turnl', 'turnr'): also(a + 'u', a, um)
    def photo(c): c.arm(1, (-0.055, -0.36, 0.09), (0.9, 0.1, -1)); c.arm(0, (0.055, -0.36, 0.09), (0.9, 0.1, -1))
    also('photo', 'idle', photo)
    def cup(at, side=1):      # a cup that goes to the mouth and back, the arm between two of its places
        def f(c):
            t = np.arange(c.n) / c.fps; T = (c.n - 1) / c.fps; u = np.zeros(c.n); 
            for s0 in np.arange(1.2, T - 3.2, 5.2): x = t - s0; u = np.maximum(u, np.clip(x / 0.9, 0, 1) * np.clip((2.6 - x) / 0.9, 0, 1) * (x > 0) * (x < 2.6))
            u = u * u * (3 - 2 * u); lo = np.array(at); hi = np.array((-0.02, -0.20, 0.10)); h = lo + (hi - lo) * u[:, None]; h[:, 1] -= 0.10 * np.sin(np.pi * u); c.arm(side, h, (0.6, 0.2, -1))
        return f
    still('drink', 'Drinking', 0, 260); also('sitdrink', 'sit', cup((-0.13, -0.36, -0.30))); still('point', 'Pointing Gesture', loop=0); still('lean', 'Leaning')
    def eat(c): t = np.arange(c.n) / c.fps; w = 2 * np.pi * np.round((c.n - 1) / c.fps / 3.4) / ((c.n - 1) / c.fps); u = np.clip(np.sin(w * t) * 1.3 - 0.1, 0, 1); lo = np.array((-0.10, -0.40, -0.34)); hi = np.array((-0.02, -0.19, 0.06)); c.arm(1, lo + (hi - lo) * u[:, None], (0.6, 0.2, -1)); c.arm(0, (0.17, -0.38, -0.34), (0.6, 0.2, -1))
    also('siteat', 'sit2', eat)
    def tray(c): c.arm(0, (0.24, -0.26, -0.12), (0.5, 0.3, -1))
    [also(a + 't', a, tray) for a in ('idle', 'walk', 'start', 'stop', 'turnl', 'turnr')]
    def push(c): c.arm(0, (0.20, -0.40, -0.34), (0.5, 0.3, -1)); c.arm(1, (-0.20, -0.40, -0.34), (0.5, 0.3, -1))
    def sweep(c):         # both hands on one stick, to and fro
        t = np.arange(c.n) / (c.n - 1); k = 9; w = np.sin(2 * np.pi * k * t); f = np.cos(2 * np.pi * k * t); h = np.stack([-.10 + .17 * w, -.36 + .03 * f, np.full(c.n, -.30)], 1); c.arm(1, h, (.6, .3, -1)); c.arm(0, h + [.0, -.02, .26], (.7, .2, -1)); q = axis([0, 0, 1], .20 * w); c.q[:, 1:10] = qm(np.repeat(q[:, None], 9, 1), c.q[:, 1:10]) * 0 + c.q[:, 1:10]
    also('sweep', 'idle', sweep)
    def carry(c): c.arm(0, (0.19, -0.36, -0.30), (0.6, 0.35, -1)); c.arm(1, (-0.19, -0.36, -0.30), (0.6, 0.35, -1))
    [also(a + 'c', a, carry) for a in ('idle', 'walk', 'start', 'stop', 'turnl', 'turnr', 'up', 'down')]
    def pull(c): c.arm(1, (-0.27, 0.30, -0.60), (0.5, 1.0, -0.2))        # a suitcase behind
    [also(a + 'v', a, pull) for a in ('idle', 'walk', 'start', 'stop', 'turnl', 'turnr', 'up', 'down')]
    [also(a + 'p', a, push) for a in ('idle', 'walk', 'up', 'down', 'start', 'stop', 'turnl', 'turnr')]
    return out
