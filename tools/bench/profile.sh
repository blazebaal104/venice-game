#!/bin/bash
# CPU profile of the game in an emulator: the bench drives the Grand Canal route, a sampling method trace is taken in the
# middle of the run, and tools/bench/trace_top.py prints where the GL thread's (and the UI thread's) time goes.
# Also the bench's own per-pass CPU split (VenicePerf "cpu/pass"). usage: tools/bench/profile.sh GTACTV.apk out-dir
set -u
APK=$1; OUT=$2; PKG=com.blazebaal.venice
mkdir -p "$OUT"
adb install -r "$APK" || exit 1
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb shell settings put secure immersive_mode_confirmations confirmed
for mode in ${MODES:-simple real}; do
  adb logcat -c
  adb logcat -v time > "$OUT/logcat-$mode.txt" & LP=$!
  # bench_shots: straight onto the water, past the menu's 3D flyover (it crashed the emulator's GL now and then)
  adb shell am start -S -W -n $PKG/.MainActivity --ez bench_perf true --ez bench_start true --ez bench_drive true --es bench_shots perf --es bench_mode $mode --es bench_hour 13 --es bench_phases 30,120 > /dev/null
  sleep ${WARM:-70}
  pid=$(adb shell pidof $PKG | tr -d '\r'); echo "== $mode (pid $pid)"
  [ -z "$pid" ] && { kill $LP; grep -E "FATAL|AndroidRuntime|Fatal signal|DEBUG|libc|Venice" "$OUT/logcat-$mode.txt" | head -60; continue; }
  adb shell am profile start --sampling ${SAMPLE_US:-500} $PKG /data/local/tmp/cpu-$mode.trace
  sleep ${SECS:-40}
  adb shell am profile stop $PKG; sleep 5
  adb pull /data/local/tmp/cpu-$mode.trace "$OUT/" > /dev/null
  adb logcat -d -s VenicePerf > "$OUT/perf-$mode.txt"
  echo "-- bench seconds (last 10)"; grep " t=" "$OUT/perf-$mode.txt" | tail -10 | sed 's/.*VenicePerf[^:]*: //'
  echo "-- cpu/pass (last 5)"; grep "cpu/pass" "$OUT/perf-$mode.txt" | tail -5 | sed 's/.*cpu\/pass //'
  python3 tools/bench/trace_top.py "$OUT/cpu-$mode.trace" GLThread main RenderThread || true
  adb shell am force-stop $PKG; kill $LP 2>/dev/null
done
