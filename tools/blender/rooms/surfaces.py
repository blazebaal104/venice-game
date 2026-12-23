"""The 16 surfaces of the rooms (rooms.jpg, 4 x 4, 480 px each with a 16 px wrapped border), all made here: no photos. python3 surfaces.py OUT.jpg"""
import sys, cv2, numpy as np
N = 480; R = np.random.default_rng(7)
def noise(sx, sy=None, oct=4, rough=.55):
    """tiling noise, 0..1; sx, sy: how many blobs across"""
    sy = sy or sx; o = np.zeros((N, N), np.float32); a = 1.
    for k in range(oct):
        gx, gy = min(N, sx << k), min(N, sy << k); g = R.random((gy, gx)).astype(np.float32); g = np.pad(g, 2, mode='wrap'); u = cv2.resize(g, (int(N * (gx + 4) / gx), int(N * (gy + 4) / gy)), interpolation=cv2.INTER_CUBIC); x0 = int(N * 2 / gx); y0 = int(N * 2 / gy); o += a * (u[y0:y0 + N, x0:x0 + N] - .5); a *= rough
    o -= o.min(); return o / o.max()
def rgb(c, v): return np.array(c, np.float32)[None, None] * v[..., None]
def chips(base, cols, sizes, seed, dens):
    q = np.random.default_rng(seed); im = np.tile(np.array(base, np.float32), (N, N, 1)); im *= (1 + (noise(60, oct=3) - .5) * .10)[..., None]; big = np.zeros((N, N, 3), np.float32)
    for (lo, hi), d in zip(sizes, dens):
        for _ in range(d):
            x, y = q.integers(0, N, 2); r = q.uniform(lo, hi); k = q.integers(4, 7); an = np.sort(q.uniform(0, 6.28, k)); c = np.array(cols[q.integers(len(cols))]) * q.uniform(.85, 1.12); p = np.stack([np.cos(an) * r * q.uniform(.6, 1.1, k), np.sin(an) * r * q.uniform(.6, 1.1, k)], 1)
            for dx in (-N, 0, N):
                for dy in (-N, 0, N):
                    if -20 < x + dx < N + 20 and -20 < y + dy < N + 20: cv2.fillPoly(im, [np.round((p + (x + dx, y + dy)) * 16).astype(np.int32)], c.tolist(), cv2.LINE_AA, 4)
    return im
def wood(base, dark, planks, seed, seam=.45, grain=26):
    q = np.random.default_rng(seed); im = np.zeros((N, N, 3), np.float32); w = N // planks
    for i in range(planks):
        g = np.roll(noise(grain, 2, 4, .6), q.integers(N), 0)[:, :w]; f = np.roll(noise(110, 5, 2, .6), q.integers(N), 0)[:, :w]; t = np.clip(g * .75 + f * .35 - .1, 0, 1); c = np.array(base) * q.uniform(.88, 1.1); im[:, i * w:(i + 1) * w] = c * (1 - t[..., None]) + np.array(dark) * t[..., None]
        if seam and planks > 1: im[:, i * w:i * w + 2] *= seam; y = q.integers(N); im[y:y + 2, i * w:(i + 1) * w] *= seam
    im[:, planks * w:] = im[:, planks * w - 1:planks * w]; return im
