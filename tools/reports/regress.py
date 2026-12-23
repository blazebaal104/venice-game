#!/usr/bin/env python3
"""Flag performance regressions between builds from the "Prova prestazioni" reports.

Input: an exported D1 query result (JSON) of the reports table, e.g.
  SELECT build, model, gpu, mode, body FROM reports WHERE kind='bench'
Runs are grouped by phone model, graphics mode/quality and the frame-rate target of the run. For each group the
newest build is compared with the build before it (medians over the runs of each build). A run is left out when it
can't be compared: an emulator or software renderer, Power saving on, or a display that offered no more than 60 Hz
while the run asked for more.

Exit code 1 when something got worse beyond the thresholds:
  average fps down more than 5 %, 1 % low down more than 10 %, frames over 33 ms up by more than 50 % (and 5 frames),
  p99 frame time up more than 15 %.
  python3 regress.py reports.json
"""
import json
import statistics
import sys
from collections import defaultdict

SOFT = ("emulator", "swiftshader", "x86_64", "llvmpipe", "softpipe")


def rows(v):
    if isinstance(v, list):
        for x in v:
            yield from rows(x)
    elif isinstance(v, dict):
        if "body" in v and "model" in v:
            yield v
        else:
            for k in ("results", "result"):
                if k in v:
                    yield from rows(v[k])


def comparable(r, b):
    text = (str(r.get("model", "")) + " " + str(r.get("gpu", ""))).lower()
    if any(s in text for s in SOFT):
        return "software renderer"
    if b.get("powerSave") is True:
        return "power saving on"
    target = b.get("testTarget") or b.get("fpsTarget") or 0
    if isinstance(b.get("maxHz"), (int, float)) and 0 < b["maxHz"] <= 60 < target:
        return "display limited to 60 Hz"
    modes = str(b.get("modes", ""))
    if modes and all(m.strip() in ("60", "") for m in modes.split("/")) and target > 60:
        return "display limited to 60 Hz"
    return None


def med(runs, f):
    v = [x[f] for x in runs if isinstance(x.get(f), (int, float)) and x[f] >= 0]
    return statistics.median(v) if v else None


def main():
    data = json.load(open(sys.argv[1], encoding="utf-8"))
    groups = defaultdict(lambda: defaultdict(list))
    skipped = defaultdict(int)
    for r in rows(data):
        try:
            b = json.loads(r["body"]) if isinstance(r["body"], str) else r["body"]
            if not isinstance(b, dict) or not 0 < float(b.get("fps", 0)) <= 500:
                continue
        except (ValueError, TypeError):
            continue
        why = comparable(r, b)
        if why:
            skipped[why] += 1
            continue
        target = b.get("testTarget") or b.get("fpsTarget")
        # the test itself changed with schema 3 (a boat on rails instead of an autopilot), and a pinned resolution is another picture
        key = (r.get("model"), r.get("mode"), b.get("quality"), target, b.get("schema", 1), b.get("resolutionSetting", 0))
        groups[key][int(r.get("build", 0))].append(b)
        for sc in b.get("scenes") or []:          # the other places of the same run, each compared with itself
            groups[key + (sc.get("scene"),)][int(r.get("build", 0))].append(sc)
    bad = []
    for key, builds in sorted(groups.items(), key=lambda kv: str(kv[0])):
        order = sorted(builds)
        if len(order) < 2:
            print(f"{key}: only build {order[0]} ({len(builds[order[0]])} runs), nothing to compare")
            continue
        old, new = order[-2], order[-1]
        a, b = builds[old], builds[new]
        line = [f"{key}: build {old} ({len(a)} runs) -> {new} ({len(b)} runs)"]
        for f, worse, lim in (("fps", "down", 0.05), ("low1", "down", 0.10), ("p99Ms", "up", 0.15)):
            x, y = med(a, f), med(b, f)
            if x is None or y is None or x == 0:
                continue
            ch = (y - x) / x
            line.append(f"{f} {x:.1f}->{y:.1f} ({ch * 100:+.0f}%)")
            if (worse == "down" and ch < -lim) or (worse == "up" and ch > lim):
                bad.append(f"{key} {f} {x:.1f} -> {y:.1f}")
        x, y = med(a, "over33ms"), med(b, "over33ms")
        if x is not None and y is not None:
            line.append(f"over33ms {x:.0f}->{y:.0f}")
            if y > x * 1.5 and y - x >= 5:
                bad.append(f"{key} frames over 33 ms {x:.0f} -> {y:.0f}")
        print("  ".join(line))
    if skipped:
        print("not comparable:", dict(skipped))
    if bad:
        print("REGRESSIONS:\n  " + "\n  ".join(bad))
        sys.exit(1)
    print("no regression beyond the thresholds")


if __name__ == "__main__":
    main()
