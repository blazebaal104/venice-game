"""The pictures in app/src/main/assets that the phone unpacks itself, in the smallest form that still is the same picture: PNGs
as lossless WebP (pixel for pixel, the hidden colours under alpha 0 too), JPEGs as WebP where it comes out at least 12 % smaller at 41 dB or
better. The file keeps its name: Android, PIL and Blender go by what is inside, and the names are written in models and code.
Left alone: what tools or the map editor (Java's ImageIO) read, the tiles of the map, the loading screens (a JPEG opens faster) and what the police job's authors hold.
Use: python3 tools/textures/pictures.py [--write]"""
import sys, io, os, glob
import numpy as np
from concurrent.futures import ProcessPoolExecutor
from PIL import Image
A = 'app/src/main/assets/'
KEEP = ('tex/', 'landmarks/', 'bridges/', 'maptiles/', 'jobs/gun/', 'jobs/police', 'weapons/', 'boats/', 'loading/')
def one(p):
    n = p[len(A):]; d = open(p, 'rb').read()
    if n.startswith(KEEP) or n.rsplit('.', 1)[0] + '.etc' in ETC or d[:4] == b'RIFF' or len(d) < 4000: return n, len(d), len(d), 'left', None
    im = Image.open(io.BytesIO(d)); im.load(); o = io.BytesIO()
    if d[:4] == b'\x89PNG':
        if im.mode not in ('RGB', 'RGBA'): im = im.convert('RGBA' if 'transparency' in im.info or 'A' in im.mode else 'RGB')
        im.save(o, 'WEBP', lossless=True, exact=True, quality=100, method=6); b = o.getvalue()
        assert np.array_equal(np.asarray(im), np.asarray(Image.open(io.BytesIO(b)).convert(im.mode))), n
        return (n, len(d), len(b), 'lossless', b) if len(b) < len(d) else (n, len(d), len(d), 'left', None)
    if im.mode != 'RGB': return n, len(d), len(d), 'left', None
    a = np.asarray(im).astype(np.float32)
    for q in (82, 86, 90, 93, 96):
        o = io.BytesIO(); im.save(o, 'WEBP', quality=q, method=6, use_sharp_yuv=True); b = o.getvalue()
        if len(b) > len(d) * 0.88: break
        mse = ((np.asarray(Image.open(io.BytesIO(b)).convert('RGB')).astype(np.float32) - a) ** 2).mean()
        if 10 * np.log10(255 ** 2 / max(mse, 1e-9)) >= 41: return n, len(d), len(b), 'q%d' % q, b
    return n, len(d), len(d), 'left', None
ETC = {os.path.relpath(f, A) for f in glob.glob(A + '**/*.etc', recursive=True)}
if __name__ == '__main__':
    fs = [f for e in ('png', 'jpg') for f in glob.glob(A + '**/*.' + e, recursive=True)]; import collections; c = collections.defaultdict(lambda: [0, 0, 0])
    with ProcessPoolExecutor(4) as ex:
        for n, a, b, how, data in ex.map(one, fs, chunksize=4):
            k = c[how]; k[0] += 1; k[1] += a; k[2] += b
            if data and '--write' in sys.argv: open(A + n, 'wb').write(data)
    for k, v in sorted(c.items()): print('%-9s %4d files %7.2f -> %7.2f MB' % (k, v[0], v[1] / 1e6, v[2] / 1e6))
