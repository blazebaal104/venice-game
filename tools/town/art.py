"""The pictures of the shops, all drawn here: what is behind the windows, the signs, goods, posters. -> assets/town/town.etc. No real names or brands. Usage: python3 art.py ASSETS [preview.png]"""
import sys, os, struct, math, numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'textures'))
W = 1024; GF = '/usr/share/fonts/truetype/google-fonts/'; F = dict(serif=GF + 'Lora-Variable.ttf', ital=GF + 'Lora-Italic-Variable.ttf', sans=GF + 'Poppins-Medium.ttf', bold=GF + 'Poppins-Bold.ttf', old=GF + 'ofl/cardo/Cardo-Regular.ttf', wood=GF + 'ofl/crimsontext/CrimsonText-Bold.ttf')
ROOMS = ['bar', 'ristorante', 'forno', 'vetri', 'maschere', 'abiti', 'frutta', 'farmacia']
SIGNS = [('CAFFÈ', 'serif', '#2b1a12', '#e9d7a8'), ('BACARO', 'wood', '#5a1f1a', '#f0e2c0'), ('OSTERIA', 'wood', '#22382c', '#eadfb8'), ('TRATTORIA', 'serif', '#efe6d2', '#6b1d18'), ('RISTORANTE', 'old', '#14202c', '#d9b86a'), ('CICCHETTI E VINO', 'ital', '#3b2a1c', '#f3e6c6'), ('GELATERIA', 'bold', '#f6f1e6', '#b5476a'), ('PASTICCERIA', 'ital', '#7a2e3a', '#f7e8d0'),
         ('PANIFICIO', 'wood', '#a8763a', '#fff3da'), ('ALIMENTARI', 'bold', '#e8e2d2', '#2e5a34'), ('FRUTTA E VERDURA', 'bold', '#2f6b3a', '#f7f3dc'), ('FARMACIA', 'sans', '#f4f6f4', '#1b7a3e'), ('TABACCHI', 'bold', '#15233f', '#f4f4f4'), ('LIBRERIA', 'serif', '#25392f', '#e8dcb4'), ('MASCHERE', 'old', '#2a1030', '#e0bd62'), ('VETRI DI MURANO', 'old', '#0f3a4a', '#dff0f2'),
         ('SOUVENIR', 'bold', '#c8b48a', '#3a2a1a'), ('ABBIGLIAMENTO', 'sans', '#1d1d1f', '#efece6'), ('BOUTIQUE', 'sans', '#5a4632', '#f3ead9'), ('ANTICHITÀ', 'old', '#3a2417', '#d8bd83'), ('CARTOLERIA', 'serif', '#6d2230', '#f5ead2'), ('FERRAMENTA', 'bold', '#33434f', '#f0d23c'), ('FIORI', 'ital', '#f4efe2', '#3f7a43'), ('GIOIELLI', 'old', '#0e0e12', '#d8c083'),
         ('ALBERGO', 'serif', '#1c2f48', '#e6d3a0'), ('LOCANDA', 'wood', '#6a3b22', '#f1dfb9'), ('BAR', 'bold', '#9b2020', '#fbf2dc'), ('ENOTECA', 'ital', '#411522', '#ead4a8'), ('PIZZA AL TAGLIO', 'bold', '#b8361f', '#fff4dc'), ('PESCHERIA', 'wood', '#204a63', '#f3f1e4'), ('MAGLIERIA', 'ital', '#f3ede0', '#5b4a6a'), ('COLORI E PENNELLI', 'serif', '#eadfc4', '#2a4a66')]
