// The noise the full shaders used to compute per pixel, baked once into a texture. fbm() was 4 octaves of hashed value
// noise (~150-200 instructions); a wall pixel called it 3-4 times, a ground pixel up to 15 (static), a cloudy sky
// pixel ~27 noise evaluations. One texture read now does each.
//   r: fbm, 4 octaves (Shaders COMMON fbm)     g: value noise, 1 octave (COMMON noise)
//   b: fbm, 5 octaves (the sky's fbm5)         a: fbm, 3 octaves (the sky's fbm3)
// 1024 x 1024, repeating every 64 noise units (16 texels per unit: the 4th octave still has 2 texels a cycle; the 5th,
// weight 1/32, fades into the mip chain). Each octave is periodic (lattice wrapped at 64 * 2^k) so the edges join.
// Built on two background threads at boot (~1 s on a phone), uploaded with mipmaps; mipmapping also takes away the
// shimmer the per-pixel noise had in the distance.
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

object NoiseTex {
    const val SIZE = 1024
    const val PERIOD = 64          // noise units per repeat (the shaders divide by this)
    const val UNIT = 13            // texture unit it lives on (0-12 are taken)
    var tex = 0; private set
    @Volatile private var pixels: ByteArray? = null
    private var thread: Thread? = null
    /** the clouds' pattern for their shade on the ground (core/CloudShade), kept small when the bytes go */
    @Volatile var clouds: com.blazebaal.venice.core.CloudShade? = null; private set

    /** start baking (any thread, once) */
    fun start() {
        if (thread != null || pixels != null) return
        thread = Thread({ pixels = bake(SIZE, PERIOD).also { if (clouds == null) clouds = com.blazebaal.venice.core.CloudShade(it, SIZE) } }, "noise-bake").apply { priority = Thread.MIN_PRIORITY + 1; isDaemon = true; start() }
    }

    /** on the GL thread: wait for the bake if needed, upload, bind on UNIT. 0 if it failed */
    fun upload(): Int {
        if (tex != 0) return tex
        start(); thread?.join()
        val px = pixels ?: return 0
        val t = IntArray(1); glGenTextures(1, t, 0); tex = t[0]
        glActiveTexture(GL_TEXTURE0 + UNIT); glBindTexture(GL_TEXTURE_2D, tex)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, SIZE, SIZE, 0, GL_RGBA, GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(px.size).order(ByteOrder.nativeOrder()).put(px).also { it.position(0) })
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        glActiveTexture(GL_TEXTURE0)
        pixels = null
        return tex
    }
    /** bind it again on its unit (after a context loss nothing is left: callers check tex) */
    fun bind() { if (tex != 0) { glActiveTexture(GL_TEXTURE0 + UNIT); glBindTexture(GL_TEXTURE_2D, tex) } }

    /** the RGBA bytes (see core/NoiseBake) */
    fun bake(size: Int, period: Int): ByteArray = com.blazebaal.venice.core.NoiseBake.bake(size, period)
}
