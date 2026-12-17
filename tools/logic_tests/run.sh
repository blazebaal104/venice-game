#!/bin/sh
# The logic tests without Gradle's downloads: the Kotlin compiler that ships inside Gradle, the game's core, the real map.
set -e
cd "$(dirname "$0")/../.."
L=$(dirname "$(ls /opt/gradle-*/lib/kotlin-compiler-embeddable-*.jar | head -1)")
J() { ls $L/$1-*.jar | head -1; }
CP=$(J kotlin-compiler-embeddable):$(J kotlin-stdlib):$(J kotlin-script-runtime):$(J kotlin-reflect):$(J kotlin-daemon-embeddable):$(J trove4j):$(J annotations):$(J kotlinx-coroutines-core-jvm)
OUT=/tmp/logic_tests; rm -rf $OUT; mkdir -p $OUT
java -cp $CP org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp $(J kotlin-stdlib) -d $OUT -nowarn \
  app/src/main/java/com/blazebaal/venice/core/*.kt app/src/main/java/com/blazebaal/venice/render/WakeDecals.kt app/src/main/java/com/blazebaal/venice/core/net/*.kt baker/src/main/kotlin/android/util/Log.kt baker/src/main/kotlin/baker/LogicTests.kt
java -Xmx2g -cp $OUT:$(J kotlin-stdlib) baker.LogicTestsKt app/src/main/assets
