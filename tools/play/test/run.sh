#!/bin/sh
# Runs the multiplayer client against the room rules in a local Node server (no Cloudflare needed).
set -e
cd "$(dirname "$0")/../../.."
L=$(dirname "$(ls /opt/gradle-*/lib/kotlin-compiler-embeddable-*.jar | head -1)")
J() { ls $L/$1-*.jar | head -1; }
CP=$(J kotlin-compiler-embeddable):$(J kotlin-stdlib):$(J kotlin-script-runtime):$(J kotlin-reflect):$(J kotlin-daemon-embeddable):$(J trove4j):$(J annotations):$(J kotlinx-coroutines-core-jvm)
OUT=/tmp/play_test; rm -rf $OUT; mkdir -p $OUT
java -cp $CP org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp $(J kotlin-stdlib) -d $OUT -nowarn \
  $(ls app/src/main/java/com/blazebaal/venice/core/net/*.kt | grep -v Raids.kt) app/src/main/java/com/blazebaal/venice/core/TrafficNote.kt tools/play/test/*.kt
node tools/play/test/server.mjs 8787 & SRV=$!
sleep 1
java -cp $OUT:$(J kotlin-stdlib) ClientTestKt 8787; R=$?
kill $SRV
exit $R
