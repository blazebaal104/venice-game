#!/bin/bash
# One change measured like for like in the emulator: the same build, the same machine, the boat standing still at the
# start, the change on and off in turn (ON OFF OFF ON). At the tiny resolution the software GPU's time is mostly vertices.
# usage: tools/bench/still.sh out-dir game.apk <bench_skip switch>
set -u
OUT=$1; APK=$2; SW=$3; PKG=com.blazebaal.venice; mkdir -p "$OUT"
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb logcat -G 8M; adb install -r "$APK" > /dev/null || exit 1
for mode in ${MODES:-simple real}; do for off in ${ORDER:-none $SW $SW none}; do
  adb logcat -c; f="$OUT/still-$mode-$off-$RANDOM.txt"; adb logcat -v time > "$f" & LP=$!
  adb shell am start -S -W -n $PKG/.MainActivity --ez bench_perf true --ez bench_start true --es bench_shots perf --es bench_mode $mode \
    --es bench_hour 13 --es bench_scale 0.12 --ez bench_uncap true --es bench_skip $off > /dev/null
  for i in $(seq 1 120); do grep -q "t=[1-9]" "$f" && break; sleep 2; done
  sleep ${WARM:-130}; kill $LP
  grep " t=" "$f" | tail -40 | grep -o "fps=[0-9.]*\|tcpu=[0-9.]*\|kverts=[0-9]*\|draws=[0-9]*" | awk -F= -v n="$mode off=$off" '{s[$1]+=$2;c[$1]++} END {printf "STILL %-18s fps %.2f  frame %.1f ms  tcpu %.2f ms  draws %.0f  kverts %.0f (%d s)\n", n, s["fps"]/c["fps"], 1000*c["fps"]/s["fps"], s["tcpu"]/c["tcpu"], s["draws"]/c["draws"], s["kverts"]/c["kverts"], c["fps"]}'
  [ -n "${DETAIL:-}" ] && { grep ' t=' "$f" | awk 'NR%6==0' | sed 's/.*VenicePerf[^:]*: *//' | cut -c1-230; grep 'cpu/pass' "$f" | awk 'NR%6==0' | tail -12 | sed 's/.*pass //' | cut -c1-330; }
  grep -E "FATAL|E/Venice" "$f" | head -5
  adb shell am force-stop $PKG
done; done
