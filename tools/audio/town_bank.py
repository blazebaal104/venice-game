#!/usr/bin/env python3
"""The sounds of the quays: assets/town/town.bank ('SFX1', the format of build_bank.py).
talk     many people talking at once: some hundred lines of the game's own synthetic Italian voices (Qwen3-TTS, Apache 2.0, branch voices/out) laid over each other until no word is left
cafe, steps, wings   made with ElevenLabs text-to-sound (ElevenLabs, elevenlabs.io), 26 Dec 2026
call0..  what the market sellers call, say0.. what is caught of the passers-by: the same synthetic voices (tools/audio/town_lines.json)
usage: town_bank.py TAKES_REPO SND_DIR ASSETS    needs numpy, scipy, soundfile, ffmpeg"""
import sys, json, subprocess, struct, os
import numpy as np
from scipy.signal import butter, sosfilt, fftconvolve
REPO, SND, ASSETS = sys.argv[1:4]; SR = 16000; R = np.random.default_rng(5); here = os.path.dirname(os.path.abspath(__file__))
def dec(data): return np.frombuffer(subprocess.run(['ffmpeg', '-loglevel', 'error', '-i', '-', '-f', 'f32le', '-ac', '1', '-ar', str(SR), '-'], input=data, capture_output=True, check=True).stdout, 'f4').astype(float)
tree = {os.path.basename(l)[:-5]: l for l in subprocess.run(['git', '-C', REPO, 'ls-tree', '-r', '--name-only', 'origin/voices/out'], capture_output=True, text=True).stdout.split('\n') if l.endswith('.opus')}
def take(i): return dec(subprocess.run(['git', '-C', REPO, 'show', 'origin/voices/out:' + tree[i]], capture_output=True).stdout)
def lp(x, f, o=2): return sosfilt(butter(o, f, fs=SR, output='sos'), x)
def hp(x, f): return sosfilt(butter(2, f, 'high', fs=SR, output='sos'), x)
def loop(x, n, f=int(SR * .8)):
    y = x[:n].copy(); w = np.sqrt(np.linspace(0, 1, f)); y[:f] = y[:f] * w + x[n:n + f] * w[::-1]; return y
def room(x, secs, wet): h = R.normal(size=int(SR * secs)) * np.exp(-np.arange(int(SR * secs)) / SR * 6.9 / secs); h = lp(h, 3200); h /= np.sqrt((h ** 2).sum()); return x + wet * fftconvolve(x, h)[:len(x)]
def rms(x, r): return x * (r / np.sqrt((x ** 2).mean()))
out = {}; n = SR * 15; x = np.zeros(n + SR * 2); ids = [i for i in sorted(tree) if len(i) == 14]; ids = [ids[k] for k in R.permutation(len(ids))[:230]]; k = 0
for s in range(30):
    at = -int(R.random() * SR * 2); g = R.uniform(.3, 1.) ** 1.6; f = R.uniform(1300, 4200); rate = R.uniform(.9, 1.12)
    while at < len(x):
        v = take(ids[k % len(ids)]); k += 1; v = np.interp(np.arange(0, len(v) - 1, rate), np.arange(len(v)), v); v = rms(lp(v, f), .1) * g; a = max(0, at); b = min(len(x), at + len(v))
        if b > a: x[a:b] += v[a - at:b - at]
        at += len(v) + int(R.exponential(.9) * SR)
out['talk'] = rms(loop(room(hp(x, 160), .7, .5), n), .11)
snd = lambda f: dec(open(f'{SND}/{f}.mp3', 'rb').read())
c = snd('cafe'); out['cafe'] = rms(hp(c, 200), .10); s = snd('steps'); out['steps'] = rms(hp(s, 90), .10); w = snd('wings'); out['wingsup'] = w / np.abs(w).max() * .8
for j, L in enumerate(json.load(open(here + '/town_lines.json'))):
    if L['id'] not in tree: print('missing', L); continue
    v = take(L['id']); v = hp(v, 170); v = room(np.concatenate([v, np.zeros(int(SR * .25))]), .45, .28); out[('call' if L['call'] else 'say') + str(sum(q.startswith('call' if L['call'] else 'say') for q in out))] = rms(v, .12)
b = b'SFX1' + struct.pack('<H', len(out))
from scipy.signal import resample_poly
for q, v in out.items():
    sr = SR
    if q[:3] in ('cal', 'say'): v = resample_poly(v, 3, 4); sr = 12000   # heard from afar
    v = np.clip(v, -.98, .98); b += bytes([len(q)]) + q.encode() + struct.pack('<iii', sr, len(v), 0) + (v * 32767).astype('<i2').tobytes(); print(q, round(len(v) / sr, 1), 's', round(float(np.abs(v).max()), 2))
open(ASSETS + '/town/town.bank', 'wb').write(b); print(len(b))
