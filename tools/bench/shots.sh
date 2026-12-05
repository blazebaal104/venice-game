#!/bin/bash
# shots.sh <mode> <hour> <prefix> <times...>
. /c/Users/lynch/env.sh
MODE=$1; HOUR=$2; PRE=$3; shift 3
D=/c/Users/lynch/work/shots; mkdir -p $D
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
adb shell am start -S -n com.blazebaal.venice/.MainActivity --es bench_mode $MODE --ez bench_start true --ez bench_drive true --es bench_hour $HOUR > /dev/null
PREV=0
for T in "$@"; do sleep $((T-PREV)); PREV=$T; adb exec-out screencap -p > $D/${PRE}_${T}s.png; done
