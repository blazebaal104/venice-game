# The game's engines out of real recordings (sources and licences: CREDITS.md). For each stretch of a recording: the pulse is
# followed (the firing rate, or the shaft), every single cycle is marked to a fraction of a sample, the loudness is evened out
# (the game decides how loud), the hiss of wind and water between the cycles is thinned, and the tone is brought part of the way
# to its family's. Audio.kt then reads short pieces of these, picked by revs, always in step with one turning shaft.
#   python3 engines.py <dir of the recordings, <freesound id>.flac> <out dir>
import sys, os, json, numpy as np, soundfile as sf
from math import gcd
from scipy.signal import resample_poly, butter, sosfiltfilt
SR = 24000
# clip: freesound id, from s, to s, lowest and highest pulse Hz, thinning 0..1, family, pulses in one whole cycle of the engine (one mark each), turns of the shaft in a cycle
CLIPS = {
  'e_small_run': (564422, 2.0, 12.0, 38, 52, .25, 'small', 1, 1), 'e_small_rev': (564422, 17.2, 34.6, 52, 110, .2, 'small', 1, 1), 'e_small_idle': (564422, 35.4, 47.4, 24, 34, .1, 'small', 1, 1), 'e_small_rev2': (564422, 50.0, 64.0, 60, 106, .2, 'small', 1, 1),
  'e_mid_idle': (481133, 18.0, 28.0, 17, 25, .45, 'mid', 1, 0.5), 'e_mid_low': (198893, 0.2, 9.4, 28, 60, .5, 'mid', 1, 1), 'e_mid_sweep': (620290, 19.4, 40.6, 100, 200, .45, 'mid', 2, 1), 'e_mid_slow': (620290, 3.0, 16.0, 78, 150, .5, 'mid', 2, 1),
  'e_big_idle': (334172, 9.5, 20.2, 28, 45, 0, 'big', 3, 1), 'e_big_rev': (334172, 20.8, 27.4, 50, 110, 0, 'big', 3, 1), 'e_big_idle2': (334173, 21.5, 27.0, 28, 48, 0, 'big', 3, 1), 'e_big_rev2': (334173, 27.6, 36.8, 45, 110, 0, 'big', 3, 1),
  'e_big_mid': (481130, 14.5, 26.8, 90, 118, .5, 'big', 4, 2), 'e_big_run': (593024, 4.0, 14.0, 62, 78, .4, 'big', 2, 2), 'e_big_top': (488178, 4.0, 14.0, 70, 82, .3, 'big', 2, 2),
  'e_dsl_idle': (264864, 4.0, 14.0, 27, 34, 0, 'dsl', 4, 2), 'e_dsl_rev': (274910, 4.0, 14.0, 34, 44, 0, 'dsl', 4, 2), 'e_dsl_rev2': (274910, 20.2, 26.2, 42, 54, 0, 'dsl', 4, 2), 'e_yan_slow': (325301, 4.0, 13.5, 26, 34, .3, 'dsl', 2, 2), 'e_yan_mid': (325298, 4.0, 13.5, 37, 44, .3, 'dsl', 2, 2), 'e_yan_fast': (325297, 3.0, 12.5, 41, 49, .3, 'dsl', 2, 2),
  'e_hvy_idle': (35499, 27.2, 39.6, 14, 20, .15, 'hvy', 1, 0.5), 'e_hvy_run': (35499, 9.0, 20.0, 50, 64, .15, 'hvy', 1, 0.5), 'e_hvy_mid': (35499, 25.6, 30.4, 40, 52, .15, 'hvy', 1, 0.5), 'e_cum_idle': (610771, 13.0, 23.0, 33, 43, 0, 'hvy', 3, 1), 'e_arv_low': (425514, 7.0, 17.0, 17, 23, .4, 'hvy', 1, 1), 'e_arv_run': (425514, 109.0, 119.0, 32, 40, .4, 'hvy', 2, 2),
  'e_brg_idle': (433655, 6.0, 18.0, 3, 4, 0, 'brg', 1, 2), 'e_brg_low': (90337, 9.0, 19.0, 23, 29, .4, 'brg', 2, 2), 'e_brg_puff': (438287, 8.0, 18.0, 15, 21, .4, 'brg', 2, 2),
  'e_vap_whine': (162691, 13.5, 31.5, 330, 640, .85, None, 1, 1),
}
def load(d, i):
    x, s = sf.read(f'{d}/{i}.flac', always_2d=True); x = x.mean(1); g = gcd(SR, s); return resample_poly(x, SR // g, s // g)
def track(x, lo, hi, hop=.01, nh=10, top=1400.):
    win = min(.4, max(.12, 5. / lo)) if lo < 200 else .06; n = int(win * SR); N = 1 << int(np.ceil(np.log2(n * 6))); h = int(hop * SR); w = np.hanning(n); fs = np.exp(np.arange(np.log(lo), np.log(hi), .0025)); x = np.pad(x, (n // 2, n // 2 + h))
    T = (len(x) - n) // h; fr = SR / N; S = np.zeros((T, len(fs)), np.float32); top = max(top, hi * 3.2); K = int(top * 1.1 / fr); b = max(3, int(max(60, lo) / fr))
    for t in range(T):
        L = np.log(np.abs(np.fft.rfft(x[t * h:t * h + n] * w, N))[:K] + 1e-7); c = np.cumsum(np.pad(L, (b, b + 1), mode='edge')); L = np.maximum(0, L - (c[2 * b + 1:] - c[:-2 * b - 1])[:K] / (2 * b + 1)); s = np.zeros(len(fs))
        for m in range(1, nh + 1):
            p = fs * m / fr; ok = p < K - 2; i = p[ok].astype(int); a = p[ok] - i; s[ok] += L[i] * (1 - a) + L[i + 1] * a
        S[t] = s / np.maximum(np.minimum(nh, np.floor(top / fs)), 4)
    J = len(fs); R = 14; off = np.arange(-R, R + 1); pen = (off * .0025) ** 2 * 45. ** 2; D = S[0].copy(); B = np.zeros((T, J), np.int16)
    for t in range(1, T):
        P = np.full((2 * R + 1, J), -1e9)
        for q, o in enumerate(off):
            if o < 0: P[q, -o:] = D[:o] - pen[q]
            elif o > 0: P[q, :-o] = D[o:] - pen[q]
            else: P[q] = D
        k = P.argmax(0); B[t] = off[k]; D = P[k, np.arange(J)] + S[t]
    j = int(D.argmax()); path = np.zeros(T, int)
    for t in range(T - 1, -1, -1):
        path[t] = j
        if t: j = min(max(j + B[t][j], 0), J - 1)
    return fs[path], hop
def phase(x, f, hop, per):
    """the turning of the engine: the followed pulse, put right by one of its harmonics - each is tried, the one that makes the cycles most alike is kept"""
    from scipy.signal import fftconvolve
    n = len(x); fi = np.interp(np.arange(n), np.arange(len(f)) * hop * SR, np.convolve(np.pad(f, 4, mode='edge'), np.ones(9) / 9, 'valid')); ph0 = np.cumsum(fi) / SR; fm = np.median(f); best = (-1, ph0)
    for m in [0] + [q for q in (1, 2, 3, 4, 5, 6, 8) if 35 <= fm * q <= 900] + [.5, 1.5, 2.5]:
        ph = ph0
        if m:
            for wide in (.35, .2):
                z = x * np.exp(-2j * np.pi * m * ph); k = max(3, int(SR / (fm * wide))); w = np.hanning(k); z = fftconvolve(z, w / w.sum(), 'same'); th = np.unwrap(np.angle(z)) / (2 * np.pi * m); k = int(SR / fm * 1.5); ph = ph + np.convolve(np.pad(th, (k // 2, k - k // 2 - 1), mode='edge'), np.ones(k) / k, 'valid')
        q = np.maximum.accumulate(ph + np.arange(n) * 1e-9) / per; mk = np.interp(np.arange(int(np.ceil(q[0])) + 1, int(np.floor(q[-1])) - 1), q, np.arange(n))
        if len(mk) < 12 or abs((q[-1] - q[0]) / (ph0[-1] / per) - 1) > .02: continue   # (a harmonic that slipped has another number of turns)
        c = like(cycles(x, mk, 0, len(mk) - 1)); s = c[0] + c[1]
        if s > best[0]: best = (s, q)
    return best[1]
def like(C): f = lambda a, b: float(np.median((a * b).sum(1) / np.sqrt((a * a).sum(1) * (b * b).sum(1) + 1e-9))); return f(C[:-1], C[1:]), f(C[:-4], C[4:])
def cycles(x, marks, a, b):  # the cycles from mark a to b, each brought to the same number of points
    P = 256; q = np.interp(np.arange(a * P, b * P) / P, np.arange(len(marks)), marks); return np.interp(q, np.arange(len(x)), x).reshape(b - a, P)
def settle(x, marks, passes=3):  # each cycle moved to where it looks most like its neighbours
    P = 256; n = len(marks) - 1
    for r in range(passes):
        C = cycles(x, marks, 0, n); C = C - C.mean(1, keepdims=True); M = np.zeros_like(C)
        for o in (-4, -3, -2, -1, 1, 2, 3, 4): l0 = max(0, -o); l1 = min(n, n - o); M[l0:l1] += (1.2 - abs(o) / 5) * C[l0 + o:l1 + o]
        X = np.fft.rfft(M, 1024) * 1; K = 24 if r == 0 else 12; best = np.full(n, -1e9); sh = np.zeros(n); E = np.pad(C, ((0, 0), (K, K)), mode='wrap'); dn = np.sqrt((M * M).sum(1) * (C * C).sum(1)) + 1e-9; V = []
        for q in range(-K, K + 1): V.append((E[:, K + q:K + q + P] * M).sum(1) / dn - 4e-5 * q * q)
        V = np.array(V); w = np.array([.25, .5, .25]); V = V * .5 + .5 * np.apply_along_axis(lambda v: np.convolve(np.pad(v, 1, mode='edge'), w, 'valid'), 1, V); sh = V.argmax(0) - K; sh = np.convolve(np.pad(sh, 1, mode='edge'), w, 'valid'); d = np.diff(marks); marks = marks + np.append(sh, sh[-1]) / P * np.append(d, d[-1]); marks = np.maximum.accumulate(marks); marks = np.clip(marks, 0, len(x) - 1)
        if np.any(np.diff(marks) < 1): break
    return marks
def octaves(x): X = np.abs(np.fft.rfft(x * np.hanning(len(x)))) ** 2; f = np.fft.rfftfreq(len(x), 1 / SR); c = 62.5 * 2 ** (np.arange(0, 7.5, .5)); return c, np.array([10 * np.log10(X[(f > v / 1.19) & (f < v * 1.19)].sum() / len(x) + 1e-9) for v in c])
def main(src, out):
    os.makedirs(out, exist_ok=True); made = {}
    for name, (i, t0, t1, lo, hi, thin, fam, per, turns) in CLIPS.items():
        x = load(src, i)[int(t0 * SR):int(t1 * SR)]; x = sosfiltfilt(butter(2, max(22, min(lo * .6, 60)) if fam else 250, 'high', fs=SR, output='sos'), x)
        if name == 'e_brg_idle':   # a slow single: each puff is heard by itself, so the beat is read off the loudness
            y = np.abs(sosfiltfilt(butter(2, 200, 'high', fs=SR, output='sos'), x)); y = sosfiltfilt(butter(2, 30, fs=SR, output='sos'), y); y = y - y.mean(); f = np.full(int(len(x) / SR * 100), 3.39); hop = .01; ph = phase(y, f, hop, per)
        else: f, hop = track(x, lo, hi); ph = phase(x, f, hop, per)
        f = f / per; c0 = int(np.ceil(ph[0])) + 1; c1 = int(np.floor(ph[-1])) - 1; marks = np.interp(np.arange(c0, c1), ph, np.arange(len(x)))
        # loudness evened out over half a second
        k = int(.5 * SR); e = np.sqrt(np.convolve(np.pad(x ** 2, (k // 2, k - k // 2 - 1), mode='reflect'), np.ones(k) / k, 'valid')) + 1e-5; x = x / e * .12
        mk = settle(x, marks) if fam and name != 'e_brg_idle' else marks; marks = mk if sum(like(cycles(x, mk, 0, len(mk) - 1))) > sum(like(cycles(x, marks, 0, len(marks) - 1))) else marks; n = len(marks) - 1; C = cycles(x, marks, 0, n); cor, cor4 = like(C)
        if thin:   # what comes back every cycle stays, what does not (wind, spray, hiss) is thinned
            W = 3; M = np.zeros_like(C); w = np.zeros((n, 1))
            for o in range(-W, W + 1): g = 1 - abs(o) / (W + 1); l0 = max(0, -o); l1 = min(n, n - o); M[l0:l1] += g * C[l0 + o:l1 + o]; w[l0:l1] += g
            D = ((C - M / w) * thin).ravel(); q = np.interp(np.arange(n * 256) / 256, np.arange(n + 1), marks); g = np.arange(int(np.ceil(marks[0])), int(marks[n])); x[g] -= np.interp(g, q, D)
        if fam:   # every recording's cycle begins on the same beat of the firing, so that two of them add up
            h = max(1, round({'small': 1, 'big': 3}.get(fam, 2) * turns)); C = cycles(x, marks, 0, n); z = np.angle((C * np.exp(-2j * np.pi * h * np.arange(256) / 256)).sum()); d = np.diff(marks); marks = marks - z / (2 * np.pi * h) * np.append(d, d[-1]); marks = marks[(marks > 1) & (marks < len(x) - 2)]; n = len(marks) - 1
        g0 = int(marks[0]); g1 = int(marks[n]) + 8; made[name] = [x[g0:g1], marks[:n + 1] - g0, fam, np.median(f), f.min(), f.max(), cor, cor4, turns]
    fams = {}
    for k, v in made.items(): v.append(octaves(v[0])[1]); fams.setdefault(v[2], []).append(v[-1])
    rep = []
    for k, v in made.items():
        x, m, fam, med, a, b, cor, cor4, turns, o = v
        if fam:   # most of the way to the family's tone, never more than 9 dB
            c = octaves(x)[0]; d = np.clip((np.mean(fams[fam], 0) - o) * .72, -9, 9); X = np.fft.rfft(x, len(x) + SR); fq = np.fft.rfftfreq(len(x) + SR, 1 / SR); X *= 10 ** (np.interp(np.log2(np.maximum(fq, 20)), np.log2(c), d) / 20); x = np.fft.irfft(X)[:len(x)]; q = int(.35 * SR); e = np.sqrt(np.convolve(np.pad(x ** 2, (q // 2, q - q // 2 - 1), mode='reflect'), np.ones(q) / q, 'valid')) + 1e-5; x = x / e
            # a gust of wind, a wave in the recording: what is above 1.6 kHz is kept as strong all along it, or two pieces of it would not sound alike
            lo = sosfiltfilt(butter(4, 1600, fs=SR, output='sos'), x); hi = x - lo; e = np.sqrt(np.convolve(np.pad(hi ** 2, (q // 2, q - q // 2 - 1), mode='reflect'), np.ones(q) / q, 'valid')) + 1e-6; x = lo + hi * np.clip(np.percentile(e, 35) / e, .12, 2.5)
        x = x * (.115 / np.sqrt(np.mean(x ** 2))); pk = np.abs(x).max(); x = np.where(np.abs(x) > .7, np.sign(x) * (.7 + .25 * np.tanh((np.abs(x) - .7) / .25)), x); sf.write(f'{out}/{k}.wav', x, SR, subtype='PCM_16'); np.asarray(np.round(m * 64), '<i4').tofile(f'{out}/{k}.marks'); rep.append(dict(name=k, turns=turns, secs=len(x) / SR, hz=[float(a), float(med), float(b)], cycles=len(m) - 1, match=float(cor), match4=float(cor4), peak=float(pk)))
        print(f'{k:13} {len(x)/SR:5.1f}s  {a*turns*60:5.0f}..{b*turns*60:5.0f} rpm  cycle {a:5.1f}..{b:5.1f} Hz  cycles {len(m)-1:5d}  like the next {cor:.2f}, like the fourth {cor4:.2f}  peak {pk:.2f}', flush=True)
    json.dump(rep, open(f'{out}/engines.json', 'w'), indent=0)
if __name__ == '__main__': main(*sys.argv[1:3])
