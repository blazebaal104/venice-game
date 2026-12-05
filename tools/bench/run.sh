#!/bin/bash
# usage: run.sh <name> <mode simple|real> <seconds> [phases] [hour]
. /c/Users/lynch/env.sh
NAME=$1; MODE=$2; SECS=$3; PH=${4:-60,600}; HOUR=$5
OUT=/c/Users/lynch/work/runs; mkdir -p $OUT
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
adb logcat -c
st() { adb shell 'echo "level=$(dumpsys battery | grep level | head -1 | tr -dc 0-9)% temp=$(dumpsys battery | grep temperature | head -1 | tr -dc 0-9) thermal=$(dumpsys thermalservice | grep "Thermal Status" | head -1 | tr -dc 0-9) gpuclk=$(cat /sys/kernel/gpu/gpu_clock)"' | tr -d "\r"; }
T0="$(st) at $(date +%H:%M:%S)"
EXTRA=""; [ -n "$HOUR" ] && EXTRA="--es bench_hour $HOUR"
adb shell am start -S -n com.blazebaal.venice/.MainActivity --es bench_mode $MODE --ez bench_perf true --ez bench_start true --ez bench_drive true --es bench_phases $PH $EXTRA $BENCH_EXTRA > /dev/null
adb logcat -v time -s VenicePerf:* Venice:* AndroidRuntime:* DEBUG:* libc:F > $OUT/$NAME.log &
LP=$!
adb shell 'i=0; while [ $i -lt '$SECS' ]; do echo "$(date +%s) $(cat /sys/kernel/gpu/gpu_busy) $(cat /sys/kernel/gpu/gpu_clock) $(cat /sys/kernel/gpu/gpu_tmu)"; sleep 1; i=$((i+1)); done' > $OUT/$NAME.gpu &
GP=$!
sleep $SECS
T1="$(st) at $(date +%H:%M:%S)"
kill $LP $GP 2>/dev/null
echo "battery temp start: $T0 | end: $T1" | tee -a $OUT/$NAME.log
python "$(dirname "$0")/summ.py" $OUT/$NAME.log $OUT/$NAME.gpu
