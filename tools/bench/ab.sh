#!/bin/bash
# usage: ab.sh <name> <simple|real> <switch>  - one change measured from one build at the held Rialto view:
# the cycle alternates all-on and <switch>-off every 6 s; screenshots of both states, fps from rounds 1-3.
. /c/Users/lynch/env.sh
NAME=$1; MODE=$2; SW=$3; SCALE=${4:-0.85}
OUT=/c/Users/lynch/work/runs; SH=/c/Users/lynch/work/ab; mkdir -p $OUT $SH
adb shell input keyevent KEYCODE_WAKEUP; adb logcat -c
st() { adb shell 'echo "level=$(dumpsys battery | grep level | head -1 | tr -dc 0-9)% temp=$(dumpsys battery | grep temperature | head -1 | tr -dc 0-9) thermal=$(dumpsys thermalservice | grep "Thermal Status" | head -1 | tr -dc 0-9)"' | tr -d "\r"; }
echo "start: $(st) $(date +%H:%M:%S)"
adb shell am start -S -n com.blazebaal.venice/.MainActivity --es bench_mode $MODE --ez bench_perf true --ez bench_start true --ez bench_drive true --es bench_phases 1000 --es bench_cycle $SW --ez bench_uncap true --es bench_scale $SCALE > /dev/null
adb logcat -v epoch -s VenicePerf:* Venice:* AndroidRuntime:* DEBUG:* libc:F > $OUT/ab_$NAME.log &
LP=$!
# GPU load samples (phone clock, epoch seconds): busy % and clock, to measure GPU work per frame independent of DVFS
adb shell 'while true; do echo "$(date +%s.%N) $(cat /sys/kernel/gpu/gpu_busy) $(cat /sys/kernel/gpu/gpu_clock)"; sleep 0.5; done' > $OUT/ab_$NAME.gpu &
GP=$!
w() { timeout 120 bash -c "until grep -q \"$1\" $OUT/ab_$NAME.log; do sleep 0.5; done"; }
if [[ "$SW" != *,* ]]; then
w "round=0 off=none"; sleep 3; adb exec-out screencap -p > $SH/${NAME}_before.png      # $SW off
w "round=0 off=$SW"; sleep 3; adb exec-out screencap -p > $SH/${NAME}_after.png        # all on
fi
w "round=${ROUNDS:-6} off=none"
kill $LP $GP
echo "end: $(st) $(date +%H:%M:%S)"
grep -E "CYCLE round=[1-9]|shader|link error|Fatal|FATAL" $OUT/ab_$NAME.log | sed -E 's/.*VenicePerf\([0-9]+\): //'
python - $OUT/ab_$NAME.log $SW $OUT/ab_$NAME.gpu <<'PY'
import sys,re
gpu=[]
for l in open(sys.argv[3],errors='replace'):
    x=l.split()
    try: gpu.append((float(x[0]), float(x[1].rstrip('%')), float(x[2])))
    except: pass
on=[];off=[];per={}
for l in open(sys.argv[1],errors='replace'):
    m=re.search(r"^\s*([\d.]+).*CYCLE round=(\d+) off=(\S+) frame=([\d.]+)ms fps=([\d.]+) cpu=([\d.]+)",l)
    if not m or int(m.group(2)) < 1: continue
    t=float(m.group(1)); fr=float(m.group(4)); fps=float(m.group(5))
    w=[g for g in gpu if t-4.0 <= g[0] <= t]
    # GPU work per frame at full clock (858 MHz): busy share x clock / max clock / fps
    work = (sum(b/100*c for _,b,c in w)/len(w))/858000*1000/fps if w else 0
    (on if m.group(3)=="none" else off).append((fr, work, float(m.group(6))))
    per.setdefault(m.group(3),[]).append((fr, work, float(m.group(6))))
def med(v,i):
    x=sorted(e[i] for e in v); return x[len(x)//2] if x else 0
print("A/B %s (medians, %d+%d steps): before (off) frame %.2f ms, GPU work %.2f ms@858MHz, cpu %.2f | after (on) frame %.2f ms, GPU work %.2f ms@858MHz, cpu %.2f" % (sys.argv[2], len(off), len(on), med(off,0), med(off,1), med(off,2), med(on,0), med(on,1), med(on,2)))
for k,v in (("off",off),("on",on)): print(k, " ".join("%.1f/%.1f" % (a,b) for a,b,_ in v))
for k,v in per.items(): print("off=%-10s frame %6.2f ms  GPU work %6.2f ms@858  cpu %5.2f  (%d steps)" % (k, med(v,0), med(v,1), med(v,2), len(v)))
PY
