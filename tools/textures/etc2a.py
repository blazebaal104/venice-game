"""ETC2 RGBA8 (EAC) texture compressor for the city's materials (assets/tex/c_XX.png -> c_XX.etc), numpy only: the colour as
tools/textures/etc2.py does it, the paintable mask in an EAC block beside it. 8 bits a pixel on the GPU instead of 32.
File: as etc2.py's with b"ETCA"; 16 bytes a block, alpha first.
Use: python3 tools/textures/etc2a.py in.png out.etc      (prints how far the round trip is from the picture)"""
import sys, struct, os
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import etc2

T = np.array([[-3,-6,-9,-15,2,5,8,14],[-3,-7,-10,-13,2,6,9,12],[-2,-5,-8,-13,1,4,7,12],[-2,-4,-6,-13,1,3,5,12],[-3,-6,-8,-12,2,5,7,11],[-3,-7,-9,-11,2,6,8,10],
              [-4,-7,-8,-11,3,6,7,10],[-3,-5,-8,-11,2,4,7,10],[-2,-6,-8,-10,1,5,7,9],[-2,-5,-8,-10,1,4,7,9],[-2,-4,-8,-10,1,3,7,9],[-2,-5,-7,-10,1,4,6,9],
              [-3,-4,-7,-10,2,3,6,9],[-1,-2,-3,-10,0,1,2,9],[-4,-6,-8,-9,3,5,7,8],[-3,-5,-7,-9,2,4,6,8]], np.int32)

def colour_blocks(b):
    """(N, 4, 4, 3) uint8 -> (N,) uint64. Every way of cutting the block and of writing its two colours, each colour also a step
    darker and lighter, and the gradient of ETC2 (planar): the picture stays where the quick one of etc2.py showed its blocks"""
    N = len(b); px = b.reshape(N, 16, 3).astype(np.int32); best = np.full(N, 1 << 40, np.int64); out = np.zeros(N, np.uint64); r = np.arange(N); U = np.uint64
    for flip in (0, 1):
        m0 = etc2.SUB0[flip].reshape(16)
        for diff in (0, 1):
            top = 31 if diff else 15; fits = []
            for ms in (m0, ~m0):
                p = px[:, ms]; q = np.round(p.mean(1) * top / 255).astype(np.int32); three = []
                for d in (-1, 0, 1):
                    c = np.clip(q + d, 0, top); base = (c << 3) | (c >> 2) if diff else c * 17
                    cand = np.clip(base[:, None, None, :] + etc2.MODS[None, :, :, None], 0, 255)
                    e = ((p[:, None, :, None, :] - cand[:, :, None, :, :]) ** 2).sum(-1); mi = e.argmin(-1); me = e.min(-1).sum(-1); t = me.argmin(1)
                    three.append((c, t, mi[r, t], me[r, t]))
                fits.append(three)
            for a in range(3):
                for z in range(3):
                    (c0, t0, i0, e0), (c1, t1, i1, e1) = fits[0][a], fits[1][z]; e = (e0 + e1).astype(np.int64); d = c1 - c0
                    if diff: e = np.where(np.all((d >= -4) & (d <= 3), 1), e, 1 << 40)
                    w = e < best
                    if not w.any(): continue
                    best[w] = e[w]; v = np.zeros(N, U)
                    for ch, sh in ((0, 56), (1, 48), (2, 40)):
                        v |= (c0[:, ch].astype(U) << U(sh + 3)) | ((d[:, ch] & 7).astype(U) << U(sh)) if diff else (c0[:, ch].astype(U) << U(sh + 4)) | (c1[:, ch].astype(U) << U(sh))
                    v |= (t0.astype(U) << U(37)) | (t1.astype(U) << U(34)) | U(diff << 33) | U(flip << 32)
                    ix = np.zeros((N, 16), np.int32); ix[:, m0] = i0; ix[:, ~m0] = i1
                    for y in range(4):
                        for x in range(4): q = ix[:, y * 4 + x].astype(U); i = x * 4 + y; v |= ((q >> U(1)) << U(16 + i)) | ((q & U(1)) << U(i))
                    out[w] = v[w]
    # planar: colour = O + x (H - O) / 4 + y (V - O) / 4, fitted by least squares
    X, Y = np.meshgrid(np.arange(4), np.arange(4)); A = np.stack([1 - X / 4 - Y / 4, X / 4, Y / 4], -1).reshape(16, 3); P = np.linalg.pinv(A)
    f = np.einsum('ij,njc->nic', P, px.astype(np.float64)); mx = np.array([63, 127, 63]); q = np.clip(np.round(f * mx / 255), 0, mx).astype(np.int32)
    full = np.where(np.arange(3) == 1, (q << 1) | (q >> 6), (q << 2) | (q >> 4))
    O, H, V = full[:, 0:1], full[:, 1:2], full[:, 2:3]; x = X.reshape(1, 16, 1); y = Y.reshape(1, 16, 1)
    e = ((np.clip((x * (H - O) + y * (V - O) + 4 * O + 2) >> 2, 0, 255) - px) ** 2).sum((1, 2)); w = e < best
    ro, go, bo = [q[:, 0, k].astype(np.int64) for k in range(3)]; rh, gh, bh = [q[:, 1, k].astype(np.int64) for k in range(3)]; rv, gv, bv = [q[:, 2, k].astype(np.int64) for k in range(3)]
    v = np.zeros(N, np.int64)
    # the spare bits are set so that red and green stay in range and blue overflows: that is what says "planar"
    b1, b2, b3 = bo >> 5, (bo >> 3) & 3, bo & 7
    r5 = (ro >> 2); dr = ((ro & 3) << 1) | (go >> 6)                              # bits 62-59, 58-56
    v |= (ro << 57) | ((go >> 6) << 56) | ((go & 63) << 49) | (b1 << 48) | (b2 << 43) | (b3 << 39) | ((rh >> 1) << 34) | (1 << 33) | ((rh & 1) << 32)
    v |= (gh << 25) | (bh << 19) | (rv << 13) | (gv << 6) | bv
    def sgn(k): return np.where(k >= 4, k - 8, k)
    hi = lambda s: (v >> s) & 7
    # red (bits 63-59 + 58-56), green (55-51 + 50-48) must not overflow: bit 63 / bit 55 chosen so
    for sh in (56, 48):
        base = (v >> (sh + 3)) & 15; o = base + sgn(hi(sh)); v |= np.where(o < 0, 1, 0).astype(np.int64) << (sh + 7) if sh == 48 else np.where(o < 0, -(1 << 63), 0)
    # blue: bits 47-45 and 42 free: 47-43 + 42-40 has to leave 0..31
    lo2 = (v >> 43) & 3; d2 = (v >> 40) & 3; over = lo2 + d2 >= 4; v = v | np.where(over, 7 << 45, 1 << 42)
    v = v.astype(U); out[w] = v[w]
    return out
