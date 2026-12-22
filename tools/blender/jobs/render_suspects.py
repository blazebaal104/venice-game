#!/usr/bin/env python3
"""The boats on the police's dispatch card (assets/jobs/suspects): the game's own hulls with their outboards, on a transparent
ground. usage: python3 render_suspects.py OUTDIR"""
import sys, os, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from render_cards import load, shoot, A
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True)
MESH = {'topa': 'topa', 'topetta': 'topetta', 'barchino': 'barchino', 'adriatic': 'adriatic195', 'shadow': 'shadow19', 'albatro': 'albatro28race', 'montauk': 'montauk170', 'selemar': 'selemar570', 'cofano': 'cofano520', 'keylargo': 'keylargo27', 'asmarine': 'asmarine580'}
HP = {'topa': 40, 'topetta': 15, 'barchino': 115, 'adriatic': 150, 'shadow': 175, 'albatro': 400, 'montauk': 115, 'selemar': 115, 'cofano': 70, 'keylargo': 250, 'asmarine': 150}
ob = load(A + 'dealer/outboard.mesh')
for b, m in MESH.items():
    a = load(A + f'dealer/boats/{m}.mesh'); lo = a[:, 0].min(); t = a[(a[:, 0] < lo + .15) & (np.abs(a[:, 1]) < .3), 2].max(initial=.3); parts = [a]
    g = A + f'dealer/boats/{m}_glass.mesh'
    if os.path.exists(g): parts.append(load(g))
    k = min(1.25, max(.62, (HP[b] / 115) ** (1 / 3)))
    for y in ((-.42, .42) if b in ('albatro', 'keylargo') else (0,)): o = ob.copy(); o[:, :3] = o[:, :3] * k + (lo + .02, y, min(t, 1.1)); parts.append(o)
    shoot(np.concatenate(parts), f'{OUT}/{b}.webp', -140, 14, 70, 420, 240)
