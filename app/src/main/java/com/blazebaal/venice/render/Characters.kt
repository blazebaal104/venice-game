// People: the .chr files baked by tools/characters (MetaHumans and Microsoft Rocketbox avatars), skinned on the GPU,
// and the character creator's photo studio. Loading (inflate, parse, picture decoding) runs on a worker thread; the
// GL thread only uploads.
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.blazebaal.venice.core.Look
import com.blazebaal.venice.core.Mat4
import com.blazebaal.venice.core.LookPalette
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.InflaterInputStream
import kotlin.math.*

/** A character file read into memory (worker thread): no GL here. */
class ChrData(val id: String) {
    class Joint(val name: String, val parent: Int, val rest: FloatArray)
    class Part(val kind: Int, val flags: Int, val tex: String, val tex2: String, val mask: String, val params: FloatArray,
               val nVerts: Int, val verts: ByteBuffer, val idx: ByteBuffer, val nIdx: Int) {
        val idx32 get() = flags and 1 != 0
        val alphaTest get() = flags and 2 != 0
        val blend get() = flags and 4 != 0
        val twoSided get() = flags and 8 != 0
        /** the untouched positions and normals, when a face blend changes this part */
        var basePos: FloatArray? = null; var baseNrm: ByteArray? = null
    }
    class Morph(val name: String, val part: Int, val dpos: ShortArray, val dnrm: ByteArray)
    class Clip(val name: String, val fps: Float, val frames: Int, val mats: FloatArray)

    val bbox = FloatArray(6)
    val joints = ArrayList<Joint>(); val parts = ArrayList<Part>(); val clips = ArrayList<Clip>(); val morphs = ArrayList<Morph>()
    /** decoded pictures, by asset name (uploaded and recycled by the GL thread) */
    val bitmaps = HashMap<String, Bitmap>()

    fun joint(name: String) = joints.indexOfFirst { it.name == name }

