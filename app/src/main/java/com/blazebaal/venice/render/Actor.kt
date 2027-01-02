// A person on their feet: poses an [Act] (core/Act) on a MetaHuman or Rocketbox character with IK legs and arms and
// fingers that close on what they hold (core/BodyPose), and draws it like the driver. How to use it: docs/actor.md.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.GLES30.*
import com.blazebaal.venice.core.Act
import com.blazebaal.venice.core.BodyLod
import com.blazebaal.venice.core.BodyPose
import com.blazebaal.venice.core.BodyRig
import com.blazebaal.venice.core.LoadGate
import com.blazebaal.venice.core.Look
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

class Actor(private val ctx: Context) {
    private class Loaded(val data: ChrData, val body: BodyPose, val far: Array<IntBuffer?>)
    private var loading: Future<Loaded>? = null
    private val gate = LoadGate<Look>()
    private var model: ChrModel? = null
    private var body: BodyPose? = null
    /** the body as it was last posed: where it really is */ val bodyNow get() = body
    private var code = ""; private var look = Look()
    private var boneTex = 0
    private val boneBuf: FloatBuffer = ByteBuffer.allocateDirect(CharacterStudio.MAXJ * 48).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val model4 = FloatArray(16)
    private var posed = false
    /** how far from the camera it was last drawn; the frames and the time since the last pose */
    private var dist = 0f; private var skipped = 0; private var owed = 0f

    /** a child: how tall, of what their look says */ var scale = 1f
    /** loaded and posed at least once */
    /** how far their belly and clothes stand out (m, BodyRig.belly); 0: not known yet */ val belly get() = body?.belly ?: 0f
    val ready get() = posed && model != null
    /** where the hands ended up (the palm's hold), in update's frame: hang props from here */
    val handL = FloatArray(3); val handR = FloatArray(3)
    /** the hand has arrived and closed on what the Act gives it */
    val holdsL get() = (body?.arrived(0) ?: 0f) >= 1f
    val holdsR get() = (body?.arrived(1) ?: 0f) >= 1f
    /** the hand as it is now, not as it was asked to be: along what it holds in [z], out of its palm in [y] (update's frame). [s]: 0 left, 1 right; false: it isn't there yet */
    fun along(s: Int, g: com.blazebaal.venice.core.Grip, z: FloatArray, y: FloatArray): Boolean { val b = body ?: return false; if (!posed || b.arrived(s) < 0.6f) return false; b.handTurn(s, z, y); return true }
    /** the eyes, world */
    val eye = floatArrayOf(Float.NaN, 0f, 0f)

    /** what a police officer wears (core/PoliceKit): the cap's and vest's numbers for the shader, null: nothing */
    var kit: FloatArray? = null
    /** the character on show, for whoever fits something to it */
    val chr: ChrData? get() = if (posed) model?.data else null
    /** where a mesh built in the bind pose goes to hang on joint [j] (world, column-major); false: nobody yet */
    fun jointMatrix(j: Int, out: FloatArray): Boolean { val b = body ?: return false; if (!posed || j * 12 + 12 > b.skin.size) return false; com.blazebaal.venice.core.PoliceKit.joint(model4, b.skin, j, out); return true }
    val wears get() = look
    /** the character's code (core/Look), loaded on a worker; empty = nobody */
    fun want(code: String) {
        if (code == this.code) { if (code.isNotEmpty()) ask(look); return }
        this.code = code
        if (code.isEmpty()) { release(); return }
        look = Look.decode(code)
        if (body != null && gate.shownKey == look.modelKey()) model?.applyFace(look.faceWeights())
        ask(look)
    }
    private var asked: Look? = null; private var askedKey = ""
    private fun ask(l: Look) {
        if (l !== asked) { asked = l; askedKey = l.modelKey() }
        if (gate.want(askedKey, l)) { val c = ctx; loading = worker.submit<Loaded> { load(c, l) } }
    }

    /** the next one, on their way to the GPU a piece a frame; whoever was there before stays till then */
    private var coming: Loaded? = null; private var comingM: ChrModel? = null
    private fun poll() {
        coming?.let { d -> val m = comingM ?: ChrModel(d.data, true).also { comingM = it }; if (!m.step()) return
            model?.release(); model = m; coming = null; comingM = null
            for (i in m.parts.indices) d.far[i]?.let { m.parts[i].setFar(it) }
            m.applyFace(look.faceWeights()); body = d.body; posed = false
            gate.finished(true)?.let { (_, q) -> ask(q) }; return }
        val f = loading ?: return
        if (!f.isDone) return
        loading = null
        val d = try { f.get() } catch (e: Exception) { android.util.Log.e("Venice", "actor load", e); null }
        if (d != null) { coming = d; return }
        gate.finished(false)?.let { (_, q) -> ask(q) }
    }

