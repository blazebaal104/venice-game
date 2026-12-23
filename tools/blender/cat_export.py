"""mose.bin and mose.jpg for the game (core/CatLife, render/Mose): python3 cate.py OUTDIR"""
import sys, struct, zlib; sys.path.insert(0, '/tmp/md'); from cat import *; import cv2
S = .0046; out = sys.argv[1]
# one picture: the coat on the left (1024), an eye and a patch of lid on the right (256 wide)
coat = cv2.imread('/tmp/md/tx_a503_Image_1.png'); eye = cv2.imread('/tmp/md/tx_a503_Image_2.png')
# the empty black round the coat takes the nearest fur: no dark seams in the smaller sizes
e = (coat.max(2) < 6).astype(np.uint8); e = cv2.dilate(e, np.ones((5, 5), np.uint8)); _, lab = cv2.distanceTransformWithLabels(e, cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL); ys, xs = np.where(e == 0); at_ = np.zeros(lab.max() + 1, np.int64); at_[lab[ys, xs]] = ys * 1024 + xs; coat = coat.reshape(-1, 3)[at_[lab]].astype(np.uint8)
W, H = 1280, 1024; im = np.zeros((H, W, 3), np.uint8); im[:, :1024] = coat; im[:256, 1024:] = cv2.resize(eye, (256, 256), interpolation=cv2.INTER_AREA)
vs = []; ix_ = {}; tri = []
def corner(p, n, uv, b, w):
    k = (*np.round(p, 3), *np.round(uv, 5), *np.round(n, 2)); i = ix_.get(k)
    if i is None: i = ix_[k] = len(vs); vs.append((*p, *n, *uv, *b, *w))
    return i
def four(w): o = np.argsort(-w)[:4]; q = w[o]; q = q / q.sum(); return o.astype(float), q
v, w, t, u, n = V['Object_8']; F4 = [four(a) for a in w]
for i, l in enumerate(t): tri.append(corner(v[l], n[l], (u[i][0] * 1024 / W, 1 - u[i][1]), *F4[l]))
for k in ('Object_45', 'Object_47'):
    v, w, t, u, n = V[k]; F4 = [four(a) for a in w]
    for i, l in enumerate(t): tri.append(corner(v[l], n[l], ((1024 + min(1, max(0, u[i][0])) * 256) / W, (1 - min(1, max(0, u[i][1]))) * 256 / H), *F4[l]))
# the lids: half shells over the eyeball, of the fur beside the eye. Upper: open it lies back over the top of the eye, shut it comes down in front
fv, fw, ft, fu, fn = V['Object_8']
for s, x in (('L', 1), ('R', -1)):
    c = EYE[s]; near = np.argsort(np.linalg.norm(fv[ft] - (c + (x * 1.0, -2.2, 3.4)), axis=1))[:6]; uv0 = fu[near].mean(0)
    for name, up, a0, a1 in (('lid', 1, 0, 105), ('low', -1, 0, 60)):
        r = RAD * (1.045 if up > 0 else 1.03); b = np.zeros(nb); b[ix[name + s]] = 1; f = four(b); g = []
        # a: from the top (or foot) of the eye backwards; q: side to side. The rim is at a = 0: straight up (down) when open
        for j in range(7):
            a = math.radians(a0 + (a1 - a0) * j / 6)
            for q in range(13):
                h = math.radians(-90 + 180 * q / 12); d = np.array((math.sin(h), math.cos(h) * math.sin(a), up * math.cos(h) * math.cos(a))); uv = (uv0[0] + .012 * math.sin(h), uv0[1] + .012 * (j / 6 - .5) + (.0 if j else .0)); g.append(corner(c + d * r, d, (uv[0] * 1024 / W, 1 - uv[1]), *f))
        for j in range(6):
            for q in range(12): a, b_, c_, d_ = g[j * 13 + q], g[j * 13 + q + 1], g[(j + 1) * 13 + q + 1], g[(j + 1) * 13 + q]; tri += [a, b_, c_, a, c_, d_]
P = poses(); order = ['ciambella', 'dorme', 'sveglio', 'seduto', 'stira']
def quat(R):
    K = np.array([[R[0, 0] - R[1, 1] - R[2, 2], 0, 0, 0], [R[0, 1] + R[1, 0], R[1, 1] - R[0, 0] - R[2, 2], 0, 0], [R[0, 2] + R[2, 0], R[1, 2] + R[2, 1], R[2, 2] - R[0, 0] - R[1, 1], 0], [R[2, 1] - R[1, 2], R[0, 2] - R[2, 0], R[1, 0] - R[0, 1], R[0, 0] + R[1, 1] + R[2, 2]]]) / 3; w_, v_ = np.linalg.eigh(K); return v_[:, -1]
G = np.diag((S, S, S, 1.)); G[2, 3] = -GZ * S       # metres, the ground at 0
def scale(M): M = M.copy(); M[:, :3, 3] = M[:, :3, 3] * S + (0, 0, -GZ * S); return M
R = scale(rest); f = [len(vs), len(tri), nb, len(order)]; buf = struct.pack('>4i', *f)
A = np.array(vs, np.float32); A[:, :3] = A[:, :3] * S + (0, 0, -GZ * S); buf += A.astype('>f4').tobytes() + np.array(tri, np.uint16).astype('>u2').tobytes() + np.array(par, np.int32).astype('>i4').tobytes() + np.linalg.inv(R)[:, :3].astype('>f4').tobytes()
for k in order:
    xy = P[k].skin('Object_8')[NOTAIL][:, :2]; c_ = (xy.min(0) + xy.max(0)) / 2; P[k].shift((-c_[0], -c_[1] - (12 if k == 'seduto' else 0), 0))
    M = scale(P[k].M); q = []
    for i in range(nb): L = M[i] if par[i] < 0 else np.linalg.inv(M[par[i]]) @ M[i]; q.append((*quat(L[:3, :3]), *L[:3, 3]))
    buf += np.array(q, np.float32).astype('>f4').tobytes()
open(out + '/mose.bin', 'wb').write(zlib.compress(buf, 9)); cv2.imwrite(out + '/mose.jpg', im, [1, 90]); print(len(vs), 'corners', len(tri) // 3, 'triangles', nb, 'bones', [(b, ix[b]) for b in ('Hips', 'Spine', 'Spine1', 'Spine2', 'Spine3', 'Neck', 'Neck1', 'Head', 'Tail', 'Tail4', 'earL', 'earR', 'lidL', 'lowL', 'lidR', 'lowR', 'LeftShoulder')])