    companion object {
        const val SKIN_FACE = 1; const val SKIN_BODY = 2; const val TEETH = 3; const val EYE = 4; const val LASH = 5; const val HAIR = 6
        const val TOP = 7; const val BOTTOM = 8; const val SHOES = 9; const val OUTFIT = 10; const val RB_BODY = 11; const val RB_HEAD = 12; const val RB_HAIR = 13

        fun load(ctx: Context, id: String, halfTextures: Boolean): ChrData {
            val c = ChrData(id)
            val bytes = InflaterInputStream(ctx.assets.open("characters/$id.chr"), java.util.zip.Inflater(), 1 shl 16).use { it.readBytes() }
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun str(): String { val n = b.short.toInt() and 0xffff; val a = ByteArray(n); b.get(a); return String(a, Charsets.UTF_8) }
            require(bytes[0] == 'C'.code.toByte() && bytes[1] == 'H'.code.toByte() && bytes[2] == 'R'.code.toByte()) { "not a character file" }
            b.position(4); val version = b.short.toInt()
            for (i in 0 until 6) c.bbox[i] = b.float
            val nj = b.short.toInt() and 0xffff
            repeat(nj) { val n = str(); val par = b.short.toInt(); val m = FloatArray(16) { b.float }; c.joints.add(Joint(n, par, m)) }
            val np = b.short.toInt() and 0xffff
            repeat(np) {
                val kind = b.get().toInt() and 255; val flags = b.get().toInt() and 255
                val t1 = str(); val t2 = str(); val t3 = str(); val prm = FloatArray(8); for (k in 0 until (if (version >= 2) 8 else 4)) prm[k] = b.float
                val nv = b.int; val ni = b.int
                val vb = ByteBuffer.allocateDirect(nv * 32).order(ByteOrder.nativeOrder())
                val sl = b.slice().order(ByteOrder.LITTLE_ENDIAN); sl.limit(nv * 32); vb.put(sl); vb.flip(); b.position(b.position() + nv * 32)
                val isz = if (flags and 1 != 0) 4 else 2
                val ib = ByteBuffer.allocateDirect(ni * isz).order(ByteOrder.nativeOrder())
                val sl2 = b.slice().order(ByteOrder.LITTLE_ENDIAN); sl2.limit(ni * isz); ib.put(sl2); ib.flip(); b.position(b.position() + ni * isz)
                c.parts.add(Part(kind, flags, t1, t2, t3, prm, nv, vb, ib, ni))
            }
            val nc = b.short.toInt() and 0xffff
            repeat(nc) {
                val n = str(); val fps = b.float; val nf = b.short.toInt() and 0xffff
                val m = FloatArray(nf * nj * 12); b.asFloatBuffer().get(m); b.position(b.position() + m.size * 4)
                c.clips.add(Clip(n, fps, nf, m))
            }
            val nm = b.short.toInt() and 0xffff
            repeat(nm) {
                val n = str(); val pi = b.get().toInt() and 255; val nv = c.parts[pi].nVerts
                val d = ShortArray(nv * 3); b.asShortBuffer().get(d); b.position(b.position() + nv * 6)
                val dn = ByteArray(nv * 3); b.get(dn)
                c.morphs.add(Morph(n, pi, d, dn))
            }
            // morphed parts keep their base shape for re-blending
            for (pi in c.morphs.map { it.part }.toSet()) {
                val p = c.parts[pi]; val pos = FloatArray(p.nVerts * 3); val nrm = ByteArray(p.nVerts * 3)
                for (v in 0 until p.nVerts) {
                    val o = v * 32
                    pos[v * 3] = p.verts.getFloat(o); pos[v * 3 + 1] = p.verts.getFloat(o + 4); pos[v * 3 + 2] = p.verts.getFloat(o + 8)
                    nrm[v * 3] = p.verts.get(o + 12); nrm[v * 3 + 1] = p.verts.get(o + 13); nrm[v * 3 + 2] = p.verts.get(o + 14)
                }
                p.basePos = pos; p.baseNrm = nrm
            }
            // pictures
            val opts = BitmapFactory.Options().apply { inPremultiplied = false; inScaled = false; if (halfTextures) inSampleSize = 2 }
            for (p in c.parts) for (t in listOf(p.tex, p.tex2, p.mask)) if (t.isNotEmpty() && t !in c.bitmaps) {
                try { ctx.assets.open("characters/tex/$t").use { s -> BitmapFactory.decodeStream(s, null, opts)?.let { c.bitmaps[t] = it } } }
                catch (e: Exception) { android.util.Log.e("Venice", "character texture $t", e) }
            }
            return c
        }
    }
}

/** A character on the GPU (GL thread). */
class ChrModel(val data: ChrData) {
    class GpuPart(val p: ChrData.Part, val vao: Int, val vbo: Int, val ibo: Int)
    val parts = ArrayList<GpuPart>()
    private val textures = HashMap<String, Int>()
    private var morphKey = ""
    val nJoints = data.joints.size
    /** 3 rows of 4 per joint, this frame */
    val pose = FloatArray(nJoints * 12)
    val headJoint = data.joints.indexOfFirst { it.name == "head" || it.name == "Bip01 Head" }

