#!/usr/bin/env python3
"""The ferry's painted and natural materials: one sheet of sixteen strips, each 4 m long (u) and one board wide (v), that the
gondola (ferry_gondola.py) and the landing stages (ferry_stage.py) lay along every board, pole and oar. Drawn from noise, no photo.
usage: python3 ferry_wood.py OUTDIR   -> wood.png (2048 x 2048) and signs.png"""
import sys, os, numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter
from scipy.ndimage import gaussian_filter, map_coordinates
W, ROWS, H = 2048, 16, 128
R = np.random.default_rng(11)
def noise(w, h, sx, sy, seed=None):
    """smooth noise 0..1, features sx by sy pixels, seamless in u"""
    r = np.random.default_rng(seed if seed is not None else R.integers(1 << 30)); a = r.random((h, w)).astype('f4')
    a = gaussian_filter(a, (sy, sx), mode=('reflect', 'wrap')); a -= a.min(); a /= a.max(); return a
def grain(w, h, rings=9, wander=10, knots=3, fine=.35):
    """long grain: rings cut lengthwise, bent round a few knots. 0 light .. 1 dark, and the knots"""
    y = np.repeat(np.arange(h, dtype='f4')[:, None], w, 1); x = np.repeat(np.arange(w, dtype='f4')[None], h, 0)
    d = (noise(w, h, 260, 26) - .5) * wander * 6; kn = np.zeros((h, w), 'f4')
    for _ in range(knots):
        kx, ky, kr = R.uniform(0, w), R.uniform(.15 * h, .85 * h), R.uniform(5, 13); dx = (x - kx + w / 2) % w - w / 2; dy = y - ky
        d += np.sign(dy) * kr * 1.5 * np.exp(-(dx / (kr * 5)) ** 2 - (dy / (kr * 2.4)) ** 2); kn = np.maximum(kn, np.exp(-((dx / (kr * 1.25)) ** 2 + (dy / kr) ** 2) ** 2))
    p = (y + d) / h * rings; s = p % 1; g = np.where(s < .78, s / .78, (1 - s) / .22) ** 1.6
    f = noise(w, h, 90, .7); f = np.clip((f - .5) * 3.2 + .5, 0, 1); return np.clip(g * (1 - fine) + f * fine, 0, 1), kn
def mix(a, b, k): k = np.asarray(k)[..., None]; return a * (1 - k) + b * k
C = lambda *c: np.array(c, 'f4')[None, None]
def edge(h=H, w=W, n=3.5, k=.55):
    """the darker, rounded long edges of a board"""
    y = np.arange(h, dtype='f4'); e = np.minimum(y, h - 1 - y); e = np.exp(-(e / n) ** 1.4) * k; return np.repeat(e[:, None], w, 1)
def cracks(w, h, n, dark=1.0):
    im = Image.new('L', (w, h)); d = ImageDraw.Draw(im)
    for _ in range(n):
        x = R.uniform(0, w); y = R.uniform(0, h); pts = [(x, y)]
        for _ in range(R.integers(4, 16)): x += R.uniform(10, 34); y += R.uniform(-1.1, 1.1); pts.append((x, y))
        d.line(pts, fill=int(255 * dark), width=1)
    return np.asarray(im, 'f4') / 255
def nails(a, xs, col=(.09, .075, .065), rust=True):
    y, x = np.mgrid[0:H, 0:W].astype('f4')
    for nx in xs:
        for ny in (.2, .8):
            dx = x - nx * W; dy = y - ny * H; r = np.hypot(dx, dy)
            if rust: a = mix(a, a * C(.62, .46, .36), .75 * np.exp(-((dy / 5) ** 2 + (np.maximum(np.abs(dx) - 3, 0) / 22) ** 2)))
            a = mix(a, C(*col), np.clip(4.2 - r, 0, 1))
    return a
def deck(tone, seed_dark=1.0, green=.0):
    g, k = grain(W, H, R.integers(6, 11)); a = mix(C(*tone) * 1.18, C(*tone) * .60, g * .8)
    a = mix(a, a * C(.55, .44, .36), k * .8); wear = noise(W, H, 170, 34); a = mix(a, C(.60, .585, .55), np.clip(wear - .52, 0, 1) * 1.1)
    a = a * (1 - .5 * np.clip(noise(W, H, 60, 24) - .55, 0, 1) * 2)[..., None]; a = mix(a, C(.06, .05, .045), cracks(W, H, 46) * .75)
    if green: a = mix(a, C(.13, .17, .09), np.clip(noise(W, H, 50, 26) - .45, 0, 1) * 2 * green)
    a = nails(a, [.02, .27, .52, .77, .98]); return a * (1 - edge())[..., None] * seed_dark
def paint(col, chip=.3, under=(.42, .37, .31), dirt=.25):
    g, _ = grain(W, H, 8, knots=1); a = np.ones((H, W, 3), 'f4') * C(*col); a *= (1 - .10 * g - .10 * noise(W, H, 200, 40))[..., None]
    n = noise(W, H, 9, 3.2) * .6 + noise(W, H, 90, 22) * .4; m = np.clip((n - (1 - chip * .62)) * 16, 0, 1); a = mix(a, C(*under) * (1 - .4 * g)[..., None], m)
    a = mix(a, a * .55, np.clip(np.roll(m, 1, 0) - m, 0, 1)); return a * (1 - dirt * noise(W, H, 80, 40))[..., None] * (1 - edge(k=.4))[..., None]
def varnish(tone, rings=7, knots=0, contrast=.55, fine=.25):
    g, k = grain(W, H, rings, 9, knots, fine); a = mix(C(*tone) * 1.15, C(*tone) * (1 - contrast), g); return mix(a, a * .5, k * .8) * (1 - .18 * noise(W, H, 140, 60))[..., None]
