#!/bin/bash
# count.sh bifrost_compiler shader-dir: one line a shader
T=$1; D=$2
for v in $D/*.vert; do n=$(basename $v .vert)
  o=$(BIFROST_MESA_DEBUG=shaderdb,internal $T --id=37011 compile $D/$n.vert $D/$n.frag 2>&1); r=$?
  echo "$o" | grep -aiE "inst|cycles|quadword|error" | sed "s/^/MALI $n | /" | cut -c1-300 | head -6
  [ $r -ne 0 ] && echo "MALI $n | exit $r: $(echo "$o" | tail -2 | tr '\n' ' ' | cut -c1-200)"
done
