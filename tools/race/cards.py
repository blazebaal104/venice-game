"""The races' cards: the filmed run's pictures ([jobs:garefoto], a flight over each course) without what the film writes over them. Usage: python3 cards.py SHOTS_DIR ASSETS"""
import sys, os, glob
from PIL import Image, ImageEnhance
D, A = sys.argv[1:]; os.makedirs(A + '/race/cards', exist_ok=True); n = 0
for f in sorted(glob.glob(D + '/carta-*.jpg')):
    im = Image.open(f).convert('RGB'); w, h = im.size; im = im.crop((0, int(h * .05), w, int(h * .75))); W = 640; im = im.resize((W, int(im.height * W / im.width)), Image.LANCZOS); im = ImageEnhance.Color(ImageEnhance.Contrast(im).enhance(1.10)).enhance(1.18)
    o = A + '/race/cards/' + os.path.basename(f)[6:-4] + '.webp'; im.save(o, quality=66, method=6); n += os.path.getsize(o)
print(len(glob.glob(A + '/race/cards/*')), 'cards', n // 1024, 'KB')
