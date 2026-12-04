"""Far-away versions of the heavy hand-built meshes (landmarks, bridges, ACTV pontoons): vertex clustering on a grid
sized so roughly `keep` of the triangles survive; each cluster keeps one vertex's normal / uv / attributes (at the
distance these are drawn nobody can tell). Writes <name>_lod.mesh next to the original (same game mesh format).
Run: python3 decimate.py <assets_dir> [min_tris] [keep]"""
import sys, os, zlib, struct, glob
import numpy as np

def read(p):
    b = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]
    return np.frombuffer(b[4:4 + n * 48], dtype='>f4').reshape(n, 12).astype(np.float32)

def write(p, v):
    data = struct.pack('>i', len(v)) + v.astype('>f4').tobytes()
    open(p, 'wb').write(zlib.compress(data, 9))

def cluster(v, cell):
    key = np.floor(v[:, :3] / cell).astype(np.int64)
    k = (key[:, 0] * 73856093) ^ (key[:, 1] * 19349663) ^ (key[:, 2] * 83492791)
    uniq, first, inv = np.unique(k, return_index=True, return_inverse=True)
    rep = v[first].copy()
    # cluster position = mean of its members (smoother silhouette than the first vertex)
    sums = np.zeros((len(uniq), 3)); np.add.at(sums, inv, v[:, :3]); cnt = np.bincount(inv)
    rep[:, :3] = sums / cnt[:, None]
    t = inv.reshape(-1, 3)
    ok = (t[:, 0] != t[:, 1]) & (t[:, 1] != t[:, 2]) & (t[:, 0] != t[:, 2])
    t = t[ok]
    # the same triangle twice (two faces collapsing together): once is enough
    s = np.sort(t, axis=1); _, keepi = np.unique(s, axis=0, return_index=True); t = t[np.sort(keepi)]
    out = rep[t.reshape(-1)]
    # flat normals from the new triangles (cheap and right for the far view)
    a, b, c = out[0::3, :3], out[1::3, :3], out[2::3, :3]
    nrm = np.cross(b - a, c - a); l = np.linalg.norm(nrm, axis=1, keepdims=True); nrm = nrm / np.maximum(l, 1e-9)
    old = out[0::3, 3:6]; flip = np.sum(nrm * old, axis=1) < 0; nrm[flip] *= -1
    for i in range(3): out[i::3, 3:6] = nrm
    return out

def main():
    root = sys.argv[1]; min_tris = int(sys.argv[2]) if len(sys.argv) > 2 else 4000; keep = float(sys.argv[3]) if len(sys.argv) > 3 else 0.12
    for p in sorted(glob.glob(os.path.join(root, 'landmarks', '*.mesh')) + glob.glob(os.path.join(root, 'bridges', '*.mesh'))):
        if p.endswith('_lod.mesh'): continue
        v = read(p); tris = len(v) // 3
        if tris < min_tris: continue
        size = np.ptp(v[:, :3], axis=0).max()
        lo, hi = size / 2000, size / 4
        for _ in range(18):                 # bisect the cell size towards the wanted triangle count
            cell = (lo * hi) ** 0.5
            o = cluster(v, cell)
            if len(o) // 3 > tris * keep: lo = cell
            else: hi = cell
        o = cluster(v, hi)
        write(p[:-5] + '_lod.mesh', o)
        print(os.path.basename(p), tris, '->', len(o) // 3, 'cell %.2f m' % hi)

main()
