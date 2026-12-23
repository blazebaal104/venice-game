#!/usr/bin/env python3
"""app/src/main/assets/police.bank: the police's sounds. The helicopter, the shots, the slide, the casings and the blasts are CC0
field recordings (LuminaBench/lumina-sfx, taken out with extract_lumina.py); the siren is made here from the tones and the rhythm
measured on a real Italian one (low-high-low-high, 0.70 s each, a fourth apart - 466 and 622 Hz - then 1.35 s of rest).
usage: build_police.py WAVDIR      same format as sfx.bank (build_bank.py)"""
import sys, os, json, wave, struct, numpy as np, scipy.signal as ss
D = sys.argv[1]; ROOT = os.path.abspath(os.path.dirname(os.path.abspath(__file__)) + '/../..'); SR = 24000; E = {}; R = np.random.default_rng(3); used = {}
def load(n, k=0):
    w = wave.open(f'{D}/{n}__{k}.wav'); sr = w.getframerate(); x = np.frombuffer(w.readframes(w.getnframes()), '<i2').astype('f8') / 32768
    g = np.gcd(sr, SR); return ss.resample_poly(x, SR // g, sr // g)
def flt(x, lo, hi, o=2):
    s = ss.butter(o, [lo, hi], 'band', fs=SR, output='sos') if lo and hi else ss.butter(o, lo or hi, 'high' if lo else 'low', fs=SR, output='sos'); return ss.sosfilt(s, x)
def norm(x, p=.92): return x / np.abs(x).max() * p
def rms(x, db): x = x * 10 ** (db / 20) / np.sqrt((x * x).mean()); return x / max(1, np.abs(x).max() / .97)
def shot(x, tail=.03):
    a = np.abs(x); i = max(0, int(np.argmax(a > .04 * a.max())) - 24); y = x[i:].copy(); f = int(tail * SR); y[-f:] *= np.linspace(1, 0, f); return y
def loop(x, xf): L = int(xf * SR); n = len(x); t = np.linspace(0, np.pi / 2, L); y = x[:n - L].copy(); y[:L] = x[:L] * np.sin(t) + x[n - L:] * np.cos(t); return y
def put(n, x, src=None, marks=()): E[n] = (np.clip(x, -1, 1), list(marks)); used[n] = src
# ---- the siren: two air-horn notes through a compression driver; a hair of glide as each note speaks, the driver's hard midrange
def note(f, d):
    n = int(d * SR); t = np.arange(n) / SR; ph = 2 * np.pi * np.cumsum(f * (1 - .035 * np.exp(-t * 70)) * (1 + .0012 * np.sin(2 * np.pi * 5.1 * t))) / SR; x = np.zeros(n)
    for h, a in enumerate((1.0, .62, .95, .50, .42, .34, .20, .22, .12, .12, .08, .07, .05, .05, .04, .03), 1):
        if f * h < 10500: x += a * np.sin(h * ph + h * h * .7)
    a = np.minimum(1, t / .014) * np.minimum(1, (d - t) / .022); return np.tanh(x * .75) * a
lo, hi = 466.16, 622.25; q = np.concatenate([note(lo, .70), note(hi, .70), note(lo, .70), note(hi, .70)]); q = np.concatenate([q, np.zeros(int(1.35 * SR))])
b = flt(q, 330, 6800, 2)
for f, g, w in ((1250, 1.9, .5), (2600, 1.5, .4), (4100, .7, .3)): b = b + (g - 1) * flt(b, f * (1 - w / 2), f * (1 + w / 2), 1)
put('siren', norm(b, .85), marks=(int(2.8 * SR),))
# ---- the helicopter: a level bed of the real rotor, cut on whole beats; its low thump alone, which is what carries far; the turbines
x = load('demo-rotor-bed')[int(2.2 * SR):]; e = ss.sosfiltfilt(ss.butter(1, .35, fs=SR, output='sos'), np.abs(x)); x = x / np.maximum(e, .02) * e.mean(); beat = SR / 24.7; n = int(round(int((len(x) - SR) / beat) * beat)); k = .8
put('rotor', rms(loop(np.concatenate([x[:n], x[n:n + int(k * SR)]]), k), -17), 'demo-rotor-bed')
lowp = flt(x, 28, 240, 3); t = np.arange(len(x)) / SR; thump = lowp * (.5 + .9 * np.maximum(0, np.sin(2 * np.pi * 24.7 * t)) ** 2); put('thump', rms(loop(np.concatenate([thump[:n], thump[n:n + int(k * SR)]]), k), -15), 'demo-rotor-bed')
y = load('demo-turbine-idle')[SR:int(8.4 * SR)]; e = ss.sosfiltfilt(ss.butter(1, .5, fs=SR, output='sos'), np.abs(y)); y = y / np.maximum(e, .01) * e.mean(); put('turbine', rms(loop(flt(y, 900, 9800), .7), -20), 'demo-turbine-idle')
# ---- the guns: a service pistol: the crack of the real shots with the body of the close ones under it, and the houses answering in the field ones
for i in range(4):
    c = shot(load('clarity-pistol', i)); f = shot(load('clarity-field', i % 2)[:int(.30 * SR)], .16); m = max(len(c), len(f)); z = np.zeros(m); z[:len(c)] += norm(c, .85); z[:len(f)] += norm(flt(f, 45, 7000), .55); put(f'pistol{i}', norm(np.tanh(z * 1.5)), 'clarity-pistol+clarity-field')
for i in range(4): put(f'rifle{i}', norm(np.tanh(shot(load('clarity-rifle', i)) * 2)), 'clarity-rifle')
for i in range(2): put(f'gunfar{i}', norm(shot(load('clarity-distant', i)), .8), 'clarity-distant')
for i in range(4): put(f'slide{i}', norm(shot(load('clarity-slide', i)), .75), 'clarity-slide')
for i in range(3): put(f'casing{i}', norm(shot(load('atlas-brass', i)), .7), 'atlas-brass')
# ---- where a bullet ends: hull, metal, glass, off into the dark
w = shot(load('wooden-crate-smash')); an = shot(load('blacksmith-anvil-strike'))
for i in range(3): g = w[int(.02 * i * SR):][:int(.22 * SR)] * np.exp(-np.arange(min(len(w), int(.22 * SR))) / SR * 16)[:len(w[int(.02 * i * SR):][:int(.22 * SR)])]; put(f'hit{i}', norm(flt(g, 110, 6500), .85), 'wooden-crate-smash')
for i in range(2): r = 1 + .23 * i; a = ss.resample(an, int(len(an) / r)); put(f'clang{i}', norm(a[:int(.45 * SR)] * np.exp(-np.arange(len(a[:int(.45 * SR)])) / SR * 7), .8), 'blacksmith-anvil-strike')
put('pane', norm(shot(load('window-glass-shatter')), .85), 'window-glass-shatter')
for i in range(3):      # a ricochet: the slug tumbling away, its note falling and beating
    d = .55 + .12 * i; t = np.arange(int(d * SR)) / SR; f = (3300 - 500 * i) * np.exp(-t * 1.5) + 260 * np.sin(2 * np.pi * (31 - 14 * t) * t); s = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 5.5) + .5 * flt(R.normal(size=len(t)), 1800, 6000) * np.exp(-t * 14); put(f'ricochet{i}', norm(s * np.minimum(1, t / .003), .55))
