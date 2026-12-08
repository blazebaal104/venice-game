"""New textures for the ACTV stops (imbarcaderi), straight onto their baked atlases - no Blender needed.

Every texel of an atlas is traced back to the pontoon (through the mesh's UVs): which part it belongs to (hull,
deck, cabin wall, roof, steelwork) and where it is in the world (height above the water, position along the
pontoon). Then each part gets its look:
  * weathering, as the real stops have it: green slime and algae at the waterline, rust running down the hull from
    the deck edge, grime splashed up the cabin's lower panels and streaks under the roof edge, a darker worn path
    across the deck where people walk, faded paint on the steel, a dirty roof
  * and/or a photo for a part: projected onto it at real size (a photo of a deck, of the hull's steel, of the
    cabin panels...), its light flattened, blended with the baked detail (seams, bolts, chevrons stay)

Use:  python3 tools/textures/stop_atlas.py [assets/landmarks] [--wear 0..1] [--seed N]
                                           [--photo part=photo.jpg[@metres]] ...      (part: hull deck wall roof steel)
      @metres: how wide the photo is in reality (default: hull/wall 4, deck/roof 3, steel 1)
      The first run keeps the original atlases in tools/textures/stop_originals/ and always starts again from those, so it
      can be run again with other settings; --restore puts the originals back.
Writes actvNN_atlas.jpg and actvNN_atlas.etc (ETC2, what the phones load) for the 12, 16 and 22 m stops.
"""
import sys, os, zlib, struct, shutil
import numpy as np
from PIL import Image, ImageFilter

here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, here)
import etc2  # noqa: E402

ORIG = os.path.join(here, 'stop_originals')      # the untouched atlases (outside assets: not shipped)
PARTS = {"hull": 1, "deck": 2, "wall": 3, "roof": 4, "steel": 5, "other": 6}
WIDTH = {"hull": 4.0, "wall": 4.0, "deck": 3.0, "roof": 3.0, "steel": 1.0}


def read_mesh(p):
    d = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', d[:4])[0]
    return np.frombuffer(d[4:4 + n * 48], '>f4').reshape(n, 12).astype(np.float64)


def part_of(tri):
    """which part a triangle belongs to, from its detail layer, normal and height"""
    layer = int(round(tri[0, 8])); nz = tri[:, 5].mean(); z = tri[:, 2].mean()
    if layer >= 300: return 0                      # name plates: their own sheet, untouched
    if nz > 0.8:
        if z > 2.5: return PARTS["roof"]
        if z > 0.6: return PARTS["deck"]
        return PARTS["other"]
    if nz < -0.8: return PARTS["roof"] if z > 2.5 else PARTS["other"]     # roof underside, deck underside
    if z < 0.95 and layer == 233: return PARTS["hull"]
    if layer == 200: return PARTS["wall"]
    if layer == 233: return PARTS["steel"]
    return PARTS["other"]


