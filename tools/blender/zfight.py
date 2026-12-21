"""Z-fighting fixer for the exported game meshes (pos3 nrm3 uv2 code rgb3 per vertex, 3 vertices a triangle).

The game draws landmarks with face culling off, so any two faces lying in the same plane (or within a few mm of it)
and overlapping on screen fight for the pixel and flicker: glass flush with its frame, a decal on a deck, the back of a
sign pressed on a wall, a box standing on a floor. This finds every such pair and resolves it:
  - facing opposite ways (two surfaces in contact: a box's bottom on the deck, a sign's back on the wall): the smaller
    triangle is hidden inside the contact anyway -> dropped
  - facing the same way (a layer on a layer: glass in a frame, text on a panel, a pad on the deck): the smaller one is
    the detail -> lifted off along its normal to MIN_GAP, stacked layers one above the other
  fix(arr) -> arr"""
import numpy as np

NEAR = 0.008        # closer than this (m) counts as the same plane
MIN_GAP = 0.013     # what a lifted layer is moved out to (24-bit depth with the game's 0.3 m near plane resolves ~2 mm at 100 m)

def _inside(p, a, b, c, eps=1e-6):
    """points p (k,2) inside triangle a b c (2,) each, strictly"""
    def cross(o, u, v): return (u[..., 0] - o[..., 0]) * (v[..., 1] - o[..., 1]) - (u[..., 1] - o[..., 1]) * (v[..., 0] - o[..., 0])
    d1 = cross(a, b, p); d2 = cross(b, c, p); d3 = cross(c, a, p)
    neg = (d1 < -eps) | (d2 < -eps) | (d3 < -eps); pos = (d1 > eps) | (d2 > eps) | (d3 > eps)
    return ~(neg & pos)

def fix(arr, verbose=True):
    a = arr.copy()
    n = len(a) // 3
    P = a[:, 0:3].reshape(n, 3, 3).astype(np.float64)
    e1 = P[:, 1] - P[:, 0]; e2 = P[:, 2] - P[:, 0]
    cr = np.cross(e1, e2); area = np.linalg.norm(cr, axis=1) * 0.5
    ok = area > 1e-8
    N = np.zeros_like(cr); N[ok] = cr[ok] / (2 * area[ok])[:, None]
    # canonical direction: flip so the largest component is positive
    big = np.argmax(np.abs(N), axis=1); sgn = np.sign(N[np.arange(n), big]); sgn[sgn == 0] = 1
    Nc = N * sgn[:, None]
    d = np.einsum('ij,ij->i', Nc, P[:, 0])
    key_n = np.round(Nc * 40).astype(np.int64)            # ~1.4 degrees
    order = np.lexsort((d, key_n[:, 2], key_n[:, 1], key_n[:, 0]))
    drop = np.zeros(n, bool); lift = np.zeros(n)
    i = 0; groups = 0; pairs = 0
    kn = key_n[order]
    while i < n:
        j = i + 1
        while j < n and (kn[j] == kn[i]).all(): j += 1
        idx = order[i:j]; idx = idx[ok[idx]]
        i = j
        if len(idx) < 2: continue
        # within one normal bucket: runs of planes closer than NEAR
        dd = d[idx]; s = np.argsort(dd); idx = idx[s]; dd = dd[s]
        cut = np.where(np.diff(dd) > NEAR)[0] + 1
        for g in np.split(np.arange(len(idx)), cut):
            if len(g) < 2: continue
            gi = idx[g]
            if dd[g].max() - dd[g].min() > NEAR * 4: pass
            groups += 1
            # 2D frame on the plane
            nrm = Nc[gi[0]]; u = np.cross(nrm, [0, 0, 1.0] if abs(nrm[2]) < 0.9 else [1.0, 0, 0]); u /= np.linalg.norm(u); v = np.cross(nrm, u)
            T = P[gi]; U = np.stack([T @ u, T @ v], -1)        # (m,3,2)
            lo = U.min(1); hi = U.max(1)
            m = len(gi)
            # pairwise bbox overlap (blocks to bound memory)
            for b0 in range(0, m, 512):
                bl = slice(b0, min(m, b0 + 512))
                ov = (lo[bl, None, 0] < hi[None, :, 0] - 1e-4) & (hi[bl, None, 0] > lo[None, :, 0] + 1e-4) & \
                     (lo[bl, None, 1] < hi[None, :, 1] - 1e-4) & (hi[bl, None, 1] > lo[None, :, 1] + 1e-4)
                ia, ib = np.nonzero(ov); ia = ia + b0
                keep = ia < ib; ia = ia[keep]; ib = ib[keep]
                if len(ia) == 0: continue
                # real overlap: sample points of each inside the other
                def samples(k):
                    t = U[k]; c = t.mean(1, keepdims=True)
                    return np.concatenate([c, t * 0.25 + c * 0.75, t * 0.6 + c * 0.4], 1)     # (k,7,2)
                sa = samples(ia); sb = samples(ib)
                inA = _inside(sb, U[ia][:, None, 0], U[ia][:, None, 1], U[ia][:, None, 2]).any(1)
                inB = _inside(sa, U[ib][:, None, 0], U[ib][:, None, 1], U[ib][:, None, 2]).any(1)
                hit = inA | inB
                for x, y in zip(gi[ia[hit]], gi[ib[hit]]):
                    if abs(d[x] - d[y]) >= NEAR: continue
                    pairs += 1
                    same = np.dot(N[x], N[y]) > 0
                    small, large = (x, y) if area[x] <= area[y] else (y, x)
                    if not same: drop[small] = True
                    else:
                        # lift the smaller one above the larger (by the plane gap it already has plus MIN_GAP)
                        gap = (np.dot(N[small], P[small, 0]) - np.dot(N[small], P[large, 0]))
                        lift[small] = max(lift[small], MIN_GAP - gap, lift[large] + MIN_GAP - gap)
    lifted = lift > 1e-6
    if lifted.any():
        sh = (N[lifted] * lift[lifted][:, None]).astype(np.float32)
        Pi = np.where(lifted)[0]
        for k in range(3): a[Pi * 3 + k, 0:3] += sh
    keepv = np.repeat(~drop, 3)
    _last[0] = pairs
    if verbose: print('ZFIGHT groups %d pairs %d dropped %d lifted %d of %d tris' % (groups, pairs, drop.sum(), lifted.sum(), n), flush=True)
    return a[keepv]

def fix_all(arr, passes=4, verbose=True):
    """repeats until nothing is left fighting (a lift can land a layer on another)"""
    for k in range(passes):
        n0 = len(arr); arr = fix(arr, verbose)
        if _last[0] == 0: break
    return arr
_last = [0]
