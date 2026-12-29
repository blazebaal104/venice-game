"""Istrian stone, plain (layer 15) and in dressed blocks (17): a warm white that rain and soot have marked, grain from the city's own layer 16 (ambientCG, CC0), all else drawn here.
python3 tools/textures/istria.py ASSETS -> tex/c_15.png, c_17.png, n_15 and n_17 (.jpg, .etc)"""
import sys, os, struct, io, numpy as np; from PIL import Image, ImageFilter
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import etc2
A = sys.argv[1] + '/tex/'; N = 512; R = np.random.default_rng(15)
def noise(s, seed, ax=1.0):          # wraps round
    r = np.random.default_rng(seed); f = np.fft.fft2(r.normal(size=(N, N))); k = np.hypot(np.fft.fftfreq(N)[:, None] * N / ax, np.fft.fftfreq(N)[None] * N); v = np.real(np.fft.ifft2(f * np.exp(-(k / s) ** 2))); return (v - v.mean()) / v.std()
g = np.array(Image.open(A + 'c_16.png').convert('L')).astype(float); g = (g - g.mean()) / g.std()
def write(i, c, h, rough, amp):
    a = np.zeros((N, N, 4), 'u1'); a[..., :3] = np.clip(c, 0, 255); Image.fromarray(a).save(A + 'c_%02d.png' % i, optimize=True)
    dx = (np.roll(h, 1, 1) - np.roll(h, -1, 1)) * amp; dy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * amp; l = np.sqrt(dx * dx + dy * dy + 1); n = np.stack([dx / l * .5 + .5, dy / l * .5 + .5, rough], -1); im = Image.fromarray(np.uint8(np.clip(n * 255, 0, 255))); im.save(A + 'n_%02d.jpg' % i, quality=90)
    old = open(A + 'n_%02d.etc' % i, 'rb').read(); out = [old[:16]]; w = N; m = im; at = 16
    while at < len(old):
        l0 = struct.unpack('>i', old[at:at + 4])[0]; q = np.array(m); q = np.pad(q, ((0, max(0, 4 - w)), (0, max(0, 4 - w)), (0, 0)), 'edge'); b = etc2.encode_image(q); assert len(b) == l0, (len(b), l0, w); out += [old[at:at + 4], b]; at += 4 + l0; w = max(1, w // 2); m = m.resize((w, w), Image.BOX)
    open(A + 'n_%02d.etc' % i, 'wb').write(b''.join(out))
WARM = np.array([192, 187, 176.]); SOOT = np.array([104, 99, 90.])
def stone(seed, dirt):
    s = np.clip(noise(3, seed) * .5 + noise(9, seed + 1, 2.2) * .5 - dirt, 0, 1.3)[..., None] * .5; crack = np.exp(-(noise(6, seed + 2) / .025) ** 2) * (noise(4, seed + 3) > .7)
    return (WARM + g[..., None] * 6 + noise(40, seed + 4)[..., None] * 3.0) * (1 - s) + SOOT * s - crack[..., None] * 38, crack
c, k = stone(3, .95); write(15, c, g * .25 - k, np.full((N, N), .62) + g * .02, .55)
# blocks: 4 courses of 45 cm, 60 cm long and more, each its own tone; joints 5 mm, a drafted edge
c, k = stone(21, .75); yy, xx = np.mgrid[0:N, 0:N]; H = 128; row = yy // H; cut = {0: (0, 190, 350), 1: (90, 260, 430), 2: (30, 215, 400), 3: (120, 300, 470)}; d = np.full((N, N), 99.); tone = np.zeros((N, N)); tint = np.zeros((N, N))
for r in range(4):
    for x in range(N):
        cs = cut[r]; near = min(min(abs(x - q), N - abs(x - q)) for q in cs); b = sum(x >= q for q in cs) % len(cs); m = np.arange(r * H, r * H + H); d[m, x] = np.minimum(near, np.minimum(m - r * H, r * H + H - 1 - m)); u = np.random.default_rng(r * 10 + b); tone[m, x] = u.normal() * 9; tint[m, x] = u.normal() * 1.4
c = c + tone[..., None] + tint[..., None] * np.array([1, 0, -1.4]); j = np.clip(1 - d / 2.2, 0, 1); e = np.clip(1 - np.abs(d - 7) / 5, 0, 1); c = c * (1 - .55 * j[..., None]) - e[..., None] * 5
write(17, c, np.clip(d / 6, 0, 1) * 2.2 + g * .3 - k, np.full((N, N), .68), .8)
