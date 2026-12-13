"""Bakes every exported MetaHuman Creator preset (ue_presets.py -> W:/GTACTV_Characters/MetaHuman_Presets/<Name>/
{export,tex_s}) into the game's assets: characters/mhp_<name>.chr, its textures and a 192x240 portrait.

usage: python3 -I mhp_all.py PRESETS_DIR ASSETS_DIR ANIM_GLB:Clip
"""
import os, sys, subprocess
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import chr_preview
from chr_preview import read, render
chr_preview.K_OVERRIDE = 20
from PIL import Image

FEMALE = {"Ada", "Aera", "Aoi", "Asha", "Bo", "Celeste", "Etta", "Grace", "Jelena", "Lani", "Sook-ja", "Sunita", "Tuya", "Vivian", "Zuri"}

def pid(name): return "mhp_" + name.lower().replace("-", "")

def thumb(chr_path, texdir, out):
    c = read(chr_path); top = c['bbox'][5]
    tmp = out + ".png"
    render(c, tmp, 0, {}, texdir, size=240, focus=((-0.16, -0.2, top - 0.34), (0.16, 0.2, top + 0.04)))
    im = Image.open(tmp).convert('RGB'); w, h = im.size
    cw = int(h * 0.8); im = im.crop(((w - cw) // 2, 0, (w + cw) // 2, h)).resize((192, 240), Image.LANCZOS)
    im.save(out, quality=86); os.remove(tmp)

if __name__ == '__main__':
    src, assets, anim = sys.argv[1:4]
    here = os.path.dirname(os.path.abspath(__file__))
    for name in sorted(os.listdir(src)):
        d = os.path.join(src, name)
        if not os.path.exists(os.path.join(d, 'export', 'face.fbx')) or not os.path.isdir(os.path.join(d, 'tex_s')): continue
        p = pid(name)
        if os.path.exists(os.path.join(assets, p + '.chr')) and '--force' not in sys.argv: continue
        args = [sys.executable, '-I', os.path.join(here, 'mhp_bake.py'), assets, p, os.path.join(d, 'export'), os.path.join(d, 'tex_s'), anim]
        if name in FEMALE: args.append('female=1')
        r = subprocess.run(args, capture_output=True, text=True)
        line = [l for l in r.stdout.splitlines() if l.startswith(p)]
        print(name, line[-1][:120] if line else 'FAILED ' + r.stderr[-300:], flush=True)
        if line: thumb(os.path.join(assets, p + '.chr'), os.path.join(assets, 'tex'), os.path.join(assets, 'thumbs', p + '.jpg'))
