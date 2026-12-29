"""The pictures of the town kit, 512 x 512 each, one above the other in one array: surfaces that repeat (Poly Haven, CC0), the market's goods (heaps.py), the signs, street names, posters. All invented names; no real brand. Usage: sheet.py TEX HEAPS OUT"""
import sys, os, math, numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter, ImageChops
S = 512; R = np.random.default_rng(12); G = '/usr/share/fonts/truetype/google-fonts/'
F = dict(serif=G + 'Lora-Variable.ttf', ital=G + 'Lora-Italic-Variable.ttf', sans=G + 'Poppins-Medium.ttf', bold=G + 'Poppins-Bold.ttf', old=G + 'ofl/cardo/Cardo-Regular.ttf', wood=G + 'ofl/crimsontext/CrimsonText-Bold.ttf')
font = lambda f, s: ImageFont.truetype(F[f], s)
SURF = [('muro', None, 1.0), ('assi', 'green_rough_planks', 1), ('noce', 'dark_wood', 0), ('tavola', 'wood_table_001', 0), ('grezzo', 'weathered_planks', 0), ('rovere', 'oak_veneer_01', 0), ('scrostato', 'wood_peeling_paint_weathered', 1), ('serranda', 'painted_metal_shutter', 1), ('ruggine', 'green_metal_rust', 0), ('metallo', 'metal_plate', 1), ('marmo', 'marble_01', 0), ('cuoio', 'brown_leather', 0), ('juta', 'hessian_230', 0), ('tela', 'rough_linen', 1), ('lana', 'wool_boucle', 1), ('quadri', 'gingham_check', 0), ('pietra', None, 0), ('vimini', None, 0), ('intonaco', 'plastered_wall_02', 1), ('pannelli', 'wooden_panels', 0)]
GOODS = ['arance', 'mandarini', 'mele', 'limoni', 'pere', 'melograni', 'kiwi', 'cipolle', 'patate', 'pomodori', 'radicchio', 'tardivo', 'insalata', 'carciofi', 'zucche', 'melanzane', 'zucchine', 'carote', 'finocchi', 'banane', 'branzini', 'orate', 'triglie', 'sarde', 'gamberi', 'vongole', 'seppie', 'salmone', 'ghiaccio', 'fiori', 'pane', 'sacchi']
import importlib.util
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
import art; SIGNS = art.SIGNS
STREETS = ['RIVA DEL VIN', 'RIVA DEL FERO', 'CALLE LARGA', 'SOTOPORTEGO', 'CAMPO S. BARTOLOMIO', 'RUGA DEI ORESI', 'CAMPO DE LA PESCARIA', 'CASARIA', 'RIVA DE BIASIO', 'FONDAMENTA', 'CALLE DEL FORNO', 'RAMO', 'CORTE', 'SALIZADA', 'RIO TERA', 'PER RIALTO']
SMALL = ['menu', 'listino', 'poster1', 'poster2', 'poster3', 'giornali1', 'giornali2', 'cartoline', 'lettere', 'farmacia', 'tabacchi', 'ombre', 'prezzo1', 'prezzo2', 'prezzo3', 'orari']
def base(k): return len(SURF) if k == 'goods' else len(SURF) + 8 if k == 'sign' else len(SURF) + 8 + 7 if k == 'street' else len(SURF) + 8 + 7 + 1
COUNT = len(SURF) + 8 + 7 + 1 + 1
LAYER = {n: i for i, (n, _, _) in enumerate(SURF)}
def cell(kind, i):
    """layer, u0, v0, u1, v1 (v downwards)"""
    if kind in ('goods', 'small'): c = 2 if kind == 'goods' else 4; w = 1 / c; e = .004; l, k = divmod(i, c * c); return base(kind) + l, k % c * w + e, k // c * w + e, k % c * w + w - e, k // c * w + w - e
    if kind == 'sign': l, k = divmod(i, 5); return base(kind) + l, .004, k * 96 / S + .003, .996, (k + 1) * 96 / S - .003
    l, k = divmod(i, 16); return base(kind) + l, k % 2 * .5 + .003, k // 2 * .125 + .003, k % 2 * .5 + .497, k // 2 * .125 + .122
