"""The printed things of the rooms (prints.png/jpg, one sheet) and where each is (prints.json). All invented, no real insignia. python3 prints.py OUT.jpg OUT.json"""
import sys, json, math, random
from PIL import Image, ImageDraw, ImageFont, ImageFilter
GF = '/usr/share/fonts/truetype/google-fonts/ofl/'; I = '/usr/share/fonts/opentype/inter/Inter-'
def F(s, w='Regular'): return ImageFont.truetype(I + w + '.otf', s)
def SERIF(s): return ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf', s)
def MONO(s): return ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf', s)
ITEMS = {}; R = random.Random(4)
def new(name, w, h, bg=(250, 249, 245)): im = Image.new('RGB', (w, h), bg); ITEMS[name] = im; return im, ImageDraw.Draw(im)
def mid(d, x, y, t, f, c): d.text((x, y), t, font=f, fill=c, anchor='mm')
def lines(d, x, y, w, n, gap=11, c=(120, 122, 128), th=3):
    for i in range(n): d.rectangle((x, y + i * gap, x + w * (R.uniform(.35, .7) if i == n - 1 or R.random() < .12 else R.uniform(.9, 1)), y + i * gap + th), fill=c)
NAVY = (22, 44, 86); RED = (180, 32, 28)
def head(d, w, t, sub='COMUNE DI VENEZIA', c=NAVY): d.rectangle((0, 0, w, 34), fill=c); d.text((10, 17), sub, font=F(13, 'Bold'), fill=(255, 255, 255), anchor='lm'); y = 54
def sheet(name, title, body, c=NAVY, w=220, h=311):
    im, d = new(name, w, h); head(d, w, title, c=c); y = 50
    for t in title.split('|'): d.text((12, y), t, font=F(22, 'Bold'), fill=c); y += 25
    y += 6
    for t in body:
        if t == '-': d.line((12, y + 4, w - 12, y + 4), fill=(190, 190, 190), width=2); y += 12
        elif t.startswith('#'): lines(d, 12, y + 3, w - 26, int(t[1:])); y += 11 * int(t[1:]) + 8
        else: d.text((12, y), t, font=F(14, 'Medium'), fill=(40, 42, 48)); y += 19
    return im, d
sheet('n_orari', 'ORARI|SPORTELLO', ['Lun - Ven   8.30 - 13.00', 'Giovedì   15.00 - 17.00', '-', 'Denunce: sempre,', 'giorno e notte.', '-', '#5'])
im, d = sheet('n_limiti', 'LIMITI DI|VELOCITÀ', [], c=(16, 86, 112)); y = 116
for a, b in (('Rii', '5 km/h'), ('Canal Grande', '7 km/h'), ('Giudecca', '11 km/h'), ('Laguna', '20 km/h')): d.rounded_rectangle((12, y, 208, y + 40), 8, fill=(225, 238, 242)); d.text((22, y + 20), a, font=F(16, 'SemiBold'), fill=(20, 50, 60), anchor='lm'); d.text((200, y + 20), b, font=F(17, 'Bold'), fill=RED, anchor='rm'); y += 46
im, d = new('n_gatto', 220, 311, (255, 252, 240)); mid(d, 110, 34, 'SMARRITO', F(34, 'Black'), RED); d.rectangle((25, 62, 195, 200), fill=(196, 206, 214))
for e in ((74, 92, 146, 158), (64, 140, 156, 214)): d.ellipse(e, fill=(212, 132, 58))
d.polygon(((78, 106), (82, 74), (102, 94)), fill=(212, 132, 58)); d.polygon(((142, 106), (138, 74), (118, 94)), fill=(212, 132, 58)); d.ellipse((92, 114, 101, 125), fill=(30, 40, 20)); d.ellipse((119, 114, 128, 125), fill=(30, 40, 20)); d.polygon(((106, 130), (114, 130), (110, 136)), fill=(120, 50, 50)); d.rectangle((25, 200, 195, 216), fill=(255, 252, 240))
for t, y in (('MOSÈ, gatto rosso', 226), ('Castello, zona San Lorenzo', 248), ('Non sa nuotare.', 268), ('Ricompensa: cicheti', 290)): mid(d, 110, y, t, F(15, 'SemiBold'), (40, 40, 40))
sheet('n_ordin', 'ORDINANZA|N. 214', ['Rio di San Lorenzo', 'divieto di transito', 'per lavori ai fondali', '-', '#7'], c=(90, 30, 34)); sheet('n_oggetti', 'OGGETTI|SMARRITI', ['Ritiro allo sportello 2', '-', '14 ombrelli', '3 remi', '1 violoncello', '1 dentiera', '-', '#4'], c=(30, 92, 60)); sheet('n_marea', 'MAREA|OGGI', ['Avvisi via radio', 'canale 13', '-', '#3', '-', '#4'], c=(16, 86, 112)); sheet('n_turni', 'TURNI DI|SERVIZIO', [], c=(50, 54, 62))
d = ImageDraw.Draw(ITEMS['n_turni'])
for r in range(9):
    for q in range(6): d.rectangle((12 + q * 33, 112 + r * 21, 42 + q * 33, 130 + r * 21), fill=(226, 228, 232) if q == 0 or r == 0 else R.choice([(178, 210, 240), (248, 214, 150), (190, 196, 206), (250, 250, 250)]))
