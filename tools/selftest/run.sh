#!/bin/bash
# Installs the game on the connected emulator (or phone) and lets it test itself (app SelfTest.kt): photographs it when
# it says so, sends it to the background and back, and fails on a crash, a freeze, any problem it found, any error in
# the game's own log, or a blank picture.   usage: tools/selftest/run.sh GTACTV.apk out-dir [minutes]
set -u
APK=$1; OUT=$2; LIMIT=$(( ${3:-25} * 60 )); PKG=com.blazebaal.venice
mkdir -p "$OUT"; LOG=$OUT/log.txt; BAD=$OUT/problems.txt; : > "$BAD"
bad() { echo "$*" | tee -a "$BAD"; }
adb install -r "$APK" || { bad "the APK doesn't install"; exit 1; }
adb shell settings put global window_animation_scale 0; adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -G 8M; adb logcat -c
adb logcat -v time VeniceTest:V Venice:V VenicePerf:W AndroidRuntime:E ActivityManager:E DEBUG:F libc:F '*:S' > "$LOG" & LP=$!
trap 'kill $LP 2>/dev/null' EXIT
adb shell am start -S -W -n $PKG/.MainActivity --ez bench_selftest true --ez bench_background true --ez bench_start true --ez bench_drive true --es bench_mode simple
START=$(date +%s); seen=0; gone=0; result=""; bootshot=0
while [ -z "$result" ]; do
  sleep 0.5; now=$(( $(date +%s) - START ))
  total=$(wc -l < "$LOG")
  if [ "$total" -gt "$seen" ]; then
    while IFS= read -r l; do
      case "$l" in
        *VeniceTest*"SHOT "*) n=$(echo "${l##*SHOT }" | tr -dc 'a-z-'); adb exec-out screencap -p > "$OUT/$n.png"; echo "[$now s] picture: $n";;
        *VeniceTest*BACKGROUND*) echo "[$now s] to the background and back"; adb shell input keyevent KEYCODE_HOME; sleep 5; adb shell am start -n $PKG/.MainActivity > /dev/null;;
        *VeniceTest*"RESULT "*) result="${l##*RESULT }";;
        *VeniceTest*) echo "[$now s] ${l#*): }";;
      esac
    done < <(sed -n "$((seen + 1)),${total}p" "$LOG")
    seen=$total
  fi
  if [ -z "$(adb shell pidof $PKG | tr -d '\r')" ]; then gone=$((gone + 1)); else gone=0; fi
  [ $gone -ge 6 ] && { bad "the game died after $now s"; break; }
  [ $bootshot = 0 ] && [ $now -gt 30 ] && { bootshot=1; adb exec-out screencap -p > "$OUT/start.png"; }
  [ $now -gt $LIMIT ] && { bad "not finished after $((LIMIT / 60)) minutes"; adb exec-out screencap -p > "$OUT/stuck.png"; adb shell dumpsys activity top > "$OUT/stuck.txt"; break; }
done
sleep 2
adb shell dumpsys meminfo $PKG > "$OUT/meminfo.txt"
grep -h "PROBLEM" "$LOG" | sed 's/.*PROBLEM //' | while read -r l; do bad "$l"; done
grep -hE "^[^ ]+ [^ ]+ E/Venice *\(" "$LOG" | sed 's/.*): //' | grep -vE '^\s+at ' | sort | uniq -c | head -20 | while read -r l; do bad "error in the game's log: $l"; done
grep -hE "FATAL EXCEPTION|ANR in $PKG|Fatal signal" "$LOG" | head -5 | while read -r l; do bad "$l"; done
python3 "$(dirname "$0")/pictures.py" "$OUT" | while read -r l; do bad "$l"; done
{
  if [ -s "$BAD" ]; then echo "### Self-test: FAILED"; sed 's/^/- /' "$BAD"; else echo "### Self-test: passed ($result)"; fi
  echo; grep -h "VeniceTest.*done " "$LOG" | sed 's/.*done /- /'
} | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
[ -n "$result" ] && [ ! -s "$BAD" ]
