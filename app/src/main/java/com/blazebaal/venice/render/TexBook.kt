// Every texture's size, written down as it is made: the drawing code of this package calls these by the names of OpenGL's own functions
// (a function of the same package comes before one imported with *), so nothing escapes the count and nothing else has to change.
package com.blazebaal.venice.render

import android.opengl.GLES30
import java.nio.Buffer

object TexBook {
    private class T(var bytes: Long, val what: String)
    private val all = HashMap<Int, T>()
    /** bytes of all of them now */ @Volatile var bytes = 0L; private set
    val count get() = all.size
    fun bits(f: Int) = when (f) {
        0x9274, 0x9276, 0x8D64 -> 4; 0x9278 -> 8                                  // ETC2 RGB, RGB+A1, ETC1, RGBA
        GLES30.GL_R8, GLES30.GL_LUMINANCE, GLES30.GL_ALPHA -> 8; GLES30.GL_RG8, GLES30.GL_RGB565, GLES30.GL_R16F, GLES30.GL_RGBA4, GLES30.GL_LUMINANCE_ALPHA, GLES30.GL_DEPTH_COMPONENT16 -> 16
        GLES30.GL_RGBA16F -> 64; GLES30.GL_RGBA32F -> 128; in 0x93B0..0x93DD -> 4; else -> 32 }
    private val q = IntArray(1)
    private fun bound(array: Boolean): Int { GLES30.glGetIntegerv(if (array) GLES30.GL_TEXTURE_BINDING_2D_ARRAY else GLES30.GL_TEXTURE_BINDING_2D, q, 0); return q[0] }
    /** which file asked for it (only worked out while somebody is measuring) */
    private fun who(): String { if (!com.blazebaal.venice.SelfTest.on && !com.blazebaal.venice.Bench.active) return ""; return Throwable().stackTrace.firstOrNull { it.fileName != "TexBook.kt" && it.fileName != "Gl.kt" && it.fileName != "PropSet.kt" && it.fileName != "TexAudit.kt" }?.let { "${it.className.substringAfterLast('.').substringBefore('$')}:${it.lineNumber}" } ?: "" }
    fun put(array: Boolean, level: Int, w: Int, h: Int, d: Int, bits: Int, k: Double = 1.0) { val id = bound(array); if (id == 0) return; val n = (w.toLong() * h * d * bits / 8 * k).toLong()
        if (level > 0) { all[id]?.let { it.bytes += n; bytes += n }; return }
        all.remove(id)?.let { bytes -= it.bytes }; all[id] = T(n, "${w}x$h${if (d > 1) "x$d" else ""} $bits bit ${who()}"); bytes += n }
    fun mips(array: Boolean) { val t = all[bound(array)] ?: return; if (t.what.startsWith("*")) return; bytes += t.bytes / 3; all[bound(array)] = T(t.bytes + t.bytes / 3, "*" + t.what) }
    fun drop(id: Int) { all.remove(id)?.let { bytes -= it.bytes } }
    /** the context went, and all of them with it */
    fun lost() { all.clear(); bytes = 0 }
    fun json(): org.json.JSONObject { val by = HashMap<String, Long>(); for (t in all.values) { val k = t.what.split(' ').let { "${it.getOrElse(1) { "" }} bit" }; by[k] = (by[k] ?: 0L) + t.bytes }
        return org.json.JSONObject().put("mb", bytes shr 20).put("count", all.size).put("byFormat", org.json.JSONObject(by.mapValues { it.value shr 20 } as Map<*, *>))
            .put("top", org.json.JSONArray(all.values.sortedByDescending { it.bytes }.take(40).map { "%.1f %s".format(java.util.Locale.US, it.bytes / 1048576.0, it.what) })) }
}

internal fun glTexImage2D(tg: Int, lv: Int, inner: Int, w: Int, h: Int, b: Int, f: Int, type: Int, d: Buffer?) { GLES30.glTexImage2D(tg, lv, inner, w, h, b, f, type, d); TexBook.put(false, lv, w, h, 1, TexBook.bits(inner)) }
internal fun glCompressedTexImage2D(tg: Int, lv: Int, inner: Int, w: Int, h: Int, b: Int, size: Int, d: Buffer?) { GLES30.glCompressedTexImage2D(tg, lv, inner, w, h, b, size, d); TexBook.put(false, lv, w, h, 1, TexBook.bits(inner)) }
internal fun glTexStorage2D(tg: Int, n: Int, inner: Int, w: Int, h: Int) { GLES30.glTexStorage2D(tg, n, inner, w, h); TexBook.put(false, 0, w, h, 1, TexBook.bits(inner), if (n > 1) 4.0 / 3 else 1.0) }
internal fun glTexStorage3D(tg: Int, n: Int, inner: Int, w: Int, h: Int, d: Int) { GLES30.glTexStorage3D(tg, n, inner, w, h, d); TexBook.put(true, 0, w, h, d, TexBook.bits(inner), if (n > 1) 4.0 / 3 else 1.0) }
internal fun glGenerateMipmap(tg: Int) { GLES30.glGenerateMipmap(tg); if (tg == GLES30.GL_TEXTURE_2D) TexBook.mips(false) }
internal fun glDeleteTextures(n: Int, ids: IntArray, at: Int) { GLES30.glDeleteTextures(n, ids, at); for (i in at until at + n) TexBook.drop(ids[i]) }
/** a picture into the bound texture (GLUtils) */
internal fun bitmapTex(tg: Int, lv: Int, b: android.graphics.Bitmap?, border: Int) { if (b == null) return; android.opengl.GLUtils.texImage2D(tg, lv, b, border); TexBook.put(false, lv, b.width, b.height, 1, if (b.config == android.graphics.Bitmap.Config.ALPHA_8) 8 else if (b.config == android.graphics.Bitmap.Config.RGB_565) 16 else 32) }