    init {
        for (p in data.parts) {
            val a = IntArray(3); glGenVertexArrays(1, a, 0); glGenBuffers(2, a, 1)
            glBindVertexArray(a[0])
            glBindBuffer(GL_ARRAY_BUFFER, a[1]); p.verts.position(0); glBufferData(GL_ARRAY_BUFFER, p.nVerts * 32, p.verts, if (p.basePos != null) GL_DYNAMIC_DRAW else GL_STATIC_DRAW)
            glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 32, 0)
            glEnableVertexAttribArray(1); glVertexAttribPointer(1, 4, GL_BYTE, true, 32, 12)
            glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, 32, 16)
            glEnableVertexAttribArray(3); glVertexAttribIPointer(3, 4, GL_UNSIGNED_BYTE, 32, 24)
            glEnableVertexAttribArray(4); glVertexAttribPointer(4, 4, GL_UNSIGNED_BYTE, true, 32, 28)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, a[2]); p.idx.position(0); glBufferData(GL_ELEMENT_ARRAY_BUFFER, p.idx.capacity(), p.idx, GL_STATIC_DRAW)
            glBindVertexArray(0)
            parts.add(GpuPart(p, a[0], a[1], a[2]))
        }
        for ((name, bmp) in data.bitmaps) {
            val t = IntArray(1); glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0])
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0); glGenerateMipmap(GL_TEXTURE_2D)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            Aniso.apply(GL_TEXTURE_2D, 4f)
            textures[name] = t[0]; bmp.recycle()
        }
        data.bitmaps.clear()
    }

    fun tex(name: String) = textures[name] ?: 0

    /** blend the faces (MetaHumans): the changed parts are rebuilt from their base shape and sent again */
    fun applyFace(weights: Map<String, Float>) {
        val key = weights.entries.sortedBy { it.key }.joinToString { "${it.key}=${(it.value * 200).roundToInt()}" }
        if (key == morphKey) return
        morphKey = key
        for (gp in parts) {
            val p = gp.p; val bp = p.basePos ?: continue; val bn = p.baseNrm!!
            val pos = bp.copyOf(); val nrm = FloatArray(bn.size) { bn[it] / 127f }
            for (m in data.morphs) if (m.part == data.parts.indexOf(p)) {
                val w = weights[m.name] ?: continue
                if (w <= 0f) continue
                val k = w / 4000f; val kn = w / 127f
                for (i in pos.indices) { pos[i] += m.dpos[i] * k; nrm[i] += m.dnrm[i] * kn }
            }
            val vb = p.verts
            for (v in 0 until p.nVerts) {
                val o = v * 32
                vb.putFloat(o, pos[v * 3]); vb.putFloat(o + 4, pos[v * 3 + 1]); vb.putFloat(o + 8, pos[v * 3 + 2])
                val nx = nrm[v * 3]; val ny = nrm[v * 3 + 1]; val nz = nrm[v * 3 + 2]; val l = max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz))
                vb.put(o + 12, (nx / l * 127f).roundToInt().toByte()); vb.put(o + 13, (ny / l * 127f).roundToInt().toByte()); vb.put(o + 14, (nz / l * 127f).roundToInt().toByte())
            }
            vb.position(0)
            glBindBuffer(GL_ARRAY_BUFFER, gp.vbo); glBufferSubData(GL_ARRAY_BUFFER, 0, p.nVerts * 32, vb)
        }
    }

    /** the idle at time t (s), looping, frames blended */
    fun animate(t: Float) {
        val c = data.clips.firstOrNull() ?: return
        if (c.frames == 0) return
        val x = (t * c.fps) % c.frames; val f0 = x.toInt() % c.frames; val f1 = (f0 + 1) % c.frames; val f = x - floor(x)
        val n = nJoints * 12; val a = f0 * n; val b = f1 * n
        for (i in 0 until n) pose[i] = c.mats[a + i] + (c.mats[b + i] - c.mats[a + i]) * f
    }

    /** where a joint is right now (model space, before the model matrix) */
    fun jointPos(j: Int, out: FloatArray) {
        val r = data.joints[j].rest; val o = j * 12
        val x = r[12]; val y = r[13]; val z = r[14]
        out[0] = pose[o] * x + pose[o + 1] * y + pose[o + 2] * z + pose[o + 3]
        out[1] = pose[o + 4] * x + pose[o + 5] * y + pose[o + 6] * z + pose[o + 7]
        out[2] = pose[o + 8] * x + pose[o + 9] * y + pose[o + 10] * z + pose[o + 11]
    }

    fun release() {
        for (gp in parts) { glDeleteVertexArrays(1, intArrayOf(gp.vao), 0); glDeleteBuffers(2, intArrayOf(gp.vbo, gp.ibo), 0) }
        if (textures.isNotEmpty()) glDeleteTextures(textures.size, textures.values.toIntArray(), 0)
        parts.clear(); textures.clear()
    }
}

