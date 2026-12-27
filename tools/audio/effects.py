# The one-shot sounds and beds cut out of real recordings (sources and licences: CREDITS.md).
#   python3 effects.py <dir of the recordings, <freesound id>.flac> <out dir>
import sys, os, numpy as np, soundfile as sf
from math import gcd
from scipy.signal import resample_poly, butter, sosfiltfilt
SR = 24000
def c(i, a, b, hp=60, lp=0, pk=.8, fi=.003, fo=.03, hit=0, loop=0, rate=1., rms=0, rev=0): return dict(i=i, a=a, b=b, hp=hp, lp=lp, pk=pk, fi=fi, fo=fo, hit=hit, loop=loop, rate=rate, rms=rms, rev=rev)
CUTS = {
  # engines: catching, dying, cranking, coughing
  'start_big': c(334172, 5.93, 7.9, 30, fo=.9), 'start_big2': c(334173, 18.3, 20.2, 30, fo=.9), 'start_mid': c(481133, 5.85, 8.3, 40, fo=.9), 'start_small': c(564422, 47.3, 49.0, 50, fo=.8), 'start_dsl': c(398416, .5, 2.6, 35, fo=1.0), 'start_hvy': c(610771, 3.2, 5.6, 30, fo=1.0),
  'stop_big': c(334172, 29.6, 30.4, 30, fi=.04, fo=.25), 'stop_mid': c(481135, 9.8, 11.9, 40, fi=.05, fo=.5), 'stop_dsl': c(398416, 11.15, 12.5, 35, fi=.05, fo=.4), 'stop_hvy': c(274908, 2.25, 4.6, 25, fi=.05, fo=.5), 'stop_small': c(481135, 10.0, 11.4, 60, fi=.05, fo=.4, rate=1.25),
  'crank_out': c(579212, 11.8, 12.95, 60, fo=.12), 'crank_out2': c(579212, 13.4, 14.5, 60, fi=.02, fo=.12), 'crank_dsl': c(478132, .6, 1.35, 40, fo=.1), 'crank_dsl2': c(274909, .95, 2.3, 30, fo=.2),
  'cough0': c(437744, 19.95, 20.6, 35, fi=.01, fo=.2), 'cough1': c(437744, 22.75, 23.4, 35, fi=.01, fo=.2), 'cough2': c(437744, 21.0, 21.6, 35, fi=.01, fo=.2), 'pop0': c(105351, 0, .34, 60, 3500, fo=.2), 'pop1': c(105351, .2, .52, 60, 2600, fi=.006, fo=.2),
  'gear0': c(620434, .33, .8, 60, 5200, fo=.3, hit=1), 'gear1': c(128435, .5, .62, 70, 5000, fo=.06, hit=1), 'gear2': c(384412, .6, .85, 60, 4500, fo=.12, hit=1),
  'whine': c(435982, .3, 3.7, 90, 6500, loop=.3, rms=.1),
  # hands and gear
  'cuff0': c(319625, .16, .45, 500, fo=.05), 'cuff1': c(437230, 0, .2, 500, fo=.05), 'reel0': c(507081, 2.0, 2.13, 400, fo=.03), 'reel1': c(507081, 3.5, 3.63, 400, fo=.03), 'reel2': c(507081, 5.1, 5.23, 400, fo=.03), 'reel3': c(507081, 7.2, 7.33, 400, fo=.03),
  'pump0': c(209608, 1.0, 2.2, 60, 7000, fi=.12, fo=.14, rms=.12), 'pump1': c(209608, 4.0, 5.2, 60, 7000, fi=.12, fo=.14, rms=.12), 'pump2': c(209608, 7.0, 8.2, 60, 7000, fi=.12, fo=.14, rms=.12), 'nozzle': c(209608, 11.1, 12.0, 80, fo=.3, hit=1),
  'ice0': c(320722, 1.45, 2.8, 120, fo=.2), 'ice1': c(320722, 3.8, 4.95, 120, fo=.2), 'ice2': c(320722, 5.2, 6.3, 120, fo=.2), 'grip0': c(531009, .08, .42, 200, 7000, fo=.08), 'grip1': c(138074, 2.9, 3.3, 200, 6000, fi=.03, fo=.1),
  'rope0': c(351618, 18.6, 21.0, 160, fi=.05, fo=.4), 'rope1': c(351618, 21.4, 23.8, 160, fi=.05, fo=.4), 'rope2': c(351614, 2.3, 4.0, 160, fi=.05, fo=.4), 'rope3': c(596513, 10.8, 12.9, 200, fi=.05, fo=.4), 'oar0': c(18834, 9.3, 10.4, 90, fi=.08, fo=.4), 'oar1': c(18834, 10.7, 11.9, 90, fi=.08, fo=.4), 'oar2': c(18834, 12.1, 13.3, 90, fi=.08, fo=.4),
  'key0': c(128435, .5, .62, 200, fo=.05, hit=1), 'key1': c(128435, 1.9, 2.05, 200, fo=.06, hit=1), 'key2': c(277670, .2, .34, 200, fo=.05, hit=1), 'ign0': c(86237, 1.3, 1.95, 250, fo=.1), 'ign1': c(154776, 2.1, 2.75, 250, fo=.1), 'bail0': c(277670, .2, .5, 300, fo=.08, hit=1),
  'cabdoor0': c(462231, .8, 1.5, 80, fi=.03, fo=.12), 'cabdoor1': c(344218, 6.6, 8.3, 80, fi=.1, fo=.2), 'deck0': c(426327, 1.8, 2.25, 60, hit=1, fo=.12), 'deck1': c(426327, 6.95, 7.35, 60, hit=1, fo=.12), 'deck2': c(426327, 4.4, 4.9, 60, hit=1, fo=.12), 'deck3': c(426327, 5.3, 5.8, 60, hit=1, fo=.12), 'deck4': c(426327, 9.65, 10.1, 60, hit=1, fo=.12),
  # air: sirens, radio, horns, birds, crowds, blasts
  'radio0': c(454652, 1.15, 2.05, 350, 3400, fi=.01, fo=.05, rev=1), 'radio1': c(454652, 2.9, 3.95, 350, 3400, fi=.01, fo=.05, rev=1), 'static': c(366082, 3.5, 8.5, 300, 4200, loop=.4, rms=.08), 'squelch': c(454652, 5.2, 5.75, 300, fo=.2), 'beep': c(611821, .0, .075, 500, fo=.006), 'alarm': c(611821, .98, 1.56, 500, fo=.02),
  'boathorn': c(577494, .8, 6.1, 60, fi=.01, fo=.05), 'airhorn': c(342014, 1.06, 1.87, 100, fi=.002, fo=.06), 'swift0': c(352815, 1.2, 4.2, 2200, fi=.2, fo=.5), 'swallow0': c(267269, 6.4, 8.4, 1600, fi=.1, fo=.3), 'swallow1': c(267269, 15.2, 17.4, 1600, fi=.1, fo=.3), 'swallow2': c(267269, 25.0, 27.0, 1600, fi=.1, fo=.3),
  'cheer0': c(442589, 0, 3.3, 200, fi=.05, fo=.6), 'cheer1': c(397434, 1.2, 8.2, 150, fi=.4, fo=2.0), 'crowd': c(184833, .2, 8.2, 150, loop=.6, rms=.1), 'boom2': c(591998, 0, 5.6, 24, fo=1.5), 'glass0': c(232176, 2.3, 3.5, 300, hit=1, fo=.3), 'glass1': c(492460, 1.0, 1.9, 300, hit=1, fo=.3), 'timber': c(256688, 1.6, 4.0, 40, fi=.02, fo=.6),
  # indoors (the police stations)
  'step_hard0': c(418491, 5.6, 6.05, 70, hit=1, fo=.15), 'step_hard1': c(418491, 6.2, 6.6, 70, hit=1, fo=.15), 'step_hard2': c(418491, 8.6, 9.1, 70, hit=1, fo=.15), 'step_hard3': c(418491, 9.7, 10.15, 70, hit=1, fo=.15), 'step_soft0': c(371017, 1.1, 1.5, 60, hit=1, fo=.15), 'step_soft1': c(371017, 2.2, 2.6, 60, hit=1, fo=.15), 'step_soft2': c(371017, 3.3, 3.7, 60, hit=1, fo=.15), 'step_soft3': c(371017, 4.1, 4.5, 60, hit=1, fo=.15),
  'door_open': c(627769, 1.1, 2.4, 70, hit=1, fo=.3), 'door_shut': c(627769, 4.2, 5.6, 60, fo=.3), 'door_locked': c(491952, .2, 1.15, 80, fo=.15), 'keys': c(86237, 4.8, 6.2, 300, fo=.15), 'chair': c(120189, .8, 1.95, 90, fo=.2), 'coffee': c(511553, 36.0, 40.2, 80, fi=.05, fo=.3, rms=.1), 'pour': c(120528, 1.5, 4.9, 200, fi=.1, fo=.3), 'paper': c(152617, 1.2, 2.2, 250, fi=.02, fo=.12), 'bell': c(221515, .4, 3.4, 400, hit=1, fo=.8), 'phone': c(352301, .04, 1.3, 300, fo=.1), 'tick0': c(414763, 0, .2, 500, hit=1, fo=.03), 'ticket': c(217181, 3.9, 5.3, 150, fo=.1), 'locker': c(209656, 0, .95, 60, hit=1, fo=.3), 'bars': c(528259, 1.7, 4.0, 60, fi=.03, fo=.6), 'purr': c(532221, 4.4, 7.6, 40, 3000, fi=.3, fo=.3, rms=.1), 'room': c(579569, 34, 46, 60, loop=.8, rms=.05), 'neon': c(572700, 16, 26, 80, loop=.8, rms=.05),
  # menus
  'ui1': c(277670, .2, .27, 400, hit=1, fo=.02), 'ui2': c(596476, .5, .62, 150, hit=1, fo=.05), 'ui3': c(398281, 0, .8, 600, hit=1, fo=.55), 'ui4': c(175417, 4.2, 4.33, 200, hit=1, fo=.06), 'ui5': c(166322, .23, .42, 200, fo=.04),
}
def cut(src, q):
    x, s = sf.read(f"{src}/{q['i']}.flac", always_2d=True); x = x.mean(1); a, b = q['a'], q['b']; pad = .05
    if q['hit']:   # begins 4 ms before the loudest rise
        y = x[max(0, int((a - .12) * s)):int(b * s)]; h = int(s * .003); e = np.array([np.abs(y[k:k + h]).max() for k in range(0, len(y) - h, h)]); k = int(np.argmax(e > e.max() * .35)); a = max(0, a - .12) + k * .003 - .004; a = max(0, a)
    L = b - q['a']; y = x[int(a * s):int((a + L + q['loop']) * s)]; up, dn = SR, int(s * q['rate']); g = gcd(up, dn); y = resample_poly(np.pad(y, (0, 64)), up // g, dn // g)
    y = sosfiltfilt(butter(2, q['hp'], 'high', fs=SR, output='sos'), y)
    if q['lp']: y = sosfiltfilt(butter(2, min(q['lp'], 11000), fs=SR, output='sos'), y)
    if q['rev']: y = y[::-1].copy()
    if q['loop']:
        n = int(q['loop'] * SR); w = np.sin(np.linspace(0, np.pi / 2, n)); t = y[-n:] * np.cos(np.linspace(0, np.pi / 2, n)); y = y[:-n].copy(); y[:n] = y[:n] * w + t
    else:
        n = max(2, int(q['fi'] * SR)); y[:n] *= np.linspace(0, 1, n); n = max(2, int(q['fo'] * SR)); y[-n:] *= .5 + .5 * np.cos(np.linspace(0, np.pi, n))
    y = y * (q['rms'] / np.sqrt(np.mean(y ** 2)) if q['rms'] else q['pk'] / np.abs(y).max()); m = np.abs(y).max(); return y if m <= .95 else np.where(np.abs(y) > .75, np.sign(y) * (.75 + .2 * np.tanh((np.abs(y) - .75) / .2)), y)
def sirens(src):   # the two-tone horns: the recorded tones, brought to the Italian ones and to their beat
    x, s = sf.read(f'{src}/171221.flac', always_2d=True); x = resample_poly(x.mean(1), 1, 2); seg = [x[int((.03) * SR):int(.58 * SR)], x[int(.64 * SR):int(1.18 * SR)]]
    def f(y): X = np.abs(np.fft.rfft(y * np.hanning(len(y)), 1 << 18)); fr = np.fft.rfftfreq(1 << 18, 1 / SR); k = (fr > 250) & (fr < 900); return fr[k][X[k].argmax()]
    base = [f(y) for y in seg]
    def tone(k, hz, sec):
        y = seg[k]; r = hz / base[k]; n = int(sec * SR); p = base[k] ; per = SR / p; m = int((len(y) - 400) / per - 2); lp = m * per; o = np.zeros(n); pos = 200 + (np.arange(n) * r) % lp; a = np.interp(pos, np.arange(len(y)), y); w = np.clip((pos - 200) / 240, 0, 1); b = np.interp(np.minimum(pos + lp, len(y) - 1), np.arange(len(y)), y); a = a * w + b * (1 - w); e = np.minimum(1, np.minimum(np.arange(n), n - 1 - np.arange(n)) / (.012 * SR)); return a * e
    amb = np.concatenate([tone(0, 392, .52), tone(1, 660, .52)] * 2); far = np.concatenate([tone(1, 660, .95), tone(0, 466, .95)]); return {'sir_amb': amb * .16 / np.sqrt(np.mean(amb ** 2)), 'sir_far': far * .16 / np.sqrt(np.mean(far ** 2))}, base
if __name__ == '__main__':
    src, out = sys.argv[1:3]; os.makedirs(out, exist_ok=True); tot = 0
    for k, q in CUTS.items():
        if not os.path.exists(f"{src}/{q['i']}.flac"): print('missing', k, q['i']); continue
        y = cut(src, q); tot += len(y) / SR; sf.write(f'{out}/x_{k}.wav', y, SR, subtype='PCM_16')
    d, b = sirens(src); print('siren tones as recorded', b)
    for k, y in d.items(): tot += len(y) / SR; sf.write(f'{out}/x_{k}.wav', y, SR, subtype='PCM_16')
    print(len(CUTS) + 2, 'sounds', round(tot), 's')
