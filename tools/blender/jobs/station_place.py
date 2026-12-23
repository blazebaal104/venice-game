"""Puts the police stations in the game's landmarks: copies the models of police_stations.py from DIR and takes the invented open-deck garage
(tools/procedural/west_hero.py) out of the Tronchetto's hero mesh, where the headquarters stands. Run again after west_hero.py.
usage: python3 station_place.py DIR"""
import sys, os, math, zlib, struct, shutil, numpy as np
A = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../../app/src/main/assets/landmarks'); D = sys.argv[1]
for n in ('police_hq', 'police_sl', 'police_hq_dock', 'police_sl_dock'):
    for e in ('.mesh', '_lod.mesh', '_atlas.jpg', '_atlas.etc'):
        if os.path.exists(f'{D}/{n}{e}'): shutil.copy(f'{D}/{n}{e}', A)
r = math.radians(-31); c, s = math.cos(r), math.sin(r)
for n in ('west_tronchetto', 'west_tronchetto_lod'):
    f = f'{A}/{n}.mesh'; d = zlib.decompress(open(f, 'rb').read()); v = np.frombuffer(d[4:], '>f4').reshape(-1, 3, 12); p = v[:, :, :3].mean(1); x, y = p[:, 0] - 2320 + 2239, p[:, 1] + 900 - 952
    a, b = x * c + y * s, -x * s + y * c; out = v[~((a > -112) & (a < 71.5) & (abs(b) < 32) & (p[:, 2] > 1.0))]
    open(f, 'wb').write(zlib.compress(struct.pack('>i', len(out) * 3) + out.tobytes(), 9)); print(n, len(v), '->', len(out))
