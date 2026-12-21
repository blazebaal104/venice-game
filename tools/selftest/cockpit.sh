#!/bin/bash
# Photographs every boat's dashboard from the helm (app SelfTest.cockpit, S26 landscape 2340 x 1080), then the HUD with an
# emulated camera hole in both landscape rotations. usage: tools/selftest/cockpit.sh GTACTV.apk out-dir [minutes]
set -u
APK=$1; OUT=$2; LIMIT=$(( ${3:-60} * 60 )); PKG=com.blazebaal.venice
mkdir -p "$OUT"; LOG=$OUT/log.txt
adb install -r "$APK" || exit 1
adb shell wm size 2340x1080; adb shell wm density 420
adb shell settings put global window_animation_scale 0; adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb logcat -G 8M; adb logcat -c
adb logcat -v time VeniceTest:V Venice:E VenicePerf:W AndroidRuntime:E '*:S' > "$LOG" & LP=$!
trap 'kill $LP 2>/dev/null' EXIT
adb shell am start -S -W -n $PKG/.MainActivity --ez bench_selftest true --es bench_shots cockpit --ez bench_start true --ez bench_drive true --es bench_mode ${MODE:-real}
START=$(date +%s); seen=0; result=""
while [ -z "$result" ]; do
  sleep 0.5; now=$(( $(date +%s) - START ))
  total=$(wc -l < "$LOG")
  if [ "$total" -gt "$seen" ]; then
    while IFS= read -r l; do
      case "$l" in
        *VeniceTest*"SHOT "*) n=$(echo "${l##*SHOT }" | tr -dc 'a-z0-9-'); adb exec-out screencap -p > "$OUT/$n.png"; echo "[$now s] picture: $n";;
        *VeniceTest*"RESULT "*) result="${l##*RESULT }";;
        *VeniceTest*PROBLEM*) echo "[$now s] ${l#*): }";;
      esac
    done < <(sed -n "$((seen + 1)),${total}p" "$LOG")
    seen=$total
  fi
  [ -z "$(adb shell pidof $PKG | tr -d '\r')" ] && { echo "the game died after $now s"; break; }
  [ $now -gt $LIMIT ] && { echo "not finished after $((LIMIT / 60)) minutes"; adb exec-out screencap -p > "$OUT/stuck.png"; break; }
done
grep -E "FATAL EXCEPTION|E/Venice" "$LOG" | head -20
# ---- the HUD over an emulated punch hole, the phone turned both ways
for ov in hole tall; do
  adb shell cmd overlay enable com.android.internal.display.cutout.emulation.$ov > /dev/null 2>&1 && { echo "cutout emulation: $ov"; break; }
done
for rot in 1 3; do
  adb shell settings put system user_rotation $rot
  adb shell am start -S -n $PKG/.MainActivity --ez bench_start true --es bench_mode simple --es bench_hour 13 > /dev/null
  sleep 45; adb exec-out screencap -p > "$OUT/hud-rot$rot.png"
  adb shell dumpsys window | grep -i -m3 "cutout" | sed "s/^/rot $rot: /"
done
