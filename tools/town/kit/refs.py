"""Reference photos (Wikimedia Commons, looked at only, never used as textures) in contact sheets with author and licence, and the lists of Poly Haven. Runs on GitHub (tools/blender/remote.sh). Usage: python3 refs.py OUT"""
import sys, os, json, io, re, urllib.request, urllib.parse, time
from PIL import Image, ImageDraw
OUT = sys.argv[-1]; UA = {'User-Agent': 'GTACTV-reference/1.0 (https://github.com/blazebaal104/venice-game)'}
def get(u): return urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=60).read()
Q = {'mercato': ['Rialto Market (Venice)', 'Pescheria di Rialto', 'Mercato di Rialto', 'Fish market in Venice', 'Erbaria (Venice)', 'Markets in Venice'], 'fronti': ['Shops in Venice', 'Shop windows in Venice', 'Bacari', 'Bars in Venice', 'Cafés in Venice', 'Bakeries in Venice', 'Mask shops in Venice', 'Pharmacies in Venice'],
     'tavoli': ['Restaurants in Venice', 'Riva del Vin (Venice)', 'Caffè Florian (Venice)', 'Caffè Quadri', 'Osterie in Venice', 'Fondamenta della Misericordia (Venice)'], 'strada': ['Nizioleti', 'Street name signs in Venice', 'Wellheads in Venice', 'Drinking fountains in Venice', 'Kiosks in Venice', 'Newsagents in Venice', 'Post boxes in Venice', 'Waste management in Venice', 'Porters in Venice', 'Handcarts in Venice', 'Trash collection in Venice'],
     'gente': ['People of Venice', 'Tourists in Venice', 'Tourism in Venice', 'Winter in Venice', '2023 in Venice', '2022 in Venice', 'People in Venice'], 'zone': ['Zattere (Venice)', 'Strada Nova (Venice)', 'Riva degli Schiavoni', 'Fondamenta Nove (Venice)', 'Burano', 'Fondamenta dei Vetrai (Murano)']}
cred = []
for k, qs in Q.items():
    ims = []
    for q in qs:
        try:
            u = 'https://commons.wikimedia.org/w/api.php?' + urllib.parse.urlencode(dict(action='query', format='json', generator='categorymembers', gcmtitle='Category:' + q, gcmtype='file', gcmlimit=14, gcmsort='timestamp', gcmdir='desc', prop='imageinfo', iiprop='url|extmetadata', iiurlwidth=960))
            for p in sorted(json.loads(get(u)).get('query', {}).get('pages', {}).values(), key=lambda p: p.get('index', 0)):
                i = p['imageinfo'][0]; assert i['thumburl'] or 1; m = i['extmetadata']; time.sleep(1.1)
                try: im = Image.open(io.BytesIO(get(i['thumburl']))).convert('RGB')
                except Exception as e: print('no', p['title'], e, flush=True); time.sleep(4); continue
                n = len(ims) + 1; cred.append(f"{k} {n}: {p['title']} | {re.sub('<[^>]+>', '', m.get('Artist', {}).get('value', '?')).strip().split(chr(10))[0]} | {m.get('LicenseShortName', {}).get('value', '?')} | {i['descriptionurl']}"); ims.append((n, im))
        except Exception as e: print('fail', q, e, flush=True); time.sleep(5)
    for s in range(0, len(ims), 12):
        sh = Image.new('RGB', (1920, 1470), (30, 30, 30)); d = ImageDraw.Draw(sh)
        for j, (n, im) in enumerate(ims[s:s + 12]): im = im.copy(); im.thumbnail((476, 480)); x, y = j % 4 * 480, j // 4 * 490; sh.paste(im, (x, y)); d.text((x + 6, y + 6), str(n), fill=(255, 255, 0), stroke_width=2, stroke_fill=(0, 0, 0))
        sh.save(f'{OUT}/ref_{k}_{s // 12}.jpg', quality=82)
open(OUT + '/refs.txt', 'w').write('\n'.join(cred))
for t in ('textures', 'models'):
    try: a = json.loads(get('https://api.polyhaven.com/assets?t=' + t)); open(f'{OUT}/ph_{t}.txt', 'w').write('\n'.join(f"{k}: {','.join(v.get('categories', []))} | {','.join(v.get('tags', []))[:120]}" for k, v in a.items()))
    except Exception as e: print(t, e)
