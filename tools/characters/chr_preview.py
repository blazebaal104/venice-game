"""Reads a .chr like the game does and draws it (skinned at a chosen frame, optional face blend) as a quick splat render,
to check a bake without a phone.  usage: python3 -I chr_preview.py file.chr out.png [frame] [morph=weight ...]"""
import sys, os, zlib, struct, numpy as np
from PIL import Image

def read(path):
    b = zlib.decompress(open(path, 'rb').read()); o = 0
    def u(fmt):
        nonlocal o; v = struct.unpack_from('<' + fmt, b, o); o += struct.calcsize('<' + fmt); return v
    def st():
        n, = u('H'); nonlocal o; t = b[o:o+n].decode(); o += n; return t
    assert b[:4] == b'CHR1'; ver = struct.unpack_from('<H', b, 4)[0]; o = 6
    bb = u('6f'); nj, = u('H'); joints = []
    for _ in range(nj):
        nm = st(); par, = u('h'); m = np.array(u('16f')).reshape(4, 4).T; joints.append((nm, par, m))
    np_, = u('H'); parts = []
    for _ in range(np_):
        kind, flags = u('BB'); t1, t2, t3 = st(), st(), st(); params = u('8f' if ver >= 2 else '4f'); nv, ni = u('II')
        v = np.frombuffer(b, dtype=[('p', '<f4', 3), ('n', 'i1', 4), ('uv', '<f4', 2), ('j', 'u1', 4), ('w', 'u1', 4)], count=nv, offset=o).copy(); o += nv * 32
        isz = 4 if flags & 1 else 2; idx = np.frombuffer(b, '<u4' if isz == 4 else '<u2', count=ni, offset=o).astype(np.int64); o += ni * isz
        parts.append(dict(kind=kind, flags=flags, tex=t1, tex2=t2, params=params, v=v, idx=idx))
    nc, = u('H'); clips = {}
    for _ in range(nc):
        nm = st(); fps, nf = u('fH'); m = np.frombuffer(b, '<f4', count=nf * nj * 12, offset=o).reshape(nf, nj, 3, 4); o += nf * nj * 48
        clips[nm] = (fps, m)
    nm_, = u('H'); morphs = []
    for _ in range(nm_):
        nm = st(); pi, = u('B'); n = len(parts[pi]['v'])
        d = np.frombuffer(b, '<i2', count=n * 3, offset=o).reshape(n, 3) / 4000.0; o += n * 6
        dn = np.frombuffer(b, 'i1', count=n * 3, offset=o).reshape(n, 3) / 127.0; o += n * 3
        morphs.append((nm, pi, d, dn))
    assert o == len(b), (o, len(b))
    return dict(bbox=bb, joints=joints, parts=parts, clips=clips, morphs=morphs)

def posed(c, frame=0, weights=None, build=0.0):
    fps, M = c['clips']['idle']; m = M[frame % len(M)]
    out = []
    for pi, p in enumerate(c['parts']):
        v = p['v']; P = v['p'].astype(np.float64).copy(); N = v['n'][:, :3] / 127.0
        for nm, mp, d, dn in c['morphs']:
            if mp == pi and weights and nm in weights: P += d * weights[nm]; N = N + dn * weights[nm]
        P += N * (v['n'][:, 3:4] / 127.0) * build
        W = v['w'] / 255.0; S = (m[v['j']] * W[..., None, None]).sum(1)          # n,3,4
        Q = np.einsum('nij,nj->ni', S[:, :, :3], P) + S[:, :, 3]
        Nn = np.einsum('nij,nj->ni', S[:, :, :3], N)
        out.append((p, Q, Nn))
    return out

K_OVERRIDE = None

def render(c, path, frame=0, weights=None, texdir=None, size=900, yaw=0.0, focus=None, build=0.0):
    parts = posed(c, frame, weights, build)
    allq = np.concatenate([q for _, q, _ in parts])
    if focus is None: lo, hi = allq.min(0), allq.max(0)
    else: lo, hi = np.array(focus[0]), np.array(focus[1])
    cy, sy = np.cos(yaw), np.sin(yaw)
    img = np.zeros((size, size, 3), np.float32) + 0.12; zb = np.full((size, size), 1e9)
    span = max(hi[2] - lo[2], hi[0] - lo[0]) * 1.08; cx = (lo + hi) / 2
    from PIL import Image as I
    texc = {}; acc = []
    for p, Q, N in sorted(parts, key=lambda t: t[0]['kind'] in (5, 6)):
        x = (Q[:, 0] - cx[0]) * cy - (Q[:, 1] - cx[1]) * sy; dpt = (Q[:, 0] - cx[0]) * sy + (Q[:, 1] - cx[1]) * cy
        nx = N[:, 0] * cy - N[:, 1] * sy; nd = N[:, 0] * sy + N[:, 1] * cy
        # dense: sample each triangle's points (barycentric grid) so the splats close up
        tri = p["idx"].reshape(-1, 3); k = K_OVERRIDE or (4 if len(tri) > 20000 else 9)
        bw = np.array([(i / k, j / k, 1 - i / k - j / k) for i in range(k + 1) for j in range(k + 1 - i)])
        def interp(a): return np.einsum('bk,tkd->tbd', bw, a[tri]).reshape(-1, a.shape[1])
        X = interp(np.c_[x, Q[:, 2], dpt, nx, N[:, 2], nd, p['v']['uv']])
        px = ((X[:, 0] / span + 0.5) * size).astype(int); py = ((0.5 - (X[:, 1] - cx[2]) / span) * size).astype(int)
        ok = (px >= 0) & (px < size) & (py >= 0) & (py < size); X = X[ok]; px = px[ok]; py = py[ok]
        col = np.ones((len(X), 3)) * 0.7; alpha = np.ones(len(X))
        if texdir and p['tex']:
            if p['tex'] not in texc: texc[p['tex']] = np.asarray(I.open(os.path.join(texdir, p['tex'])).convert('RGBA'), np.float32) / 255
            T = texc[p['tex']]; h, w = T.shape[:2]
            tx = (np.mod(X[:, 6], 1) * (w - 1)).astype(int); ty = (np.mod(X[:, 7], 1) * (h - 1)).astype(int)
            col = T[ty, tx, :3]; alpha = T[ty, tx, 3]
        keep = alpha > 0.4; X, px, py, col = X[keep], px[keep], py[keep], col[keep]
        nn = X[:, 3:6] / np.maximum(1e-6, np.linalg.norm(X[:, 3:6], axis=1, keepdims=True))
        L = np.array([-0.45, 0.55, -0.7]); L /= np.linalg.norm(L)
        sh = 0.35 + 0.75 * np.clip(nn @ L * 0.8 + 0.2, 0, 1)
        col = col * sh[:, None]
        acc.append((X[:, 2], py * size + px, col))
    z = np.concatenate([a[0] for a in acc]); lin = np.concatenate([a[1] for a in acc]); col = np.concatenate([a[2] for a in acc])
    order = np.argsort(-z); imf = img.reshape(-1, 3)
    imf[lin[order]] = col[order]           # painter's order (far first): the nearest point is the one left in each pixel
    I.fromarray((np.clip(img, 0, 1) ** (1 / 1.0) * 255).astype(np.uint8)).save(path)

if __name__ == '__main__':
    c = read(sys.argv[1]); fr = int(sys.argv[3]) if len(sys.argv) > 3 else 0
    w = {a.split('=')[0]: float(a.split('=')[1]) for a in sys.argv[4:]}
    render(c, sys.argv[2], fr, w, os.path.join(os.path.dirname(sys.argv[1]), 'tex'))