im, d = new('poster_piano', 420, 594, (18, 88, 116))
for i in range(9): d.line([(x, 370 + i * 26 + 10 * math.sin(x / 34 + i * 1.7)) for x in range(0, 421, 5)], fill=(40 + i * 9, 130 + i * 9, 158 + i * 7), width=6)
d.polygon(((70, 330), (350, 330), (318, 388), (100, 388)), fill=(236, 236, 230)); d.rectangle((190, 286, 268, 332), fill=(206, 214, 218)); d.rectangle((198, 294, 260, 318), fill=(40, 70, 90)); d.rectangle((70, 326, 350, 334), fill=RED)
mid(d, 210, 82, 'CHI VA PIANO', F(50, 'Black'), (255, 255, 255)); mid(d, 210, 142, 'SALVA VENEZIA', F(46, 'Black'), (255, 206, 84)); mid(d, 210, 200, 'Il moto ondoso consuma le rive.', F(22, 'Medium'), (226, 240, 244)); mid(d, 210, 562, 'POLIZIA LOCALE', F(24, 'Bold'), (255, 255, 255))
im, d = new('poster_nodi', 420, 594, (240, 232, 210)); mid(d, 210, 52, 'I NODI DEL MARINAIO', F(31, 'Black'), NAVY)
for k in range(6):
    cx = 115 + (k % 2) * 190; cy = 150 + (k // 2) * 155; pts = [(cx + 62 * math.sin(a * (2 + k % 3) + k) * math.cos(a * .5), cy + 44 * math.sin(a * (3 - k % 2) + k * .7)) for a in [i * .05 for i in range(126)]]; d.line(pts, fill=(120, 84, 44), width=13, joint='curve'); d.line(pts, fill=(214, 176, 112), width=8, joint='curve'); mid(d, cx, cy + 66, ('Gassa', 'Parlato', 'Savoia', 'Piano', 'Bandiera', 'Mezzo collo')[k], F(17, 'SemiBold'), (60, 50, 40))
# the city from the water, framed: painted here
im, d = new('quadro', 480, 330)
for y in range(330): t = y / 330; d.line((0, y, 480, y), fill=tuple(int(a + (b - a) * min(1, t * 1.7)) for a, b in zip((120, 160, 200), (244, 206, 160))) if y < 200 else tuple(int(a + (b - a) * (y - 200) / 130) for a, b in zip((196, 178, 160), (54, 92, 110))))
x = 0
while x < 480: w = R.randint(16, 40); h = R.randint(26, 58); c = R.choice([(176, 112, 86), (204, 160, 116), (190, 134, 100), (150, 96, 80)]); d.rectangle((x, 200 - h, x + w, 200), fill=c); [d.rectangle((x + 4 + i * 8, 200 - h + 8 + j * 14, x + 7 + i * 8, 200 - h + 15 + j * 14), fill=(70, 50, 48)) for i in range(max(1, w // 9)) for j in range(max(1, h // 18))]; x += w
d.rectangle((300, 60, 318, 200), fill=(170, 92, 70)); d.polygon(((298, 62), (320, 62), (309, 30)), fill=(90, 130, 120)); d.pieslice((120, 110, 190, 180), 180, 360, fill=(150, 160, 164)); d.rectangle((120, 144, 190, 200), fill=(222, 212, 196)); d.line((40, 262, 150, 262), fill=(20, 20, 24), width=7); d.line((40, 262, 32, 244), fill=(20, 20, 24), width=4); d.line((150, 262, 160, 248), fill=(20, 20, 24), width=4); ITEMS['quadro'] = ITEMS['quadro'].filter(ImageFilter.GaussianBlur(.8))
im, d = new('attestato', 300, 212, (250, 244, 226)); d.rectangle((8, 8, 291, 203), outline=(160, 124, 60), width=4); mid(d, 150, 48, 'ENCOMIO', SERIF(26), (110, 80, 30)); lines(d, 60, 82, 180, 4, 14, (150, 140, 120), 2); d.ellipse((130, 148, 170, 188), fill=RED)
def sign(name, t, w, h, bg, fg=(255, 255, 255), s=None, wt='Bold', sub=None):
    im, d = new(name, w, h, bg); s = s or int(h * .5); f = F(s, wt)
    while d.textlength(t, font=f) > w * .92: s -= 1; f = F(s, wt)
    mid(d, w / 2, h / 2 - (h * .12 if sub else 0), t, f, fg)
    if sub: mid(d, w / 2, h * .79, sub, F(int(h * .19), 'Medium'), fg)
sign('s_comando', 'COMANDO POLIZIA LOCALE', 900, 110, NAVY, sub='Città di Venezia'); sign('s_commiss', 'COMMISSARIATO SAN MARCO', 900, 110, (70, 48, 32), (240, 214, 150), sub='Fondamenta San Lorenzo')
for k, t in (('info', 'INFORMAZIONI'), ('operativa', 'CENTRALE OPERATIVA'), ('spogliatoio', 'SPOGLIATOIO'), ('celle', 'CAMERE DI SICUREZZA'), ('comandante', 'IL COMANDANTE'), ('armeria', 'ARMERIA · REPERTI'), ('privato', 'SOLO PERSONALE'), ('attesa', 'ATTENDERE QUI')): sign('d_' + k, t, 330, 62, (226, 228, 230), (28, 32, 40), 30, 'SemiBold')
im, d = new('uscita', 300, 110, (8, 120, 62)); d.text((92, 55), 'USCITA', font=F(50, 'Bold'), fill=(255, 255, 255), anchor='lm'); d.ellipse((44, 14, 62, 32), fill='white'); d.line((52, 36, 46, 62), fill='white', width=13); d.line((46, 62, 62, 76, 58, 96), fill='white', width=9, joint='curve'); d.line((46, 62, 34, 78, 18, 80), fill='white', width=9, joint='curve'); d.line((54, 42, 74, 50), fill='white', width=7); d.line((50, 42, 32, 52), fill='white', width=7)
im, d = new('numero', 300, 120, (14, 8, 8)); mid(d, 150, 60, 'A 47', F(88, 'Black'), (255, 66, 40)); im, d = new('ticket', 130, 180, (206, 32, 32)); mid(d, 65, 40, 'PRENDI', F(24, 'Bold'), 'white'); mid(d, 65, 66, 'IL NUMERO', F(18, 'Bold'), 'white'); d.rectangle((30, 100, 100, 150), fill=(250, 250, 250)); mid(d, 65, 125, 'A 48', F(24, 'Bold'), (20, 20, 20))
im, d = new('orologio', 256, 256, (246, 246, 242))
for k in range(60): a = k * math.pi / 30; r = 104 if k % 5 else 92; d.line((128 + r * math.sin(a), 128 - r * math.cos(a), 128 + 116 * math.sin(a), 128 - 116 * math.cos(a)), fill=(20, 20, 24), width=2 if k % 5 else 7)
im, d = new('tastiera', 440, 140, (26, 27, 30))
for r in range(5):
    x = 8
    while x < 330: w = 21 if not (r == 4 and 80 < x < 200) else 118; d.rounded_rectangle((x, 8 + r * 26, min(x + w, 332), 30 + r * 26), 3, fill=(52, 54, 60)); x += w + 3
    for q in range(4): d.rounded_rectangle((342 + q * 24, 8 + r * 26, 363 + q * 24, 30 + r * 26), 3, fill=(52, 54, 60))
im, d = new('telefono', 120, 150, (34, 36, 40)); d.rectangle((14, 10, 106, 44), fill=(150, 176, 150)); mid(d, 60, 27, 'INT. 101', F(16, 'Medium'), (20, 40, 20))
for r in range(4):
    for q in range(3): d.rounded_rectangle((16 + q * 31, 56 + r * 22, 41 + q * 31, 73 + r * 22), 3, fill=(210, 212, 214)); mid(d, 28 + q * 31, 64 + r * 22, '123456789*0#'[r * 3 + q], F(13, 'Bold'), (30, 30, 30))
def ui(name, title, w=512, h=300, bg=(236, 239, 243)): im, d = new(name, w, h, bg); d.rectangle((0, 0, w, 26), fill=NAVY); d.text((10, 13), title, font=F(14, 'SemiBold'), fill='white', anchor='lm'); return im, d
im, d = ui('m_registro', 'REGISTRO INGRESSI'); 
for r in range(10): d.rectangle((10, 36 + r * 25, 502, 57 + r * 25), fill=(255, 255, 255) if r % 2 else (222, 229, 238)); lines(d, 20, 45 + r * 25, 90, 1); lines(d, 150, 45 + r * 25, 180, 1); d.rectangle((420, 41 + r * 25, 490, 53 + r * 25), fill=R.choice([(80, 170, 100), (230, 160, 50), (200, 70, 60)]))
im, d = ui('m_verbale', 'VERBALE - NUOVO'); d.rectangle((10, 36, 330, 290), fill='white'); lines(d, 22, 50, 280, 20, 12); d.rectangle((342, 36, 502, 150), fill=(190, 200, 212)); d.ellipse((396, 52, 448, 104), fill=(120, 130, 146)); d.pieslice((376, 104, 468, 190), 180, 360, fill=(120, 130, 146)); d.rectangle((342, 160, 502, 196), fill=(40, 120, 200)); mid(d, 422, 178, 'SALVA', F(16, 'Bold'), 'white'); lines(d, 342, 212, 160, 6)
im, d = ui('m_posta', 'POSTA (12)'); d.rectangle((0, 26, 130, 300), fill=(214, 220, 230)); lines(d, 12, 44, 90, 7, 22)
for r in range(6): d.rectangle((140, 36 + r * 43, 502, 74 + r * 43), fill='white'); lines(d, 152, 46 + r * 43, 200, 1, th=5, c=(40, 60, 100)); lines(d, 152, 60 + r * 43, 320, 1)
for k in range(3):
    im, d = new(f'carta{k}', 210, 297, (250, 249, 244)); lines(d, 20, 26, 110, 2, 14, (30, 50, 90), 5); lines(d, 20, 68, 168, (17, 9, 13)[k])
    if k == 1: d.rectangle((20, 180, 188, 262), outline=(120, 120, 120), width=2); [d.line((20, 180 + q * 20, 188, 180 + q * 20), fill=(150, 150, 150)) for q in range(5)]
    if k == 2: d.ellipse((130, 220, 186, 276), outline=(40, 60, 150), width=4); d.line((30, 252, 60, 236, 74, 262, 110, 240), fill=(20, 30, 110), width=3)
im, d = new('giornale', 260, 360, (232, 228, 216)); mid(d, 130, 30, 'LA LAGUNA', SERIF(36), (24, 24, 24)); d.line((10, 54, 250, 54), fill=(40, 40, 40), width=2); d.text((12, 62), 'Acqua alta, il vento gira', font=F(19, 'Bold'), fill=(24, 24, 24)); d.rectangle((12, 92, 150, 186), fill=(140, 144, 146)); lines(d, 160, 94, 88, 9, 10); [lines(d, 12 + q * 82, 200, 72, 15, 10) for q in range(3)]
im, d = new('calendario', 220, 300, (252, 252, 250)); d.rectangle((0, 0, 220, 110), fill=(60, 120, 150)); d.polygon(((30, 90), (190, 90), (174, 104), (48, 104)), fill='white'); d.polygon(((108, 86), (108, 22), (160, 86)), fill=(250, 240, 220)); mid(d, 110, 130, 'DICEMBRE', F(22, 'Bold'), RED)
for k in range(31): x = 24 + ((k + 1) % 7) * 29; y = 162 + (k + 1) // 7 * 27; mid(d, x, y, str(k + 1), F(15, 'Medium'), RED if (k + 1) % 7 == 6 else (40, 40, 44))
im, d = new('caffe', 300, 620, (30, 32, 36)); d.rectangle((14, 14, 286, 250), fill=(92, 50, 26)); mid(d, 150, 62, 'CAFFÈ', F(56, 'Black'), (255, 226, 180)); d.ellipse((96, 116, 204, 160), fill=(250, 244, 232)); d.ellipse((108, 122, 192, 152), fill=(70, 34, 16)); d.arc((190, 122, 232, 156), 270, 90, fill=(250, 244, 232), width=8); [d.arc((118 + k * 26, 78, 140 + k * 26, 116), 90, 270, fill=(255, 240, 220), width=4) for k in range(3)]; mid(d, 150, 205, '0,60 €', F(34, 'Bold'), (255, 255, 255))
for r in range(6): d.rounded_rectangle((24, 268 + r * 38, 170, 298 + r * 38), 6, fill=(232, 226, 214)); d.text((34, 283 + r * 38), ('Espresso', 'Macchiato', 'Cappuccino', 'Cioccolata', 'Tè al limone', 'Acqua calda')[r], font=F(18, 'SemiBold'), fill=(60, 34, 20), anchor='lm'); d.ellipse((186, 272 + r * 38, 208, 294 + r * 38), fill=(60, 200, 110))
d.rectangle((222, 268, 286, 330), fill=(40, 90, 70)); mid(d, 254, 299, 'OK', F(26, 'Bold'), (150, 255, 190)); d.rectangle((60, 516, 240, 606), fill=(8, 8, 9))
im, d = new('estintore', 90, 120, (240, 240, 236)); mid(d, 45, 20, 'ESTINTORE', F(13, 'Bold'), RED); lines(d, 10, 36, 70, 7); im, d = new('e_segn', 150, 150, (190, 24, 24)); d.rectangle((58, 50, 92, 124), fill='white'); d.rectangle((68, 34, 82, 52), fill='white'); d.line((82, 40, 108, 58, 108, 90), fill='white', width=6)
im, d = new('faldoni', 420, 300, (60, 60, 64)); x = 0
while x < 420: w = R.choice([34, 42, 50]); c = R.choice([(40, 66, 120), (140, 40, 38), (50, 98, 70), (196, 180, 140), (70, 72, 80), (40, 66, 120)]); d.rectangle((x + 1, 0, x + w - 2, 300), fill=c); d.rectangle((x + 6, 40, x + w - 8, 130), fill=(244, 242, 234)); [d.line((x + 10, 54 + q * 16, x + w - 12, 54 + q * 16), fill=(80, 80, 90), width=3) for q in range(4)]; d.ellipse((x + w / 2 - 8, 236, x + w / 2 + 8, 252), fill=(20, 20, 22)); x += w
im, d = new('presa', 100, 70, (238, 238, 234)); d.rounded_rectangle((2, 2, 97, 67), 8, outline=(190, 190, 186), width=2); [d.ellipse((x - 3, 32, x + 3, 38), fill=(30, 30, 30)) for x in (26, 34, 42, 62, 70, 78)]; im, d = new('interr', 70, 70, (238, 238, 234)); d.rounded_rectangle((18, 12, 52, 58), 4, fill=(250, 250, 247), outline=(180, 180, 176))
# ---- the control room
LAG = Image.open(__file__.rsplit('/', 1)[0] + '/../../../app/src/main/assets/jobs/station/laguna.jpg').convert('RGB') if '/' in __file__ else Image.open('../../../app/src/main/assets/jobs/station/laguna.jpg').convert('RGB')
im, d = ui('m_mappa', 'LAGUNA  ·  PATTUGLIE'); im.paste(LAG.crop((190, 20, 850, 372)).resize((512, 274)), (0, 26)); [(d.ellipse((x - 5, y - 5, x + 5, y + 5), fill=c), d.text((x + 9, y), t, font=F(11, 'Bold'), fill='white', anchor='lm')) for x, y, c, t in ((120, 130, (90, 200, 255), 'P2'), (300, 210, (90, 200, 255), 'P3'), (410, 150, (255, 200, 60), 'P1'))]
im, d = ui('m_radio', 'RADIO  ·  CANALI', bg=(24, 30, 40))
for r in range(8):
    y = 36 + r * 32; d.rounded_rectangle((10, y, 502, y + 27), 4, fill=(38, 48, 64)); d.text((22, y + 14), ('CH 1  PATTUGLIE', 'CH 2  CENTRALE', 'CH 3  ELICOTTERO', 'CH 4  VIGILI DEL FUOCO', 'CH 5  118 ACQUA', 'CH 6  CAPITANERIA', 'CH 7  SERVIZIO', 'CH 8  RISERVA')[r], font=F(13, 'SemiBold'), fill=(214, 224, 238), anchor='lm')
    for q in range(22): d.rectangle((250 + q * 9, y + 8, 256 + q * 9, y + 20), fill=((70, 210, 120) if q < 14 else (240, 190, 60)) if q < R.choice([3, 5, 9, 17]) else (52, 62, 80))
    d.ellipse((474, y + 7, 488, y + 21), fill=R.choice([(70, 210, 120), (70, 210, 120), (120, 130, 146)]))
im, d = ui('m_chiamata', 'CHIAMATA IN CORSO'); d.rectangle((10, 36, 330, 290), fill='white')
for r, (a, b) in enumerate((('Chi chiama', 'Signora Vianello'), ('Dove', 'Rio di San Lorenzo'), ('Che cosa', 'Barca senza luci'), ('Urgenza', 'Media'), ('Pattuglia', '2'))): d.text((22, 50 + r * 34), a, font=F(12), fill=(120, 124, 134)); d.text((120, 48 + r * 34), b, font=F(15, 'SemiBold'), fill=(28, 34, 46)); d.line((22, 74 + r * 34, 318, 74 + r * 34), fill=(222, 226, 232))
lines(d, 22, 232, 290, 4, 13); d.rounded_rectangle((344, 40, 500, 84), 8, fill=(40, 150, 90)); mid(d, 422, 62, 'INVIA', F(18, 'Bold'), 'white'); d.rounded_rectangle((344, 94, 500, 138), 8, fill=(190, 50, 44)); mid(d, 422, 116, 'CHIUDI', F(18, 'Bold'), 'white'); im.paste(LAG.crop((560, 200, 716, 330)).resize((156, 140)), (344, 150)); d.ellipse((414, 212, 430, 228), outline=(255, 80, 60), width=4)
im, d = new('mappa_carta', 700, 460, (238, 230, 208)); g = LAG.convert('L').resize((680, 383)); px = Image.new('RGB', (680, 383)); px.putdata([((196, 214, 214) if v < 32 else (232, 214, 176) if v < 75 else (196, 150, 108)) for v in g.getdata()]); im.paste(px, (10, 60)); d.text((16, 14), 'CARTA DELLA LAGUNA', font=SERIF(26), fill=(70, 50, 36)); d.text((420, 24), 'canali, rii e fondamente', font=SERIF(14), fill=(110, 84, 60)); d.rectangle((9, 59, 690, 443), outline=(110, 84, 60), width=2)
for k in range(6): d.line((10 + k * 136, 60, 10 + k * 136, 443), fill=(200, 186, 156)); d.line((10, 60 + k * 76, 690, 60 + k * 76), fill=(200, 186, 156))
im, d = new('lavagna', 560, 340, (248, 249, 250)); H1 = ImageFont.truetype(GF + 'caveat/Caveat[wght].ttf', 34) if __import__('os').path.exists(GF + 'caveat/Caveat[wght].ttf') else F(24, 'Italic')
for r, (t, c) in enumerate((('Stanotte: marea +110 alle 4.20', (30, 60, 150)), ('P2 Giudecca  ·  P3 Cannaregio', (24, 24, 30)), ('Falco 1 a terra se vento > 50', (170, 30, 30)), ('Cercasi topetto blu, motore nuovo', (24, 24, 30)), ('Chi ha finito il caffè?', (20, 110, 60)), ('MOSÈ avvistato 2 volte', (190, 100, 20)))): d.text((24, 16 + r * 50), t, font=H1, fill=c)
d.line((24, 60, 420, 62), fill=(170, 30, 30), width=3); d.ellipse((440, 210, 520, 290), outline=(190, 100, 20), width=4); [d.line((452 + q * 40, 214, 462 + q * 18, 190, 474 + q * 32, 212), fill=(190, 100, 20), width=4) for q in (0, 1)]; [d.ellipse((462 + q * 28, 236, 470 + q * 28, 246), fill=(190, 100, 20)) for q in (0, 1)]
im, d = new('rack', 240, 480, (16, 17, 20))
for r in range(12):
    y = 6 + r * 39; d.rectangle((6, y, 234, y + 35), fill=(30, 32, 37), outline=(50, 53, 60)); 
    for q in range(14): d.ellipse((16 + q * 11, y + 14, 22 + q * 11, y + 20), fill=R.choice([(60, 220, 110), (60, 220, 110), (40, 60, 50), (250, 170, 40), (50, 140, 250)]))
    [d.rectangle((180 + q * 12, y + 8, 188 + q * 12, y + 26), fill=(12, 13, 15)) for q in range(4)]
# ---- the changing room, the cells, the commander's, the armoury
for k, n in enumerate(('TU', 'IVO', 'MARTA', 'GIULIA', 'SANDRO', 'NICOLA', 'ELENA', 'LUCA', 'BRUNO', 'OSPITE')): im, d = new(f'arm_{k}', 120, 44, (238, 238, 232)); d.rectangle((0, 0, 119, 43), outline=(150, 150, 146), width=2); mid(d, 60, 22, n, F(21, 'Bold'), NAVY if k else RED)
im, d = new('diritti', 220, 311, (250, 249, 245)); head(d, 220, ''); [d.text((12, 48 + q * 25), t, font=F(21, 'Bold'), fill=NAVY) for q, t in enumerate(('I TUOI', 'DIRITTI'))]; [(d.ellipse((12, 112 + q * 30, 30, 130 + q * 30), fill=NAVY), mid(d, 21, 121 + q * 30, str(q + 1), F(12, 'Bold'), 'white'), d.text((38, 121 + q * 30), t, font=F(13, 'Medium'), fill=(40, 42, 48), anchor='lm')) for q, t in enumerate(('Un avvocato', 'Non rispondere', 'Avvisare casa', 'Un interprete', 'Vedere un medico', 'Mangiare e bere'))]
im, d = new('altezza', 150, 620, (232, 232, 226))
for q in range(17): y = 606 - q * 36; d.line((0, y, 150 if q % 2 == 0 else 60, y), fill=(60, 62, 70), width=3 if q % 2 == 0 else 2); (q % 2 == 0) and d.text((96, y - 24), str(40 + q * 10), font=F(20, 'Bold'), fill=(60, 62, 70))
for k, (t, u) in enumerate((('ATTESTATO', 'di servizio lodevole'), ('ENCOMIO', 'per il soccorso in laguna'), ('MERITO', 'cento interventi conclusi'))): im, d = new(f'encomio{k}', 300, 212, (248, 243, 228)); d.rectangle((8, 8, 291, 203), outline=(170, 130, 60), width=4); d.rectangle((16, 16, 283, 195), outline=(200, 170, 110), width=1); mid(d, 150, 50, t, SERIF(28), (90, 60, 30)); mid(d, 150, 82, u, SERIF(13), (110, 84, 60)); lines(d, 60, 104, 180, 3, 14, (170, 160, 140)); d.ellipse((232, 150, 268, 186), fill=(170, 40, 34)); d.ellipse((238, 156, 262, 180), outline=(220, 120, 100), width=2); d.line((50, 176, 80, 164, 96, 180, 130, 166), fill=(40, 40, 90), width=2)
im, d = new('squadra', 360, 240, (120, 146, 160)); d.rectangle((0, 150, 360, 240), fill=(70, 110, 116)); d.polygon(((20, 150), (340, 150), (310, 196), (60, 196)), fill=(236, 238, 240)); d.rectangle((60, 168, 316, 176), fill=(40, 84, 160))
for q in range(7): x = 60 + q * 40; d.ellipse((x - 9, 74, x + 9, 96), fill=R.choice([(226, 184, 150), (150, 104, 76), (236, 200, 170)])); d.rounded_rectangle((x - 15, 96, x + 15, 150), 7, fill=(150, 186, 220)); d.rectangle((x - 11, 66, x + 11, 78), fill=(26, 40, 74))
for k, t in enumerate(('REPERTO', 'SEQUESTRO', 'DA RESTITUIRE')): im, d = new(f'tag{k}', 150, 80, ((246, 226, 150), (246, 190, 170), (200, 230, 200))[k]); d.ellipse((6, 32, 20, 46), fill=(120, 110, 90)); d.text((30, 8), t, font=F(14, 'Bold'), fill=(60, 40, 30)); lines(d, 30, 34, 108, 3, 14, (120, 104, 84))
im, d = new('fascicolo', 230, 320, (206, 178, 126)); d.rectangle((20, 40, 210, 130), fill=(248, 244, 232)); mid(d, 115, 62, 'FASCICOLO', F(20, 'Bold'), (60, 40, 30)); lines(d, 36, 84, 160, 3, 15); mid(d, 115, 250, 'RISERVATO', F(24, 'Black'), (170, 50, 40)); d.rectangle((36, 230, 194, 270), outline=(170, 50, 40), width=4)
im, d = new('registro', 420, 300, (246, 243, 232)); d.line((210, 0, 210, 300), fill=(170, 164, 150), width=3)
for r in range(12): y = 40 + r * 21; d.line((14, y, 200, y), fill=(190, 196, 210)); d.line((220, y, 406, y), fill=(190, 196, 210)); lines(d, 20, y - 9, R.randint(80, 170), 1, c=(40, 50, 110)); (r < 7) and lines(d, 226, y - 9, R.randint(80, 170), 1, c=(40, 50, 110))
im, d = new('d_armadio', 300, 90, (236, 236, 230)); mid(d, 150, 45, 'CONSEGNA E RITIRO', F(26, 'Bold'), RED); im, d = new('d_interr', 330, 64, (238, 238, 234)); mid(d, 165, 32, 'INTERROGATORI', F(28, 'Bold'), NAVY)
im, d = new('ricercato', 220, 300, (244, 238, 220)); mid(d, 110, 30, 'RICERCATO', F(30, 'Black'), RED); d.rectangle((40, 54, 180, 204), fill=(150, 156, 160)); d.ellipse((82, 74, 138, 140), fill=(70, 74, 80)); d.pieslice((56, 140, 164, 270), 180, 360, fill=(70, 74, 80)); d.rectangle((40, 204, 180, 230), fill=(244, 238, 220)); lines(d, 30, 220, 160, 5, 14)
# ---- onto one sheet, tallest first
S = 2048; T = 3072; out = Image.new('RGB', (S, T), (128, 128, 128)); where = {}; x = y = 4; row = 0
for n, im in sorted(ITEMS.items(), key=lambda q: -q[1].size[1]):
    w, h = im.size
    if x + w + 6 > S: x = 4; y += row + 8; row = 0
    if y + h > T: raise SystemExit('the sheet is full: ' + n)
    big = Image.new('RGB', (w + 4, h + 4)); big.paste(im.resize((w + 4, h + 4))); big.paste(im, (2, 2)); out.paste(big, (x - 2, y - 2)); where[n] = [x / S, y / T, (x + w) / S, (y + h) / T, w / h]; x += w + 8; row = max(row, h)
out.save(sys.argv[1], quality=90, subsampling=0); json.dump(where, open(sys.argv[2], 'w')); print(len(where), 'prints, down to', y + row)