def bark(wet=False):
    # a chestnut pole: grey sapwood where the bark went, brown strips of it left, long splits; below the tide green and dark
    g, k = grain(W, H, 7, 14, 6, .5); a = mix(C(.50, .42, .33), C(.29, .225, .165), g); b = np.clip((noise(W, H, 130, 9) - .53) * 9, 0, 1)
    a = mix(a, C(.235, .165, .11) * (1 - .45 * noise(W, H, 14, 3))[..., None], b); a = mix(a, a * .4, np.clip(np.roll(b, 2, 0) - b, 0, 1)); a = mix(a, C(.075, .058, .045), cracks(W, H, 70) * .8); a = mix(a, a * C(.5, .42, .36), k)
    if wet: a = mix(a * .42, C(.085, .125, .05), np.clip(noise(W, H, 40, 12) * 1.7 - .35, 0, 1)); a = mix(a, C(.36, .35, .31), np.clip((noise(W, H, 5, 5) - .70) * 12, 0, 1) * .55)
    return a
def shingle():
    a = np.zeros((H, W, 3), 'f4'); w = 64
    for i in range(W // w):
        t = R.uniform(.75, 1.15); g = noise(w, H, 1.2, 40); s = C(.33, .30, .275) * t * (.75 + .5 * g)[..., None]; s[:, :2] *= .35; a[:, i * w:(i + 1) * w] = s
    a[:10] *= .5; a = mix(a, C(.20, .23, .13), np.clip(noise(W, H, 30, 20) - .5, 0, 1) * 1.1); return a
def lacquer_in():
    # the inside of the hull: black paint worn to brown where feet and ropes go
    a = paint((.030, .029, .030), .34, (.20, .145, .10), .2); return a
rows = [deck((.47, .43, .375)), deck((.42, .385, .34)), deck((.51, .46, .39)), deck((.38, .345, .30), green=.35), deck((.30, .27, .235), .72), deck((.24, .215, .185), .55, green=.6),
        bark(), bark(True), paint((.055, .175, .115), .20), paint((.050, .155, .105), .42), varnish((.40, .225, .12), 5, 0, .42), varnish((.72, .49, .245), 6, 0, .34),
        paint((.30, .115, .075), .38, (.40, .30, .21)), lacquer_in(), shingle(), varnish((.50, .30, .155), 5, 1, .36)]
def wood(path):
    a = np.concatenate(rows, 0); Image.fromarray((np.clip(a, 0, 1) ** (1 / 1.0) * 255 + .5).astype('u1')).save(path)

# ---- the boards: green, gilt letters, as at Santa Sofia; and the fare. No emblem of any real body
def signs(path):
    F = '/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf'; S = 1024; im = Image.new('RGB', (S, S), (16, 52, 36))
    names = ['SANTA SOFIA', 'PESCARIA', 'SAN TOMÀ', "CA' GARZONI", 'S. MARIA DEL GIGLIO', 'CALLE LANZA', 'S. MARCO', 'DOGANA', 'CARBON', 'RIVA DEL VIN']; gold = (222, 186, 104)
    def fit(d, t, cx, cy, w, size, col):
        while size > 8:
            f = ImageFont.truetype(F, size)
            if d.textlength(t, font=f) <= w: break
            size -= 1
        d.text((cx, cy), t, font=f, fill=col, anchor='mm')
    w, h = 512, 150
    for i, n in enumerate(names):
        t = Image.new('RGB', (w, h), (17, 60, 41)); d = ImageDraw.Draw(t); d.rounded_rectangle((8, 8, w - 9, h - 9), 12, outline=gold, width=3); d.rounded_rectangle((15, 15, w - 16, h - 16), 8, outline=(120, 98, 50), width=1)
        fit(d, 'TRAGHETTO', w / 2, 54, w - 120, 50, gold); fit(d, n, w / 2, 109, w - 90, 34, gold); im.paste(t, ((i % 2) * w, (i // 2) * h))
    # the fare board, 512 x 274 at the bottom left
    t = Image.new('RGB', (512, 274), (232, 226, 208)); d = ImageDraw.Draw(t); d.rectangle((0, 0, 511, 273), outline=(17, 60, 41), width=12); d.rectangle((0, 0, 511, 66), fill=(17, 60, 41)); fit(d, 'TARIFFE', 256, 36, 400, 40, gold)
    for y, a, b in ((112, 'Residenti', '€ 0,70'), (164, 'Turisti', '€ 2,00')): f = ImageFont.truetype(F, 34); d.text((36, y), a, font=f, fill=(30, 34, 30), anchor='lm'); d.text((476, y), b, font=f, fill=(30, 34, 30), anchor='rm')
    fit(d, 'Si paga a bordo · massimo 15 persone', 256, 226, 440, 22, (90, 60, 40)); im.paste(t, (0, 750))
    # plain green beside it (edges, backs)
    a = np.asarray(im, 'f4') / 255; a *= (.86 + .2 * gaussian_filter(np.random.default_rng(3).random((S, S)), 18)[..., None] / .55 * .6 + .02); s = np.random.default_rng(5).random((S, S)); a = np.where((gaussian_filter(s, 1.3) > .635)[..., None], a * .55 + .16, a)
    Image.fromarray((np.clip(a, 0, 1) * 255).astype('u1')).save(path)
if __name__ == '__main__':
    o = sys.argv[1]; os.makedirs(o, exist_ok=True); wood(o + '/wood.png'); signs(o + '/signs.png')
