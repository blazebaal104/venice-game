import sys, re
log = open(sys.argv[1], encoding='utf-8', errors='replace').read().splitlines()
gpu = [l.split() for l in open(sys.argv[2]).read().splitlines() if len(l.split()) >= 3] if len(sys.argv) > 2 else []
for l in log:
    if re.search(r"SUMMARY|renderer=|Fatal signal|shader error|link error|FATAL|battery temp", l): print(l.split("): ")[-1] if "VenicePerf" in l else l)
# per-second lines in game (t>=0): cpu work and per-pass averages, gpu busy
ts = []; cpus = []; draws = []; scales = []
for l in log:
    m = re.search(r"t=(\d+) fps=([\d.]+) worst=([\d.]+)ms cpu=([\d.]+)ms gpu=(\S+) draws=(\d+) scale=([\d.]+)", l)
    if m: ts.append(int(m.group(1))); cpus.append(float(m.group(4))); draws.append(int(m.group(6))); scales.append(float(m.group(7)))
if ts: print("in-game seconds %d  cpu-work avg %.2f ms  draws avg %.0f  scale avg %.2f min %.2f" % (len(ts), sum(cpus)/len(cpus), sum(draws)/len(draws), sum(scales)/len(scales), min(scales)))
passes = {}
for l in log:
    if "cpu/pass" in l:
        for k, v in re.findall(r"(\S+)=([\d.]+)", l.split("cpu/pass")[1]): passes.setdefault(k, []).append(float(v))
if passes: print("cpu/pass avg: " + " ".join("%s=%.2f" % (k, sum(v)/len(v)) for k, v in passes.items()))
if gpu:
    g = gpu[len(gpu)//6:]  # skip boot + menu
    busy = [float(x[1].rstrip('%')) for x in g]; clk = [float(x[2]) for x in g]; tmu = [float(x[3]) for x in g if len(x) > 3]
    load = [b/100*c/858000 for b, c in zip(busy, clk)]
    print("gpu busy avg %.0f%%  clock avg %.0f MHz  -> load at max clock %.0f%% = %.1f ms/frame@60  gpu temp %.0f->%.0f C" % (sum(busy)/len(busy), sum(clk)/len(clk)/1000, 100*sum(load)/len(load), 16.67*sum(load)/len(load), tmu[0] if tmu else 0, tmu[-1] if tmu else 0))
