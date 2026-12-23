#!/bin/bash
# count.sh mali-gl-dir shader-dir: two lines a program (vertex, fragment)
M=$1; D=$2; mkdir -p /tmp/t
for v in $D/*.vert; do n=$(basename $v .vert); { echo "[require]"; echo "GLSL ES >= 3.00"; echo; echo "[vertex shader]"; cat $D/$n.vert; echo; echo "[fragment shader]"; cat $D/$n.frag; } > /tmp/t/$n.shader_test; done
S=$(find $M -name "libpanfrost_noop_drm_shim.so"); LIB=$M/lib; ls $LIB $LIB/gbm $LIB/dri 2>/dev/null | tr '\n' ' '; echo; J=$(find $M -name "*mesa*.json" | head -1)
export PAN_GPU_ID=${GPU:-9093} LD_LIBRARY_PATH=$LIB MESA_SHADER_CACHE_DISABLE=true GBM_BACKENDS_PATH=$LIB/gbm LIBGL_DRIVERS_PATH=$LIB/dri; [ -n "$J" ] && export __EGL_VENDOR_LIBRARY_FILENAMES=$J
LD_PRELOAD=$S $M/run -j 1 -v /tmp/t/copy.shader_test 2>&1 | head -12 | cut -c1-250; echo "first try: exit ${PIPESTATUS[0]}"
LD_PRELOAD=$S EGL_LOG_LEVEL=debug $M/run -j 1 /tmp/t/copy.shader_test 2>&1 | head -30 | cut -c1-200
LD_PRELOAD=$S $M/run -j 1 /tmp/t > /tmp/o 2>/tmp/e; grep -aE "inst|cycles" /tmp/o | sed 's#^.*/tmp/t/##; s#\.shader_test##; s/^/MALI /' | cut -c1-320 | sort; grep -aiE "fail|error" /tmp/e | sort | uniq -c | head; exit 0
