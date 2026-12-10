"""Are the self-test's pictures pictures? One line per missing or blank one (all one colour: nothing was drawn)."""
import os, sys
from PIL import Image, ImageStat
WANT = ["canal-grande", "san-marco", "giudecca", "murano", "lido", "damaged", "wasted", "respawn", "realistic"]
d = sys.argv[1]
for n in WANT:
    p = os.path.join(d, n + ".png")
    if not os.path.exists(p) or os.path.getsize(p) == 0:
        print(f"no picture of {n}"); continue
    im = Image.open(p).convert("RGB"); w, h = im.size
    # the upper middle: the city and the sky, clear of the HUD's corners
    s = ImageStat.Stat(im.crop((w * 3 // 10, h // 8, w * 7 // 10, h * 5 // 8)))
    print(f"{n}: spread {max(s.stddev):.1f}, mean {[round(x) for x in s.mean]}", file=sys.stderr)
    if max(s.stddev) < 4:
        print(f"the picture of {n} is blank (spread {max(s.stddev):.1f}, mean {[round(x) for x in s.mean]})")
