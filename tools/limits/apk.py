#!/usr/bin/env python3
"""Weighs an APK against tools/limits/limits.txt and fails when something grew past its limit.
usage: apk.py game.apk [limits.txt]"""
import collections, os, sys, zipfile
here = os.path.dirname(os.path.abspath(__file__)); apk = sys.argv[1]
lim = {l.split()[0]: float(l.split()[1]) for l in open(sys.argv[2] if len(sys.argv) > 2 else here + '/limits.txt') if l.strip() and not l.startswith('#')}
KIND = {'gtc': 'tiles', 'mesh': 'mesh', 'etc': 'etc', 'chr': 'people', 'ogg': 'audio', 'pack': 'audio', 'bank': 'audio', 'jpg': 'pictures', 'png': 'pictures', 'webp': 'pictures'}
z = zipfile.ZipFile(apk); size = collections.Counter(); big = collections.defaultdict(list); names = {i.filename for i in z.infolist()}; bad = []
for i in z.infolist():
    e = i.filename.rsplit('.', 1)[-1].lower(); k = KIND.get(e, 'other') if i.filename.startswith('assets/') else 'other'
    if i.filename.startswith('assets/characters/') and k == 'pictures': k = 'people'
    size[k] += i.compress_size; big[k].append((i.compress_size, i.filename))
    if e in ('etc', 'mesh') and i.file_size / 1e6 > lim['file.' + e]: bad.append(f'{i.filename} is {i.file_size / 1e6:.1f} MB, the limit for one .{e} is {lim["file." + e]}')
    # the plain picture beside its compressed one: the game reads only the .etc
    if e in ('jpg', 'png', 'webp') and i.compress_size > 200_000 and i.filename.rsplit('.', 1)[0] + '.etc' in names: print(f'note: {i.filename} travels beside its .etc ({i.compress_size / 1e6:.2f} MB)')
total = os.path.getsize(apk) / 1e6
print('%-12s %7s %7s' % ('', 'MB', 'limit')); rows = [('apk', total)] + [('apk.' + k, v / 1e6) for k, v in size.most_common()]
for k, v in rows:
    over = v > lim[k]; print('%-12s %7.1f %7.0f%s' % (k, v, lim[k], '  <-- over' if over else ''))
    if over:
        bad.append(f'{k} is {v:.1f} MB, the limit is {lim[k]:.0f}')
        for s, n in sorted(big.get(k[4:], []), reverse=True)[:6]: print('      %6.2f %s' % (s / 1e6, n))
for b in bad: print('::error::' + b + ' (tools/limits/limits.txt)')
sys.exit(1 if bad else 0)
