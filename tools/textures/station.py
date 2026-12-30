"""The police stations' pictures as the GPU reads them (assets/jobs/station): a room's lamp light and daylight together in one ETC2 RGBA
sheet (the whole and the half size, no other levels), the walls' and the prints' sheets, every object's picture with its gloss.
Uncompressed they were 100 to 190 MB of graphics memory from the moment one walked in. The JPEGs stay the sources; the APK leaves them out.
Use: python3 tools/textures/station.py [name...]"""
import glob, os, sys
import numpy as np
from concurrent.futures import ProcessPoolExecutor
from PIL import Image
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import etc2a
D = 'app/src/main/assets/jobs/station/'
def job(j):
    kind, n = j; rd = lambda f, m: np.asarray(Image.open(D + f).convert(m)).astype(np.float32)
    if kind == 'light': a = rd(n + '_lamp.jpg', 'RGB'); d = rd(n + '_day.jpg', 'L'); etc2a.write(np.dstack([a, d]), D + n + '_light.etc', n + ' light', True, 2)
    elif kind == 'sheet': a = rd(n + '.jpg', 'RGB'); etc2a.write(np.dstack([a, np.full(a.shape[:2], 255.0)]), D + n + '.etc', n, False)
    else:
        c = Image.open(D + n + '.jpg').convert('RGB'); a = Image.open(D + n + '_a.jpg').convert('L'); w, h = c.size
        # (the gloss is half as big: the nearest of its pixels, as the game did it)
        q = np.asarray(a); al = q[np.minimum(q.shape[0] - 1, np.arange(h) * q.shape[0] // h)][:, np.minimum(q.shape[1] - 1, np.arange(w) * q.shape[1] // w)]
        etc2a.write(np.dstack([np.asarray(c).astype(np.float32), al.astype(np.float32)]), D + n + '.etc', n, True)
if __name__ == '__main__':
    J = [('light', os.path.basename(f)[:-9]) for f in sorted(glob.glob(D + '*_lamp.jpg'))] + [('sheet', 'rooms'), ('sheet', 'prints')] + [('prop', 'props/' + os.path.basename(f)[:-6]) for f in sorted(glob.glob(D + 'props/*_a.jpg'))]
    if sys.argv[1:]: J = [j for j in J if j[1] in sys.argv[1:]]
    J.sort(key=lambda j: j[0] != 'light')
    with ProcessPoolExecutor(3) as ex: list(ex.map(job, J))
