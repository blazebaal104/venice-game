import numpy as np, cv2
from PIL import Image
def lab(a):
    a = a.astype(np.float32) / 255.0; a = np.where(a > 0.04045, ((a + 0.055) / 1.055) ** 2.4, a / 12.92)
    M = np.array([[0.4124, 0.3576, 0.1805], [0.2126, 0.7152, 0.0722], [0.0193, 0.1192, 0.9505]])
    xyz = a @ M.T / np.array([0.9505, 1.0, 1.089])
    f = np.where(xyz > 0.008856, np.cbrt(xyz), 7.787 * xyz + 16 / 116)
    return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)
def hair_mask(head, skin):
    """Rocketbox heads paint the hair into the head picture: find it by its colour (like the scalp corners, not skin)
    or by its strand texture (busy, away from the face) - blond hair is skin-coloured, only the texture tells it"""
    h = np.asarray(head.convert('RGB').resize((512, 512))); L = lab(h)
    sk = np.asarray(skin.convert('L').resize((512, 512))) / 255.0
    corners = np.concatenate([L[20:100, 30:130].reshape(-1, 3), L[20:100, 382:482].reshape(-1, 3)])
    ref = np.median(corners[corners[:, 0] > 3], 0)
    dab = np.hypot(L[..., 1] - ref[1], L[..., 2] - ref[2]); dl = np.abs(L[..., 0] - ref[0])
    col = (dab < 10 + 0.3 * np.hypot(ref[1], ref[2])) & (dl < 25) & (sk < 0.3) & (L[..., 0] > 2)
    Y = h.astype(np.float32) @ [0.3, 0.59, 0.11]
    hp = Y - cv2.GaussianBlur(Y, (0, 0), 3); v = np.sqrt(cv2.GaussianBlur(hp * hp, (0, 0), 4))
    inside = cv2.erode(((Y > 8) * 255).astype(np.uint8), np.ones((15, 15), np.uint8)) > 0
    yy, xx = np.mgrid[0:512, 0:512] / 512.0
    face = ((xx - 0.5) / 0.21) ** 2 + ((yy - 0.42) / 0.3) ** 2 < 1
    ears = (np.hypot(xx - 0.155, yy - 0.43) < 0.075) | (np.hypot(xx - 0.845, yy - 0.43) < 0.075)
    tex = (v > 7.5) & inside & ~face
    m = (col | tex) & ~ears & ~((xx < 0.42) & (yy > 0.6))
    m = m.astype(np.uint8) * 255
    m = cv2.morphologyEx(m, cv2.MORPH_CLOSE, np.ones((9, 9), np.uint8)); m = cv2.morphologyEx(m, cv2.MORPH_OPEN, np.ones((7, 7), np.uint8))
    m = cv2.GaussianBlur(m, (0, 0), 2)
    # the hair's own colour, for recolouring by ratio
    hsel = h[m > 200]; base = np.median(hsel, 0) / 255.0 if len(hsel) > 50 else np.array([0.3, 0.22, 0.15])
    return Image.fromarray(m), base
