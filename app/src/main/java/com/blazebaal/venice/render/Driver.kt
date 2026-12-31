// The player's character at the helm: seated on the helm seat, both hands on the wheel (turning it with the
// steering), the head turning where the camera looks (not all the way round). In the helm view the camera is
// their eyes. Posed procedurally from the .chr's bind pose, so every preset (MetaHuman or Rocketbox) sits the same.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.core.HelmPose
import com.blazebaal.venice.core.LoadGate
import com.blazebaal.venice.core.Look
import com.blazebaal.venice.core.LookPalette
import com.blazebaal.venice.core.Mat4
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

/** Draws a character's parts with the character program (bones already bound). Shared by the studio and the boat. */
object ChrDraw {
    val NO_KIT = FloatArray(12)
    fun isHead(kind: Int) = kind == ChrData.SKIN_FACE || kind == ChrData.TEETH || kind == ChrData.EYE || kind == ChrData.LASH ||
        kind == ChrData.HAIR || kind == ChrData.RB_HEAD || kind == ChrData.RB_HAIR

    fun parts(skin: Program, m: ChrModel, look: Look, noHead: Boolean, hairWind: FloatArray? = null, far: Boolean = false) {
        skin.i("uTex", 0); skin.i("uTex2", 1); skin.i("uMask", 2)
        val mh = look.p.metahuman
        val skinOn = look.skin >= 0f
        val target = if (skinOn) LookPalette.skinAt(look.skin) else floatArrayOf(0f, 0f, 0f)
        fun cloth(idx: Int) = if (idx >= 0) LookPalette.rgb(LookPalette.cloth[idx]) else null
        fun hairCol(idx: Int) = if (idx >= 0) LookPalette.rgb(LookPalette.hair[idx]) else null
        // beard and moustache follow the hair colour until the player gives them their own
        val beardCol = hairCol(if (look.beardColour >= 0) look.beardColour else look.hair)
        val shoeDefault = when (look.shoeStyle) { 1 -> 0x6B4A35; 2 -> 0x2A1D16; 3 -> 0xC8B08A; else -> 0xF1F1EE }
        val shoeCol = cloth(look.shoeColour) ?: LookPalette.rgb(shoeDefault)
        val outfit = look.topGarment > 0 && com.blazebaal.venice.core.Wardrobe.top.getOrNull(look.topGarment - 1)?.slot == "outfit" ||
            look.bottomGarment > 0 && com.blazebaal.venice.core.Wardrobe.bottom.getOrNull(look.bottomGarment - 1)?.slot == "outfit"
        /** pass: 0 the part itself, 1 sleeves redrawn from the body, 2 trouser legs from the body, 3 a jacket's inner shirt */
        fun bindPart(gp: ChrModel.GpuPart, pass: Int = 0) {
            val p = gp.p
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, m.tex(p.tex))
            glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, if (p.tex2.isNotEmpty()) m.tex(p.tex2) else 0)
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, if (p.mask.isNotEmpty()) m.tex(p.mask) else 0)
            val kind = when (pass) { 1, 3 -> ChrData.TOP; 2 -> ChrData.BOTTOM; else -> p.kind }
            skin.i("uKind", kind); skin.f("uHasOrm", if (p.tex2.isNotEmpty()) 1f else 0f); skin.f("uHasMask", if (p.mask.isNotEmpty()) 1f else 0f)
            glUniform4f(skin.loc("uBase"), p.params[0], p.params[1], p.params[2], p.params[3])
            val col: FloatArray? = when {
                pass == 1 -> cloth(look.top)
                pass == 2 -> cloth(look.bottom)
                pass == 3 -> LookPalette.rgb(LookPalette.cloth[1])          // the shirt under an open jacket
                p.kind == ChrData.SKIN_FACE || p.kind == ChrData.SKIN_BODY || p.kind == ChrData.RB_BODY || p.kind == ChrData.RB_HEAD ->
                    if (skinOn) target else null
                p.kind == ChrData.HAIR -> if (p.role == ChrData.ROLE_HAIR) hairCol(look.hair) else beardCol
                p.kind == ChrData.RB_HAIR -> hairCol(look.hair)
                p.kind == ChrData.EYE -> if (look.eyes >= 0) LookPalette.rgb(LookPalette.eyes[look.eyes]) else null
                p.kind == ChrData.TOP || p.kind == ChrData.OUTFIT -> cloth(look.top)
                p.kind == ChrData.BOTTOM -> cloth(look.bottom)
                p.kind == ChrData.SHOES -> if (p.garment && look.shoeColour < 0) null else shoeCol
                else -> null
            }
            if (col != null) glUniform4f(skin.loc("uTint"), col[0], col[1], col[2], 1f) else glUniform4f(skin.loc("uTint"), 0f, 0f, 0f, 0f)
            glUniform4f(skin.loc("uBase2"), p.params[4], p.params[5], p.params[6], 0f)
            if ((p.kind == ChrData.HAIR || p.kind == ChrData.RB_HAIR) && p.role != ChrData.ROLE_BEARD && p.role != ChrData.ROLE_MUSTACHE && hairWind != null)
                glUniform4f(skin.loc("uHairWind"), hairWind[0], hairWind[1], hairWind[2], hairWind[3])
            else glUniform4f(skin.loc("uHairWind"), 0f, 0f, 0f, 0f)
            if (p.kind == ChrData.RB_HEAD && look.hair >= 0) { val h = LookPalette.rgb(LookPalette.hair[look.hair]); glUniform4f(skin.loc("uTint2"), h[0], h[1], h[2], 1f) }
            else glUniform4f(skin.loc("uTint2"), 0f, 0f, 0f, 0f)
            // the clothing styles, for the shader's cuts and patterns (off for Rocketbox and pack garments)
            if (mh) glUniform4f(skin.loc("uStyle"), look.topStyle.toFloat(), look.bottomStyle.toFloat(), look.topPattern.toFloat(), look.bottomPattern.toFloat())
            else glUniform4f(skin.loc("uStyle"), -1f, -1f, 0f, 0f)
            skin.f("uClothPass", pass.toFloat()); skin.f("uNoCut", if (p.role == 4) 1f else 0f); skin.f("uGarment", if (p.garment) 1f else 0f)
            skin.f("uShoeStyle", look.shoeStyle.toFloat())
            glUniform4f(skin.loc("uMetrics"), m.metrics[0], m.metrics[1], m.metrics[2], m.metrics[3])
            skin.f("uInflate", when {
                pass == 1 -> if (look.topStyle == 3) 0.012f else if (look.topPattern >= com.blazebaal.venice.core.ClothStyles.POLICE_SHIRT) 0.011f else 0.007f
                pass == 2 -> if (look.bottomStyle == 3) 0.0035f else 0.009f
                pass == 3 -> 0f
                p.kind == ChrData.TOP && !p.garment -> when (look.topStyle) { 3 -> 0.014f; 4 -> 0.012f; 5 -> 0.004f; else -> 0f }
                p.garment -> when (p.kind) { ChrData.SHOES -> 0f; ChrData.TOP, ChrData.OUTFIT -> 0.007f; else -> 0.003f }  // layer separation: tops proud of bottoms, plus motion headroom (shoes have theirs in their shape)
                else -> 0f
            })
            if (p.twoSided) glDisable(GL_CULL_FACE) else { glEnable(GL_CULL_FACE); glCullFace(GL_BACK) }
            glBindVertexArray(gp.vao)
        }
        fun drawPart(gp: ChrModel.GpuPart) {
            if (far && gp.farN > 0) {
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gp.farIbo); glDrawElements(GL_TRIANGLES, gp.farN, GL_UNSIGNED_INT, 0)
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gp.ibo)                     // the VAO remembers it
            } else glDrawElements(GL_TRIANGLES, gp.p.nIdx, if (gp.p.idx32) GL_UNSIGNED_INT else GL_UNSIGNED_SHORT, 0)
        }
        fun shown(gp: ChrModel.GpuPart) = !(noHead && isHead(gp.p.kind)) && !(far && (gp.p.kind == ChrData.LASH || gp.p.kind == ChrData.TEETH))
        glFrontFace(GL_CCW)
        skin.f("uCut", 0f); skin.f("uPass", 0f)
        // a jacket's inner shirt first, then everything opaque, then the cloth redrawn over arms and legs
        if (mh && look.topStyle == 4 && look.topGarment == 0)
            for (gp in m.parts) if (shown(gp) && gp.p.kind == ChrData.TOP && !gp.p.garment) { bindPart(gp, 3); drawPart(gp) }
        for (gp in m.parts) if (shown(gp) && !gp.p.blend && !gp.p.alphaTest) { bindPart(gp); drawPart(gp) }
        if (mh) {
            val body = m.parts.firstOrNull { it.p.kind == ChrData.SKIN_BODY }
            if (body != null && shown(body)) {
                if (look.topStyle >= 2 && look.topGarment == 0 && !outfit) { bindPart(body, 1); drawPart(body) }
                if (look.bottomStyle in 1..3 && look.bottomGarment == 0 && !outfit) { bindPart(body, 2); drawPart(body) }
            }
        }
        for (gp in m.parts) if (shown(gp) && gp.p.alphaTest) { bindPart(gp); skin.f("uCut", 0.5f); skin.f("uPass", 0f); drawPart(gp) }
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        for (gp in m.parts) if (shown(gp) && gp.p.blend) { bindPart(gp); skin.f("uCut", 0.02f); skin.f("uPass", if (gp.p.alphaTest) 1f else 0f); drawPart(gp) }
        glDepthMask(true); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
        glBindVertexArray(0)
        for (u in 0..3) { glActiveTexture(GL_TEXTURE0 + u); glBindTexture(GL_TEXTURE_2D, 0) }
        glActiveTexture(GL_TEXTURE0)
    }
}

