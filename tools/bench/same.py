#!/usr/bin/env python3
"""The pictures of the [jobs:confronto] self-test: with the renderer's savings (a), without (b), with them again (c).
What differs between a and c is what moves by itself (water, boats, clouds); what differs between a and b beyond that is
the savings' doing, and there should be nothing. usage: same.py pictures-dir [sheet.jpg]"""
import glob, sys, os
import cv2, numpy as np
d = sys.argv[1]; rows = []
for a in sorted(glob.glob(d + '/confronto-*-a.*')):
    A, B, C = (cv2.GaussianBlur(cv2.imread(a.replace('-a.', f'-{k}.')).astype('f4'), (5, 5), 0) for k in 'abc')
    ab = np.abs(A - B).max(2); ac = np.abs(A - C).max(2); own = cv2.dilate(ac, np.ones((25, 25))) < 12
    bad = (ab > 24) & own; n = cv2.morphologyEx(bad.astype('u1'), cv2.MORPH_OPEN, np.ones((3, 3)))
    print(f"{os.path.basename(a)[:-6]:28s} still {own.mean() * 100:5.1f} % of the picture, changed there {n.sum():6d} px, mean difference {ab[own].mean() if own.any() else -1:.2f} levels")
    rows.append(np.hstack([cv2.imread(a), cv2.imread(a.replace('-a.', '-b.')), cv2.cvtColor((n * 255).astype('u1'), cv2.COLOR_GRAY2BGR)]))
if len(sys.argv) > 2 and rows: cv2.imwrite(sys.argv[2], np.vstack(rows), [1, 80])
