#!/bin/sh
# Two officers in one launch over a real room. KC: a Kotlin compiler taking OUT SRC..., KS: kotlin-stdlib.jar
set -e
cd "$(dirname "$0")/../../.."; OUT=/tmp/crew_live; unset _JAVA_OPTIONS JAVA_TOOL_OPTIONS; J=app/src/main/java/com/blazebaal/venice
rm -rf $OUT; $KC $OUT $J/core $J/render/WakeDecals.kt baker/src/main/kotlin tools/play/crew/CrewLive.kt
node tools/play/test/server.mjs 8789 > /dev/null 2>&1 & SRV=$!; trap "kill $SRV" EXIT; sleep 1; java -Xmx2000m -cp $OUT:$KS CrewLive 8789
