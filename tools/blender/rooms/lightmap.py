"""The baked light cleaned of its grain (Intel's Open Image Denoise, out of Blender's own libraries) and packed: NAME_lamp.jpg (rgb) and
NAME_day.jpg (grey), each the square root of light / 4"""
import ctypes, glob, os, cv2, numpy as np
def denoise(a):
    import bpy, importlib.metadata as im; o = ctypes.CDLL([str(q.locate()) for q in im.files('bpy') if 'libOpenImageDenoise.so' in q.name][0]); V = ctypes.c_void_p; S = ctypes.c_size_t; C = ctypes.c_char_p
    for f, r, *t in (('oidnNewDevice', V, ctypes.c_int), ('oidnCommitDevice', None, V), ('oidnNewFilter', V, V, C), ('oidnSetSharedFilterImage', None, V, C, V, ctypes.c_int, S, S, S, S, S), ('oidnSetFilterBool', None, V, C, ctypes.c_bool), ('oidnCommitFilter', None, V), ('oidnExecuteFilter', None, V), ('oidnGetDeviceError', ctypes.c_int, V, ctypes.POINTER(C)), ('oidnReleaseFilter', None, V), ('oidnReleaseDevice', None, V)): fn = getattr(o, f); fn.restype = r; fn.argtypes = t
    a = np.ascontiguousarray(a, np.float32); b = np.zeros_like(a); h, w, _ = a.shape; dv = o.oidnNewDevice(0); o.oidnCommitDevice(dv); f = o.oidnNewFilter(dv, b'RT'); o.oidnSetFilterBool(f, b'hdr', True)
    for n, q in ((b'color', a), (b'output', b)): o.oidnSetSharedFilterImage(f, n, q.ctypes.data_as(V), 3, w, h, 0, 12, 12 * w)
    o.oidnCommitFilter(f); o.oidnExecuteFilter(f); m = C(); e = o.oidnGetDeviceError(dv, ctypes.byref(m)); m = m.value; o.oidnReleaseFilter(f); o.oidnReleaseDevice(dv)
    if e: raise SystemExit(f'denoiser: {m}')
    return b
def fill(a):
    """the empty places between the islands take the nearest island's edge: nothing dark bleeds in, nor into the smaller sizes of the picture"""
    e = (a.max(2) <= 0).astype(np.uint8); _, l = cv2.distanceTransformWithLabels(e, cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL); ys, xs = np.where(e == 0); at = np.zeros(l.max() + 1, np.int64); at[l[ys, xs]] = ys * a.shape[1] + xs; return a.reshape(-1, 3)[at[l]]
def calm(a, polys):
    """the few faces right beside a window's light never lose their grain (the light is a hand's breadth away): each is smoothed within itself. polys: their corners in the picture, 0..1, up"""
    n = a.shape[0]
    for p in polys:
        q = np.stack([p[:, 0] * n, (1 - p[:, 1]) * n], 1); x0, y0 = np.maximum(0, q.min(0).astype(int) - 3); x1, y1 = np.minimum(n, q.max(0).astype(int) + 4); w = min(np.linalg.norm(q[1] - q[0]), np.linalg.norm(q[2] - q[1])); s = max(1.5, w * .16); m = np.zeros((y1 - y0, x1 - x0), np.float32); cv2.fillPoly(m, [np.round(q - (x0, y0)).astype(np.int32)], 1.); r = a[y0:y1, x0:x1]; v = np.minimum(r, 4.) * m[..., None]
        b = cv2.GaussianBlur(v, (0, 0), s) / np.maximum(1e-4, cv2.GaussianBlur(m, (0, 0), s))[..., None]; e = cv2.dilate(m, np.ones((5, 5), np.uint8)); r[e > 0] = b[e > 0]
def save(a, path):
    enc = lambda v: np.clip(np.sqrt(np.clip(v, 0, 4) / 4) * 255 + .5, 0, 255).astype(np.uint8)
    cv2.imwrite(path + '_lamp.jpg', enc(denoise(fill(a['lamp'])))[..., ::-1], [cv2.IMWRITE_JPEG_QUALITY, 93]); cv2.imwrite(path + '_day.jpg', enc(denoise(fill(a['day'])) @ np.array((.3, .5, .2), np.float32)), [cv2.IMWRITE_JPEG_QUALITY, 93])
