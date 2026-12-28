PKG=com.blazebaal.venice; mkdir -p selftest; adb install -r GTACTV.apk; adb logcat -G 8M
adb shell settings put secure immersive_mode_confirmations confirmed
for c in "plain-12 false 12" "hdr-12 true 12" "hdr-18 true 18" "plain-18 false 18"; do set -- $c
  adb logcat -c
  adb shell am start -S -W -n $PKG/.MainActivity --ez bench_start true --ez bench_drive true --es bench_mode realistic --es bench_hour $3 --ez hdr_force $2 > /dev/null
  for i in 1 2 3; do sleep 45; adb exec-out screencap -p > selftest/hdr-$1-$i.png; done
  echo "== $1 pid $(adb shell pidof $PKG)"; adb logcat -d -v brief Venice:V VeniceTest:V AndroidRuntime:E libEGL:W GLSurfaceView:V DEBUG:F '*:S' | cut -c1-240 | sort | uniq -c | sort -rn | head -25
  adb shell dumpsys SurfaceFlinger | grep -iE "dataspace|hdr" | grep -iE "scrgb|extended|ratio|F16|1010" | cut -c1-200 | sort -u | head -8
  adb shell input keyevent KEYCODE_HOME; sleep 4; adb shell am start -n $PKG/.MainActivity > /dev/null; sleep 10; echo "after the background: pid $(adb shell pidof $PKG)"; adb exec-out screencap -p > selftest/hdr-$1-back.png
done
adb shell am force-stop $PKG
