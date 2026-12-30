#!/bin/bash
# The player's own "Prova prestazioni" run in the emulator from start to report, with a picture every 15 s: does it go
# through every scene, does it finish, is the report whole. The fps are a software renderer's: they say nothing of phones.
# usage: [BRIEF=false] tools/bench/phone.sh game.apk out-dir      (the two-minute test; BRIEF=false the whole one)
set -u
APK=$1; OUT=$2; PKG=com.blazebaal.venice; mkdir -p "$OUT"
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb logcat -G 16M; adb install -r "$APK" > /dev/null || exit 1
adb logcat -c; adb logcat -v time > "$OUT/log.txt" & LP=$!
adb shell am start -W -n $PKG/.MainActivity --ez bench_phone true --ez bench_brief ${BRIEF:-true} > /dev/null
for i in $(seq 1 100); do
  sleep 15; grep -q "PHONEREPORT" "$OUT/log.txt" && break
  grep -q "VenicePerf.*scene" "$OUT/log.txt" && adb exec-out screencap -p > "$OUT/prova-$(printf %03d $i).png"
  grep -q "FATAL EXCEPTION" "$OUT/log.txt" && break; adb get-state > /dev/null 2>&1 || { echo "the emulator is gone"; break; }
done
sleep 2; adb exec-out screencap -p > "$OUT/prova-fine.png"; kill $LP
grep -aE "PHONEREPORT|FATAL|AndroidRuntime|E/Venice|SUMMARY|ablation|VenicePerf.*scene " "$OUT/log.txt" | cut -c1-3300
