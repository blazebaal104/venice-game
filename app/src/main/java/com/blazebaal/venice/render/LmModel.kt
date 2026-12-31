package com.blazebaal.venice.render

import com.blazebaal.venice.core.*

/** One landmark model streamed by distance: decoded on a background thread, uploaded on the GL thread (one a frame),
 *  released when the camera is far. All of them resident cost ~200 MB of GPU memory (the full Piazza, Ducale,
 *  Rialto, Tronchetto... and their far versions) - what got the 4 GB phones killed for memory. */
class LmModel(val asset: String) {
    var mesh: Mesh? = null
    /** 0 not loaded, 1 being decoded, 2 decoded (data waiting for the upload) */
    @Volatile var state = 0
    @Volatile var data: Welded? = null
    var partial: Mesh? = null
    /** a decoded model ready for the GPU: equal vertices merged and the normals packed, in place (no second 25 MB array) */
    class Welded(raw: FloatArray, /** look for equal corners in the whole of it, not only near by (a boat's lie far apart) */ whole: Boolean = false) {
        /** (first: the welding below moves the corners about) */ val runs = com.blazebaal.venice.core.MeshRuns.of(raw)
        private val w = if (whole) MeshIndex.weld(raw, raw.size / 12, 12)?.also { q -> val s = q.src!!; for (i in 0 until q.verts) if (s[i] != i) System.arraycopy(raw, s[i] * 12, raw, i * 12, 12) } else MeshIndex.weldNear(java.nio.FloatBuffer.wrap(raw), 12)
        val verts = w?.verts ?: (raw.size / 12); val index = w?.index
        private val plain = java.nio.FloatBuffer.wrap(raw, 0, verts * 12).slice()
        val buf = CityNormals.compact(plain, 12, ten = true)!!
        val packed = buf !== plain
        val stride = if (packed) 10 else 12
        val floats = verts * stride; val count = index?.size ?: verts
    }
    var uploadedFloats = 0
    /** bumped when released while decoding: that decode is thrown away */
    @Volatile var gen = 0
    @Volatile var retryAtNs=0L
}
