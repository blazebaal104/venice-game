#!/bin/bash
# Photographs every boat's dashboard from the helm (app SelfTest.cockpit, S26 landscape 2340 x 1080), then the HUD with an
# emulated camera hole in both landscape rotations. usage: tools/selftest/cockpit.sh GTACTV.apk out-dir [minutes]
set -u
APK=$1; OUT=$2; LIMIT=$(( ${3:-60} * 60 )); PKG=com.blazebaal.venice
mkdir -p "$OUT"; LOG=$OUT/log.txt
adb install -r "$APK" || exit 1
adb shell wm density ${DENSITY:-420}
adb shell settings put global window_animation_scale 0; adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb logcat -G 8M; adb logcat -c
adb logcat -v time VeniceTest:V Venice:W VenicePerf:W AndroidRuntime:E ActivityManager:I lowmemorykiller:I DEBUG:F libc:F '*:S' > "$LOG" & LP=$!
trap 'kill $LP 2>/dev/null' EXIT
GO="-n $PKG/.MainActivity --ez bench_selftest true --es bench_shots ${SHOTS:-cockpit} --ez bench_start true --ez bench_drive true --es bench_mode ${MODE:-simple} ${EXTRA:-}"
adb shell am start -S -W $GO
# "vita": away and back while it is still loading, three times
[ "${SHOTS:-}" = jobs-vita ] && for s in 1 4 9; do sleep $s; adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am send-trim-memory $PKG COMPLETE; adb shell am start $GO > /dev/null; echo "away while loading, pid $(adb shell pidof $PKG)"; done
START=$(date +%s); seen=0; result=""; gone=0
while [ -z "$result" ]; do
  sleep 0.5; now=$(( $(date +%s) - START ))
  total=$(wc -l < "$LOG")
  if [ "$total" -gt "$seen" ]; then
    while IFS= read -r l; do
      case "$l" in
        *VeniceTest*"SHOT "*) n=$(echo "${l##*SHOT }" | tr -dc 'a-z0-9-'); adb exec-out screencap -p > "$OUT/$n.png"; echo "[$now s] picture: $n";;
        *VeniceTest*"HEAP "*) n=$(echo "${l##*HEAP }" | tr -dc 'a-z0-9-'); adb shell am dumpheap $PKG /data/local/tmp/h.hprof > /dev/null 2>&1; sleep 12; adb pull /data/local/tmp/h.hprof "$OUT/h.hprof" > /dev/null 2>&1; adb shell rm -f /data/local/tmp/h.hprof
          echo "== heap $n"; timeout 240 python3 tools/bench/heap.py "$OUT/h.hprof" GameRenderer MainActivity WorldMap; rm -f "$OUT/h.hprof";;
        *VeniceTest*": LIFE "*) [[ "$l" == *"LIFE nuovo"* || "$l" == *"LIFE pulito"* ]] && k=1 || k=0; adb shell settings put global always_finish_activities $k; adb shell input keyevent KEYCODE_HOME; sleep 4
          adb shell am send-trim-memory $PKG COMPLETE > /dev/null 2>&1; adb shell am start $GO > /dev/null; echo "[$now s] ${l##*): }";;
        *VeniceTest*"RESULT "*) result="${l##*RESULT }";;
        *VeniceTest*PROBLEM*) echo "[$now s] ${l#*): }";;
      esac
    done < <(sed -n "$((seen + 1)),${total}p" "$LOG")
    seen=$total
  fi
  if [ -z "$(adb shell pidof $PKG | tr -d '\r')" ]; then gone=$((gone + 1)); else gone=0; fi
  [ $gone -ge 6 ] && { echo "the game died after $now s"; tail -60 "$LOG"; break; }
  [ $now -gt $LIMIT ] && { echo "not finished after $((LIMIT / 60)) minutes"; adb exec-out screencap -p > "$OUT/stuck.png"; break; }
done
grep -E "FATAL EXCEPTION|E/Venice|Fatal signal|Killing" "$LOG" | head -30
echo "== sound"; grep -h "AUDIO sounds" "$LOG" | sed "s/.*AUDIO //" | awk 'NR%3==1' | tail -24
case "${SHOTS:-cockpit}" in water|jobs*) grep -h "VeniceTest.*TOP \|VeniceTest.*PROBLEM" "$LOG" | sed "s/.*): //"; exit 0;; esac
# ---- the HUD over an emulated punch hole, the phone turned both ways
for ov in hole tall; do
  adb shell cmd overlay enable com.android.internal.display.cutout.emulation.$ov > /dev/null 2>&1 && { echo "cutout emulation: $ov"; break; }
done
for rot in 1 3; do
  adb shell settings put system user_rotation $rot
  adb shell am start -S -n $PKG/.MainActivity --ez bench_start true --es bench_mode simple --es bench_hour 13 --es bench_shots hud > /dev/null
  sleep 45; adb exec-out screencap -p > "$OUT/hud-rot$rot.png"
  adb shell dumpsys window | grep -i -m3 "cutout" | sed "s/^/rot $rot: /"
done
# ---- what the dash costs: the helm view on the low tier ("Semplice") and the full one, the dash on and off in turn
adb shell cmd overlay disable com.android.internal.display.cutout.emulation.hole > /dev/null 2>&1
adb shell settings put system user_rotation 1
for mode in simple real; do
  adb logcat -c
  adb shell am start -S -n $PKG/.MainActivity --ez bench_perf true --ez bench_start true --es bench_shots perf --es bench_mode $mode --es bench_hour 13 --es bench_cam 2 --es bench_char rb_m01 --es bench_cycle dash --ez bench_uncap true > /dev/null
  sleep 150
  echo "== $mode"; adb logcat -d -s VenicePerf | grep CYCLE | tail -8
done
