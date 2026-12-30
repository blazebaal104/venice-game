#!/bin/sh
# Two phones (two processes) with the game's real fleet in a real room: first each with his own vaporetti, as it was, then with the room's one fleet. By day (the timetable
# without a connection runs from 6 to 24). KC: a Kotlin compiler taking OUT SRC..., ANDROID: android.jar, KS: kotlin-stdlib.jar
set -e
cd "$(dirname "$0")/../../.."; OUT=/tmp/same_live; J=app/src/main/java/com/blazebaal/venice; unset _JAVA_OPTIONS JAVA_TOOL_OPTIONS
rm -rf $OUT; KCP=$ANDROID $KC $OUT $J/core $J/render/WakeDecals.kt $J/render/LiveBoats.kt $J/render/Gl.kt $J/live baker/src/main/kotlin editor/src/main/kotlin/com tools/play/same/SameLive.kt
node tools/play/test/server.mjs 8788 > /dev/null 2>&1 & SRV=$!; trap "kill $SRV" EXIT; sleep 1; S=${1:-50}; R=0
for M in own shared; do
  java -Xmx1400m -cp $OUT:$KS:$ANDROID SameLive 8788 uno $S /tmp/same_uno.txt $M & A=$!
  java -Xmx1400m -cp $OUT:$KS:$ANDROID SameLive 8788 due $S /tmp/same_due.txt $M & B=$!
  wait $A $B; java -cp $OUT:$KS SameLive compare /tmp/same_uno.txt /tmp/same_due.txt $M || R=1
done
exit $R
