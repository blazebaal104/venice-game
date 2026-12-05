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
adb logcat -v time -s VenicePerf:* Venice:* AndroidRuntime:* DEBUG:* libc:F > $OUT/ab_$NAME.log &
LP=$!
w() { timeout 120 bash -c "until grep -q \"$1\" $OUT/ab_$NAME.log; do sleep 0.5; done"; }
w "round=0 off=none"; sleep 3; adb exec-out screencap -p > $SH/${NAME}_before.png      # $SW off
w "round=0 off=$SW"; sleep 3; adb exec-out screencap -p > $SH/${NAME}_after.png        # all on
w "round=3 off=none"
kill $LP
echo "end: $(st) $(date +%H:%M:%S)"
grep -E "CYCLE round=[123]|shader|link error|Fatal|FATAL" $OUT/ab_$NAME.log | sed -E 's/.*VenicePerf\([0-9]+\): //'
python - $OUT/ab_$NAME.log $SW <<'PY'
import sys,re
on=[];off=[]
for l in open(sys.argv[1],errors='replace'):
    m=re.search(r"CYCLE round=([123]) off=(\S+) frame=([\d.]+)ms fps=([\d.]+) cpu=([\d.]+)",l)
    if m: (on if m.group(2)=="none" else off).append((float(m.group(3)),float(m.group(5))))
a=lambda v,i: sum(x[i] for x in v)/len(v) if v else 0
print("A/B %s: before (off) %.2f ms = %.1f fps, cpu %.2f | after (on) %.2f ms = %.1f fps, cpu %.2f" % (sys.argv[2], a(off,0), 1000/max(a(off,0),.01), a(off,1), a(on,0), 1000/max(a(on,0),.01), a(on,1)))
PY