def decode(blk):
    """as the GPU reads them (individual, differential, planar): (N,) -> (N, 4, 4, 3)"""
    v = blk.astype(np.uint64).view(np.int64); g = lambda s, n: ((v >> s) & ((1 << n) - 1)).astype(np.int32); sg = lambda k: np.where(k >= 4, k - 8, k)
    diff = g(33, 1); flip = g(32, 1); c0 = np.stack([g(59, 5), g(51, 5), g(43, 5)], 1); d = np.stack([sg(g(56, 3)), sg(g(48, 3)), sg(g(40, 3))], 1); c1 = c0 + d
    planar = (diff == 1) & ((c1[:, 2] < 0) | (c1[:, 2] > 31)); bad = (diff == 1) & (((c1[:, 0:2] < 0) | (c1[:, 0:2] > 31)).any(1)); assert not bad.any(), 'a mode this never writes'
    e5 = lambda c: (c << 3) | (c >> 2); i0 = np.stack([g(60, 4), g(52, 4), g(44, 4)], 1) * 17; i1 = np.stack([g(56, 4), g(48, 4), g(40, 4)], 1) * 17
    b0 = np.where(diff[:, None] == 1, e5(c0), i0); b1 = np.where(diff[:, None] == 1, e5(np.clip(c1, 0, 31)), i1); t0 = g(37, 3); t1 = g(34, 3); out = np.zeros((len(v), 4, 4, 3), np.int32)
    ro = g(57, 6); go = (g(56, 1) << 6) | g(49, 6); bo = (g(48, 1) << 5) | (g(43, 2) << 3) | g(39, 3); rh = (g(34, 5) << 1) | g(32, 1); gh = g(25, 7); bh = g(19, 6); rv = g(13, 6); gv = g(6, 7); bv = g(0, 6)
    six = lambda c: (c << 2) | (c >> 4); sev = lambda c: (c << 1) | (c >> 6); O = np.stack([six(ro), sev(go), six(bo)], 1); H = np.stack([six(rh), sev(gh), six(bh)], 1); V = np.stack([six(rv), sev(gv), six(bv)], 1)
    for x in range(4):
        for y in range(4):
            i = x * 4 + y; ix = (g(16 + i, 1) << 1) | g(i, 1); s = np.where(flip == 0, x >= 2, y >= 2)
            c = np.where(s[:, None], b1, b0) + etc2.MODS[np.where(s, t1, t0), ix][:, None]; p = (x * (H - O) + y * (V - O) + 4 * O + 2) >> 2
            out[:, y, x] = np.clip(np.where(planar[:, None], p, c), 0, 255)
    return out

