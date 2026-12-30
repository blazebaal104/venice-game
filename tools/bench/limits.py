#!/usr/bin/env python3
"""Reads the "TOP PLACE" lines of a [jobs:luoghi,luoghir] run (SelfTest.places) and holds them against tools/limits/limits.txt.
usage: limits.py log [other log to compare with]"""
import os, re, sys
def read(f):
    d = {}
    for m in re.finditer(r'TOP PLACE (\w+) (\w+) (\w+) draws (\d+) ktris (\d+) cpu ([\d.]+) tex (\d+).*?java (\d+)/.*?native (\d+).*?vbo (\d+).*?tex \d+ in (\d+) MB', open(f, errors='ignore').read()):
        d[m[3], m[1], m[2]] = dict(draws=int(m[4]), ktris=int(m[5]), vbo=int(m[10]), tex=int(m[11]), java=int(m[8]))
    return d
lim = {l.split()[0]: float(l.split()[1]) for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../limits/limits.txt')) if l.strip() and not l.startswith('#')}
a = read(sys.argv[1]); b = read(sys.argv[2]) if len(sys.argv) > 2 else {}; bad = 0
if not a: print('no places in this log'); sys.exit(2)
for k in sorted(a):
    mode = 'real' if k[0] == 'realistica' else 'simple'; o = []
    for q in ('draws', 'ktris', 'vbo', 'tex'):
        over = a[k][q] > lim[f'run.{mode}.{q}']; bad += over; o.append('%s %4d%s%s' % (q, a[k][q], ' (was %d)' % b[k][q] if k in b else '', ' OVER' if over else ''))
    print('%-10s %-11s %-8s' % k, ' '.join(o))
print(bad, 'over the limit'); sys.exit(1 if bad else 0)