/** The creator's studio: one character on a photographer's backdrop, lit by a key, a fill and a rim light. */
class CharacterStudio(private val ctx: Context) {
    private val skin = Program(VS, FS, "character")
    private val back = Program(Shaders.POST_VS, BACK_FS, "studio backdrop")
    private val floor = Program(FLOOR_VS, FLOOR_FS, "studio floor")
    /** the bones of this frame, 3 texels (rows of a 3x4) per joint: a float texture read by the vertex shader (a
     *  uniform array that big is over the vertex uniform limit of many phones) */
    private val boneTex: Int
    private val boneBuf: FloatBuffer = ByteBuffer.allocateDirect(MAXJ * 48).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val floorMesh = Mesh(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f), 2, intArrayOf(2))
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "characters").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private var loading: Future<ChrData>? = null; private var loadingId = ""
    var model: ChrModel? = null; private set
    /** a different person is coming in: the old one fades out, the new one in */
    private var fade = 0f
    private var time = 0f
    // camera: 0 whole body .. 1 face, eased
    private var focus = 0f
    private var yaw = 0f

    init {
        val a = IntArray(1); glGenTextures(1, a, 0); boneTex = a[0]
        glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, MAXJ * 3, 1, 0, GL_RGBA, GL_FLOAT, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    val busy get() = loading != null || model == null
    val holding get() = loading != null || model != null

    /** start bringing in this preset (if it isn't the one shown) */
    fun want(id: String, halfTextures: Boolean) {
        if (model?.data?.id == id && loading == null) return
        if (loadingId == id) return
        loading?.cancel(false)
        loadingId = id
        loading = worker.submit<ChrData> { ChrData.load(ctx, id, halfTextures) }
    }

    /** GL thread, once a frame: a finished load is uploaded and replaces the shown person */
    private fun poll() {
        val f = loading ?: return
        if (!f.isDone) return
        loading = null; loadingId = ""
        val d = try { f.get() } catch (e: Exception) { android.util.Log.e("Venice", "character load", e); return }
        model?.release()
        model = ChrModel(d); fade = 0f
    }

    fun release() { loading?.cancel(true); loading = null; loadingId = ""; model?.release(); model = null }
    fun shutdown() { release(); worker.shutdownNow() }
    /** the GL context is gone (its objects with it): only stop the worker */
    fun dropContext() { loading?.cancel(true); worker.shutdownNow() }

    /**
     * Draws into the bound target (the scene). [vw]x[vh] its size; [cx01] where (0..1 across) the person should stand;
     * [faceFocus] 0 body, 1 face; [yawIn] the turn the finger gave; [outK] scales the light for the target's range.
     */
    fun draw(dt: Float, look: Look, vw: Int, vh: Int, cx01: Float, faceFocus: Float, yawIn: Float, outK: Float) {
        poll()
        time += dt
        focus += (faceFocus - focus) * (1f - exp(-dt * 4.5f))
        yaw = yawIn
        val m = model
        // ---- backdrop
        glDisable(GL_DEPTH_TEST); glDepthMask(false)
        back.use(); glUniform2f(back.loc("uCentre"), cx01, 0.52f); back.f("uK", outK); back.f("uAspect", vw.toFloat() / max(1, vh))
        skyTri.draw()
        glEnable(GL_DEPTH_TEST); glDepthMask(true)
        if (m == null) return
        fade = min(1f, fade + dt * 3f)
        if (m.data.id == look.preset) m.applyFace(look.faceWeights())
        m.animate(time)
        // ---- camera: the person stands at the origin facing -Y; the camera looks at them from the front
        val h = look.height
        val head = FloatArray(3)
        if (m.headJoint >= 0) m.jointPos(m.headJoint, head) else { head[2] = m.data.bbox[5] - 0.12f }
        val fovY = Math.toRadians(28.0).toFloat()
        val bodyTop = m.data.bbox[5] * h
        // whole body: feet just above the buttons, the top of the head under the name; face: head and shoulders
        val tz = (bodyTop * 0.5f) + (head[2] * h + 0.01f - bodyTop * 0.5f) * focus
        val half = (bodyTop * 0.7f) + (0.27f - bodyTop * 0.7f) * focus
        val dist = half / tan(fovY / 2f)
        val camZ = tz + 0.1f * (1f - focus) + 0.015f
        val aspect = vw.toFloat() / max(1, vh)
        val proj = Mat4.perspective(fovY, aspect, 0.05f, 30f)
        // shift the picture sideways: the person stands where the panel leaves room (cx01)
        proj[8] += (cx01 * 2f - 1f) * -1f
        val camY = -dist
        val view = Mat4.lookAt(0f, camY, camZ, 0f, 0f, tz, 0f, 0f, 1f)
        val vp = Mat4.mul(proj, view)
        var model4 = Mat4.rotZ(yaw)
        val s = Mat4.identity(); s[0] = h; s[5] = h; s[10] = h
        model4 = Mat4.mul(model4, s)
        // ---- a soft shadow on the floor
        glEnable(GL_BLEND); glBlendFunc(GL_ZERO, GL_SRC_COLOR); glDepthMask(false)
        floor.use(); floor.mat4("uVP", vp); floor.f("uR", 0.55f * h)
        floorMesh.draw()
        glDisable(GL_BLEND); glDepthMask(true)
        // ---- the bones of this frame
        boneBuf.clear(); boneBuf.put(m.pose, 0, min(m.pose.size, MAXJ * 12)); boneBuf.flip()
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, boneBuf.limit() / 4, 1, GL_RGBA, GL_FLOAT, boneBuf)
        skin.use(); skin.i("uBones", 3)
        skin.mat4("uVP", vp); skin.mat4("uModel", model4)
        skin.vec3("uCam", 0f, camY, camZ)
        // the yaw turns the person: the lights stay with the studio, so pass the camera in model terms is not needed
        skin.f("uBuild", if (look.build >= 0f) look.build * 0.028f else look.build * 0.014f)
        skin.f("uK", outK * (0.25f + 0.75f * fade))
        skin.i("uTex", 0); skin.i("uTex2", 1); skin.i("uMask", 2)
        val skinOn = look.skin >= 0f
        val target = if (skinOn) LookPalette.skinAt(look.skin) else floatArrayOf(0f, 0f, 0f)
        fun bindPart(gp: ChrModel.GpuPart) {
            val p = gp.p
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, m.tex(p.tex))
            glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, if (p.tex2.isNotEmpty()) m.tex(p.tex2) else 0)
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, if (p.mask.isNotEmpty()) m.tex(p.mask) else 0)
            skin.i("uKind", p.kind); skin.f("uHasOrm", if (p.tex2.isNotEmpty()) 1f else 0f); skin.f("uHasMask", if (p.mask.isNotEmpty()) 1f else 0f)
            glUniform4f(skin.loc("uBase"), p.params[0], p.params[1], p.params[2], p.params[3])
            // what to recolour this part to (rgb, on/off)
            val col: FloatArray?; when (p.kind) {
                ChrData.SKIN_FACE, ChrData.SKIN_BODY, ChrData.RB_BODY, ChrData.RB_HEAD -> col = if (skinOn) target else null
                ChrData.HAIR, ChrData.RB_HAIR -> col = if (look.hair >= 0) LookPalette.rgb(LookPalette.hair[look.hair]) else null
                ChrData.EYE -> col = if (look.eyes >= 0) LookPalette.rgb(LookPalette.eyes[look.eyes]) else null
                ChrData.TOP -> col = if (look.top >= 0) LookPalette.rgb(LookPalette.cloth[look.top]) else null
                ChrData.BOTTOM -> col = if (look.bottom >= 0) LookPalette.rgb(LookPalette.cloth[look.bottom]) else null
                else -> col = null
            }
            if (col != null) glUniform4f(skin.loc("uTint"), col[0], col[1], col[2], 1f) else glUniform4f(skin.loc("uTint"), 0f, 0f, 0f, 0f)
            // Rocketbox heads carry their hair painted in: the mask's green says where, the hair swatch recolours it
            glUniform4f(skin.loc("uBase2"), p.params[4], p.params[5], p.params[6], 0f)
            if (p.kind == ChrData.RB_HEAD && look.hair >= 0) { val h = LookPalette.rgb(LookPalette.hair[look.hair]); glUniform4f(skin.loc("uTint2"), h[0], h[1], h[2], 1f) }
            else glUniform4f(skin.loc("uTint2"), 0f, 0f, 0f, 0f)
            if (p.twoSided) glDisable(GL_CULL_FACE) else { glEnable(GL_CULL_FACE); glCullFace(GL_BACK) }
            glBindVertexArray(gp.vao)
        }
        fun drawPart(gp: ChrModel.GpuPart) = glDrawElements(GL_TRIANGLES, gp.p.nIdx, if (gp.p.idx32) GL_UNSIGNED_INT else GL_UNSIGNED_SHORT, 0)
        glFrontFace(GL_CCW)
        // opaque first
        skin.f("uCut", 0f); skin.f("uPass", 0f)
        for (gp in m.parts) if (!gp.p.blend && !gp.p.alphaTest) { bindPart(gp); drawPart(gp) }
        // hair: the solid core (alpha tested, writes depth), then its soft edges blended on top
        for (gp in m.parts) if (gp.p.alphaTest) { bindPart(gp); skin.f("uCut", 0.5f); skin.f("uPass", 0f); drawPart(gp) }
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        for (gp in m.parts) if (gp.p.blend) { bindPart(gp); skin.f("uCut", 0.02f); skin.f("uPass", if (gp.p.alphaTest) 1f else 0f); drawPart(gp) }
        glDepthMask(true); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
        glBindVertexArray(0)
        for (u in 0..3) { glActiveTexture(GL_TEXTURE0 + u); glBindTexture(GL_TEXTURE_2D, 0) }
        glActiveTexture(GL_TEXTURE0)
    }

    lateinit var skyTri: Mesh

    companion object {
        const val MAXJ = 96

        const val VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos; layout(location=1) in vec4 aNrm; layout(location=2) in vec2 aUv;
layout(location=3) in uvec4 aJ; layout(location=4) in vec4 aW;
uniform highp sampler2D uBones;
uniform mat4 uVP; uniform mat4 uModel; uniform float uBuild;
out vec3 vN; out vec3 vP; out vec2 vUv;
void main() {
    vec3 n = aNrm.xyz;
    vec4 p = vec4(aPos + n * (aNrm.w * uBuild), 1.0);
    vec3 sp = vec3(0.0); vec3 sn = vec3(0.0);
    for (int k = 0; k < 4; k++) {
        float w = aW[k];
        if (w <= 0.0) continue;
        int j = int(aJ[k]) * 3;
        vec4 r0 = texelFetch(uBones, ivec2(j, 0), 0), r1 = texelFetch(uBones, ivec2(j + 1, 0), 0), r2 = texelFetch(uBones, ivec2(j + 2, 0), 0);
        sp += w * vec3(dot(r0, p), dot(r1, p), dot(r2, p));
        sn += w * vec3(dot(r0.xyz, n), dot(r1.xyz, n), dot(r2.xyz, n));
    }
    vec4 wp = uModel * vec4(sp, 1.0);
    vP = wp.xyz; vN = mat3(uModel) * sn; vUv = aUv;
    gl_Position = uVP * wp;
}
"""

        const val FS = """#version 300 es
precision highp float;
in vec3 vN; in vec3 vP; in vec2 vUv;
uniform sampler2D uTex; uniform sampler2D uTex2; uniform sampler2D uMask;
uniform int uKind; uniform float uHasOrm; uniform float uHasMask;
uniform vec4 uBase; uniform vec4 uTint; uniform vec4 uBase2; uniform vec4 uTint2; uniform float uCut; uniform float uPass; uniform vec3 uCam; uniform float uK;
out vec4 o;
const float PI = 3.14159265;
vec3 lin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
float ggx(vec3 n, vec3 v, vec3 l, float r) {
    vec3 h = normalize(v + l); float nh = max(dot(n, h), 0.0); float a = r * r; float a2 = a * a;
    float d = nh * nh * (a2 - 1.0) + 1.0; float D = a2 / (PI * d * d);
    float k = (r + 1.0) * (r + 1.0) / 8.0; float nv = max(dot(n, v), 0.02), nl = max(dot(n, l), 0.0);
    float G = nv / (nv * (1.0 - k) + k) * nl / (nl * (1.0 - k) + k);
    float F = 0.028 + (1.0 - 0.028) * pow(1.0 - max(dot(h, v), 0.0), 5.0);
    return D * G * F / max(4.0 * nv * nl, 0.02) * nl;
}
void main() {
    vec4 t = texture(uTex, vUv);
    float a = (uKind == 5 || uKind == 6 || uKind == 13) ? t.a : 1.0;
    if (uCut > 0.0) {
        if (uPass > 0.5) { if (a >= 0.5 || a < uCut) discard; }      // hair's soft fringe only
        else if (a < uCut) discard;
    }
    vec3 alb = lin(t.rgb);
    bool skin = uKind == 1 || uKind == 2 || uKind == 11 || uKind == 12;
    bool hair = uKind == 6 || uKind == 13;
    // ---- recolouring: the texture's detail is kept, its colour is moved to the chosen one
    if (uTint.a > 0.5) {
        vec3 base = lin(uBase.rgb); vec3 tg = lin(uTint.rgb);
        if (skin) {
            float m = uHasMask > 0.5 ? texture(uMask, vUv).r : 1.0;
            // brows, stubble and the hairline stay dark: only skin-bright texels follow the new tone
            m *= smoothstep(0.18, 0.55, lum(alb) / max(lum(base), 0.01));
            vec3 ratio = clamp(tg / max(base, vec3(0.015)), vec3(0.12), vec3(4.5));
            alb = mix(alb, alb * ratio, m);
        } else if (uKind == 4) {
            float d = distance(vUv, vec2(0.5)); float r = uBase.a;
            float m = smoothstep(r + 0.012, r - 0.012, d) * smoothstep(0.042, 0.062, d);
            alb = mix(alb, tg * (lum(alb) / max(lum(base), 0.01)), m);
        } else {
            float l = lum(alb) / max(lum(base), 0.006);
            vec3 c = tg * clamp(hair ? l : mix(1.0, l, 0.85), 0.0, 3.0);
            alb = mix(alb, c, 1.0);
        }
    }
    if (uTint2.a > 0.5 && uHasMask > 0.5) {
        float hm = texture(uMask, vUv).g;
        float l = lum(alb) / max(lum(lin(uBase2.rgb)), 0.006);
        alb = mix(alb, lin(uTint2.rgb) * clamp(l, 0.0, 3.0), hm);
    }
    vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(uCam - vP);
    float ao = 1.0, rough = 0.6;
    if (uHasOrm > 0.5) { vec3 orm = texture(uTex2, vUv).rgb; ao = mix(1.0, orm.r, 0.85); rough = orm.g; }
    if (skin) rough = clamp(uHasOrm > 0.5 ? rough : 0.55, 0.36, 0.78);
    else if (hair) rough = 0.42;
    else if (uKind == 4) rough = 0.06;
    else if (uKind == 3) rough = 0.35;
    else if (uHasOrm < 0.5) rough = 0.8;
    // ---- the studio's three lights (studio space: the person faces -Y)
    vec3 L1 = normalize(vec3(-0.55, -0.75, 0.62)); vec3 C1 = vec3(2.15, 2.0, 1.86);   // key, warm, front left high
    vec3 L2 = normalize(vec3(0.8, -0.5, 0.15));   vec3 C2 = vec3(0.5, 0.58, 0.7);    // fill, cool, right
    vec3 L3 = normalize(vec3(0.3, 0.9, 0.55));    vec3 C3 = vec3(1.5, 1.42, 1.3);    // rim, from behind
    float w = skin ? 0.35 : (hair ? 0.25 : 0.1);
    vec3 dif = vec3(0.0), spec = vec3(0.0);
    vec3 Ls[3] = vec3[3](L1, L2, L3); vec3 Cs[3] = vec3[3](C1, C2, C3);
    for (int i = 0; i < 3; i++) {
        float nl = dot(n, Ls[i]);
        float wr = max((nl + w) / (1.0 + w), 0.0);
        vec3 d = Cs[i] * wr;
        if (skin) d += Cs[i] * vec3(0.55, 0.16, 0.1) * max(wr - max(nl, 0.0), 0.0);   // light scattered under the skin
        dif += d;
        float sp = ggx(n, v, Ls[i], rough);
        if (hair) { vec3 hv = normalize(v + Ls[i]); sp = 0.5 * pow(1.0 - abs(dot(n, hv)), 6.0) * max(nl, 0.0) + sp * 0.5; }
        spec += Cs[i] * sp;
    }
    vec3 amb = mix(vec3(0.09, 0.08, 0.075), vec3(0.16, 0.18, 0.22), n.z * 0.5 + 0.5);
    vec3 col = alb * (dif + amb) * ao + spec * (uKind == 4 ? 2.5 : 1.0) * mix(ao, 1.0, 0.5);
    // a bright edge where the rim light grazes (more on skin and hair)
    float fr = pow(1.0 - max(dot(n, v), 0.0), 4.0);
    col += fr * (skin || hair ? 0.18 : 0.08) * C3 * alb * 2.0;
    o = vec4(col * uK, a);
}
"""

        const val BACK_FS = """#version 300 es
precision mediump float;
in vec2 vUv; uniform vec2 uCentre; uniform float uK; uniform float uAspect; out vec4 o;
void main() {
    vec2 d = (vUv - uCentre) * vec2(uAspect, 1.0);
    float glow = exp(-dot(d, d) * 2.4);
    vec3 top = vec3(0.018, 0.022, 0.03), mid = vec3(0.09, 0.08, 0.075);
    vec3 c = mix(top, mid, glow);
    c += vec3(0.07, 0.055, 0.04) * exp(-dot(d * vec2(1.0, 3.5), d * vec2(1.0, 3.5)) * 3.0) * smoothstep(0.45, 0.2, vUv.y);
    o = vec4(c * uK, 1.0);
}
"""
        const val FLOOR_VS = """#version 300 es
layout(location=0) in vec2 aPos; uniform mat4 uVP; uniform float uR; out vec2 vQ;
void main() { vQ = aPos; gl_Position = uVP * vec4(aPos * uR * vec2(1.0, 0.8), 0.002, 1.0); }
"""
        const val FLOOR_FS = """#version 300 es
precision mediump float;
in vec2 vQ; out vec4 o;
void main() { float r = length(vQ); float s = 1.0 - 0.62 * exp(-r * r * 3.5) * smoothstep(1.0, 0.6, r); o = vec4(vec3(s), 1.0); }
"""
    }
}