def tilenoise(n, seed=0, oct=(4, 8, 16, 32, 64)):
    r = np.random.default_rng(seed); o = np.zeros((n, n))
    for k in oct: g = r.normal(size=(k, k)); im = Image.fromarray(np.tile(g, (3, 3)).astype(np.float32)).resize((3 * n, 3 * n), Image.BICUBIC); o += np.asarray(im)[n:2 * n, n:2 * n] / k ** .5 * 2
    return o / o.std()
def surface(n, f, norm, tex):
    if n == 'muro': a = 236 + 5 * tilenoise(S, 1) + 3 * R.normal(size=(S, S)); d = tilenoise(S, 2, (3, 6, 12)); a -= 16 * np.clip(d - 1.1, 0, 2); return np.repeat(a[..., None], 3, 2)
    if n == 'pietra':        # Istrian stone: pale, veined, grey in its hollows
        a = 1 + .045 * tilenoise(S, 5) + .03 * tilenoise(S, 6, (32, 64, 128)); v = np.abs(tilenoise(S, 7, (3, 6, 12, 24))); a -= .12 * np.exp(-(v / .07) ** 2); st = tilenoise(S, 8, (4, 8)); a -= .07 * np.clip(st, 0, 2); r = np.array([208, 203, 190.]); return a[..., None] * r
    if n == 'vimini':
        y, x = np.mgrid[0:S, 0:S]; p = S / 16; q = ((x // p + y // p) % 2); h = np.sin((x % p) / p * np.pi); v = np.sin((y % p) / p * np.pi); st = .75 + .25 * np.sin(np.where(q == 0, y, x) * 2 * np.pi / p * 4); a = np.where(q == 0, h, v) ** .5 * st; return np.clip(a[..., None] * [196, 150, 96], 20, 255)
    im = Image.open(f'{tex}/{f}_d.jpg').convert('RGB').resize((S, S), Image.LANCZOS); a = np.asarray(im).astype(float)
    if norm: l = a @ [.3, .59, .11]; a = np.repeat(np.clip(l / np.percentile(l, 92) * 238, 0, 255)[..., None], 3, 2)          # it takes the colour it is given
    return a
def worn(im, k=1.0, seed=0):
    a = np.asarray(im).astype(float); h, w = a.shape[:2]; n = tilenoise(max(h, w), 40 + seed)[:h, :w]; g = 1 + .05 * k * n; a = a * g[..., None]; m = np.clip(tilenoise(max(h, w), 60 + seed, (24, 48, 96))[:h, :w] - 2.0, 0, 1) * k; return Image.fromarray(np.clip(a * (1 - .45 * m[..., None]), 0, 255).astype(np.uint8))
def text(d, c, t, f, w, h, fill, top=160):
    s = top
    while True:
        q = font(f, s); b = d.textbbox((0, 0), t, font=q)
        if b[2] - b[0] <= w and b[3] - b[1] <= h or s < 8: break
        s -= 2
    d.text((c[0] - (b[0] + b[2]) / 2, c[1] - (b[1] + b[3]) / 2), t, font=q, fill=fill)
def sign(i):
    t, f, bg, fg = SIGNS[i]; W, H = 1024, 192; im = Image.new('RGB', (W, H), bg); d = ImageDraw.Draw(im); dark = sum(im.getpixel((5, 5))) < 380; edge = tuple(int(c * (.6 if not dark else 1.7) + (0 if not dark else 14)) for c in im.getpixel((5, 5)))
    st = i % 4
    if st in (0, 2):        # a painted board with a gilt line
        d.rectangle([0, 0, W - 1, 10], fill=tuple(min(255, int(c * 1.25 + 12)) for c in im.getpixel((50, 50)))); d.rectangle([0, H - 12, W, H], fill=tuple(int(c * .6) for c in im.getpixel((50, 50)))); d.rounded_rectangle([20, 24, W - 21, H - 25], 22 if st == 0 else 2, outline=fg, width=4)
        for x in (52, W - 52): d.polygon([(x, H / 2 - 16), (x + 16, H / 2), (x, H / 2 + 16), (x - 16, H / 2)], outline=fg, width=3) if st == 0 else d.ellipse([x - 9, H / 2 - 9, x + 9, H / 2 + 9], fill=fg)
    sh = Image.new('RGB', (W, H), bg); m = Image.new('L', (W, H), 0); text(ImageDraw.Draw(m), (W / 2, H / 2), t, f, W - 170, 104, 255); off = ImageChops.offset(m, 4, 6).filter(ImageFilter.GaussianBlur(4)); im.paste(Image.new('RGB', (W, H), tuple(int(c * .45) for c in im.getpixel((60, 60)))), mask=off); im.paste(Image.new('RGB', (W, H), fg), mask=m); hi = ImageChops.subtract(m, ImageChops.offset(m, 2, 2)); im.paste(Image.new('RGB', (W, H), (255, 250, 235)), mask=hi.point(lambda v: v // 3)); return worn(im, .8, i).resize((S, 96), Image.LANCZOS)
def street(i):      # a nizioleto: whitewash with a black line, the letters stencilled
    W, H = 512, 128; im = Image.new('RGB', (W, H), (232, 228, 214)); d = ImageDraw.Draw(im); d.rectangle([5, 5, W - 6, H - 6], outline=(28, 26, 24), width=3); t = STREETS[i]
    if len(t) > 13 and ' ' in t: k = t.rfind(' ', 0, 13); [text(d, (W / 2, y), q, 'old', W - 60, 38, (26, 24, 22)) for q, y in ((t[:k], 38), (t[k + 1:], 90))]
    else: text(d, (W / 2, H / 2), t, 'old', W - 60, 54, (26, 24, 22))
    if i == 15: d.rectangle([5, 5, W - 6, H - 6], outline=(28, 26, 24), width=3); im = Image.fromarray(np.clip(np.asarray(im) * [.96, .78, .25], 0, 255).astype(np.uint8))
    return worn(im, 1.5, i).resize((256, 64), Image.LANCZOS)
def small(k):
    W = 384; im = Image.new('RGB', (W, W), (240, 236, 224)); d = ImageDraw.Draw(im); z = np.random.default_rng(len(k) * 7 + ord(k[-1]))
    if k in ('menu', 'ombre'):
        d.rectangle([0, 0, W, W], fill=(30, 33, 31)); d.rectangle([0, 0, W - 1, W - 1], outline=(120, 82, 48), width=16); text(d, (W / 2, 52), 'Menù' if k == 'menu' else 'Ombre e cicchetti', 'ital', 280, 44, (244, 240, 226)); d.line([(70, 86), (W - 70, 86)], fill=(214, 180, 96), width=3)
        for i, (t, p) in enumerate([('Sarde in saor', '9'), ('Baccalà mantecato', '11'), ('Bigoli in salsa', '12'), ('Risi e bisi', '11'), ('Fegato alla veneziana', '15'), ('Seppie al nero', '16'), ('Tiramisù', '6')] if k == 'menu' else [("Ombra bianca", '1,5'), ('Ombra rossa', '1,5'), ('Spritz', '4'), ('Polpetta', '2'), ('Crostino', '2'), ('Mezzo uovo', '1,5'), ('Folpetto', '3')]): d.text((36, 102 + 36 * i), t, font=font('sans', 23), fill=(230, 226, 212)); d.text((W - 62, 102 + 36 * i), p, font=font('sans', 23), fill=(230, 200, 120))
    elif k == 'listino': d.rectangle([8, 8, W - 9, W - 9], outline=(90, 30, 26), width=5); text(d, (W / 2, 48), 'Listino prezzi', 'ital', 260, 36, (90, 30, 26)); [(d.rectangle([40, 92 + 27 * i, 40 + z.integers(110, 200), 100 + 27 * i], fill=(90, 86, 80)), d.rectangle([W - 84, 92 + 27 * i, W - 44, 100 + 27 * i], fill=(90, 86, 80))) for i in range(10)]
    elif k[:6] == 'poster':
        i = int(k[-1]); c = [(150, 34, 30), (24, 58, 92), (214, 168, 60)][i - 1]
        for y in range(W): d.line([(0, y), (W, y)], fill=tuple(int(q * (1.15 - .55 * y / W)) for q in c))
        if i == 1:
            for q in range(5): d.line([(0, 236 + q * 11), (W, 236 + q * 11)], fill=(240, 224, 190), width=2)
            for q in range(9): x = 30 + q * 40; y = 232 + int(24 * math.sin(q * 1.3)); d.ellipse([x, y, x + 17, y + 13], fill=(250, 240, 214)); d.line([(x + 16, y + 6), (x + 16, y - 36)], fill=(250, 240, 214), width=3)
        elif i == 2: [d.arc([-60 + 20 * q, 190 + 17 * q, W + 60 - 12 * q, 460], 180, 360, fill=(120 + 14 * q, 170 + 9 * q, 200), width=7) for q in range(8)]; d.ellipse([250, 130, 318, 198], fill=(246, 214, 140))
        else: [d.polygon([(40 + 52 * q, 300), (92 + 52 * q, 300), (110 + 52 * q, 232), (100 + 52 * q, 228)], fill=(120 - 10 * q, 40, 36)) for q in range(6)]; d.rectangle([0, 304, W, 318], fill=(36, 74, 92))
        a, b = [('CONCERTO', 'di Natale'), ('LAGUNA', 'fotografie'), ('REGATA', 'dei remi')][i - 1]; text(d, (W / 2, 50), a, 'bold', W - 50, 50, (250, 244, 228)); text(d, (W / 2, 104), b, 'ital', W - 90, 40, (250, 244, 228)); text(d, (W / 2, 354), ['26 dicembre, ore 20.30', 'fino al 6 gennaio', 'domenica, ore 11'][i - 1], 'sans', W - 80, 24, (250, 244, 228))
    elif k[:8] == 'giornali' or k == 'cartoline':
        d.rectangle([0, 0, W, W], fill=(58, 60, 62)); n = 4 if k != 'cartoline' else 6; w = W // n
        for r in range(n if k == 'cartoline' else 3):
            hh = W // (n if k == 'cartoline' else 3)
            for i in range(n):
                x, y = i * w + 4, r * hh + 4; c = [(236, 232, 222), (222, 186, 60), (186, 44, 40), (60, 120, 170), (236, 232, 222), (90, 140, 90), (214, 120, 150), (24, 34, 60)][z.integers(0, 8)]; d.rectangle([x, y, x + w - 8, y + hh - 9], fill=c)
                if k == 'cartoline': d.rectangle([x, y, x + w - 8, y + hh * .5], fill=(150, 190, 220)); d.rectangle([x, y + hh * .62, x + w - 8, y + hh - 9], fill=(50, 110, 110)); [d.rectangle([x + 4 + 12 * q, y + hh * .36 - 4 * (q % 2), x + 14 + 12 * q, y + hh * .64], fill=[(200, 110, 70), (224, 180, 110), (190, 80, 70)][q % 3]) for q in range(4)]
                else: ink = (30, 30, 34) if sum(c) > 380 else (244, 240, 230); d.rectangle([x + 6, y + 6, x + w - 16, y + 22], fill=ink if r else (170, 30, 30)); d.ellipse([x + 24, y + 38, x + 56, y + 78], fill=(214, 168, 140)); d.rectangle([x + 14, y + 74, x + 68, y + 104], fill=tuple(int(q) for q in z.integers(30, 200, 3))); [d.line([(x + 8, y + 108 + 5 * q), (x + w - 20 - 8 * (q % 2), y + 108 + 5 * q)], fill=ink, width=2) for q in range(2)]
    elif k == 'lettere': d.rectangle([0, 0, W, W], fill=(176, 26, 24)); d.rectangle([24, 90, W - 24, 128], fill=(20, 14, 14)); d.rectangle([24, 90, W - 24, 128], outline=(220, 70, 60), width=4); text(d, (W / 2, 46), 'LETTERE', 'bold', 280, 40, (246, 240, 230)); d.rectangle([90, 190, W - 90, 320], fill=(240, 236, 226)); [d.rectangle([110, 208 + 20 * i, W - 110 - 20 * (i % 3), 214 + 20 * i], fill=(90, 90, 90)) for i in range(5)]
    elif k == 'farmacia': d.rectangle([0, 0, W, W], fill=(6, 22, 12)); d.rectangle([140, 40, 244, 344], fill=(60, 235, 115)); d.rectangle([40, 140, 344, 244], fill=(60, 235, 115)); d.rectangle([158, 58, 226, 326], fill=(16, 90, 44)); d.rectangle([58, 158, 326, 226], fill=(16, 90, 44)); d.rectangle([172, 72, 212, 312], fill=(90, 255, 150)); d.rectangle([72, 172, 312, 212], fill=(90, 255, 150))
    elif k == 'tabacchi': d.rectangle([0, 0, W, W], fill=(14, 34, 84)); d.rectangle([16, 16, W - 17, W - 17], outline=(244, 244, 244), width=12); text(d, (W / 2, W / 2), 'T', 'bold', 280, 250, (250, 250, 250), 340)
    elif k[:6] == 'prezzo':          # four cards in one, written by hand, no two the same (place.py takes a quarter)
        i = int(k[-1]) - 1; h = W // 2
        for q, (n, pr) in enumerate([[('Radicchio', '4,50'), ('Carciofi', '1,20'), ('Mele', '2,30'), ('Zucca', '1,90')], [('S. Erasmo', '3,60'), ('Limoni', '2,80'), ('Finocchi', '2,20'), ('Patate', '1,50')], [('Branzino', '19,00'), ('Orata', '16,50'), ('Seppie', '14,00'), ('Sarde', '7,80')]][i]):
            x, y = q % 2 * h, q // 2 * h; bg = [(236, 204, 70), (240, 236, 224), (34, 40, 37)][i]; ink = [(24, 22, 20), (24, 36, 70), (246, 240, 224)][i]; d.rectangle([x, y, x + h, y + h], fill=bg); d.rectangle([x + 5, y + 5, x + h - 6, y + h - 6], outline=tuple(int(v * .75) for v in bg) if i < 2 else (120, 126, 118), width=3); text(d, (x + h / 2, y + 44), n, 'ital', h - 22, 46, [(150, 20, 20), ink, (250, 226, 90)][i]); text(d, (x + h / 2, y + 112), pr, 'bold', h - 30, 74, ink, 200); text(d, (x + h / 2, y + 168), 'al pezzo' if n == 'Carciofi' else '€ al kg', 'sans', h - 60, 24, ink)
    else: d.rectangle([14, 14, W - 15, W - 15], outline=(40, 60, 90), width=5); text(d, (W / 2, 62), 'Orario', 'serif', 240, 44, (40, 60, 90)); [d.text((44, 110 + 38 * i), t, font=font('sans', 24), fill=(50, 50, 50)) for i, t in enumerate(['lun - ven   9 - 19.30', 'sabato       9 - 20', 'domenica   10 - 18', 'martedì  chiuso'])]
    return worn(im, .6, len(k)).resize((128, 128), Image.LANCZOS)
def build(tex, heaps):
    L = [np.clip(surface(n, f, k, tex), 0, 255).astype(np.uint8) for n, f, k in SURF]
    for l in range(8):
        im = Image.new('RGB', (S, S))
        for q in range(4):
            n = GOODS[l * 4 + q]
            if n == 'sacchi': g = Image.fromarray(np.clip(surface('juta', 'hessian_230', 0, tex), 0, 255).astype(np.uint8)).resize((256, 256))
            else: g = Image.open(f'{heaps}/{n}.png').convert('RGB'); g = Image.fromarray(np.clip(np.asarray(g) * .90, 0, 255).astype(np.uint8))
            im.paste(g.resize((256, 256)), (q % 2 * 256, q // 2 * 256))
        L.append(np.asarray(im))
    for l in range(7):
        im = Image.new('RGB', (S, S), (60, 50, 40)); [im.paste(sign(l * 5 + q), (0, q * 96)) for q in range(5) if l * 5 + q < len(SIGNS)]; L.append(np.asarray(im))
    im = Image.new('RGB', (S, S)); [im.paste(street(i), (i % 2 * 256, i // 2 * 64)) for i in range(16)]; L.append(np.asarray(im)); im = Image.new('RGB', (S, S)); [im.paste(small(k), (i % 4 * 128, i // 4 * 128)) for i, k in enumerate(SMALL)]; L.append(np.asarray(im)); assert len(L) == COUNT; return L
def etca(L, path, levels=8):
    """'ETCA', width, layers, levels; then level by level each layer's blocks"""
    import struct; sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../textures')); import etc2; n = L[0].shape[0]
    with open(path, 'wb') as o:
        o.write(b'ETCA' + struct.pack('>3i', n, len(L), levels))
        for k in range(levels):
            for a in L: o.write(etc2.encode_image(np.asarray(Image.fromarray(a).resize((n >> k,) * 2, Image.BOX))))
if __name__ == '__main__':
    TEX, HEAPS, OUT = sys.argv[1:4]; L = build(TEX, HEAPS); etca(L, OUT); o = Image.new('RGB', (10 * 190, -(-len(L) // 10) * 190)); [o.paste(Image.fromarray(a).resize((188, 188)), (i % 10 * 190, i // 10 * 190)) for i, a in enumerate(L)]; o.save('/tmp/kit/sheet.jpg'); np.savez('/tmp/kit/sheet.npz', L=np.array(L)); print(len(L), 'layers', os.path.getsize(OUT) // 1024, 'KB')
