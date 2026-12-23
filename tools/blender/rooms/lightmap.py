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
def save(a, path):
    enc = lambda v: np.clip(np.sqrt(np.clip(v, 0, 4) / 4) * 255 + .5, 0, 255).astype(np.uint8)
    cv2.imwrite(path + '_lamp.jpg', enc(denoise(fill(a['lamp'])))[..., ::-1], [cv2.IMWRITE_JPEG_QUALITY, 93]); cv2.imwrite(path + '_day.jpg', enc(denoise(fill(a['day'])) @ np.array((.3, .5, .2), np.float32)), [cv2.IMWRITE_JPEG_QUALITY, 93])
