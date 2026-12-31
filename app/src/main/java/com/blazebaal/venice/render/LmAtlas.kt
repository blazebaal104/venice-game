// A monument's picture sheet: a small copy (512 pixels) always on the GPU, the whole one only while the monument is near enough
// for the difference to be a pixel. All of them whole were some fifty megabytes, the Rialto's alone eleven, wherever one was.
package com.blazebaal.venice.render

import android.opengl.GLES30.*

class LmAtlas(private val ctx: android.content.Context, val asset: String) {
    private var small = 0; private var full = 0; private var half = 0
    /** what to bind now */
    val id: Int get() = if (full != 0) full else small
    @Volatile private var data: Etc.Data? = null; @Volatile private var asked = false; @Volatile private var wanted = false
    private var next = -1; private var drop = 0

    /** the small copy (GL thread, while loading); false: no such file */
    fun init(): Boolean { val e = Etc.read(ctx, asset) ?: return false; var k = 0; while (k < e.levels.size - 1 && maxOf(e.w, e.h) shr k > SMALL) k++
        small = make(); for (i in k until e.levels.size) level(e, i, i - k); done(e.levels.size - k); if (k == 0) full = small; return true }
    private fun make(): Int { val t = IntArray(1); glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0]); return t[0] }
    private fun level(e: Etc.Data, i: Int, at: Int) { val b = e.levels[i]; b.position(0); glCompressedTexImage2D(GL_TEXTURE_2D, at, e.format, maxOf(1, e.w shr i), maxOf(1, e.h shr i), 0, b.capacity(), b) }
    private fun done(levels: Int) {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, levels - 1)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE); Aniso.apply(GL_TEXTURE_2D, 4f)
    }
    /** once a frame (GL thread): the whole sheet read on [pool] and sent a level a frame when [near], let go when not [keep]. True: something was sent */
    fun stream(near: Boolean, keep: Boolean, may: Boolean, pool: java.util.concurrent.ExecutorService): Boolean {
        if (full == small) return false
        wanted = keep
        if (!keep) { if (full != 0) { glDeleteTextures(1, intArrayOf(full), 0); full = 0 }; if (half != 0) { glDeleteTextures(1, intArrayOf(half), 0); half = 0 }; if (!asked) data = null; next = -1; return false }
        if (full != 0) return false
        val e = data
        if (e == null) { if (near && !asked) { asked = true; try { pool.execute { try { if (wanted) data = Etc.read(ctx, asset) } catch (_: OutOfMemoryError) { } finally { asked = false } } } catch (_: java.util.concurrent.RejectedExecutionException) { asked = false } }; return false }
        if (!may) return false
        glActiveTexture(GL_TEXTURE0)
        // ("Qualità delle texture: Bassa": from its second level, as the other sheets: Etc.upload)
        if (half == 0) { half = make(); drop = if (Etc.halveBig && e.w >= 2048 && e.levels.size > 2) 1 else 0; next = e.levels.size - 1 } else glBindTexture(GL_TEXTURE_2D, half)
        // the small ones together, then one a frame
        do { level(e, next, next - drop); next-- } while (next >= drop && e.levels[next].capacity() < 100_000)
        if (next < drop) { done(e.levels.size - drop); full = half; half = 0; data = null }
        return true
    }
    companion object { const val SMALL = 512
        /** metres from the monument's edge: within these the whole sheet, past [FAR] the small one (a wall of 48 m is 80 pixels there) */ const val NEAR = 480f; const val FAR = 620f }
}
