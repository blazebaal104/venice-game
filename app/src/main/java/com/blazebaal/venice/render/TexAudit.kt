// The textures' own book-keeping: what they take on the GPU, and how a model's sheet gets there.
package com.blazebaal.venice.render

import android.opengl.GLES30.*

/** What the textures of this GL context take, asked of the driver itself (the performance test and the self-test; it walks
 *  every name, so never while playing). MB by format and the biggest ones. */
object TexAudit {
    private fun bits(f: Int) = when (f) {
        0x9274, 0x9276, 0x8D64 -> 4; 0x9278 -> 8                                  // ETC2 RGB, RGB+A1, ETC1, RGBA
        GL_R8, GL_LUMINANCE -> 8; GL_RG8, GL_RGB565, GL_R16F, GL_RGBA4, GL_LUMINANCE_ALPHA, GL_DEPTH_COMPONENT16 -> 16; GL_RGBA16F -> 64; GL_RGBA32F -> 128
        in 0x93B0..0x93DD -> 4; else -> 32 }
    fun json(): org.json.JSONObject {
        val j = org.json.JSONObject(); val was = IntArray(2); glGetIntegerv(GL_TEXTURE_BINDING_2D, was, 0); glGetIntegerv(GL_TEXTURE_BINDING_2D_ARRAY, was, 1)
        val by = HashMap<String, Double>(); val all = ArrayList<Pair<Double, String>>(); var sum = 0.0; val v = IntArray(4); while (glGetError() != GL_NO_ERROR) { }
        for (id in 1..6000) {
            if (!glIsTexture(id)) continue
            var tg = GL_TEXTURE_2D; glBindTexture(tg, id); if (glGetError() != GL_NO_ERROR) { tg = GL_TEXTURE_2D_ARRAY; glBindTexture(tg, id); if (glGetError() != GL_NO_ERROR) continue }
            var px = 0.0; var lv = 0; var w0 = 0; var h0 = 0; var f = 0; var d = 1
            while (lv < 14) { android.opengl.GLES31.glGetTexLevelParameteriv(tg, lv, android.opengl.GLES31.GL_TEXTURE_WIDTH, v, 0); android.opengl.GLES31.glGetTexLevelParameteriv(tg, lv, android.opengl.GLES31.GL_TEXTURE_HEIGHT, v, 1)
                if (glGetError() != GL_NO_ERROR || v[0] <= 0 || v[1] <= 0) break
                if (lv == 0) { w0 = v[0]; h0 = v[1]; android.opengl.GLES31.glGetTexLevelParameteriv(tg, 0, android.opengl.GLES31.GL_TEXTURE_INTERNAL_FORMAT, v, 2); f = v[2]; android.opengl.GLES31.glGetTexLevelParameteriv(tg, 0, android.opengl.GLES31.GL_TEXTURE_DEPTH, v, 3); d = maxOf(1, v[3]) }
                px += v[0].toDouble() * v[1] * d; lv++ }
            if (px <= 0) continue
            val mb = px * bits(f) / 8e6; val fn = Integer.toHexString(f); sum += mb; by[fn] = (by[fn] ?: 0.0) + mb; all.add(mb to "%dx%d%s %s %.1f".format(java.util.Locale.US, w0, h0, if (d > 1) "x$d" else "", fn, mb))
        }
        glBindTexture(GL_TEXTURE_2D, was[0]); glBindTexture(GL_TEXTURE_2D_ARRAY, was[1]); while (glGetError() != GL_NO_ERROR) { }
        j.put("mb", Math.round(sum)).put("count", all.size).put("byFormat", org.json.JSONObject(by.mapValues { Math.round(it.value) } as Map<*, *>)).put("top", org.json.JSONArray(all.sortedByDescending { it.first }.take(40).map { it.second }))
        return j
    }
}

/** A model's sheet, read on a worker and put on the GPU in one call: the ETC2 copy next to it when there is one (an eighth
 *  of the memory, nothing to decode), else the picture itself. */
class Sheet private constructor(private val etc: Etc.Data?, private val bmp: android.graphics.Bitmap?) {
    /** on the GL thread, once; bound to the active unit */
    fun upload(): Int = if (etc != null) Etc.upload(etc) else PropSet.texture(bmp!!).also { bmp.recycle() }
    companion object { fun read(ctx: android.content.Context, asset: String): Sheet? {
        Etc.read(ctx, asset.substringBeforeLast('.') + ".etc")?.let { return Sheet(it, null) }
        return ctx.assets.open(asset).use { android.graphics.BitmapFactory.decodeStream(it) }?.let { Sheet(null, it) } } }
}
