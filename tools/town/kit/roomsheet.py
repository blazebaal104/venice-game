"""Rooms (rooms.py) into the game's files: each room's back sheet becomes two more layers of town/kit.etc, the windows' goods town/goods.etc ('ETCB': ETC2 with alpha, 1024 x 512, a layer a room).
Usage: roomsheet.py ROOMDIR ASSETS   (after sheet.py, which writes kit.etc without the rooms: both share /tmp/kit/sheet.npz)"""
import sys, os, struct, numpy as np; from PIL import Image; from scipy.ndimage import gaussian_filter
H = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H, H + '/../../textures']; import etc2, sheet; from rooms_list import KINDS
TAB = np.array([[-3, -6, -9, -15, 2, 5, 8, 14], [-3, -7, -10, -13, 2, 6, 9, 12], [-2, -5, -8, -13, 1, 4, 7, 12], [-2, -4, -6, -13, 1, 3, 5, 12], [-3, -6, -8, -12, 2, 5, 7, 11], [-3, -7, -9, -11, 2, 6, 8, 10], [-4, -7, -8, -11, 3, 6, 7, 10], [-3, -5, -8, -11, 2, 4, 7, 10], [-2, -6, -8, -10, 1, 5, 7, 9], [-2, -5, -8, -10, 1, 4, 7, 9], [-2, -4, -8, -10, 1, 3, 7, 9], [-2, -5, -7, -10, 1, 4, 6, 9], [-3, -4, -7, -10, 2, 3, 6, 9], [-1, -2, -3, -10, 0, 1, 2, 9], [-4, -6, -8, -9, 3, 5, 7, 8], [-3, -5, -7, -9, 2, 4, 6, 8]])
def alpha(a):
    """(H, W) uint8 -> the blocks' alpha halves"""
    h, w = a.shape; b = a.reshape(h // 4, 4, w // 4, 4).transpose(0, 2, 3, 1).reshape(-1, 16).astype(int); lo, hi = b.min(1), b.max(1); best = np.full(len(b), 1 << 60); out = np.zeros(len(b), np.uint64)      # (column by column)
    for t in range(16):
        r = TAB[t].max() - TAB[t].min()
        for dm in (0, 1):
            m = np.clip((hi - lo) // r + dm, 0, 15); base = np.clip(np.round(lo - TAB[t].min() * m), 0, 255).astype(int); v = np.clip(base[:, None] + TAB[t][None] * m[:, None], 0, 255); d = np.abs(b[:, :, None] - v[:, None, :]); i = d.argmin(2); e = (np.take_along_axis(d, i[:, :, None], 2)[..., 0] ** 2).sum(1); g = e < best; c = (base.astype(np.uint64) << np.uint64(56)) | (m.astype(np.uint64) << np.uint64(52)) | np.uint64(t << 48)
            for k in range(16): c |= i[:, k].astype(np.uint64) << np.uint64(45 - 3 * k)
            out = np.where(g, c, out); best = np.minimum(best, e)
    return out
def rgba(im):
    c = np.frombuffer(etc2.encode_image(im[..., :3]), '>u8'); a = alpha(im[..., 3]); o = np.empty(len(c) * 2, '>u8'); o[0::2] = a; o[1::2] = c; return o.tobytes()
if __name__ == '__main__':
    D, A = sys.argv[1:3]; L = list(np.load('/tmp/kit/sheet.npz')['L']); F = []
    for k in KINDS:
        b = np.asarray(Image.open(f'{D}/{k}_b.png').convert('RGB')); L += [b[:, :512], b[:, 512:]]; f = np.asarray(Image.open(f'{D}/{k}_f.png')).astype(float); a = f[..., 3:] / 255; p = f[..., :3] * a; fill = p.copy(); w = a.copy()
        for s in (2, 6, 20, 60): g = np.stack([gaussian_filter(p[..., i], s) for i in range(3)], 2); q = gaussian_filter(a[..., 0], s)[..., None]; m = (w < .02) & (q > .004); fill = np.where(m, g / np.maximum(q, 1e-6), fill); w = np.where(m, 1, w)
        F.append(np.concatenate([np.where(a > .02, f[..., :3], fill), f[..., 3:]], 2).clip(0, 255).astype(np.uint8))
    sheet.etca(L, A + '/town/kit.etc', 8)
    with open(A + '/town/goods.etc', 'wb') as o:
        o.write(b'ETCB' + struct.pack('>4i', 1024, 512, len(F), 8))
        for k in range(8):
            for f in F: o.write(rgba(np.asarray(Image.fromarray(f).resize((1024 >> k, 512 >> k), Image.BOX))))
    print(len(L), 'layers', os.path.getsize(A + '/town/kit.etc') // 1024, os.path.getsize(A + '/town/goods.etc') // 1024, 'KB')
