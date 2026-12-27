"""What tools/race/fans.py made, seen: every clip on a body of the crowd, side by side and in time. Usage: python3 fans_look.py ASSETS OUT.jpg [clip OUT.mp4]"""
import sys, struct, zlib, numpy as np, cv2, subprocess
A, OUT = sys.argv[1:3]
d = zlib.decompress(open(A + '/town/people.bin', 'rb').read()); nj, nf, nc = struct.unpack('<3i', d[4:16]); o = 16
for _ in range(nc): o += 36; n, = struct.unpack('<i', d[o:o + 4]); o += 4 + 8 * n
o += 2 * nf * nj * 16; nb, = struct.unpack('<i', d[o:o + 4]); o += 4; bodies = [struct.unpack('<8sif', d[o + 16 * i:o + 16 * i + 16]) for i in range(nb)]; o += 16 * nb
VT = np.dtype([('p', '<i2', 3), ('k', '<i2'), ('n', 'i1', 3), ('s', 'u1'), ('uv', '<u2', 2), ('j', 'u1', 2), ('w', 'u1'), ('x', 'u1')]); mesh = []
for _ in range(nb * 6): nv, ni = struct.unpack('<2i', d[o:o + 8]); o += 8; v = np.frombuffer(d, VT, nv, o); o += nv * 20; t = np.frombuffer(d, '<u2', ni, o).reshape(-1, 3); o += ni * 2 + ni % 2 * 2; mesh.append((v, t))
f = zlib.decompress(open(A + '/race/fans.bin', 'rb').read()); j, fr, k = struct.unpack('<3i', f[4:16]); clips = [struct.unpack('<12s3if', f[16 + 28 * i:44 + 28 * i]) for i in range(k)]; B = np.frombuffer(f, '<f2', 2 * fr * j * 8, 16 + 28 * k).reshape(2, fr, j, 8).astype(float)
def turn(q, v): t = 2 * np.cross(q[:, 1:], v); return v + q[:, :1] * t + np.cross(q[:, 1:], t)
def posed(b, lv, row): v, t = mesh[b * 6 + lv]; R = B[bodies[b][1], row]; p = v['p'] / 8192.; w = v['w'][:, None] / 255.; a = [turn(R[v['j'][:, i], :4], p) + R[v['j'][:, i], 4:7] for i in (0, 1)]; return a[0] * w + a[1] * (1 - w), t, v['k']
COL = np.array([[150, 180, 225], [200, 120, 60], [110, 80, 60], [40, 40, 40], [50, 70, 100], [90, 60, 150]], float)
def draw(im, b, row, cx, by, s, yaw):
    p, t, k = posed(b, 0, row); c, n = np.cos(yaw), np.sin(yaw); x = p[:, 0] * c - p[:, 1] * n; y = p[:, 0] * n + p[:, 1] * c; q = np.stack([cx + x * s, by - p[:, 2] * s], 1); T = p[t]; N = np.cross(T[:, 1] - T[:, 0], T[:, 2] - T[:, 0]); N /= np.maximum(1e-9, np.linalg.norm(N, axis=1))[:, None]; ny = N[:, 0] * n + N[:, 1] * c
    for i in np.argsort(-y[t].mean(1)): cv2.fillConvexPoly(im, np.round(q[t[i]] * 8).astype(np.int32), tuple(COL[min(5, k[t[i][0]])] * (0.55 + 0.45 * abs(ny[i]))), cv2.LINE_AA, 3)
    cv2.line(im, (int(cx - 40), int(by)), (int(cx + 40), int(by)), (90, 90, 90), 1)
if len(sys.argv) == 3:
    im = np.full((150 * k, 1500, 3), 235, np.uint8)
    for i, (n, a, l, _, sec) in enumerate(clips):
        for e in range(10): draw(im, (i * 3 + 5 * (i % 2)) % 10, a + int(e * (l - 1) / 9), 150 + e * 140, 150 * i + 140, 62, 0.0 if e % 2 == 0 else 0.7)
        cv2.putText(im, n.rstrip(b'\0').decode() + ' %.1fs' % sec, (4, 150 * i + 20), 0, 0.5, (0, 0, 200), 1, cv2.LINE_AA)
    cv2.imwrite(OUT, im, [1, 85])
else:
    out = subprocess.Popen(['ffmpeg', '-y', '-loglevel', 'error', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-s', '1280x720', '-r', '30', '-i', '-', '-pix_fmt', 'yuv420p', sys.argv[4]], stdin=subprocess.PIPE)
    for f0 in range(240):
        im = np.full((720, 1280, 3), 235, np.uint8)
        for i, (n, a, l, _, sec) in enumerate(clips[:14]): u = (f0 / 30 / sec) % 1 * (l - 1); draw(im, (i * 3 + 5 * (i % 2)) % 10, a + int(round(u)), 90 + (i % 7) * 182, 340 + 360 * (i // 7), 150, [0, 0.8, 1.57][i % 3]); cv2.putText(im, n.rstrip(b'\0').decode(), (50 + (i % 7) * 182, 355 + 360 * (i // 7)), 0, 0.5, (0, 0, 200), 1, cv2.LINE_AA)
        out.stdin.write(im.tobytes())
    out.stdin.close(); out.wait()
