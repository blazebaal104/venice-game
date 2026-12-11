#!/bin/sh
# Compiles the game's pure-Kotlin core with the Kotlin compiler that ships inside Gradle and runs the NPC simulation
# on the real map: 240 s of NPC boats around the player (mode 0 = the player rams them, 1 = drives a route, 2 = parked),
# then 30 minutes of taxi rides. Usage: tools/npc_check/run.sh [seconds] [mode]
set -e
cd "$(dirname "$0")/../.."
L=$(dirname "$(ls /opt/gradle-*/lib/kotlin-compiler-embeddable-*.jar | head -1)")
J() { ls $L/$1-*.jar | head -1; }
CP=$(J kotlin-compiler-embeddable):$(J kotlin-stdlib):$(J kotlin-script-runtime):$(J kotlin-reflect):$(J kotlin-daemon-embeddable):$(J trove4j):$(J annotations):$(J kotlinx-coroutines-core-jvm)
OUT=/tmp/npc_check; rm -rf $OUT; mkdir -p $OUT
java -cp $CP org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp $(J kotlin-stdlib) -d $OUT -nowarn \
  app/src/main/java/com/blazebaal/venice/core/*.kt tools/npc_check/LogStub.kt tools/npc_check/NpcSim.kt
java -cp $OUT:$(J kotlin-stdlib) NpcSimKt "${1:-240}" "${2:-1}" $3 $4