TILES = ['menu', 'poster1', 'poster2', 'poster3', 'giornali', 'arance', 'mele', 'insalata', 'radicchio', 'pomodori', 'pesce', 'gerani', 'ciclamini', 'serranda', 'tabacchi', 'croce']
rnd = np.random.default_rng(11)
def col(c): return tuple(int(x) for x in np.clip(c, 0, 255))
def vary(c, a=25): return col(np.array(c) + rnd.normal(0, a, 3))
def room(kind):
    S = 2; w, h = 256 * S, 192 * S; base = dict(bar=(120, 82, 52), ristorante=(150, 112, 78), forno=(176, 140, 96), vetri=(74, 92, 104), maschere=(92, 58, 62), abiti=(170, 160, 148), frutta=(120, 124, 88), farmacia=(205, 214, 208))[kind]; im = Image.new('RGB', (w, h), col(base)); d = ImageDraw.Draw(im)
    for y in range(h): k = 0.55 + 0.6 * math.exp(-((y - h * 0.25) / (h * 0.42)) ** 2); d.line([(0, y), (w, y)], fill=col(np.array(base) * k))
    def shelf(y, x0=0.03, x1=0.97): d.rectangle([w * x0, y, w * x1, y + 5], fill=col(np.array(base) * 0.4))
    def lamp(x, y=0.12): im2 = Image.new('L', (w, h), 0); e = ImageDraw.Draw(im2); e.ellipse([w * x - 46, h * y - 34, w * x + 46, h * y + 46], fill=170); im.paste((255, 228, 172), mask=im2.filter(ImageFilter.GaussianBlur(20))); ImageDraw.Draw(im).ellipse([w * x - 9, h * y - 9, w * x + 9, h * y + 9], fill=(255, 244, 214)); d.line([(w * x, 0), (w * x, h * y - 8)], fill=(40, 30, 24), width=2)
    if kind in ('bar', 'ristorante'):
        for r in range(3 if kind == 'bar' else 2):
            y = h * (0.26 + 0.13 * r); shelf(y); x = w * 0.05
            while x < w * 0.93: b = rnd.choice([0, 1, 2, 3]); c = [(34, 66, 38), (92, 30, 26), (196, 160, 82), (214, 210, 196)][b]; t = rnd.integers(9, 15); d.rectangle([x, y - 34, x + t, y], fill=vary(c, 14)); d.rectangle([x + t * .32, y - 47, x + t * .68, y - 33], fill=vary(c, 14)); d.rectangle([x + 1, y - 22, x + t - 1, y - 9], fill=(228, 220, 198)); x += t + rnd.integers(3, 9)
        if kind == 'bar':
            d.rectangle([0, h * .66, w, h], fill=(66, 40, 26)); d.rectangle([0, h * .635, w, h * .67], fill=(196, 186, 170)); d.rectangle([w * .56, h * .46, w * .80, h * .635], fill=(172, 176, 180)); d.rectangle([w * .58, h * .50, w * .78, h * .54], fill=(60, 60, 64)); d.ellipse([w * .60, h * .56, w * .66, h * .62], fill=(40, 34, 30))
            for i in range(7): x = w * (.08 + .06 * i); d.rectangle([x, h * .60, x + 14, h * .635], fill=(244, 240, 230))
            d.ellipse([w * .24, h * .33, w * .33, h * .62], fill=(48, 34, 30)); d.ellipse([w * .25, h * .27, w * .32, h * .37], fill=(196, 146, 116)); d.rectangle([w * .245, h * .46, w * .325, h * .635], fill=(236, 232, 224))
        else:
            for i, x in enumerate((.10, .38, .68)): y = h * .72; d.polygon([(w * x, y), (w * (x + .22), y), (w * (x + .25), h * .98), (w * (x - .03), h * .98)], fill=(232, 224, 208)); [d.ellipse([w * (x + .05 + .09 * k) - 6, y - 24, w * (x + .05 + .09 * k) + 6, y - 6], outline=(240, 240, 236), width=2) for k in (0, 1)]; d.ellipse([w * (x + .1) - 5, y - 12, w * (x + .1) + 5, y - 2], fill=(255, 214, 130))
            d.rectangle([w * .74, h * .30, w * .92, h * .52], fill=(120, 86, 40)); d.rectangle([w * .755, h * .32, w * .905, h * .50], fill=(86, 122, 140))
    elif kind == 'forno':
        for r in range(4):
            y = h * (0.30 + 0.16 * r); shelf(y); x = w * .05
            while x < w * .92: a = rnd.integers(16, 44); d.ellipse([x, y - rnd.integers(16, 26), x + a, y + 1], fill=vary((196, 134, 66), 18)); x += a + 3
        d.rectangle([0, h * .80, w, h], fill=(226, 214, 190)); [d.ellipse([w * (.03 + .06 * i), h * .73, w * (.03 + .06 * i) + 24, h * .80], fill=vary([(240, 214, 190), (150, 70, 60), (232, 190, 96)][i % 3], 12)) for i in range(16)]
    elif kind == 'vetri':
        for r in range(4):
            y = h * (0.28 + 0.2 * r); shelf(y); x = w * .05
            while x < w * .92:
                c = [(28, 96, 190), (196, 36, 44), (32, 150, 120), (226, 150, 40), (130, 60, 160), (190, 224, 230)][rnd.integers(0, 6)]; a = rnd.integers(18, 34); t = rnd.integers(24, 52); d.ellipse([x, y - t * .6, x + a, y], fill=vary(c, 10)); d.rectangle([x + a * .36, y - t, x + a * .64, y - t * .5], fill=vary(c, 10)); d.ellipse([x + a * .2, y - t * .5, x + a * .42, y - t * .28], fill=(240, 246, 250)); x += a + rnd.integers(6, 14)
    elif kind == 'maschere':
        for r in range(3):
            for i in range(7):
                x = w * (.08 + .135 * i) + rnd.normal(0, 4); y = h * (.24 + .27 * r) + rnd.normal(0, 3); c = [(232, 224, 208), (206, 168, 72), (150, 30, 40), (30, 30, 36), (40, 80, 120)][rnd.integers(0, 5)]; d.ellipse([x - 19, y - 25, x + 19, y + 27], fill=vary(c, 8)); d.ellipse([x - 13, y - 9, x - 4, y - 2], fill=(20, 14, 14)); d.ellipse([x + 4, y - 9, x + 13, y - 2], fill=(20, 14, 14)); 
                if rnd.random() < .4: d.polygon([(x - 3, y - 2), (x + 4, y - 2), (x + 10, y + 32)], fill=vary(c, 16))
                if rnd.random() < .4: [d.line([(x, y - 20), (x - 22 + 9 * k, y - 44)], fill=vary((190, 40, 60), 40), width=4) for k in range(6)]
    elif kind == 'abiti':
        for g in (0.16, 0.42, 0.68, 0.90): x = w * g; c = vary([(120, 40, 44), (40, 56, 84), (190, 176, 150), (54, 70, 56)][rnd.integers(0, 4)], 14); d.ellipse([x - 10, h * .20, x + 10, h * .29], fill=(214, 206, 196)); d.polygon([(x - 26, h * .32), (x + 26, h * .32), (x + 32, h * .74), (x - 32, h * .74)], fill=c); d.rectangle([x - 2, h * .74, x + 2, h * .95], fill=(70, 70, 74))
        d.rectangle([0, h * .94, w, h], fill=(210, 200, 186))
    elif kind == 'frutta':
        for r in range(3):
            for i in range(6):
                x = w * (.02 + .163 * i); y = h * (.34 + .24 * r); d.rectangle([x, y, x + w * .15, y + h * .20], fill=(150, 110, 66)); c = [(226, 128, 30), (190, 34, 30), (92, 142, 48), (222, 196, 60), (120, 24, 52), (232, 226, 206)][rnd.integers(0, 6)]
                for k in range(26): a = x + 5 + rnd.random() * (w * .15 - 20); b = y + rnd.random() * h * .11 - 8; d.ellipse([a, b, a + 13, b + 13], fill=vary(c, 18))
    else:
        for r in range(4):
            y = h * (0.26 + 0.17 * r); shelf(y); x = w * .04
            while x < w * .94: a = rnd.integers(10, 24); t = rnd.integers(16, 34); d.rectangle([x, y - t, x + a, y], fill=vary((226, 230, 228), 20)); d.rectangle([x, y - t * .5, x + a, y - t * .3], fill=vary([(40, 130, 80), (40, 90, 170), (200, 60, 60)][rnd.integers(0, 3)], 10)); x += a + 2
        d.rectangle([0, h * .86, w, h], fill=(236, 240, 238))
    for x in ((.3, .7) if kind != 'farmacia' else (.2, .5, .8)): lamp(x, .08)
    return im.resize((256, 192), Image.LANCZOS)