T = {}
T['terrazzo'] = chips((186, 186, 182), [(120, 122, 124), (225, 224, 220), (92, 94, 98), (165, 158, 146), (205, 200, 190)], [(1, 3), (3, 6)], 1, (5200, 900))
T['terrazzo_ven'] = chips((168, 132, 106), [(214, 196, 170), (120, 62, 48), (92, 84, 76), (226, 214, 196), (176, 118, 78), (70, 58, 54)], [(1.5, 4), (5, 13)], 2, (3600, 620))
c = np.ones((N, N), np.float32) * 226; q = R.random((N, N)).astype(np.float32); c -= 46 * (cv2.GaussianBlur(q, (0, 0), 1.1) > .60); c += (noise(8) - .5) * 8; c[:5] = 150; c[:, :5] = 150; c[5:9] = 242; c[:, 5:9] = 242; T['ceiling'] = np.repeat(c[..., None], 3, 2)
T['lino'] = rgb((150, 152, 154), 1 + (noise(90, oct=3) - .5) * .22 + (noise(9) - .5) * .10)
T['oak'] = wood((206, 172, 128), (150, 112, 74), 1, 3); T['walnut'] = wood((140, 96, 64), (74, 46, 30), 1, 4); T['beam'] = wood((136, 104, 76), (58, 40, 28), 3, 5, .5, 34)
T['plaster'] = rgb((205, 205, 203), 1 + (noise(50, oct=4) - .5) * .07 + (noise(5) - .5) * .05)
m = noise(5, oct=6, rough=.62); T['marmorino'] = rgb((205, 198, 184), .86 + .26 * m + (noise(3) - .5) * .10)
y, x = np.mgrid[0:N, 0:N]; w = ((x // 4 + y // 4) % 2).astype(np.float32); T['fabric'] = rgb((165, 165, 165), .74 + .30 * w * (.6 + .4 * np.sin(x * np.pi / 2) ** 2) + (noise(120, oct=2) - .5) * .25)
T['metal'] = rgb((190, 191, 193), 1 + (noise(3, 240, 2, .7) - .5) * .16); p = np.full((N, N), 190., np.float32); p[((x % 16 - 8) ** 2 + (y % 16 - 8) ** 2) < 17] = 46; T['perf'] = np.repeat(cv2.GaussianBlur(p, (0, 0), .6)[..., None], 3, 2)
k = noise(70, oct=3); T['cork'] = np.array((196, 150, 104), np.float32) * (.72 + .5 * k)[..., None]; T['cork'][k > .68] = (226, 190, 142); T['cork'][k < .30] = (112, 74, 46)
v = np.abs(noise(4, oct=6, rough=.65) - .5); T['marble'] = rgb((216, 212, 202), .92 + .10 * noise(6) - .16 * np.exp(-v * 46))
b = np.zeros((N, N, 3), np.float32) + np.array((176, 166, 150)); b *= (1 + (noise(80, oct=3) - .5) * .25)[..., None]; H = 32; L = 120
for r in range(N // H):
    for i in range(-1, N // L + 1):
        x0 = i * L + (r % 2) * 60; c = np.array((168, 92, 68)) * R.uniform(.72, 1.12) + R.uniform(-8, 8, 3); g = noise(36, oct=3)
        for xx in range(x0 + 3, x0 + L - 3): b[r * H + 3:(r + 1) * H - 3, xx % N] = c * (1 + (g[r * H + 3:(r + 1) * H - 3, xx % N, None] - .5) * .5)
T['brick'] = b; T['carpet'] = rgb((150, 150, 152), .75 + .5 * noise(200, oct=1) + (noise(6) - .5) * .06)
from lib_names import TILES
A = np.zeros((2048, 2048, 3), np.float32)
for i, n in enumerate(TILES): A[(i // 4) * 512:(i // 4 + 1) * 512, (i % 4) * 512:(i % 4 + 1) * 512] = np.pad(T[n], ((16, 16), (16, 16), (0, 0)), mode='wrap')
A = np.clip(A, 0, 255).astype(np.uint8); cv2.imwrite(sys.argv[1], A[..., ::-1], [cv2.IMWRITE_JPEG_QUALITY, 88])
METRES = dict(terrazzo=1.2, terrazzo_ven=1.3, ceiling=.6, lino=1.5, oak=1.1, walnut=1.1, plaster=2., marmorino=2.6, fabric=.16, metal=.8, perf=.14, cork=.5, marble=1.6, brick=1.0, beam=.75, carpet=.8)
with open(sys.argv[2], 'w') as f:
    for i, n in enumerate(TILES): l = ((T[n] / 255.) ** 2.2).reshape(-1, 3).mean(0); f.write(f'{i} {METRES[n]} {l[0]:.4f} {l[1]:.4f} {l[2]:.4f}\n')
