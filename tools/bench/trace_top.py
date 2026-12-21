#!/usr/bin/env python3
"""(CPU time of each thread, not wall time: waiting for the GPU or the emulator does not count.)
Read an Android method trace (am profile start [--sampling N] ...; dmtrace format v3) and print, for each busy
thread, where its time goes: the methods with the most exclusive time, and the game's own methods by inclusive time.
  python3 trace_top.py cpu.trace [thread-name-substring ...]"""
import struct, sys
from collections import defaultdict

def parse(path):
    data = open(path, 'rb').read()
    i = data.index(b'*end\n') + 5
    head = data[:i].decode('utf-8', 'replace').split('\n')
    threads, methods, sec = {}, {}, None
    for l in head:
        if l.startswith('*'):
            sec = l[1:].strip(); continue
        if not l.strip(): continue
        if sec == 'threads':
            t, n = l.split('\t', 1); threads[int(t)] = n
        elif sec == 'methods':
            p = l.split('\t'); methods[int(p[0], 16)] = (p[1] + '.' + p[2]) if len(p) > 2 else p[0]
    b = data[i:]
    magic, ver, off, start = struct.unpack_from('<IHHQ', b, 0)
    assert magic == 0x574f4c53, hex(magic)
    rec = struct.unpack_from('<H', b, 16)[0] if ver >= 3 else (14 if ver == 2 else 10)
    pos = off
    events = []
    while pos + rec <= len(b):
        if ver == 1:
            tid = b[pos]; mv, t1 = struct.unpack_from('<II', b, pos + 1); wall = t1
        else:
            tid, mv = struct.unpack_from('<HI', b, pos)
            if rec >= 14: wall, _ = struct.unpack_from('<II', b, pos + 6)
            else: wall = struct.unpack_from('<I', b, pos + 6)[0]
        events.append((tid, mv & ~3, mv & 3, wall)); pos += rec
    return threads, methods, events

def main():
    threads, methods, events = parse(sys.argv[1])
    want = [w.lower() for w in sys.argv[2:]]
    stacks = defaultdict(list); last = {}
    excl = defaultdict(lambda: defaultdict(int)); incl = defaultdict(lambda: defaultdict(int)); total = defaultdict(int)
    for tid, m, act, t in events:
        st = stacks[tid]
        if tid in last and st:
            d = t - last[tid]
            if d > 0:
                excl[tid][st[-1]] += d; total[tid] += d
                for x in set(st): incl[tid][x] += d
        last[tid] = t
        if act == 0: st.append(m)
        else:
            while st:
                if st.pop() == m: break
    busy = sorted(total, key=lambda k: -total[k])
    for tid in busy[:14]:
        name = threads.get(tid, str(tid))
        T = total[tid]
        main_one = not want or any(w in name.lower() for w in want)
        if not main_one and T < 200_000: continue
        k1, k2 = (30, 45) if main_one else (6, 8)
        print(f"\n=== thread {name} ({tid}): {T / 1e6:.2f} s of CPU time")
        print("  exclusive (self) time:")
        for m, v in sorted(excl[tid].items(), key=lambda kv: -kv[1])[:k1]:
            print(f"    {100 * v / T:5.1f}%  {methods.get(m, hex(m))}")
        print("  the game's methods, inclusive:")
        own = [(m, v) for m, v in incl[tid].items() if 'blazebaal' in methods.get(m, '')]
        for m, v in sorted(own, key=lambda kv: -kv[1])[:k2]:
            print(f"    {100 * v / T:5.1f}%  {methods.get(m, hex(m)).replace('com.blazebaal.venice.', '')}")

if __name__ == '__main__':
    main()
