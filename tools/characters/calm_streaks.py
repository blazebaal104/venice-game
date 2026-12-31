"""Takes the scan streaks out of a garment's picture. fab_street12_top0.jpg (jacket and the shirt under it) came with hundreds of thin
dark blue dashes along the picture's rows: on the body they read as compression garbage, not as cloth. A dash is 1 to 4 rows high and long:
the median of a column over more rows than that drops it and keeps what is larger (folds, the two shades, the pockets, the zip). What
that takes from the zip and the edges of the pieces is given back where the picture is dark on purpose.
usage: python3 calm_streaks.py IN.jpg OUT.jpg [rows=13]   (once, on the original from git: 'git show e60ea588:PATH > IN.jpg')"""
import sys
import numpy as np
from PIL import Image
from scipy import ndimage as nd

def calm(a, rows=13):
    a = a.astype(np.float32); lum = a @ np.float32([.299, .587, .114])
    m = np.stack([nd.median_filter(a[..., k], size=(rows, 1), mode='nearest') for k in range(3)], -1)
    m = np.stack([nd.median_filter(m[..., k], size=(5, 5), mode='nearest') for k in range(3)], -1)
    m = nd.gaussian_filter(m, (1.6, 1.0, 0))
    # a trace of the weave, without its rows: what is left of the light after a row's own neighbours are taken away
    fine = lum - nd.uniform_filter1d(lum, 9, axis=1); fine -= nd.uniform_filter1d(fine, 5, axis=0)
    out = m + np.clip(fine, -6, 6)[..., None] * 0.35
    # the zip, the pockets' mouths, the empty ground between the pieces: solid black areas stay as they were
    solid = nd.binary_opening(lum < 26, np.ones((7, 7))); keep = nd.gaussian_filter(nd.binary_dilation(solid, iterations=2).astype(np.float32), 1.0)[..., None]
    return np.clip(out * (1 - keep) + a * keep, 0, 255)

if __name__ == '__main__':
    im = np.asarray(Image.open(sys.argv[1]).convert('RGB')); Image.fromarray(calm(im, int(sys.argv[3]) if len(sys.argv) > 3 else 13).round().astype(np.uint8)).save(sys.argv[2], quality=88)
