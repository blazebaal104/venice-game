"""Drop every triangle floating over the basin (the artist's display props left at the berth: an engine, a stand).
The basin is the boat's: from the door to the basin's end, inside its walls, between the water and 4 m up.
Usage: python3 clear_basin.py <assets/workshop dir>"""
import sys, os, zlib, struct, numpy as np
d = sys.argv[1]
for f in sorted(os.listdir(d)):
    if not f.endswith('.mesh') or '_shafts' in f: continue
    site = f.split('_')[0]
    lay = {l.split()[0]: l.split()[1:] for l in open(os.path.join(d, site + '.txt')) if l.strip()}
    dx = float(lay['door_x'][0]); x1 = float(lay.get('basin_x1', ['6'])[0]); hw = float(lay.get('basin_hw', ['3.3'])[0])
    p = os.path.join(d, f)
    b = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]
    a = np.frombuffer(b[4:4 + n * 48], dtype='>f4').reshape(-1, 12).copy()
    t = a.reshape(-1, 3, 12); c = t[:, :, :3].mean(1)
    lo = t[:, :, 2].min(1)
    hi = t[:, :, 2].max(1)
    # anything over the basin (lo > 8 cm) and anything standing up from its floor inside it (slabs, stands, floats left
    # at the berth by the artist): only the walls and the floor of the basin stay
    bad = (c[:, 0] > dx + 0.6) & (c[:, 0] < min(x1, 4.6) - 0.3) & (np.abs(c[:, 1]) < hw - 0.15) & (((lo > 0.08) & (c[:, 2] < 4.0)) | (hi > -0.98) & (c[:, 2] < 1.2))
    if bad.sum():
        k = t[~bad].reshape(-1, 12)
        out = struct.pack('>i', k.shape[0]) + k.astype('>f4').tobytes()
        open(p, 'wb').write(zlib.compress(out, 9))
    print(f, 'dropped', int(bad.sum()), 'triangles')
