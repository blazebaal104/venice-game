// A handful of models with one picture for all of them (tools/blender/jobs): read on a worker, put on the GPU one a frame,
// drawn with the world's own shader. For the things a job sets down somewhere.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*

class PropSet(private val ctx: Context, private val dir: String, private val picture: String, private val names: Array<String>) {
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    private val parts = arrayOfNulls<Mesh>(names.size * 3); private var tex = 0
    @Volatile private var gen = 0; private var asked = false
    val ready get() = tex != 0
    fun load(fine: Boolean) {
        made.poll()?.invoke()
        if (asked) return
        asked = true; val g = gen
        worker.execute {
            try {
                val b = ctx.assets.open("$dir/$picture").use { android.graphics.BitmapFactory.decodeStream(it) }
                if (b != null) made.add { if (g == gen) tex = texture(b); b.recycle() }
                for (l in 2 downTo (if (fine) 0 else 1)) for (i in names.indices) { if (g != gen) return@execute; val d = readMeshFloats(ctx, "$dir/${names[i]}_$l.mesh") ?: continue; com.blazebaal.venice.core.MeshIndex.prepare(d); made.add { if (g == gen) parts[i * 3 + l] = Mesh(d) } }
            } catch (e: Throwable) { android.util.Log.e("Venice", "props $dir", e) }
        }
    }
    /** the picture for the parts drawn next */
    fun bind(p: Program): Boolean { if (tex == 0) return false; glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, tex); p.i("uAtlas", 6); return true }
    fun draw(p: Program, m: FloatArray, i: Int, lod: Int) { val b = i * 3; val q = parts[b + lod] ?: parts[b + 1] ?: parts[b + 2] ?: parts[b] ?: return; p.mat4("uModel", m); q.draw() }
    fun release() { if (!asked) return; gen++; made.clear(); for (i in parts.indices) { parts[i]?.release(); parts[i] = null }; if (tex != 0) glDeleteTextures(1, intArrayOf(tex), 0); tex = 0; asked = false }
    /** the GL context is gone */
    fun lost() { gen++; made.clear(); parts.fill(null); tex = 0; asked = false }

    companion object {
        private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "props").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        fun texture(b: android.graphics.Bitmap): Int {
            val t = IntArray(1); glGenTextures(1, t, 0); glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, t[0]); android.opengl.GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0); glGenerateMipmap(GL_TEXTURE_2D)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE); return t[0]
        }
    }
}

/** something written or shown by the game on a flat face: a board, the scale's figures, the fish finder's screen */
class PaintedFace(private val w: Int, private val h: Int) {
    private var bmp: android.graphics.Bitmap? = null; private var canvas: android.graphics.Canvas? = null; private var tex = 0; private var said: Any? = null
    /** painted again only when [key] is another one */
    fun paint(key: Any, f: (android.graphics.Canvas) -> Unit) {
        if (key == said && tex != 0) return
        val b = bmp ?: android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also { bmp = it; canvas = android.graphics.Canvas(it) }
        f(canvas!!); said = key
        if (tex == 0) tex = PropSet.texture(b) else { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, tex); android.opengl.GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, b); glGenerateMipmap(GL_TEXTURE_2D) }
    }
    /** [m]: the face's own frame, x to its right, y up it, -1..1 */
    fun draw(q: Program, m: FloatArray, quad: Mesh, r: Float, g: Float, b: Float) { if (tex == 0) return; glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, tex); q.i("uTex", 6); q.mat4("uModel", m); q.vec3("uK", r, g, b); quad.draw() }
    fun release() { if (tex != 0) glDeleteTextures(1, intArrayOf(tex), 0); lost() }
    fun lost() { tex = 0; said = null; bmp?.recycle(); bmp = null; canvas = null }
    companion object {
        const val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec2 aUv;
uniform mat4 uVP; uniform mat4 uModel; out vec2 vUv;
void main() { vUv = vec2(aUv.x, 1.0 - aUv.y); gl_Position = uVP * uModel * vec4(aP.xy, 0.0, 1.0); }
"""
        const val FS = """#version 300 es
precision mediump float;
in vec2 vUv; uniform sampler2D uTex; uniform vec3 uK; out vec4 o;
void main() { o = vec4(pow(texture(uTex, vUv).rgb, vec3(2.2)) * uK, 1.0); }
"""
    }
}
