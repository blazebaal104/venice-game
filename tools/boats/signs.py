"""The boats' sheet of signs (assets/boats/decals.png, 8 x 14 cells of 256 x 64): the names of the boats, on little varnished boards, take the
place of the last registration plates. Writes cells.txt (name u0 v0 u1 v1) for the makers.  python3 tools/boats/signs.py, then tools/textures/etc2.py"""
import os, sys
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__)); PNG = os.path.join(HERE, '../../app/src/main/assets/boats/decals.png')
NAMES = ['ADRIANA', 'BEPI', 'NINA', 'SAN MARCO', 'LA BIANCA', 'MARIETTA', 'S. ERASMO', 'TORCELLO', 'BURANELLA', 'NANE', 'GIGIA', 'STELLA', 'CA\' MIA', 'MOROSINA', 'EL MORO', 'ZANZE', 'PELLESTRINA', 'BORA', 'LAGUNA', 'ANZOLA', 'FENICE', 'COCAL', 'MARINA']
REGS = 56 - len(NAMES)
TXT = ['ambulanza', 'polizia', 'polizia_locale', 'carabinieri', 'finanza', 'pompieri', 'costiera', 'poste', 'veritas', 'taxi', 'hotel', 'frigo', '118', 'suem', 'chk']
def cell(i): x, y = (i % 8) * 256, (1 + i // 8) * 64; return x, y, (x / 2048, y / 1024, (x + 256) / 2048, (y + 64) / 1024)
if __name__ == '__main__':
    import random; r = random.Random(1977); regs = ['VE %d%s' % (r.randint(1000, 39999), r.choice(['', '', ' A', ' B', ' N'])) for _ in range(56)]; out = []; i = 0
    for hp in (2.5, 4, 6, 9.9, 15, 20, 25, 40, 60, 90, 115, 150, 200):
        for c in ('black', 'grey', 'white'): out.append(('ob_%g_%s' % (hp, c), cell(i)[2])); i += 1
    for k in regs[:REGS]: out.append(('reg_' + k.replace(' ', '_'), cell(i)[2])); i += 1
    im = Image.open(PNG).convert('RGB'); d = ImageDraw.Draw(im)
    for k, n in enumerate(NAMES):
        x, y, uv = cell(i); i += 1
        for q in range(64): t = .5 + .5 * ((q * 37) % 11) / 11; d.line([x, y + q, x + 255, y + q], fill=(int(96 * t + 30), int(44 * t + 14), int(18 * t + 8)))
        d.rectangle([x + 4, y + 4, x + 251, y + 59], outline=(214, 170, 84), width=2); f = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf', 34 if len(n) < 9 else 27); w = d.textlength(n, font=f); d.text((x + (256 - w) / 2, y + (11 if len(n) < 9 else 16)), n, font=f, fill=(240, 214, 150)); out.append(('name_%d' % k, uv))
    for t in TXT: out.append(('txt_' + t, cell(i)[2])); i += 1
    im.save(PNG); open(HERE + '/cells.txt', 'w').write('\n'.join('%s %.6f %.6f %.6f %.6f' % ((n,) + uv) for n, uv in out) + '\n'); print(len(out), 'cells')
