#!/bin/bash
# count.sh bifrost_compiler shader-dir: a few lines a shader
T=$1; D=$2
strings $T | grep -iE "_DEBUG$|shaderdb|SHADER-DB|cycles|arith|quadword" | head -20 | sed 's/^/STR /'
for db in shaderdb shaderdb,internal shaders; do echo "== $db"; BIFROST_MESA_DEBUG=$db $T --id=37011 compile $D/copy.vert $D/copy.frag 2>&1 | cut -c1-200 | head -40; done
for v in $D/*.vert; do n=$(basename $v .vert)
  o=$(BIFROST_MESA_DEBUG=shaderdb,internal $T --id=37011 compile $D/$n.vert $D/$n.frag 2>&1); r=$?
  echo "$o" | grep -aiE "inst|cycles|quadword|error" | sed "s/^/MALI $n | /" | cut -c1-300 | head -6
  [ $r -ne 0 ] && echo "MALI $n | exit $r"
done; exit 0
