#!/usr/bin/env python3
"""What the Java heap holds: tools/bench/heap.py dump.hprof - bytes by class, and who holds the big arrays (up to three holders up)."""
import sys, struct, collections, mmap
f = open(sys.argv[1], 'rb'); m = mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ)
p = m.find(b'\0') + 1; ids = struct.unpack('>I', m[p:p + 4])[0]; p += 12
I = '>I' if ids == 4 else '>Q'; U = struct.Struct(I).unpack_from; SZ = {2: ids, 4: 1, 5: 2, 6: 4, 7: 8, 8: 1, 9: 2, 10: 4, 11: 8}; PN = {4: 'boolean', 5: 'char', 6: 'float', 7: 'double', 8: 'byte', 9: 'short', 10: 'int', 11: 'long'}
names = {}; cname = {}; cls = {}; segs = []
while p < len(m):
    t = m[p]; n = struct.unpack_from('>I', m, p + 5)[0]; b = p + 9
    if t == 1: names[U(m, b)[0]] = m[b + ids:b + n].decode('utf8', 'replace')
    elif t == 2: cname[U(m, b + 4)[0]] = U(m, b + 8 + ids)[0]
    elif t in (12, 28): segs.append((b, b + n))
    p = b + n
name = lambda c: names.get(cname.get(c), '?').replace('com.blazebaal.venice.', '')
roots = {}
SKIP = {0xff: ids, 1: 2 * ids, 2: ids + 8, 3: ids + 8, 4: ids + 4, 5: ids, 6: ids + 4, 7: ids, 8: ids + 8, 0x89: ids, 0x8a: ids, 0x8b: ids, 0x8c: ids, 0x8d: ids, 0x8e: ids + 8, 0xfe: 4 + ids, 0x90: ids}
def walk(want):
    for a, z in segs:
        q = a
        while q < z:
            t = m[q]; q += 1
            if t in SKIP:
                if t not in (0xfe, 0x90): roots.setdefault(U(m, q)[0], t)
                q += SKIP[t]
            elif t == 0x20:
                c = U(m, q)[0]; sup = U(m, q + ids + 4)[0]; q += ids + 4 + ids * 6; size = struct.unpack_from('>I', m, q)[0]; q += 4
                k = struct.unpack_from('>H', m, q)[0]; q += 2
                for _ in range(k): q += 2; ty = m[q]; q += 1 + SZ[ty]
                k = struct.unpack_from('>H', m, q)[0]; q += 2; st = []
                for _ in range(k):
                    nm = U(m, q)[0]; ty = m[q + ids]; q += ids + 1
                    if ty == 2: st.append((nm, U(m, q)[0]))
                    q += SZ[ty]
                k = struct.unpack_from('>H', m, q)[0]; q += 2; fl = []
                for _ in range(k): fl.append((U(m, q)[0], m[q + ids])); q += ids + 1
                want('c', c, (sup, size, fl, st))
            elif t == 0x21:
                o = U(m, q)[0]; c = U(m, q + ids + 4)[0]; n = struct.unpack_from('>I', m, q + 2 * ids + 4)[0]; q += 2 * ids + 8; want('i', o, (c, q, n)); q += n
            elif t == 0x22:
                o = U(m, q)[0]; n = struct.unpack_from('>I', m, q + ids + 4)[0]; c = U(m, q + ids + 8)[0]; q += 2 * ids + 8; want('a', o, (c, q, n)); q += n * ids
            elif t == 0x23: 
                o = U(m, q)[0]; n = struct.unpack_from('>I', m, q + ids + 4)[0]; ty = m[q + ids + 8]; q += ids + 9; want('p', o, (ty, n * SZ[ty])); q += n * SZ[ty]
            elif t == 0xc3: q += ids + 9
            else: print('?', hex(t)); return
by = collections.Counter(); cnt = collections.Counter(); big = {}
def one(k, o, d):
    if k == 'c': cls[o] = d
    elif k == 'i': by[d[0]] += d[2] + 12; cnt[d[0]] += 1
    elif k == 'a': by[d[0]] += d[2] * 4 + 16; cnt[d[0]] += 1
    else:
        by[PN[d[0]] + '[]'] += d[1] + 16; cnt[PN[d[0]] + '[]'] += 1
        if d[1] > 40000: big[o] = d[1]