def sign(t, f, bg, fg):
    im = Image.new('RGB', (1024, 192), bg); d = ImageDraw.Draw(im); s = 150
    while True:
        ft = ImageFont.truetype(F[f], s); b = d.textbbox((0, 0), t, font=ft); 
        if b[2] - b[0] < 900 and b[3] - b[1] < 120: break
        s -= 4
    d.rectangle([12, 12, 1011, 179], outline=fg, width=5); d.text((512 - (b[0] + b[2]) / 2, 96 - (b[1] + b[3]) / 2), t, font=ft, fill=fg); return im.resize((256, 48), Image.LANCZOS)
def tile(k):
    S = 256; im = Image.new('RGB', (S, S), (120, 96, 66)); d = ImageDraw.Draw(im)
    def many(c, a, n, sh=18, bg=(40, 30, 20)):
        d.rectangle([0, 0, S, S], fill=bg)
        for i in range(n): x, y = rnd.random(2) * (S + a) - a; q = vary(c, sh); d.ellipse([x, y, x + a, y + a], fill=col(np.array(q) * .6)); d.ellipse([x + 1, y, x + a - 3, y + a - 4], fill=q); d.ellipse([x + a * .25, y + a * .18, x + a * .45, y + a * .36], fill=col(np.array(q) * 1.3))
    if k == 'menu': d.rectangle([0, 0, S, S], fill=(28, 30, 28)); f = ImageFont.truetype(F['ital'], 40); d.text((60, 14), 'Menù', font=f, fill=(240, 236, 220)); g = ImageFont.truetype(F['sans'], 19); [d.text((22, 74 + 29 * i), t, font=g, fill=(222, 218, 204)) for i, t in enumerate(['Sarde in saor', 'Baccalà mantecato', 'Bigoli in salsa', 'Risi e bisi', 'Fegato alla veneziana', 'Ombra de vin'])]
    elif k.startswith('poster'):
        i = int(k[-1]); c = [(196, 60, 44), (34, 70, 110), (228, 186, 76)][i - 1]; d.rectangle([0, 0, S, S], fill=c); f = ImageFont.truetype(F['bold'], 34); t = [('CONCERTO', 'DI NATALE'), ('MOSTRA', 'LAGUNA'), ('REGATA', 'DEI REMI')][i - 1]
        [d.arc([20 + 12 * q, 90 + 10 * q, 236 - 12 * q, 250 - 6 * q], 180, 360, fill=col(np.array(c) * 1.35), width=6) for q in range(6)] if i != 3 else [d.line([(128, 150), (128 + 110 * math.cos(q), 150 + 90 * math.sin(q))], fill=(250, 240, 214), width=5) for q in np.linspace(3.3, 6.1, 7)]; d.text((18, 16), t[0], font=f, fill=(250, 244, 228)); d.text((18, 52), t[1], font=f, fill=(250, 244, 228))
    elif k == 'giornali':
        d.rectangle([0, 0, S, S], fill=(70, 74, 78))
        for r in range(3):
            for i in range(4): x = 6 + 62 * i; y = 8 + 82 * r; d.rectangle([x, y, x + 56, y + 74], fill=vary([(236, 232, 220), (230, 200, 90), (200, 70, 60), (90, 140, 180)][rnd.integers(0, 4)], 10)); d.rectangle([x + 4, y + 5, x + 52, y + 17], fill=vary((40, 40, 46), 20)); d.rectangle([x + 4, y + 24, x + 34, y + 52], fill=vary((130, 120, 110), 40)); [d.line([(x + 4, y + 56 + 5 * q), (x + 50, y + 56 + 5 * q)], fill=(120, 120, 116), width=2) for q in range(3)]
    elif k == 'arance': many((230, 132, 30), 44, 90)
    elif k == 'mele': many((178, 36, 32), 42, 90, 30)
    elif k == 'pomodori': many((206, 44, 28), 34, 130)
    elif k == 'insalata': many((112, 158, 58), 62, 60, 26, (30, 50, 22)); [d.arc([x, y, x + 40, y + 40], a, a + 140, fill=vary((190, 214, 130), 12), width=4) for x, y, a in zip(rnd.random(70) * S, rnd.random(70) * S, rnd.random(70) * 360)]
    elif k == 'radicchio': many((112, 22, 50), 62, 60, 14, (40, 10, 20)); [d.arc([x, y, x + 40, y + 40], a, a + 120, fill=(226, 206, 206), width=4) for x, y, a in zip(rnd.random(60) * S, rnd.random(60) * S, rnd.random(60) * 360)]
    elif k == 'pesce':
        d.rectangle([0, 0, S, S], fill=(214, 226, 232)); [d.ellipse([x, y, x + 14, y + 12], fill=vary((226, 236, 242), 10)) for x, y in rnd.random((160, 2)) * S]
        for i in range(17): x = rnd.random() * 190 - 6; y = 6 + 15 * i; c = [(150, 160, 172), (196, 120, 104), (110, 122, 132)][rnd.integers(0, 3)]; d.ellipse([x, y, x + 74, y + 18], fill=vary(c, 8)); d.polygon([(x + 70, y + 9), (x + 90, y), (x + 90, y + 18)], fill=vary(c, 8)); d.line([(x + 8, y + 5), (x + 66, y + 6)], fill=(232, 238, 240), width=3); d.ellipse([x + 7, y + 5, x + 12, y + 10], fill=(10, 10, 12))
    elif k in ('gerani', 'ciclamini'): many((66, 104, 48), 34, 130, 18, (26, 40, 18)); [d.ellipse([x, y, x + 20, y + 20], fill=vary((200, 28, 40) if k == 'gerani' else (232, 214, 224), 18)) for x, y in rnd.random((64, 2)) * S]
    elif k == 'serranda': [d.rectangle([0, y, S, y + 16], fill=col(np.array((126, 130, 130)) * (0.72 + 0.4 * ((y // 16) % 2)))) for y in range(0, S, 16)]
    elif k == 'tabacchi': d.rectangle([0, 0, S, S], fill=(16, 40, 92)); d.rectangle([12, 12, S - 13, S - 13], outline=(244, 244, 244), width=8); d.text((74, 6), 'T', font=ImageFont.truetype(F['bold'], 190), fill=(250, 250, 250))
    elif k == 'croce': d.rectangle([0, 0, S, S], fill=(8, 30, 16)); d.rectangle([92, 24, 164, 232], fill=(60, 230, 110)); d.rectangle([24, 92, 232, 164], fill=(60, 230, 110))
    return im.resize((128, 128), Image.LANCZOS)
def rect(kind, i):
    """u0, v0, u1, v1 on the sheet, half a pixel in"""
    x, y, w, h = (i % 4 * 256, i // 4 * 192, 256, 192) if kind == 'room' else (i % 4 * 256, 384 + i // 4 * 48, 256, 48) if kind == 'sign' else (i % 8 * 128, 768 + i // 8 * 128, 128, 128); e = 1.0; return ((x + e) / W, (y + e) / W, (x + w - e) / W, (y + h - e) / W)
def sheet():
    im = Image.new('RGB', (W, W)); [im.paste(room(k), (i % 4 * 256, i // 4 * 192)) for i, k in enumerate(ROOMS)]; [im.paste(sign(*s), (i % 4 * 256, 384 + i // 4 * 48)) for i, s in enumerate(SIGNS)]; [im.paste(tile(k), (i % 8 * 128, 768 + i // 8 * 128)) for i, k in enumerate(TILES)]; return im
if __name__ == '__main__':
    import etc2; im = sheet(); im.save(sys.argv[2] if len(sys.argv) > 2 else '/tmp/town.png'); os.makedirs(sys.argv[1] + '/town', exist_ok=True); im.save('/tmp/town_sheet.png'); etc2.write_etc('/tmp/town_sheet.png', sys.argv[1] + '/town/town.etc')