    /** [frame]: column-major matrix of the frame the act is in (a boat's playerModel, or identity) */
    /** lying down: how high the breastbone is over what the person lies on; null while nobody is loaded */
    fun chestUp(): Float? = body?.let { if (it.rig.ok && it.rig.front > 0f) it.chestUp() else null }
    fun update(frame: FloatArray, act: Act, dt: Float) {
        poll()
        step(frame, act, dt)
        place(frame)
    }
    /** a moment in between two pictures (a scene that is hurried: core/SceneClock): the body goes through it, nothing is shown of it. update() ends the frame */
    fun between(frame: FloatArray, act: Act, dt: Float) { if (posed) step(frame, act, dt) }
    private fun step(frame: FloatArray, act: Act, dt: Float) {
        val b = body
        if (b == null || !b.rig.ok || model == null) {
            // nobody to see yet: the props stay where the hands will be
            act.left?.p?.copyInto(handL); act.right?.p?.copyInto(handR)
            return
        }
        // far away nobody sees every frame of a gesture (but a body takes no more than a tenth of a second at once: what is over would be lost)
        owed += dt
        val every = if (dist > 45f) 4 else if (dist > 18f) 2 else 1
        if (!posed || ++skipped >= every || owed + dt > 0.1f) {
            // the world's up as the frame sees it: a person keeps their balance on a heeling boat
            val c = cos(act.yaw); val s = sin(act.yaw); val h = look.height * scale
            b.update(act, owed, h, frame[2] * c + frame[6] * s, frame[6] * c - frame[2] * s)
            owed = 0f; skipped = 0
            b.hands[0].copyInto(handL); b.hands[1].copyInto(handR)
        }
    }
    private fun place(frame: FloatArray) {
        val b = body; if (b == null || !b.rig.ok || model == null) return
        val h = look.height * scale; val cs = cos(b.yaw) * h; val sn = sin(b.yaw) * h
        for (i in 0..2) {
            val fx = frame[i]; val fy = frame[4 + i]; val fz = frame[8 + i]
            model4[i] = fy * cs - fx * sn; model4[4 + i] = -(fx * cs + fy * sn); model4[8 + i] = fz * h
            model4[12 + i] = fx * b.x + fy * b.y + fz * b.z + frame[12 + i]
        }
        model4[3] = 0f; model4[7] = 0f; model4[11] = 0f; model4[15] = 1f
        val e = b.eye; for (i in 0..2) eye[i] = model4[i] * e[0] + model4[4 + i] * e[1] + model4[8 + i] * e[2] + model4[12 + i]
        posed = true
    }