walk(one)
print('HEAP total %.1f MB' % (sum(by.values()) / 1e6))
for c, b in by.most_common(16): print('HEAP %7.1f MB %8d %s' % (b / 1e6, cnt[c], c if isinstance(c, str) else name(c)))
lay = {}
def layout(c):
    if c not in lay:
        o = 0; r = []; k = c
        while k in cls:
            for nm, ty in cls[k][2]:
                if ty == 2: r.append((o, nm))
                o += SZ[ty]
            k = cls[k][0]
        lay[c] = r
    return lay[c]
WEAK = {c for c in cls if any(w in name(c) for w in ('WeakReference', 'SoftReference', 'PhantomReference', 'FinalizerReference', 'WeakHashMap$Entry', 'sun.misc.Cleaner'))}
sizes = dict(big); path = {o: '' for o in big}; front = dict.fromkeys(big)
for depth in range(4):
    up = {}
    def two(k, o, d):
        if k == 'i':
            for off, nm in layout(d[0]):
                if d[0] in WEAK and names.get(nm) == 'referent': continue
                r = U(m, d[1] + off)[0]
                if r in front and front[r] is None: front[r] = (o, name(d[0]) + '.' + names.get(nm, '?'), d[0])
        elif k == 'a':
            for r in struct.unpack_from('>%d%s' % (d[2], I[1]), m, d[1]):
                if r in front and front[r] is None: front[r] = (o, '[]', d[0])
        elif k == 'c':
            for nm, r in d[3]:
                if r in front and front[r] is None: front[r] = (0, 'static ' + name(o) + '.' + names.get(nm, '?'), 0)
    walk(two); nxt = {}; nsz = collections.Counter(); npath = {}
    out = collections.Counter(); 
    for o, h in front.items():
        if h is None: out[path[o] + ' < ?'] += sizes[o]; continue
        s = path[o] + ' < ' + h[1]
        if h[0] == 0 or (depth == 3) or not (h[1] == '[]' or 'Buffer' in h[1] or 'java.' in h[1] or 'kotlin.' in h[1] or depth == 0): out[s] += sizes[o]
        else: nsz[h[0]] += sizes[o]; npath[h[0]] = s
    if depth == 0: total = collections.Counter()
    total.update(out); sizes = nsz; path = npath; front = dict.fromkeys(nsz)
    if not front: break
print('HEAP big arrays %.1f MB in %d' % (sum(big.values()) / 1e6, len(big)))
for s, b in total.most_common(30): print('HEAP %7.1f MB%s' % (b / 1e6, s))

# who keeps every instance of a class alive: the shortest way from a root (a thread, a static field) to each of them
want = sys.argv[2:]
if want:
    out = {}; inst = {}
    def three(k, o, d):
        if k == 'i':
            l = [(U(m, d[1] + off)[0], nm, d[0]) for off, nm in layout(d[0])]; out[o] = l; inst[o] = d[0]
        elif k == 'a': out[o] = [(r, 0, d[0]) for r in struct.unpack_from('>%d%s' % (d[2], I[1]), m, d[1]) if r]; inst[o] = d[0]
        elif k == 'c': out[o] = [(r, nm, -1) for nm, r in d[3]]
    walk(three); par = dict.fromkeys(roots); cur = list(roots)
    while cur:
        nx = []
        for o in cur:
            for r, nm, c in out.get(o, ()):
                if c in WEAK and names.get(nm) == 'referent': continue
                if r and r not in par: par[r] = (o, nm); nx.append(r)
        cur = nx
    for w in want:
        for o, c in inst.items():
            if name(c).split('.')[-1].split('/')[-1] != w or o not in par: continue
            s = w; q = o; n = 0
            while par[q] is not None and n < 14: h, nm = par[q]; s += ' < %s.%s' % (name(inst[h]) if h in inst else 'static ' + name(h), names.get(nm, '[]') if nm else '[]'); q = h; n += 1
            print('HOLD %s | root %s' % (s, hex(roots.get(q, 0))))
