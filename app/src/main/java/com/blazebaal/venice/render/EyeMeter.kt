// How bright the picture is, for core/EyeAdapt: the scene shrunk to 16 x 9 points about twelve times a second and read
// back without ever waiting for the GPU (a pixel buffer and a fence: the answer is taken when it is there).
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import com.blazebaal.venice.core.EyeAdapt

class EyeMeter {
    val eye = EyeAdapt()
    private val prog = Program(Shaders.POST_VS, METER_FS, "eye")
    private val small = Target(W, H, false, false)
    private val pbo = IntArray(1).also { glGenBuffers(1, it, 0); glBindBuffer(GL_PIXEL_PACK_BUFFER, it[0]); glBufferData(GL_PIXEL_PACK_BUFFER, W * H * 4, null, GL_STREAM_READ); glBindBuffer(GL_PIXEL_PACK_BUFFER, 0) }[0]
    private var fence = 0L; private var since = 1f; private val stops = FloatArray(W * H)

    /** once a frame, with the scene finished; leaves its own framebuffer bound */
    fun step(sceneTex: Int, tri: Mesh?, dt: Float): Float {
        since += dt
        if (fence != 0L) {
            val r = glClientWaitSync(fence, 0, 0L)
            if (r == GL_ALREADY_SIGNALED || r == GL_CONDITION_SATISFIED) { glDeleteSync(fence); fence = 0L; read() }
            else if (r == GL_WAIT_FAILED) { glDeleteSync(fence); fence = 0L }
        } else if (since >= EVERY_S && tri != null) {
            since = 0f
            small.bind(); prog.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sceneTex); prog.i("uTex", 0); tri.draw()
            glBindBuffer(GL_PIXEL_PACK_BUFFER, pbo); glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, 0); glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
            fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        }
        return eye.step(dt)
    }
    private fun read() {
        glBindBuffer(GL_PIXEL_PACK_BUFFER, pbo)
        val b = glMapBufferRange(GL_PIXEL_PACK_BUFFER, 0, W * H * 4, GL_MAP_READ_BIT) as? java.nio.ByteBuffer
        if (b != null) { for (i in 0 until W * H) stops[i] = (b.get(i * 4).toInt() and 255) / 255f * SPAN + LOW; glUnmapBuffer(GL_PIXEL_PACK_BUFFER); eye.see(stops) }
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
    }
    companion object {
        const val W = 16; const val H = 9; private const val EVERY_S = 0.08f
        /** what 0..255 stands for, in stops */ private const val LOW = -12f; private const val SPAN = 18f
        internal const val METER_FS = """#version 300 es
precision highp float;
in vec2 vUv; uniform sampler2D uTex; out vec4 o;
void main() {
    // sixteen looks in each of the 16 x 9 cells; a broken sample (NaN, inf) is passed over by comparison
    float s = 0.0, n = 0.0;
    for (int i = 0; i < 16; i++) {
        vec2 q = (vec2(float(i & 3), float(i >> 2)) - 1.5) * 0.25 / vec2(16.0, 9.0);
        vec3 c = texture(uTex, vUv + q).rgb; float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
        if (l >= 0.0 && l <= 60000.0) { s += log2(clamp(l, 0.000244140625, 64.0)); n += 1.0; }
    }
    float v = n > 0.0 ? s / n : 0.0;
    o = vec4(vec3((v + 12.0) / 18.0), 1.0);
}
"""
    }
}
