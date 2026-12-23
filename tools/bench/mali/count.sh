#!/bin/bash
# count.sh mali-gl-dir shader-dir: two lines a program (vertex, fragment)
M=$1; D=$2; mkdir -p /tmp/t
for v in $D/*.vert; do n=$(basename $v .vert); { echo "[require]"; echo "GLSL ES >= 3.00"; echo; echo "[vertex shader]"; cat $D/$n.vert; echo; echo "[fragment shader]"; cat $D/$n.frag; } > /tmp/t/$n.shader_test; done
L=$(find $M -name "libGL*" -o -name "libEGL.so.1" | head -1); LIB=$(dirname "$L"); S=$(find $M -name "libpanfrost_noop_drm_shim.so"); export LIBGL_DRIVERS_PATH=$(dirname $(find $M -name "*_dri.so" | head -1)) GBM_BACKENDS_PATH=$LIB/gbm
echo "lib $LIB shim $S dri $LIBGL_DRIVERS_PATH"
for n in $(ls /tmp/t | sed 's/.shader_test//'); do
  PAN_GPU_ID=${GPU:-9093} LD_LIBRARY_PATH=$LIB LD_PRELOAD=$S MESA_SHADER_CACHE_DISABLE=true $M/run -1 /tmp/t/$n.shader_test > /tmp/o 2>&1; r=$?
  grep -aiE "inst|cycles|error|fail" /tmp/o | sed "s/^/MALI $n | /" | sed 's#/tmp/t/[^ ]*##' | cut -c1-330 | head -6; [ $r -ne 0 ] && echo "MALI $n | exit $r $(tail -1 /tmp/o | cut -c1-160)"
done; exit 0
