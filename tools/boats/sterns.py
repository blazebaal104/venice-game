#!/usr/bin/env python3
"""The sterns of the boats one can own, put right for the trim tabs (core/TrimTabs). Run once from the repository's root; running it again changes nothing.
 - the bathing ladders hung down into the water, always, a hand's breadth behind the transom: they are telescoped up, as one sails with them (and the port tab has its place);
 - the Albatro had two plates modelled floating in the air where its tabs would be: off (the workshop fits real ones);
 - the Topa's transom had a triangular hole from the bottom up to half its height: closed."""
import struct, sys, zlib
import numpy as np
A = 'app/src/main/assets/'
def load(p):
    b = zlib.decompress(open(A + p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]
    return np.frombuffer(b, '>f4', count=n * 12, offset=4).astype('f4').reshape(-1, 3, 12).copy()
def save(p, t): v = t.reshape(-1, 12); open(A + p, 'wb').write(zlib.compress(struct.pack('>i', len(v)) + v.astype('>f4').tobytes(), 9)); print('  written', p, len(v) // 3, 'triangles')
def pieces(t):
    key = {}; par = []; ids = []
    def f(i):
        while par[i] != i: par[i] = par[par[i]]; i = par[i]
        return i
    for tr in np.round(t[:, :, :3], 4):
        k = []
        for v in tr:
            q = tuple(v)
            if q not in key: key[q] = len(par); par.append(len(par))
            k.append(key[q])
        for a in k[1:]: par[f(a)] = f(k[0])
        ids.append(k[0])
    return np.array([f(i) for i in ids])
# file: how the ladder is told apart (x aft of, y from, y to), from which height down it slides, where its foot ends, metres; the starter's file is in units of its own
LADDER = {'boat.mesh': (.012, .38, .59, .382, .13), 'dealer/boats/selemar570.mesh': (.23, .53, .77, .40, .14), 'dealer/boats/adriatic195.mesh': (.23, .53, .77, .40, .14), 'dealer/boats/shadow19.mesh': (.21, .58, .84, .40, .14)}
for p, (xa, ya, yb, top, foot) in LADDER.items():
    t = load(p); own = p == 'boat.mesh'; kx, ky, kz = (.75, .75 * 1.32, .75) if own else (1, 1, 1); lo = 0 if own else t[:, :, 0].min()
    c = pieces(t); legs = []
    for k in set(c):
        q = t[c == k]; a = q[:, :, :3].min((0, 1)) * (kx, ky, kz); b = q[:, :, :3].max((0, 1)) * (kx, ky, kz)
        if a[0] - lo > -.09 and b[0] - lo < xa and a[1] > ya and b[1] < yb and a[2] < top: legs.append((k, a[2], b[2]))
    low = min(l[1] for l in legs)
    if low > 0: print(p, 'ladder already up'); continue
    s = (top - foot) / (top - low)
    for k, a, b in legs:
        m = c == k; z = t[m][:, :, 2] * kz
        if b - a < .05: z = z + (top - (top - (a + b) / 2) * s) - (a + b) / 2       # a rung keeps its shape
        else: z = np.where(z < top, top - (top - z) * s, z)
        q = t[m]; q[:, :, 2] = z / kz; t[m] = q
    print(p, len(legs), 'pieces, foot %.2f -> %.2f' % (low, foot)); save(p, t)
p = 'dealer/boats/albatro28race.mesh'; t = load(p); lo = t[:, :, 0].min(); c = pieces(t); off = np.zeros(len(t), bool)
for k in set(c):
    q = t[c == k][:, :, :3]; a = q.min((0, 1)); b = q.max((0, 1))
    if a[2] > -.08 and b[2] < -.05 and b[0] - lo < .34: off |= c == k
print(p, off.sum(), 'triangles of plates in the air')
if off.any(): save(p, t[~off])
p = "dealer/boats/topa.mesh"; t = load(p); lo = t[:, :, 0].min(); green = (-1.92, .03, .20, .13)
x = lo + .0705
have = (abs(t[:, :, 0] - x) < 1e-4).all(1).sum()
if have: print(p, 'already closed')
else:
    v = np.zeros((1, 3, 12), 'f4'); v[0, :, :3] = [(x, -.68, -.021), (x, 0, .46), (x, .68, -.021)]; v[0, :, 3] = -1; v[0, :, 8:12] = green; print(p, 'closed, colour', green); save(p, np.concatenate([t, v]))
