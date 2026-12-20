"""Downloads the CC0 textures of the workshops from Poly Haven and packs them into ws_atlas.jpg (2048, 4 x 4 tiles of
480 px with a 16 px wrapped border) and ws_atlas_lo.jpg (1024), and atlas_meta.json (tile, name, real size, authors).
Then: python3 tools/textures/etc2.py ws_atlas.jpg ../../../app/src/main/assets/workshop/ws_atlas.etc (and _lo).
  python3 build_atlas.py"""
import json, os, urllib.request
from PIL import Image
NAMES = ("concrete_floor_02 hangar_concrete_floor red_brick_03 red_plaster_weathered corrugated_iron_02 box_profile_metal_sheet "
         "rusty_metal_02 metal_plate dark_wooden_planks weathered_planks wood_planks_grey concrete_wall_008 rubber_tiles "
         "painted_metal_shutter white_sandstone_blocks_02 garage_floor").split()
os.makedirs('tex', exist_ok=True)
info = json.load(urllib.request.urlopen('https://api.polyhaven.com/assets?t=textures'))
S = 512; P = 16; I = S - 2 * P
A = Image.new('RGB', (2048, 2048))
for k, n in enumerate(NAMES):
    f = f'tex/{n}.jpg'
    if not os.path.exists(f): urllib.request.urlretrieve(f'https://dl.polyhaven.org/file/ph-assets/Textures/jpg/1k/{n}/{n}_diff_1k.jpg', f)
    im = Image.open(f).convert('RGB').resize((I, I), Image.LANCZOS)
    T = Image.new('RGB', (S, S))
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1): T.paste(im, (P + dx * I, P + dy * I))
    A.paste(T, ((k % 4) * S, (k // 4) * S))
A.save('ws_atlas.jpg', quality=90); A.resize((1024, 1024), Image.LANCZOS).save('ws_atlas_lo.jpg', quality=90)
json.dump([dict(tile=k, name=n, metres=round(info[n]['dimensions'][0] / 1000.0, 2), authors=list(info[n]['authors'].keys()),
                url=f'https://polyhaven.com/a/{n}') for k, n in enumerate(NAMES)], open('atlas_meta.json', 'w'), indent=1)