def alpha_blocks(b):
    """(N, 4, 4) uint8 -> (N,) uint64"""
    N = b.shape[0]; px = b.transpose(0, 2, 1).reshape(N, 16).astype(np.int32)      # pixels go down the columns
    lo = px.min(1); hi = px.max(1); best = np.full(N, 1 << 40, np.int64); out = np.zeros(N, np.uint64); mid = (lo + hi) // 2
    for t in range(16):
        span = T[t].max() - T[t].min(); m0 = np.clip(np.ceil((hi - lo) / span).astype(np.int32), 1, 15)
        for dm in (0, 1):
            m = np.clip(m0 + dm, 1, 15); centre = np.clip(np.round((hi + lo) / 2 - m * (T[t].max() + T[t].min()) / 2).astype(np.int32), 0, 255)
            for db in (-1, 0, 1):
                base = np.clip(centre + db, 0, 255); v = np.clip(base[:, None] + m[:, None] * T[t][None], 0, 255)      # (N, 8)
                d = np.abs(px[:, :, None] - v[:, None, :]); ix = d.argmin(2); e = (np.take_along_axis(d, ix[:, :, None], 2)[:, :, 0] ** 2).sum(1)
                w = e < best
                if w.any():
                    best[w] = e[w]; code = (base.astype(np.uint64) << np.uint64(56)) | (m.astype(np.uint64) << np.uint64(52)) | np.uint64(t << 48)
                    for k in range(16): code |= ix[:, k].astype(np.uint64) << np.uint64(45 - 3 * k)
                    out[w] = code[w]
    return out
def decode_alpha(c):
    base = (c >> np.uint64(56)).astype(np.int32); m = ((c >> np.uint64(52)) & np.uint64(15)).astype(np.int32); t = ((c >> np.uint64(48)) & np.uint64(15)).astype(np.int32)
    ix = np.stack([((c >> np.uint64(45 - 3 * k)) & np.uint64(7)).astype(np.int32) for k in range(16)], 1)
    return np.clip(base[:, None] + m[:, None] * T[t[:, None], ix], 0, 255).reshape(-1, 4, 4).transpose(0, 2, 1)
def blocks(a): h, w = a.shape[:2]; return a.reshape(h // 4, 4, w // 4, 4, -1).transpose(0, 2, 1, 3, 4).reshape(-1, 4, 4, a.shape[2] if a.ndim == 3 else 1)
def pad(a):
    h, w = a.shape[:2]; return np.pad(a, ((0, -h % 4), (0, -w % 4), (0, 0)), 'edge')

def main(src, dst): write(np.asarray(Image.open(src).convert('RGBA')).astype(np.float32), dst, os.path.basename(src))
def in_parts(f, b, n=16384): return np.concatenate([f(b[i:i + n]) for i in range(0, len(b), n)])
def write(im, dst, name, alpha=True, most=99):
    """[im] (h, w, 4) floats; [alpha] False: the plain RGB format (4 bits a pixel); [most] levels"""
    lv = []; a = im
    while True:
        q = pad(np.clip(np.round(a), 0, 255).astype(np.uint8)); b = blocks(q)
        col = in_parts(colour_blocks, b[..., :3]); al = in_parts(alpha_blocks, b[..., 3]) if alpha else None
        lv.append((np.stack([al, col], 1) if alpha else col).astype('>u8').tobytes())
        if len(lv) == 1: err = np.abs(decode_alpha(al).astype(int) - b[..., 3].astype(int)) if alpha else np.zeros(1); print(name, 'mask off by', round(float(err.mean()), 2), 'at most', int(err.max()), '| colour PSNR %.1f dB' % (10 * np.log10(255 ** 2 / max(1e-9, ((decode(col) - b[..., :3].astype(int)) ** 2).mean()))))
        h, w = a.shape[:2]
        if h == 1 and w == 1 or len(lv) == most: break
        # (an odd edge: half of it rounded down, as GL counts its levels)
        if h > 1 and h % 2: a = a[:-1]; h -= 1
        if w > 1 and w % 2: a = a[:, :-1]; w -= 1
        # (box filter, as glGenerateMipmap made them)
        a = a.reshape(max(1, h // 2), h // max(1, h // 2), max(1, w // 2), w // max(1, w // 2), 4).mean((1, 3))
    h, w = im.shape[:2]
    with open(dst, 'wb') as f:
        f.write((b'ETCA' if alpha else b'ETC2') + struct.pack('>iii', w, h, len(lv)))
        for b in lv: f.write(struct.pack('>i', len(b))); f.write(b)
if __name__ == '__main__': main(*sys.argv[1:3])