for i in range(2):      # one that passes close: the crack of the air, then its hiss
    t = np.arange(int(.22 * SR)) / SR; s = flt(R.normal(size=len(t)), 2200, 9000) * np.exp(-((t - .035) / .022) ** 2) * 1.4 + flt(R.normal(size=len(t)), 700, 3500) * np.exp(-t * 26) * .4; put(f'whizz{i}', norm(s, .7))
put('blast', norm(np.tanh(np.pad(norm(shot(load('response-air-pressure'))), (0, 0)) * 1.8)), 'response-air-pressure'); put('burst', norm(shot(load('response-metal-pressure'))), 'response-metal-pressure'); put('boomfar', norm(flt(shot(load('response-street-pressure')), 30, 2600)), 'response-street-pressure')
for i in range(3): put(f'debris{i}', norm(shot(load('atlas-scrap', i)), .75), 'atlas-scrap')
put('hiss', norm(shot(load('atlas-steam', 0)), .7), 'atlas-steam'); put('holster', norm(shot(load('wooden-chest-latch-release')), .5), 'wooden-chest-latch-release')
with open(ROOT + '/app/src/main/assets/police.bank', 'wb') as f:
    f.write(b'SFX1' + struct.pack('<H', len(E)))
    for n, (x, m) in E.items(): f.write(struct.pack('<B', len(n)) + n.encode() + struct.pack('<III', SR, len(x), len(m)) + b''.join(struct.pack('<i', v) for v in m) + (x * 32767).astype('<i2').tobytes())
C = json.load(open(D + '/credits.json')); by = {}
for n, s in used.items():
    for q in (s or '').split('+'):
        if q: by.setdefault(q, []).append(n)
md = open(os.path.dirname(os.path.abspath(__file__)) + '/CREDITS.md').read().split('\n## The police')[0].rstrip()
md += '\n\n## The police (police.bank, tools/audio/build_police.py)\n\nAll CC0 1.0 as above. `siren`, `ricochet*` and `whizz*` are made in the script, from no recording; the siren\'s tones and rhythm were measured on a real one.\n\n| Used as | Title | Author | Source |\n|---|---|---|---|\n' + ''.join(f"| {', '.join(v)} | {C[q]['title']} | {C[q]['author']} | {C[q]['url']} |\n" for q, v in by.items())
open(os.path.dirname(os.path.abspath(__file__)) + '/CREDITS.md', 'w').write(md)
if len(sys.argv) > 2:
    for n, (x, _) in E.items(): w = wave.open(f'{sys.argv[2]}/{n}.wav', 'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes((x * 32767).astype('<i2').tobytes()); w.close()
print(len(E), 'sounds', round(sum(len(x) for x, _ in E.values()) * 2 / 1e6, 1), 'MB', {n: round(len(x) / SR, 2) for n, (x, _) in E.items()})