/**
 * The player's character on their boat. Loads the saved look's preset on a worker thread (half-size pictures: it
 * is never seen closer than the helm), poses it at the helm every frame and draws it lit by the sun.
 */
class Driver(private val ctx: Context) {
    private val skin = Program(CharacterStudio.VS, CharacterStudio.FS, "driver")
    private val boneTex: Int
    private val boneBuf: FloatBuffer = ByteBuffer.allocateDirect(CharacterStudio.MAXJ * 48).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "driver").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private var loading: Future<Triple<ChrData, com.blazebaal.venice.core.HelmGun?, HelmPose?>>? = null
    private val gate = LoadGate<Look>()   // coalesced latest look, no stale queue, no failed-load retry loop
    private var model: ChrModel? = null
    private var helmBody: HelmPose? = null
    private var pose = FloatArray(0)
    var look = Look(); private set
    /** the eyes this frame (world), for the helm view; NaN when there is no one */
    val eye = floatArrayOf(Float.NaN, 0f, 0f)
    private var yawS = 0f; private var pitchS = 0f

    init {
        val a = IntArray(1); glGenTextures(1, a, 0); boneTex = a[0]
        glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, CharacterStudio.MAXJ * 3, 1, 0, GL_RGBA, GL_FLOAT, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    val ready get() = model != null && helmBody?.body?.rig?.ok == true

    /** the look to show (a saved code); empty = nobody at the helm */
    fun want(code: String) {
        val l = if (code.isEmpty()) null else Look.decode(code)
        if (l == null) { release(); return }
        look = l
        if (gate.want(l.modelKey(), l))
            loading = worker.submit<Triple<ChrData, com.blazebaal.venice.core.HelmGun?, HelmPose?>> { val d = ChrData.loadLook(ctx, l, true); val b = try { Actor.bodyOf(d, l).takeIf { it.rig.ok } } catch (e: Exception) { null }; Triple(d, b?.let { com.blazebaal.venice.core.HelmGun(it) }, b?.let { HelmPose(com.blazebaal.venice.core.BodyPose(it.rig).also { q -> q.phase = it.phase }) }) }
    }

    private fun poll() {
        val f = loading ?: return
        if (!f.isDone) return
        loading = null
        val d = try { f.get() } catch (e: Exception) { android.util.Log.e("Venice", "driver load", e); null }
            catch (e: OutOfMemoryError) { android.util.Log.e("Venice", "driver load OOM", e); null }
        if (d != null) { model?.release(); model = ChrModel(d.first); helmBody = d.third; pose = FloatArray(d.first.joints.size * 12); gun = d.second }
        gate.finished(d != null)?.let { (_, q) -> want(q.encode()) }
    }

    fun release() { flickFail(); loading?.cancel(true); loading = null; gate.reset(); model?.release(); model = null; helmBody = null; gun = null; eye[0] = Float.NaN; posed = false }
    /** its body is being read */ val reading get() = loading != null
    fun shutdown() { release(); worker.shutdownNow() }
    fun dropContext() { loading?.cancel(true); worker.shutdownNow() }

    // ---- the helm, in the boat's own frame (metres; x forward, y to port, z up), from tools/blender/build_boat.py:
    // mesh (x, y, z) -> ((x * KX - MESH_CX) * SCALE, y * KY * SCALE, z * SCALE) for x > 0
    /** in a taxi (the Lavori shift and its preview) the helm is the taxi's, in the boat's own metres */
    var taxi = false
    /** a bought boat's own helm (core/Helms, boat metres): its seat, its wheel or tiller, its feet. Null: the starter's
     *  (or the taxi's) as before */
    var helm: com.blazebaal.venice.core.Helms.Helm? = null
    /** somebody being chased: how far they crouch behind the wheel (0..1), and hold both hands up (0..1) */
    var duck = 0f; var handsUp = 0f
    /** the start in progress: what it is, seconds since the request (-1 none), on or off, the engine running before */
    private var startT = -1f; private var startOn = true; private var startRunning = false
    private var startDef: com.blazebaal.venice.core.Helms.Start? = null
    fun startEngine(def: com.blazebaal.venice.core.Helms.Start, on: Boolean) { startDef = def; startOn = on; startRunning = !on; flickFail(); startT = 0f }
    // ---- a switch flicked: the hand leaves the wheel, the finger pushes the lever up or down, the hand comes back
    private var flickT = -1f; private val flickP = FloatArray(3); private val flickN = FloatArray(3); private val flickU = FloatArray(3); private var flickSide = 1; private var flickUp = 1f; private var flickHit: (() -> Unit)? = null; private var flickHold = 0f
    private var flickGo = FLICK_GO
    val busy get() = flickT >= 0f || startT >= 0f
    /** [p] the lever (boat frame), [n] out of its panel, [u] the panel's up; [up]: pushed up (on); [hold] s kept there;
     *  [hit] when the finger gets there. False: the hands are busy, or there is no one */
    fun flick(p: FloatArray, n: FloatArray, u: FloatArray, up: Boolean, hold: Float = 0f, go: Float = FLICK_GO, hit: () -> Unit): Boolean {
        if (busy || !ready || !posed) return false
        p.copyInto(flickP); n.copyInto(flickN); u.copyInto(flickU); flickUp = if (up) 1f else -1f; flickHold = hold; flickGo = go; flickHit = hit; flickT = 0f
        flickSide = if (helm?.tiller != null) 0 else if (p[1] > (helm?.wheel?.get(1) ?: if (taxi) TAXI_WHEEL[1] else 0f) + 0.10f) 0 else 1
        return true
    }
    private fun flickFail() { flickT = -1f; flickHit?.let { flickHit = null; it() } }
    /** a pistol in the right hand, the left still on the wheel (core/HelmGun): what is asked of it is set before [update]; null until somebody is there */
    var gun: com.blazebaal.venice.core.HelmGun? = null; private set
    /** the frame of the boat [update] had last: the gun's own is in it */ val frameNow = FloatArray(16)
    private val goal = com.blazebaal.venice.core.Helms.Goal()
    private val metric get() = taxi || helm != null
    private fun bx(x: Float) = if (metric) x else (x * Boat.KX - Boat.MESH_CX) * Boat.SCALE
    private fun by(y: Float) = if (metric) y else y * Boat.KY * Boat.SCALE
    private fun bz(z: Float) = if (metric) z else z * Boat.SCALE
    /** where the person sits: the front half of the helm cushion, in line with the wheel (the taxi: its helm seat) */
    private val seatRun = floatArrayOf(((1.36f * Boat.KX - Boat.MESH_CX) * Boat.SCALE), WHEEL_Y * Boat.KY * Boat.SCALE, 0.49f * Boat.SCALE)
    private val seatB get() = helm?.seat ?: if (taxi) TAXI_SEAT else seatRun
    private val wX get() = helm?.wheel?.get(0) ?: if (taxi) TAXI_WHEEL[0] else WHEEL_X
    private val wY get() = helm?.wheel?.get(1) ?: if (taxi) TAXI_WHEEL[1] else WHEEL_Y
    private val wZ get() = helm?.wheel?.get(2) ?: if (taxi) TAXI_WHEEL[2] else WHEEL_Z
    private val wR get() = helm?.wheel?.get(3) ?: if (taxi) TAXI_WHEEL[3] else WHEEL_R
    // the wheel's 'up' and its axis towards the driver (the bought hulls lean theirs the other way)
    private val upX get() = helm?.up?.get(0) ?: DASH_X
    private val upZ get() = helm?.up?.get(1) ?: DASH_Z
    private val twX get() = helm?.toward?.get(0) ?: NX
    private val twZ get() = helm?.toward?.get(1) ?: NZ

    private val seatWas = FloatArray(3) { Float.NaN }
    private var wheelFor: com.blazebaal.venice.core.Helms.Helm? = null; private var wheelTaxi = false; private var wheelIs: com.blazebaal.venice.core.HelmHands.Wheel? = HelmPose.STARTER
    /** the eyes in the model's space */ private val eyeM = FloatArray(3)
    /** [pose] out of the body's own space (its root on the floor, turned its way) into the model's: the seat, facing the bow */
    private fun turnTo(b: com.blazebaal.venice.core.BodyPose, h: Float) {
        val c = cos(b.yaw); val s = sin(b.yaw); val ox = (b.y - seatB[1]) / h; val oy = -(b.x - seatB[0]) / h; val oz = (b.z - seatB[2]) / h; val e = b.eye
        for (j in 0 until pose.size / 12) { val q = j * 12; for (k in 0..3) { val u = pose[q + k]; val v = pose[q + 4 + k]; pose[q + k] = c * u - s * v; pose[q + 4 + k] = s * u + c * v }; pose[q + 3] += ox; pose[q + 7] += oy; pose[q + 11] += oz }
        eyeM[0] = c * e[0] - s * e[1] + ox; eyeM[1] = s * e[0] + c * e[1] + oy; eyeM[2] = e[2] + oz
    }
    private val model4 = FloatArray(16)
    /**
     * Poses (call before the camera is placed). [frame] the boat's frame (world from boat, no mesh scale); [wheel]
     * the wheel's turn (radians, + = anticlockwise as the driver sees it); [lookYaw] / [lookPitch] where the camera
     * looks relative to the bow (radians; pitch + = down).
     */
    fun update(frame: FloatArray, wheel: Float, lookYaw: Float, lookPitch: Float, dt: Float, speed: Float = 0f, visible: Boolean = true) {
        poll()
        if (!visible) return                       // out of view: keep the last pose, skip the work
        val m = model ?: return; val ps = helmBody ?: return
        if (!ps.body.rig.ok) return
        if (m.data.id == look.preset) m.applyFace(look.faceWeights())
        val h = look.height
        // the head follows the camera, but a person can't look straight behind: about 115 deg each way at most
        val yawT = lookYaw.coerceIn(-2.0f, 2.0f); val pitchT = lookPitch.coerceIn(-0.75f, 0.75f)
        val kk = 1f - exp(-dt * 12f)
        yawS += (yawT - yawS) * kk; pitchS += (pitchT - pitchS) * kk
        // the engine's start: the hand leaves the wheel (or the tiller), goes to the key / button / cord and works it on the same timeline as the parts (core/Helms), then comes back
        val sd = startDef; ps.reach = 0.28f
        if (startT >= 0f && sd != null) { startT += dt; if (startT > sd.duration(startOn)) { startT = -1f; ps.works(null, 0) } else ps.works(com.blazebaal.venice.core.Helms.goal(sd, startT, startOn, startRunning, goal), sd.hand.coerceIn(0, 1)) } else ps.works(null, 0)
        if (flickT >= 0f) {
            flickT += dt; val a = flickGo; val b = a + 0.10f + flickHold
            if (flickT >= a + 0.05f) flickHit?.let { flickHit = null; it() }
            fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            // the fingertips start on one side of the lever and end on the other
            val k = (sm((flickT - a) / 0.09f) * 2f - 1f) * flickUp * 0.013f; ps.reach = a
            if (flickT < b) { ps.toS = flickSide; ps.roll = 0f; for (i in 0..2) { ps.tip[i] = flickP[i] + flickN[i] * 0.012f + flickU[i] * k; ps.face[i] = flickN[i] } }
            if (flickT > b + 0.26f) flickT = -1f
        }
        val hm = helm; val floor = bz(hm?.feet?.get(1) ?: if (taxi) 0.32f else 0.17f) - 0.09f
        if (hm !== wheelFor || taxi != wheelTaxi) {
            // another boat: they are at its helm at once, not on the way there from the last one's seat with their arms stretched up to a wheel over their head
            val far = kotlin.math.sqrt((seatB[0] - seatWas[0]).pow(2) + (seatB[1] - seatWas[1]).pow(2) + (seatB[2] - seatWas[2]).pow(2)); if (!(far < 0.05f)) ps.body.reset()
            seatB.copyInto(seatWas, 0, 0, 3); wheelFor = hm; wheelTaxi = taxi; wheelIs = if (hm != null) HelmPose.wheelOf(hm) else if (taxi) HelmPose.TAXI else HelmPose.STARTER }
        ps.duck = duck; ps.handsUp = handsUp; ps.lookYaw = yawS; ps.lookPitch = pitchS
        // (a heeling boat: they keep their balance against it)
        ps.update(dt, h, seatB, floor, wheelIs, hm?.tiller, hm?.tillerRoot, wheel, frame[2], frame[6])
        // the skin, from the body's own place to the seat's: the model matrix below stands there, and so does the pistol's arm (core/HelmGun)
        val bd = ps.body; val sk = bd.skin; System.arraycopy(sk, 0, pose, 0, min(sk.size, pose.size)); turnTo(bd, h)
        // ---- model: the boat's frame, to the seat, turned to face the bow, the person's height
        var mm = Mat4.mul(frame, Mat4.translation(seatB[0], seatB[1], seatB[2]))
        mm = Mat4.mul(mm, Mat4.rotZ(PI.toFloat() / 2f))
        val s = Mat4.identity(); s[0] = h; s[5] = h; s[10] = h
        mm = Mat4.mul(mm, s)
        mm.copyInto(model4)
        frame.copyInto(frameNow); val hw = helm?.wheel; val hg = gun
        if (hg != null) { if (hw != null) hg.update(dt, h, seatB, floor, hw, floatArrayOf(upX, upZ), floatArrayOf(twX, twZ), wheel, pose) else hg.up = 0f }
        // the eyes: a little in front of and above the head joint, along the face
        val ex = eyeM[0]; val ey = eyeM[1]; val ez = eyeM[2]
        eye[0] = mm[0] * ex + mm[4] * ey + mm[8] * ez + mm[12]; eye[1] = mm[1] * ex + mm[5] * ey + mm[9] * ez + mm[13]; eye[2] = mm[2] * ex + mm[6] * ey + mm[10] * ez + mm[14]
        // with a pistol up the eyes are those of whoever aims it, on the line of its sights
        if (hg != null && hg.w > 0f && !hg.eye[0].isNaN()) for (i in 0..2) { val v = frame[i] * hg.eye[0] + frame[4 + i] * hg.eye[1] + frame[8 + i] * hg.eye[2] + frame[12 + i]; eye[i] += (v - eye[i]) * hg.w }
        // the air over the boat: the ends of long hair stream back (model space: +Y is aft), more the faster
        time += dt
        val sp = (abs(speed) / 30f).coerceIn(0f, 1f)
        windS += (sp - windS) * (1f - exp(-dt * 2f))
        hairWind[0] = 0f; hairWind[1] = 0.04f + 0.30f * windS; hairWind[2] = 0f; hairWind[3] = time
        hairTop = ez + 0.03f
        posed = true
    }
    private var posed = false
    private var time = 0f; private var windS = 0f
    private val hairWind = FloatArray(4); private var hairTop = 0f

    /** what a police officer wears (core/PoliceKit): the cap's and vest's numbers for the shader, null: nothing */
    var kit: FloatArray? = null
    /** the character on show, for whoever fits something to it */
    val chr: ChrData? get() = if (posed) model?.data else null
    /** where a mesh built in the bind pose goes to hang on joint [j] (world, column-major); false: nobody yet */
    fun jointMatrix(j: Int, out: FloatArray): Boolean { if (!posed || j * 12 + 12 > pose.size) return false; com.blazebaal.venice.core.PoliceKit.joint(model4, pose, j, out); return true }

    private val neckM = FloatArray(16); private val neckP = floatArrayOf(Float.NaN, 0f, 0f)
    private val napeP = floatArrayOf(Float.NaN, 0f, 0f); /** where the neck ends, under the skull */ fun nape(): FloatArray { val r = helmBody?.body?.rig; val j = r?.head ?: -1; if (r == null || j < 0 || !jointMatrix(j, neckM)) { napeP[0] = Float.NaN; return napeP }; for (i in 0..2) napeP[i] = neckM[i] * r.rest[j * 3] + neckM[4 + i] * r.rest[j * 3 + 1] + neckM[8 + i] * r.rest[j * 3 + 2] + neckM[12 + i]; return napeP }
    /** the foot of the neck, world; [0] NaN: nobody yet */
    fun neck(): FloatArray { val r = helmBody?.body?.rig; val j = r?.neck?.firstOrNull() ?: r?.head ?: -1; if (r == null || j < 0 || !jointMatrix(j, neckM)) { neckP[0] = Float.NaN; return neckP }; for (i in 0..2) neckP[i] = neckM[i] * r.rest[j * 3] + neckM[4 + i] * r.rest[j * 3 + 1] + neckM[8 + i] * r.rest[j * 3 + 2] + neckM[12 + i]; return neckP }
    /** the camera is in this body, and it isn't the one looked out of: nothing of it is drawn (nor what it wears: render/PoliceScene.wear) */ var hidden = false; private set
    /** draws the pose of update() lit by the sun. [noHead]: the helm view, the camera is inside the head */
    fun draw(vp: FloatArray, noHead: Boolean, sunDir: FloatArray, sunCol: FloatArray, skyAmb: FloatArray, cam: FloatArray, k: Float) {
        val m = model ?: return
        if (!posed) return
        hidden = !noHead && com.blazebaal.venice.core.NeckView.inside(cam, neck(), eye); if (hidden) return
        boneBuf.clear(); boneBuf.put(pose, 0, min(pose.size, CharacterStudio.MAXJ * 12)); boneBuf.flip()
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, boneBuf.limit() / 4, 1, GL_RGBA, GL_FLOAT, boneBuf)
        skin.use(); skin.i("uBones", 3)
        skin.mat4("uVP", vp); skin.mat4("uModel", model4)
        skin.vec3("uCam", cam[0], cam[1], cam[2])
        skin.f("uBuild", if (look.build >= 0f) look.build * 0.028f else look.build * 0.014f)
        skin.f("uK", k); skin.f("uWorld", 1f)
        skin.vec3("uSunDir", sunDir); skin.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); skin.vec3("uSkyAmb", skyAmb[0], skyAmb[1], skyAmb[2])
        skin.f("uHairTop", hairTop); glUniform4fv(skin.loc("uKit[0]"), 3, kit ?: ChrDraw.NO_KIT, 0)
        ChrDraw.parts(skin, m, look, noHead, hairWind)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, 0); glActiveTexture(GL_TEXTURE0)
    }

    companion object {
        /** the hand's way to a switch (s) */
        const val FLICK_GO = 0.24f
        // the wheel (mesh units, before the hull stretch): see build_console() in build_boat.py
        const val DASH_X = 0.8480f; const val DASH_Z = 0.5300f          // the dash's slope = the wheel's 'up'
        const val NX = -0.5300f; const val NZ = 0.8480f                 // the wheel's axis, towards the driver
        // the boat file has the wheel 13 cm to starboard of the console; it is moved to the console's middle (and the
        // driver with it) when the boat loads - WHEEL_Y_FILE finds it, WHEEL_Y is where it is drawn and held
        const val WHEEL_X = 1.8010f; const val WHEEL_Y = 0f; const val WHEEL_Y_FILE = -0.13f; const val WHEEL_Z = 0.9785f
        const val WHEEL_R = 0.170f
        /** the taxi's helm, boat metres: the seat cushion's top; the wheel's centre and radius */
        // the helm is in the open cockpit ahead of the cabin, to starboard (tools/blender/boats/taxi_geo.py build_helm:
        // seat at XW-0.95, wheel at XW-0.55, y -0.48): there the driver sees out over the windscreen
        val TAXI_SEAT = floatArrayOf(1.0f, -0.48f, 0.87f)
        val TAXI_WHEEL = floatArrayOf(1.40f, -0.48f, 1.0f, 0.20f)
    }
}
