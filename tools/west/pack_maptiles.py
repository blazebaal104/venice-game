#!/usr/bin/env python3
"""Pack the PNG pyramid from MapRaster.kt into assets/maptiles as WebP (lossy q82: flat map art,
~11 MB for the whole lagoon at 0.5 m/px). Usage: pack_maptiles.py <png-dir> <assets/maptiles>"""
import glob, os, shutil, sys
from PIL import Image
src, dst = sys.argv[1], sys.argv[2]
shutil.rmtree(dst, ignore_errors=True)
tot = 0
for f in sorted(glob.glob(os.path.join(src, '*', '*.png'))):
    lv = os.path.basename(os.path.dirname(f))
    os.makedirs(os.path.join(dst, lv), exist_ok=True)
    o = os.path.join(dst, lv, os.path.basename(f)[:-4] + '.webp')
    Image.open(f).convert('RGB').save(o, 'WEBP', quality=82, method=5)
    tot += os.path.getsize(o)
shutil.copy(os.path.join(src, 'index.txt'), os.path.join(dst, 'index.txt'))
print('%.1f MB' % (tot / 1e6))
