"""Turn a photo of a real surface (a Venetian wall, bricks, stone, a roof) into one of the game's texture layers.

The layer replaces the one in that slot everywhere it is used (buildings, quays, roofs - see core/Layers.kt and
pack_textures.py for what each slot is). Writes, like pack_textures.py:
    c_XX.png  RGB albedo, A = paintable mask (1 where the surface takes the building colour)
    n_XX.jpg  R,G = normal xy (OpenGL), B = roughness       and n_XX.etc (the same, ETC2-compressed for phones)
and updates layers.json.

The photo: shot straight on, even light (overcast is best), no windows or people. The middle square is used and
made seamless (it repeats across the wall).

Use:  python3 tools/textures/photo_layer.py photo.jpg <slot number or layer name> [tint|peel|raw] [assets/tex]
      mode tint: plaster that takes each building's own paint colour (slots 0-5), keeps only the photo's detail
           peel: plaster with patches of brick showing (slots 6-10): the darker, warmer patches keep their colour
           raw:  the photo's own colours (bricks, stone, roofs, paving, wood)
      default mode: the slot's current one.
      --scale 1.5  the photo shows 1.5x the area the old texture did (bigger bricks look smaller): resampled to match
"""
import sys, os, json
import numpy as np
from PIL import Image, ImageFilter

S = 512
here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, here)
import etc2  # noqa: E402


def seamless(img):
    """the square made to repeat: its edges cross-faded with the opposite edges (the middle stays the photo)"""
    a = np.asarray(img).astype(np.float32)
    rolled = np.roll(np.roll(a, S // 2, 0), S // 2, 1)
    # weight of the original: 1 in the middle, 0 at the borders
    t = np.linspace(-1, 1, S)
    w1 = np.clip((1 - np.abs(t)) * 3.0, 0, 1)
    w = np.minimum(w1[:, None], w1[None, :])[..., None]
    return w * a + (1 - w) * rolled


def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    scale = 1.0
    if '--scale' in sys.argv:
        scale = float(sys.argv[sys.argv.index('--scale') + 1])
        args = [a for a in args if a != str(sys.argv[sys.argv.index('--scale') + 1])]
    if len(args) < 2:
        print(__doc__); sys.exit(1)
    photo, slot = args[0], args[1]
    out = args[3] if len(args) > 3 else os.path.join(here, '..', '..', 'app', 'src', 'main', 'assets', 'tex')
    meta_f = os.path.join(out, 'layers.json')
    meta = json.load(open(meta_f))
    if slot.isdigit():
        i = int(slot)
    else:
        i = next((m['i'] for m in meta if m['name'] == slot), None)
        if i is None: sys.exit(f"no layer called {slot}: " + ', '.join(m['name'] for m in meta))
    entry = next(m for m in meta if m['i'] == i)
    mode = args[2] if len(args) > 2 and args[2] in ('tint', 'peel', 'raw') else entry['mode']

    im = Image.open(photo).convert('RGB')
    side = min(im.size)
    crop = int(side / max(scale, 1.0))
    l = (im.width - crop) // 2; t = (im.height - crop) // 2
    im = im.crop((l, t, l + crop, t + crop)).resize((S, S), Image.LANCZOS)
    if scale < 1.0:  # the photo shows less than the old texture: tile it down
        k = max(1, round(1 / scale)); small = im.resize((S // k, S // k), Image.LANCZOS)
        im = Image.new('RGB', (S, S))
        for y in range(k):
            for x in range(k): im.paste(small, (x * S // k, y * S // k))
    c = seamless(im) / 255.0
    # flatten the light: a very blurred copy divided out (no big shadows or bright corners repeating)
    blur = np.asarray(Image.fromarray((c * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(S / 6))).astype(np.float32) / 255.0
    c = np.clip(c / np.maximum(blur, 0.05) * blur.reshape(-1, 3).mean(0), 0, 1)
    lum = c @ np.array([0.2126, 0.7152, 0.0722], np.float32)

    if mode == 'tint':
        mask = np.ones((S, S), np.float32)
        detail = np.clip(lum / max(lum.mean(), 1e-3) * 0.5, 0, 1)
        rgb = np.repeat(detail[..., None], 3, axis=2)
    elif mode == 'peel':
        mx = c.max(2); mn = c.min(2); sat = (mx - mn) / np.maximum(mx, 1e-3)
        score = (lum - np.median(lum)) * 2.0 - (sat - np.median(sat)) * 3.0
        mask = np.clip(0.5 + score * 4.0, 0, 1)
        mask = np.asarray(Image.fromarray((mask * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.2))).astype(np.float32) / 255.0
        pl = mask > 0.5
        detail = np.clip(lum / max(lum[pl].mean() if pl.any() else lum.mean(), 1e-3) * 0.5, 0, 1)
        rgb = c * (1 - mask[..., None]) + np.repeat(detail[..., None], 3, axis=2) * mask[..., None]
    else:
        mask = np.zeros((S, S), np.float32); rgb = c

    # relief from the photo's brightness (dark joints and cracks lie deeper), seamless like the colour
    h = np.asarray(Image.fromarray((lum * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.0))).astype(np.float32) / 255.0
    gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5; gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5
    k = 6.0
    nx = -gx * k; ny = gy * k; nz = np.ones_like(h)
    ln = np.sqrt(nx * nx + ny * ny + nz * nz)
    nrm = np.dstack([nx / ln, ny / ln])
    rough = np.clip(0.55 + (0.5 - h) * 0.5, 0.25, 0.95)

    os.makedirs(out, exist_ok=True)
    rgba = np.dstack([rgb, mask])
    Image.fromarray((np.clip(rgba, 0, 1) * 255).astype(np.uint8), 'RGBA').save(os.path.join(out, f'c_{i:02d}.png'), optimize=True)
    nimg = np.dstack([(nrm[..., 0] * 0.5 + 0.5) * 255, (nrm[..., 1] * 0.5 + 0.5) * 255, rough * 255]).astype(np.uint8)
    njpg = os.path.join(out, f'n_{i:02d}.jpg')
    Image.fromarray(nimg, 'RGB').save(njpg, quality=90)
    if os.path.exists(os.path.join(out, f'n_{i:02d}.etc')) or any(f.endswith('.etc') for f in os.listdir(out)):
        etc2.write_etc(njpg, os.path.join(out, f'n_{i:02d}.etc'))
    entry.update({'src': 'photo:' + os.path.basename(photo), 'mode': mode, 'mean': [float(x) for x in c.reshape(-1, 3).mean(0)]})
    json.dump(meta, open(meta_f, 'w'), indent=1)
    print(f"layer {i} ({entry['name']}) now from {os.path.basename(photo)}, mode {mode}")


if __name__ == '__main__':
    main()
