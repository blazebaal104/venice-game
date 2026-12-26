#!/bin/sh
# Whole races with real clients on bad lines, against the rooms' own code. CLASSES: a folder with the game's core compiled (else it is compiled here)
set -e
cd "$(dirname "$0")/../../.."
L=$(dirname "$(ls /opt/gradle-*/lib/kotlin-compiler-embeddable-*.jar ~/.gradle/wrapper/dists/gradle-*/*/gradle-*/lib/kotlin-compiler-embeddable-*.jar 2>/dev/null | head -1)")
J() { ls $L/$1-*.jar | head -1; }
CP=$(J kotlin-compiler-embeddable):$(J kotlin-stdlib):$(J kotlin-script-runtime):$(J kotlin-reflect):$(J kotlin-daemon-embeddable):$(J trove4j):$(J annotations):$(J kotlinx-coroutines-core-jvm)
OUT=/tmp/race_live; rm -rf $OUT; mkdir -p $OUT; C=app/src/main/java/com/blazebaal/venice/core
java -Xmx3g -Xss64m -cp $CP org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp $(J kotlin-stdlib) -d $OUT -nowarn $C/*.kt $C/net/*.kt baker/src/main/kotlin/android/util/Log.kt tools/play/race/RaceLive.kt
node tools/play/test/server.mjs 8787 & A=$!
node tools/play/race/lag.mjs 8788 8787 60 40 & B=$!
node tools/play/race/lag.mjs 8789 8787 150 90 & D=$!
sleep 1
R=0; java -cp $OUT:$(J kotlin-stdlib) RaceLiveKt app/src/main/assets || R=$?
kill $A $B $D
exit $R
