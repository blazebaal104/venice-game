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
  [ $gone -ge 6 ] && { if adb get-state > /dev/null 2>&1; then bad "the game died after $now s"; else bad "the emulator itself went away after $now s (not the game)"; fi; break; }
  [ $bootshot = 0 ] && [ $now -gt 30 ] && { bootshot=1; adb exec-out screencap -p > "$OUT/start.png"; }
  [ $now -gt $LIMIT ] && { bad "not finished after $((LIMIT / 60)) minutes"; adb exec-out screencap -p > "$OUT/stuck.png"; adb shell dumpsys activity top > "$OUT/stuck.txt"; break; }
done

# ---- the dialogs: a crash on purpose, then a normal start that must offer to report it, then the performance test
screen() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml 2>/dev/null; }
# tap <text>: the button with that text (case ignored), false if it isn't there
tap() { local b; b=$(screen | tr '>' '\n' | grep -i "text=\"$1\"" | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' '); [ -n "$b" ] || return 1; set -- $b; adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); }
waitfor() { local t; for t in $(seq 1 "$2"); do screen | grep -qi "$1" && return 0; sleep 2; done; return 1; }
if [ -n "$result" ]; then
  kill $LP
  adb shell am start -S -n $PKG/.MainActivity --ez bench_crash true > /dev/null; sleep 6
  files() { adb shell run-as $PKG ls files/reports 2>/dev/null | grep -c json; }
  [ "$(files)" -ge 1 ] || bad "a crash left no report behind"
  adb logcat -c; adb logcat -v time Venice:W VenicePerf:I AndroidRuntime:E '*:S' > "$OUT/log2.txt" & LP=$!
  adb shell am start -S -n $PKG/.MainActivity > /dev/null
  if waitfor "si è chiuso male" 15; then
    adb exec-out screencap -p > "$OUT/crash-dialog.png"
    tap "Solo stavolta" || bad "the crash dialog has no 'Solo stavolta' button"
    sleep 12; if [ "$(files)" = 0 ]; then echo "crash report: delivered"; else echo "::warning::the crash report wasn't delivered (server or network)"; fi
  else bad "no crash dialog after a crash"; adb exec-out screencap -p > "$OUT/crash-dialog.png"; fi
  # the one-time question: yes, the run, the result sent
  if waitfor "Invio dati facoltativo" 60; then
    adb exec-out screencap -p > "$OUT/invite.png"
    tap "Sì, fai la prova" || bad "the question has no 'Sì' button"
    if waitfor "FPS di media" 90; then
      adb exec-out screencap -p > "$OUT/performance.png"; echo "performance test: finished"
      if screen | grep -qi "Risultato inviato"; then echo "performance result: delivered"; else echo "::warning::the performance result wasn't delivered (server or network)"; fi
      tap "Chiudi" || bad "the result has no 'Chiudi' button"
    else bad "the performance test never showed its result"; adb exec-out screencap -p > "$OUT/performance.png"; fi
  else bad "the question about the performance test never came"; adb exec-out screencap -p > "$OUT/invite.png"; fi
  # asked afresh: no, and where to find it later; then never asked again
  adb shell am force-stop $PKG; adb shell run-as $PKG rm shared_prefs/reports.xml
  adb shell am start -n $PKG/.MainActivity > /dev/null
  if waitfor "Invio dati facoltativo" 60 && tap "No, grazie"; then
    if waitfor "Se cambi idea" 10; then adb exec-out screencap -p > "$OUT/invite-no.png"; tap "OK"; echo "question: no works"; else bad "no notice after 'No, grazie'"; fi
    sleep 3; adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity > /dev/null
    if waitfor "Invio dati facoltativo" 35; then bad "asked again after the answer was no"; else echo "question: not asked twice"; fi
  else bad "the question didn't come back on a fresh start, or has no 'No, grazie' button"; fi
  grep -h "FATAL EXCEPTION" "$OUT/log2.txt" | while read -r l; do bad "second start: $l"; done
fi
sleep 2
adb shell dumpsys meminfo $PKG > "$OUT/meminfo.txt"
grep -h "PROBLEM" "$LOG" | sed 's/.*PROBLEM //' | while read -r l; do bad "$l"; done
grep -hE "^[^ ]+ [^ ]+ E/Venice *\(" "$LOG" | sed 's/.*): //' | grep -vE '^\s+at ' | sort | uniq -c | head -20 | while read -r l; do bad "error in the game's log: $l"; done
grep -hE "FATAL EXCEPTION|ANR in $PKG|Fatal signal" "$LOG" | head -5 | while read -r l; do bad "$l"; done
python3 "$(dirname "$0")/pictures.py" "$OUT" | while read -r l; do bad "$l"; done
python3 "$(dirname "$0")/dump_shots.py" "$OUT" > "$OUT/shots.b64"; cat "$OUT/shots.b64"
{
  if [ -s "$BAD" ]; then echo "### Self-test: FAILED"; sed 's/^/- /' "$BAD"; else echo "### Self-test: passed ($result)"; fi
  echo; grep -hE "^[^ ]+ [^ ]+ W/Venice *\(" "$LOG" | sed 's/.*): /- note: /' | sort -u | head -10
  grep -h "VeniceTest.*done " "$LOG" | sed 's/.*done /- /'
} | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
[ -n "$result" ] && [ ! -s "$BAD" ]
