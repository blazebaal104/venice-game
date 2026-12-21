#!/usr/bin/env python3
"""Read an exported D1 reports JSON array (or Cloudflare result wrapper).
No player IDs, no synthetic results; rows overwritten by old schema are not weighted by n.
Print per-device/preset/build medians of available run-level metrics, NOT pooled percentiles.
"""
import json
import statistics
import sys
from collections import defaultdict, Counter

def rows(value):
    if isinstance(value, list):
        for x in value:
            yield from rows(x)
    elif isinstance(value, dict):
        if "kind" in value and "model" in value:
            yield value
        else:
            for k in ("results", "result"):
                if k in value:
                    yield from rows(value[k])

def main():
    data=json.load(open(sys.argv[1], encoding="utf-8"))
    groups=defaultdict(list)
    excluded=Counter()
    for r in rows(data):
        if r["kind"]!="bench":
            continue
        model=r["model"]; gpu=str(r.get("gpu",""))
        if any(s in (model+" "+gpu).lower() for s in ("emulator","swiftshader","x86_64")):
            excluded["emulator"]+=1; continue
        try:
            b=json.loads(r["body"]) if isinstance(r["body"],str) else r["body"]
            if not isinstance(b,dict) or not 0 < float(b["fps"]) <= 500:
                raise ValueError()
        except (ValueError,TypeError,KeyError):
            excluded["invalid payload"]+=1; continue
        key=(model,gpu,b.get("soc","unknown"),r.get("android"),r.get("ram_mb"),r.get("mode"),
             b.get("quality","unknown"),r.get("build"),b.get("fpsTarget","unknown"),b.get("schema",1))
        groups[key].append(b)
    fields=("fps","low1","low01","p95Ms","p99Ms","p999Ms","maxFrameMs","over33ms","over50ms",
            "over2xMedian","below60Ms","below90Ms","cpuMs","gpuFrameMs","peakSampledPssMb",
            "thermalMax","batteryEndPct","maxStreamingMs","tilesPeak")
    print("model\tgpu\tsoc\tandroid\tram_mb\tmode\tquality\tbuild\ttarget\tschema\truns\t"+"\t".join(fields))
    for key, runs in sorted(groups.items(),key=lambda x: str(x[0])):
        vals=[]
        for f in fields:
            v=[b[f] for b in runs if isinstance(b.get(f),(int,float)) and b[f]>=0]
            vals.append(str(round(statistics.median(v),2)) if v else "NA")
        print("\t".join(map(str,(*key,len(runs),*vals))))
    print("Excluded:",dict(excluded),file=sys.stderr)
    print("Each metric is a median of run summaries; missing data is NA. Legacy low1 used a clipped and recovery-filtered histogram.",file=sys.stderr)

if __name__=="__main__":
    main()