def rasterize(mesh, S):
    """per texel: part id, world x y z, normal x y (0 where no triangle)"""
    part = np.zeros((S, S), np.uint8); W = np.zeros((S, S, 5), np.float32)
    for t in range(len(mesh) // 3):
        tri = mesh[t * 3:t * 3 + 3]
        pid = part_of(tri)
        if pid == 0: continue
        uv = tri[:, 6:8] * S
        x0, y0 = np.floor(uv.min(0)).astype(int); x1, y1 = np.ceil(uv.max(0)).astype(int)
        x0 = max(x0 - 1, 0); y0 = max(y0 - 1, 0); x1 = min(x1 + 1, S - 1); y1 = min(y1 + 1, S - 1)
        if x1 < x0 or y1 < y0: continue
        xs, ys = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        (ax, ay), (bx, by), (cx, cy) = uv
        den = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
        if abs(den) < 1e-9: continue
        l1 = ((by - cy) * (xs - cx) + (cx - bx) * (ys - cy)) / den
        l2 = ((cy - ay) * (xs - cx) + (ax - cx) * (ys - cy)) / den
        l3 = 1 - l1 - l2
        eps = 0.6 / max(1.0, np.sqrt(abs(den)))    # a little margin so island edges are covered
        m = (l1 > -eps) & (l2 > -eps) & (l3 > -eps)
        if not m.any(): continue
        pos = l1[..., None] * tri[0, :3] + l2[..., None] * tri[1, :3] + l3[..., None] * tri[2, :3]
        sub = (slice(y0, y1 + 1), slice(x0, x1 + 1))
        part[sub][m] = pid
        W[sub][m] = np.concatenate([pos, np.broadcast_to(tri[:, 3:5].mean(0), pos.shape[:2] + (2,))], -1)[m]
    return part, W


def noise(S, scale, seed, octaves=4):
    """smooth value noise 0..1 (sum of upscaled random grids)"""
    rng = np.random.default_rng(seed); acc = np.zeros((S, S), np.float32); amp = 1.0; tot = 0.0
    for o in range(octaves):
        n = max(2, int(S / scale * (2 ** o)))
        g = Image.fromarray((rng.random((n, n)) * 255).astype(np.uint8)).resize((S, S), Image.BICUBIC)
        acc += np.asarray(g, np.float32) / 255 * amp; tot += amp; amp *= 0.5
    return acc / tot


def field(Wp, scale, seed):
    """noise sampled at world positions (metres): the same pattern runs on across UV seams"""
    rng = np.random.default_rng(seed); n = 64
    g = rng.random((n, n, n)).astype(np.float32)
    p = Wp / scale
    i = np.floor(p).astype(int); f = p - i
    f = f * f * (3 - 2 * f)
    out = np.zeros(Wp.shape[:-1], np.float32)
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                w = (f[..., 0] if dx else 1 - f[..., 0]) * (f[..., 1] if dy else 1 - f[..., 1]) * (f[..., 2] if dz else 1 - f[..., 2])
                out += w * g[(i[..., 0] + dx) % n, (i[..., 1] + dy) % n, (i[..., 2] + dz) % n]
    return out


def fbm(Wp, scale, seed, oct=4):
    s = np.zeros(Wp.shape[:-1], np.float32); a = 1.0; t = 0.0
    for o in range(oct):
        s += field(Wp, scale / 2 ** o, seed + o) * a; t += a; a *= 0.5
    return s / t


def photo_tex(path):
    im = Image.open(path).convert('RGB')
    side = min(im.size); l = (im.width - side) // 2; t = (im.height - side) // 2
    im = im.crop((l, t, l + side, t + side)).resize((512, 512), Image.LANCZOS)
    a = np.asarray(im, np.float32) / 255
    blur = np.asarray(im.filter(ImageFilter.GaussianBlur(80)), np.float32) / 255
    a = np.clip(a / np.maximum(blur, 0.04) * blur.reshape(-1, 3).mean(0), 0, 1)
    # seamless: cross-fade with itself shifted by half
    r = np.roll(np.roll(a, 256, 0), 256, 1); t1 = np.clip((1 - np.abs(np.linspace(-1, 1, 512))) * 3, 0, 1)
    w = np.minimum(t1[:, None], t1[None, :])[..., None]
    return w * a + (1 - w) * r


def project(tex, W, mask, width, flat):
    """the photo laid onto the part at real size: planar from above for decks and roofs, along the wall otherwise"""
    x, y, z, nx, ny = (W[..., k] for k in range(5))
    if flat: u, v = x, y
    else:
        along = np.where(np.abs(nx) > np.abs(ny), y, x)       # a wall facing x runs along y, and the other way
        u, v = along, -z
    px = ((u / width) % 1.0 * 511).astype(int); py = ((v / width) % 1.0 * 511).astype(int)
    out = np.zeros(W.shape[:2] + (3,), np.float32)
    out[mask] = tex[py[mask], px[mask]]
    return out


def restyle(base, part, W, wear, seed, photos):
    S = base.shape[0]
    c = base.copy()
    lum = c @ np.array([0.2126, 0.7152, 0.0722], np.float32)
    x, y, z = W[..., 0], W[..., 1], W[..., 2]
    P = W[..., :3]
    sat = c.max(2) - c.min(2)
    yellow = (c[..., 0] > 0.55) & (c[..., 1] > 0.4) & (c[..., 2] < 0.35)          # ACTV yellow: keep it yellow

    for name, (path, width) in photos.items():
        m = part == PARTS[name]
        if not m.any(): continue
        tex = photo_tex(path)
        pr = project(tex, W, m, width, name in ("deck", "roof"))
        # the photo carries the colour; the baked atlas keeps its detail (relative light) and its markings
        detail = lum / np.maximum(np.median(lum[m]), 0.05)
        mix = pr * np.clip(detail, 0.3, 1.8)[..., None]
        keep = yellow | (sat > 0.35)
        sel = m & ~keep
        c[sel] = np.clip(mix[sel], 0, 1)

    if wear > 0:
        n_big = fbm(P, 2.0, seed); n_fine = fbm(P, 0.35, seed + 10); n_streak = fbm(P * np.array([4.0, 4.0, 0.25]), 1.0, seed + 20)
        def blend(m, col, a):
            a = np.clip(a, 0, 1)[m][..., None]
            c[m] = c[m] * (1 - a) + np.array(col, np.float32) * a
        def darken(m, k):
            c[m] = c[m] * (1 - np.clip(k, 0, 1)[m][..., None])
        hull = part == PARTS["hull"]; deck = part == PARTS["deck"]; wall = part == PARTS["wall"]
        roof = part == PARTS["roof"]; steel = part == PARTS["steel"]
        # hull: slime and weed at the waterline, rust running down from the deck edge, grime towards the water
        slime = np.clip((0.25 - z) / 0.35, 0, 1) * (0.6 + 0.4 * n_fine)
        blend(hull, (0.16, 0.20, 0.09), slime * wear)
        blend(hull, (0.05, 0.06, 0.03), np.clip((-0.05 - z) / 0.3, 0, 1) * wear)
        rust = np.clip((n_streak - 0.55) * 4, 0, 1) * np.clip((z - 0.0) / 0.9, 0, 1) * (0.5 + 0.5 * n_fine)
        blend(hull, (0.36, 0.19, 0.09), rust * 1.0 * wear)
        darken(hull, (0.9 - z) / 1.4 * 0.25 * wear)
        # deck: a darker, smoother path where people walk (along the middle), grime in the corners, faded markings
        path = np.exp(-((y - 0.2) / 1.2) ** 2) * (0.7 + 0.3 * n_big)
        darken(deck, path * 0.22 * wear)
        blend(deck, (0.17, 0.16, 0.14), np.clip((n_big - 0.6) * 3, 0, 1) * 0.5 * wear)
        fade = deck & yellow
        blend(fade, (0.55, 0.52, 0.45), (0.15 + 0.35 * n_fine) * wear)
        # cabin: splash grime up the lower panels, dark streaks hanging under the roof, a slight yellowing
        splash = np.clip((1.9 - z) / 0.9, 0, 1) * (0.5 + 0.5 * n_fine)
        blend(wall & ~yellow, (0.42, 0.40, 0.34), splash * 0.45 * wear)
        streak = np.clip((n_streak - 0.5) * 3, 0, 1) * np.clip((z - 2.6) / 0.8, 0, 1)
        blend(wall & ~yellow, (0.30, 0.29, 0.26), streak * 0.5 * wear)
        blend(wall, (0.80, 0.74, 0.58), 0.12 * wear * n_big)
        # roof: dirt in patches, a few gull droppings
        blend(roof, (0.20, 0.20, 0.18), np.clip((n_big - 0.45) * 2, 0, 1) * 0.5 * wear)
        rng = np.random.default_rng(seed + 99)
        spots = (rng.random((S, S)) < 0.0015 * wear)
        spots = np.asarray(Image.fromarray(spots.astype(np.uint8) * 255).filter(ImageFilter.MaxFilter(3)), np.float32) / 255
        blend(roof, (0.82, 0.82, 0.78), spots * 0.8)
        # steel above the deck: paint worn through to rust on edges and low down
        blend(steel, (0.33, 0.20, 0.11), np.clip((n_fine - 0.62) * 4, 0, 1) * np.clip((2.2 - z) / 1.2, 0.2, 1) * wear)
    return np.clip(c, 0, 1)


def dilate(img, filled):
    """fill the empty texels next to the islands with their colours (no dark seams once mip-mapped)"""
    out = img.copy(); f = filled.copy()
    for _ in range(4):
        acc = np.zeros_like(out); cnt = np.zeros(f.shape, np.float32)
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            sh = np.roll(np.roll(out, dy, 0), dx, 1); sf = np.roll(np.roll(f, dy, 0), dx, 1)
            acc += sh * sf[..., None]; cnt += sf
        new = (~f) & (cnt > 0)
        out[new] = acc[new] / cnt[new][..., None]; f = f | new
    return out


def main():
    a = sys.argv[1:]
    d = next((x for x in a if not x.startswith('--') and '=' not in x and os.path.isdir(x)),
             os.path.join(here, '..', '..', 'app', 'src', 'main', 'assets', 'landmarks'))
    wear = float(a[a.index('--wear') + 1]) if '--wear' in a else 0.8
    seed = int(a[a.index('--seed') + 1]) if '--seed' in a else 7
    photos = {}
    for i, x in enumerate(a):
        if x == '--photo':
            part, rest = a[i + 1].split('=', 1)
            path, _, wm = rest.partition('@')
            if part not in WIDTH: sys.exit(f"part {part}? one of {', '.join(WIDTH)}")
            photos[part] = (path, float(wm) if wm else WIDTH[part])
    for L in (12, 16, 22):
        atlas = os.path.join(d, f'actv{L}_atlas.jpg'); orig = os.path.join(ORIG, f'actv{L}_atlas_orig.jpg')
        if not os.path.exists(atlas): continue
        if not os.path.exists(orig): os.makedirs(ORIG, exist_ok=True); shutil.copy(atlas, orig)
        if '--restore' in a:
            shutil.copy(orig, atlas)
        else:
            base = np.asarray(Image.open(orig).convert('RGB'), np.float32) / 255
            S = base.shape[0]
            part, W = rasterize(read_mesh(os.path.join(d, f'actv{L}.mesh')), S)
            out = restyle(base, part, W, wear, seed + L, photos)
            out = np.where((part > 0)[..., None], out, base)
            Image.fromarray((out * 255).round().astype(np.uint8)).save(atlas, quality=92)
            print(f'{L} m stop: ' + ', '.join(f'{k} {int((part == v).sum())} px' for k, v in PARTS.items()))
        if os.path.exists(os.path.join(d, f'actv{L}_atlas.etc')) or '--etc' in a:
            etc2.write_etc(atlas, os.path.join(d, f'actv{L}_atlas.etc'))
    print('done' + (' (originals back)' if '--restore' in a else ''))


if __name__ == '__main__':
    main()