    /** from now on update() gets [to] instead of [from]: they stay where they are in the world */
    fun reframe(from: FloatArray, to: FloatArray) {
        val b = body ?: return; if (!posed) return; val p = FloatArray(3) { from[12 + it] - to[12 + it] }
        b.reframe(to[0] * p[0] + to[1] * p[1] + to[2] * p[2], to[4] * p[0] + to[5] * p[1] + to[6] * p[2], to[8] * p[0] + to[9] * p[1] + to[10] * p[2], atan2(from[1], from[0]) - atan2(to[1], to[0]))
    }
    private val neckM = FloatArray(16); private val neckP = floatArrayOf(Float.NaN, 0f, 0f)
    private val napeP = floatArrayOf(Float.NaN, 0f, 0f); /** where the neck ends, under the skull */ fun nape(): FloatArray { val r = body?.rig; val j = r?.head ?: -1; if (r == null || j < 0 || !jointMatrix(j, neckM)) { napeP[0] = Float.NaN; return napeP }; for (i in 0..2) napeP[i] = neckM[i] * r.rest[j * 3] + neckM[4 + i] * r.rest[j * 3 + 1] + neckM[8 + i] * r.rest[j * 3 + 2] + neckM[12 + i]; return napeP }
    /** the foot of the neck, world; [0] NaN: nobody yet */
    fun neck(): FloatArray { val r = body?.rig; val j = r?.neck?.firstOrNull() ?: r?.head ?: -1; if (r == null || j < 0 || !jointMatrix(j, neckM)) { neckP[0] = Float.NaN; return neckP }; for (i in 0..2) neckP[i] = neckM[i] * r.rest[j * 3] + neckM[4 + i] * r.rest[j * 3 + 1] + neckM[8 + i] * r.rest[j * 3 + 2] + neckM[12 + i]; return neckP }
    /** the camera is in this body, and it isn't the one looked out of: nothing of it is drawn (nor what it wears: render/PoliceScene.wear) */ var hidden = false; private set
    /** draws the pose of update() lit by the sun. [noHead]: the camera is inside the head */
    fun draw(vp: FloatArray, noHead: Boolean, sunDir: FloatArray, sunCol: FloatArray, skyAmb: FloatArray, cam: FloatArray, k: Float) {
        val m = model ?: return; val b = body ?: return
        if (!posed) return
        dist = sqrt((cam[0] - model4[12]).pow(2) + (cam[1] - model4[13]).pow(2) + (cam[2] - model4[14]).pow(2))
        hidden = !noHead && dist < 4f && com.blazebaal.venice.core.NeckView.inside(cam, neck(), eye); if (hidden) return
        val skin = program()
        if (boneTex == 0) makeBones()
        boneBuf.clear(); boneBuf.put(b.skin, 0, min(b.skin.size, CharacterStudio.MAXJ * 12)); boneBuf.flip()
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, boneBuf.limit() / 4, 1, GL_RGBA, GL_FLOAT, boneBuf)
        skin.use(); skin.i("uBones", 3)
        skin.mat4("uVP", vp); skin.mat4("uModel", model4)
        skin.vec3("uCam", cam[0], cam[1], cam[2])
        skin.f("uBuild", if (look.build >= 0f) look.build * 0.028f else look.build * 0.014f)
        skin.f("uK", k); skin.f("uWorld", 1f)
        skin.vec3("uSunDir", sunDir); skin.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); skin.vec3("uSkyAmb", skyAmb[0], skyAmb[1], skyAmb[2])
        skin.f("uHairTop", b.eye[2] + 0.03f); glUniform4fv(skin.loc("uKit[0]"), 3, kit ?: ChrDraw.NO_KIT, 0)
        ChrDraw.parts(skin, m, look, noHead, null, dist > 18f)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, 0); glActiveTexture(GL_TEXTURE0)
    }

    private fun makeBones() {
        val a = IntArray(1); glGenTextures(1, a, 0); boneTex = a[0]
        glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, CharacterStudio.MAXJ * 3, 1, 0, GL_RGBA, GL_FLOAT, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    }

    /** nobody any more (GL thread); want() brings somebody back */
    fun release() {
        loading?.cancel(false); loading = null; coming = null; comingM?.release(); comingM = null; gate.reset(); model?.release(); model = null; body = null; posed = false; eye[0] = Float.NaN; code = ""; asked = null
        if (boneTex != 0) { glDeleteTextures(1, intArrayOf(boneTex), 0); boneTex = 0 }
        owed = 0f; skipped = 0; dist = 0f
    }
    fun shutdown() = release()
    /** the GL context is gone, and everything in it: forget it */
    fun dropContext() { loading?.cancel(false); loading = null; coming = null; comingM = null; gate.reset(); model = null; body = null; posed = false; boneTex = 0; eye[0] = Float.NaN; code = ""; asked = null }

    companion object {
        /** one loader and one shader program for all the actors */
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "actors").apply { priority = Thread.NORM_PRIORITY - 1; isDaemon = true } }
        private var prog: Program? = null; private var progCtx: EGLContext? = null
        private fun program(): Program {
            val c = EGL14.eglGetCurrentContext(); val p = prog
            if (p != null && c == progCtx) return p
            progCtx = c; return Program(CharacterStudio.VS, CharacterStudio.FS, "actor").also { prog = it }
        }

        /** the skeleton of a character as it stands in its file, measured from its own skin (off the GL thread) */
        fun bodyOf(d: ChrData, l: Look): BodyPose {
            val rig = BodyRig(Array(d.joints.size) { d.joints[it].name }, IntArray(d.joints.size) { d.joints[it].parent }, FloatArray(d.joints.size * 3) { d.joints[it / 3].rest[12 + it % 3] })
            for (p in d.parts) if (p.kind == ChrData.SKIN_BODY || p.kind == ChrData.RB_BODY) rig.measure(p.verts, p.nVerts)
            for (p in d.parts) if (p.kind == ChrData.SKIN_BODY || p.kind == ChrData.RB_BODY || p.kind == 7) rig.measureFront(p.verts, p.nVerts)
            for (p in d.parts) when (p.kind) { ChrData.SKIN_BODY, ChrData.RB_BODY, ChrData.TOP, ChrData.BOTTOM, ChrData.OUTFIT -> { rig.measureTrunk(p.verts, p.nVerts); rig.measureLimbs(p.verts, p.nVerts) }; ChrData.SKIN_FACE, ChrData.RB_HEAD -> rig.measureHead(p.verts, p.nVerts) }
            rig.pad = if (l.build >= 0f) l.build * 0.028f else l.build * 0.014f
            return BodyPose(rig).also { it.phase = (l.preset.hashCode() and 1023) * 0.01f }
        }
        private fun load(ctx: Context, l: Look): Loaded {
            val d = ChrData.loadLook(ctx, l, true); val b = bodyOf(d, l); d.clips.clear()            // (the idle of the character page: megabytes a person nobody here plays)
            val far = Array(d.parts.size) { i ->
                val p = d.parts[i]
                if (p.nIdx < 1500) null else {
                    val ix = p.idx.duplicate().order(ByteOrder.nativeOrder())
                    val a = BodyLod.thin(p.verts, p.nVerts, IntArray(p.nIdx) { if (p.idx32) ix.getInt(it * 4) else ix.getShort(it * 2).toInt() and 0xffff }, 0.028f)
                    if (a.isEmpty() || a.size > p.nIdx * 0.8f) null else ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().also { b -> b.put(a); b.flip() }
                }
            }
            return Loaded(d, b, far)
        }
    }
}
