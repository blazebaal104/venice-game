# Packs sounds for the game without losing a sample (core/SoundPack.kt reads them).
#   python3 pack.py <out file> <wav, or .bank / .pack file> ...      (a <name>.marks beside a wav goes with it)
import sys, os, struct, numpy as np, wave
B = 1024
def pack(x):
    x = np.asarray(x, np.int64); out = []; p = np.concatenate([np.zeros(3, np.int64), x])
    pred = [np.zeros_like(x), p[2:-1], 2 * p[2:-1] - p[1:-2], 3 * p[2:-1] - 3 * p[1:-2] + p[0:-3]]
    for i in range(0, len(x), B):
        best = None
        for how in range(4):
            r = x[i:i + B] - pred[how][i:i + B]; u = np.where(r >= 0, 2 * r, -2 * r - 1)
            if u.max(initial=0) >= 1 << 17: continue
            for k in range(0, 15):
                q = u >> k; n = int(np.where(q >= 24, 24 + 1 + 17, q + 1 + k).sum())
                if best is None or n < best[0]: best = (n, how, k, u)
        r0 = x[i:i + B]
        if best[0] > 16 * len(r0): out.append(np.array([0, 0, 1, 1, 1, 1], np.uint8)); w = r0 & 0xFFFF; out.append(((w[:, None] >> np.arange(15, -1, -1)) & 1).astype(np.uint8).ravel()); continue
        n, how, k, u = best; q = u >> k; esc = q >= 24; ln = np.where(esc, 42, q + 1 + k); at = np.concatenate([[0], np.cumsum(ln)[:-1]]); bits = np.zeros(int(ln.sum()), np.uint8); bits[at + np.minimum(q, 24)] = 1
        for j in range(k): s = ~esc; bits[(at + q + 1 + j)[s]] = ((u[s] >> (k - 1 - j)) & 1)
        for j in range(17): bits[(at + 25 + j)[esc]] = ((u[esc] >> (16 - j)) & 1)
        out.append(np.array([(how >> 1) & 1, how & 1, (k >> 3) & 1, (k >> 2) & 1, (k >> 1) & 1, k & 1], np.uint8)); out.append(bits)
    return np.packbits(np.concatenate(out)).tobytes() if out else b''
def bank(path):
    d = open(path, 'rb').read(); assert d[:4] == b'SFX1', path; n = struct.unpack('<H', d[4:6])[0]; o = 6
    for _ in range(n):
        l = d[o]; nm = d[o + 1:o + 1 + l].decode(); o += 1 + l; sr, fr, m = struct.unpack('<iii', d[o:o + 12]); o += 12; mk = d[o:o + 4 * m]; o += 4 * m; yield nm, sr, np.frombuffer(d[o:o + fr * 2], '<i2'), mk; o += fr * 2
def main(out, srcs, drop=()):
    S = []
    for f in srcs:
        if f.endswith('.wav'): w = wave.open(f); m = f[:-4] + '.marks'; S.append((os.path.basename(f)[:-4], w.getframerate(), np.frombuffer(w.readframes(w.getnframes()), '<i2'), open(m, 'rb').read() if os.path.exists(m) else b''))
        else: S += [s for s in bank(f) if s[0] not in drop]
    b = b'SFX2' + struct.pack('<H', len(S)); raw = 0
    for nm, sr, x, mk in S: p = pack(x); raw += len(x) * 2; b += bytes([len(nm)]) + nm.encode() + struct.pack('<iii', sr, len(x), len(mk) // 4) + mk + struct.pack('<i', len(p)) + p
    open(out, 'wb').write(b); print(f'{out}: {len(S)} sounds, {raw / 1e6:.2f} MB -> {len(b) / 1e6:.2f} MB')
if __name__ == '__main__': main(sys.argv[1], [a for a in sys.argv[2:] if not a.startswith('-')], [a[1:] for a in sys.argv[2:] if a.startswith('-')])
