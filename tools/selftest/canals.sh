#!/bin/bash
# The canals photographed (app SelfTest.canals): lot after lot, the game started again for each, because the emulator's own
# graphics memory grows with every place and it ends after thirty or so. usage: tools/selftest/canals.sh GTACTV.apk out-dir part
for k in $(seq 0 ${LOTS:-11}); do
  [ $SECONDS -gt 2900 ] && { echo "time is up at lot $k"; break; }
  DENSITY=240 SHOTS=jobs-$3-$k bash tools/selftest/cockpit.sh "$1" "$2" 9 > lot.txt 2>&1; cat lot.txt
  adb shell am force-stop com.blazebaal.venice
  grep -q 'picture:' lot.txt || break
done
exit 0
