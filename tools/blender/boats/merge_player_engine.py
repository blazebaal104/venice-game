"""Puts the Blender-made outboard (a Yamaha F115-style 115 hp, meshes/outboard115_hi.mesh) on the player's boat.
  python3 tools/blender/boats/merge_player_engine.py
Reads meshes/boat_noengine.mesh (the player's hull without its old outboard; made once from the old assets/boat.mesh)
and writes app/src/main/assets/boat.mesh. The engine is placed so its tilt tube sits where the game's tilt pivot is
(model x -0.08, z 0.55) and its metres become the model's units (one unit = 1/0.75 m, the boat is drawn at 0.75).
The loader (GameRenderer.loadBoat) stretches the hull's y by KY except for the engine window, so engine vertices outside
the narrow window are pre-divided by KY here to come out right."""
import zlib, struct, os, sys
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, '../../../app/src/main/assets')
SC = 0.75; Z0 = 0.47; KY = 1.32
def rd(p):
    b = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]
    return np.frombuffer(b[4:4 + n * 48], dtype='>f4').reshape(n, 12).astype(np.float32)
def wr(p, a):
    b = struct.pack('>i', len(a)) + a.astype('>f4').tobytes()
    open(p, 'wb').write(zlib.compress(b, 9))
base_p = os.path.join(HERE, 'meshes/boat_noengine.mesh')
if not os.path.exists(base_p):
    bm = rd(os.path.join(ASSETS, 'boat.mesh')); tri = bm.reshape(-1, 3, 12)
    inw = np.all((tri[:, :, 0] < 0.02) & (np.abs(tri[:, :, 1]) < 0.24), axis=1) & (tri[:, :, 0].mean(1) < -0.02)
    wr(base_p, tri[~inw].reshape(-1, 12)); print('made boat_noengine.mesh, removed', int(inw.sum()), 'triangles')
base = rd(base_p)
ob = rd(os.path.join(HERE, 'meshes/outboard115_hi.mesh')).copy()
ob[:, 0] = ob[:, 0] / SC; ob[:, 1] = ob[:, 1] / SC; ob[:, 2] = ob[:, 2] / SC + Z0
# the loader's window: x < 0.02 and |y| < 0.24, or x < -0.02 and |y| < 0.36 -> grown by EK (1.0 now: unchanged); the rest
# is stretched in y by KY (and its normal's y divided): pre-compensate those
KX = 1.65
def in_win(x, y): return x < 0.02 and (abs(y) < 0.24 or (x < -0.02 and abs(y) < 0.36))
moved = 0
for i in range(len(ob)):
    x, y = float(ob[i, 0]), float(ob[i, 1])
    if in_win(x, y): continue
    if x < 0.02 and 0.24 <= abs(y) < 0.36:                      # a hair further aft, into the wide window (5 mm)
        ob[i, 0] = -0.0205; moved += 1; continue
    # the loader would stretch this vertex (x by KX if x > 0, y by KY): pre-compensate, and its normal
    px = x / KX if x > 0 else x; py = y / KY
    if in_win(px, py):
        px = 0.0205 if x > 0 else px; moved += 1               # (only the lip over the transom: a hair further out)
        if in_win(px, py): print('cannot place', x, y); sys.exit(1)
    nx, ny, nz = float(ob[i, 3]), float(ob[i, 4]), float(ob[i, 5])
    nx = nx * KX if x > 0 else nx; ny = ny * KY
    l = max(1e-6, (nx * nx + ny * ny + nz * nz) ** 0.5)
    ob[i, 0] = px; ob[i, 1] = py; ob[i, 3] = nx / l; ob[i, 4] = ny / l; ob[i, 5] = nz / l
print('pre-compensated vertices nudged:', moved)
# the cowl shell: the near-black upper cowl is the part the game can tear off (loader: colour (0.05, ., 0.06), x < 0)
tri = ob.reshape(-1, 3, 12)
cowl = np.all(np.abs(tri[:, :, 8] + 1.45) < 0.01, axis=1) & np.all(np.abs(tri[:, :, 9] - 0.04) < 0.005, axis=1)
tri[cowl, :, 9] = 0.05; tri[cowl, :, 10] = 0.05; tri[cowl, :, 11] = 0.06
ob = tri.reshape(-1, 12)
out = np.concatenate([base, ob])
wr(os.path.join(ASSETS, 'boat.mesh'), out)
print('boat.mesh:', len(base) // 3, '+', len(ob) // 3, 'triangles; cowl tris', int(cowl.sum()))
print('engine bounds', ob[:, :3].min(0), ob[:, :3].max(0))
