#!/bin/bash
# CPU profile of the game in an emulator, one or more APKs compared (e.g. the debug and the release build). The bench
# drives the Grand Canal route at a tiny resolution (the emulator's GPU is software: pixels only slow the test down).
# Reads "tcpu" (the GL thread's own CPU time a frame), the draws and vertices per category, and takes a sampling
# method trace that tools/bench/trace_top.py sums up. usage: tools/bench/profile.sh out-dir a.apk [b.apk ...]
set -u
OUT=$1; shift; PKG=com.blazebaal.venice
mkdir -p "$OUT"
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -G 8M
for mode in ${MODES:-simple real}; do for APK in "$@"; do
  n=$(basename "$APK" .apk)-$mode
  adb uninstall $PKG > /dev/null 2>&1; adb install -r "$APK" > /dev/null || exit 1
  adb logcat -c; adb logcat -v time > "$OUT/logcat-$n.txt" & LP=$!
  # bench_shots: straight onto the water, past the menu's flyover (it crashed the emulator's GL now and then)
  adb shell am start -S -W -n $PKG/.MainActivity --ez bench_perf true --ez bench_start true --ez bench_drive true --es bench_shots perf \
    --es bench_mode $mode --es bench_hour 13 --es bench_scale 0.12 --ez bench_uncap true --es bench_phases 30,900 > /dev/null
  # wait for it to be on the water, then let the code warm up
  for i in $(seq 1 120); do grep -q "t=[1-9]" "$OUT/logcat-$n.txt" && break; sleep 2; done
  sleep ${WARM:-100}
  pid=$(adb shell pidof $PKG | tr -d '\r'); echo "== $n (pid $pid)"
  [ -z "$pid" ] && { kill $LP; grep -E "FATAL|AndroidRuntime|Fatal signal|E/Venice|DEBUG  " "$OUT/logcat-$n.txt" | head -60; continue; }
  echo "-- seconds (last 12, before the trace)"; grep " t=" "$OUT/logcat-$n.txt" | tail -12 | sed 's/.*VenicePerf[^:]*: *//'
  echo "-- mean tcpu of the last 40 seconds"; grep -o "tcpu=[0-9.]*" "$OUT/logcat-$n.txt" | tail -40 | cut -d= -f2 | awk '{s+=$1;n++} END {if(n) printf "TCPU '$n' %.2f ms (%d s)\n", s/n, n}'
  echo "-- passes: cpuMs/maxMs/gpuMs/samples/draws/tris"; grep "pass cpuMs" "$OUT/logcat-$n.txt" | tail -2 | sed 's/.*samples.draws.tris //'
  echo "-- kverts per category"; grep "kverts/cat" "$OUT/logcat-$n.txt" | tail -3 | sed 's/.*kverts.cat //'
  adb shell am profile start --sampling ${SAMPLE_US:-1000} $PKG /data/local/tmp/cpu.trace
  sleep ${SECS:-40}
  adb shell am profile stop $PKG; sleep 6
  adb pull /data/local/tmp/cpu.trace "$OUT/cpu-$n.trace" > /dev/null
  python3 tools/bench/trace_top.py "$OUT/cpu-$n.trace" GLThread main || true
  grep -E "GC freed|Background.*GC|Explicit|NativeAlloc" "$OUT/logcat-$n.txt" | tail -4
  adb shell am force-stop $PKG; kill $LP 2>/dev/null
done; done
