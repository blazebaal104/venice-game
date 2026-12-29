"""assets/town/things.bin out of what tools/town/place.py put down in each area (DIR/part.pkl of the working folders /tmp/town-*). Usage: merge.py ASSETS DIR..."""
import sys, struct, zlib, pickle, glob, os, numpy as np
def known(): return [os.path.dirname(p) for p in glob.glob('/tmp/town-*/part.pkl')]
def write(assets, dirs):
    sq = {}
    for d in dirs:
        for k, (a, top) in pickle.load(open(d + '/part.pkl', 'rb')).items(): sq[k] = (np.concatenate([sq[k][0], a]), max(sq[k][1], top)) if k in sq else (a, top)
    H = B = b''; n = 0
    for (cx, cy), (a, top) in sorted(sq.items()): H += struct.pack('<3if', cx, cy, len(a), top); B += a.tobytes(); n += len(a)
    b = zlib.compress(b'TTH3' + struct.pack('<i', len(sq)) + H + B, 9); open(assets + '/town/things.bin', 'wb').write(b); print('things.bin:', len(dirs), 'areas', len(sq), 'squares', n, 'things', len(b) // 1024, 'KB')
if __name__ == '__main__': write(sys.argv[1], sys.argv[2:])
