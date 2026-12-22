// The people of a taxi call, on foot and aboard: one skinned character each (the same MetaHuman / Rocketbox files as
// the player, with their own random looks), posed every frame by the Poser's IK. The .chr files carry no walking or
// sitting clip, so the pose is built from targets: a walking cycle (feet swinging and lifting, arms the other way,
// the body bobbing), standing, hands on the pram's handle, the camera at the eye, and sitting with hands on the knees.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

class Passengers(private val ctx: Context) {
    companion object { /** the taxi cabin's ceiling, world height (the roof's crown 1.66-1.72 less its thickness and a hand) */ const val CEILING = 1.58f
        /** the canvas over the cockpit, its underside */ const val CANVAS = 1.80f }
    private class Actor(val m: TaxiShift.Member) {
        var load: Future<ChrData>? = null
        var model: ChrModel? = null; var poser: Poser? = null; var pose = FloatArray(0)
        val model4 = FloatArray(16)
        var ready = false
        var hairTop = 0f; /** the top of the head as it is held now (the head's joint is at the base of the skull) */ var crown = 0f
        /** extra stoop (0..1.5) worked out so the head stays under the cabin's ceiling, whoever is this tall */
        var duck = 0f
        var lastSeen = 0
    }
    private val skin by lazy { Program(CharacterStudio.VS, CharacterStudio.FS, "passengers") }
    private var boneTex = 0
    private val boneBuf: FloatBuffer = ByteBuffer.allocateDirect(CharacterStudio.MAXJ * 48).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "passengers").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val actors = ArrayList<Actor>()
    val props = Props()
    private var broken = false

    /** a prop to draw this frame: mesh and its model matrix */
    class Item(val mesh: Mesh, val model: FloatArray, val aboard: Boolean)
    val items = ArrayList<Item>()
    private val pool = ArrayList<FloatArray>()
    private fun mat(): FloatArray = if (pool.isEmpty()) FloatArray(16) else pool.removeAt(pool.size - 1)

    private fun ensureTex() {
        if (boneTex != 0) return
        val a = IntArray(1); glGenTextures(1, a, 0); boneTex = a[0]
        glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, CharacterStudio.MAXJ * 3, 1, 0, GL_RGBA, GL_FLOAT, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    private fun clearItems() {
        for (item in items) pool.add(item.model)
        items.clear()
    }

    fun clear() { for (a in actors) { a.load?.cancel(true); a.model?.release() }; actors.clear(); clearItems() }

    // Walking logic knows yaw and horizontal position. Apply the hull's remaining
    // pitch, roll and heave at draw time, without compounding transforms on pause.
    private val frame = FloatArray(16)
    private val drawModel = FloatArray(16)
    private var originX = 0f; private var originY = 0f
    fun hullFrame(hull: FloatArray, x: Float, y: Float, heading: Float) {
        originX = x; originY = y
        val c = cos(heading); val s = sin(heading)
        for (i in 0..2) {
            frame[i] = hull[i]*c - hull[4+i]*s
            frame[4+i] = hull[i]*s + hull[4+i]*c
            frame[8+i] = hull[8+i]
            frame[12+i] = hull[12+i]
        }
        frame[15] = hull[15]
    }

    fun modelFor(src: FloatArray, aboard: Boolean): FloatArray {
        if (!aboard || frame[15] == 0f) return src
        for (j in 0..12 step 4) {
            val x = if (j == 12) src[j]-originX else src[j]
            val y = if (j == 12) src[j+1]-originY else src[j+1]
            for (i in 0..2) drawModel[j+i] = frame[i]*x + frame[4+i]*y + frame[8+i]*src[j+2] +
                (if (j == 12) frame[12+i] else 0f)
        }
        drawModel[15] = 1f
        return drawModel
    }
    fun release() { clear(); items.clear() }
    fun dropContext() { for (a in actors) a.load?.cancel(true); worker.shutdownNow() }

    /** the world's frame of a boat pose (for the people sitting on it: they are placed in the world by TaxiShift) */
    fun update(shift: TaxiShift, dt: Float, time: Float) {
        if (broken) return
        // the actors follow the group (a new group = new people)
        val group = shift.group
        if (actors.size != group.size || actors.indices.any { actors[it].m !== group[it] }) {
            clear()
            for (m in group) actors.add(Actor(m))
        }
        clearItems()
        for (a in actors) {
            if (a.load == null && a.model == null) { val look = a.m.look; a.load = worker.submit<ChrData> { ChrData.loadLook(ctx, look, true) } }
            val f = a.load
            if (f != null && f.isDone) {
                a.load = null
                try { val d = f.get(); a.model = ChrModel(d); a.poser = Poser(d); a.pose = FloatArray(d.joints.size * 12); a.model?.applyFace(a.m.look.faceWeights()) }
                catch (e: Exception) { android.util.Log.e("Venice", "passenger load", e); broken = true; return }
            }
            val ps = a.poser ?: continue
            if (!ps.ok || a.m.gone) { a.ready = false; continue }
            pose(a, ps, dt, time)
            // the cabin's ceiling (inside the roof, 1.66 m over the water; the sole at 0.25): a tall person bends further
            // walking in, slumps a little lower in the seat - the head never goes through it. Twice, to settle the fit
            // (and under the canvas over the cockpit, on the way to the cabin's door)
            val roof = if (a.m.inCabin) CEILING else if (a.m.aboard && a.m.localX < TaxiShift.BOARD_X - 0.12f) CANVAS else 0f
            if (roof > 0f) {
                for (it in 0 until 5) {
                    val over = headTop(a) - roof
                    if (over <= 0f) break
                    a.duck = (a.duck + over / max(0.5f, a.m.look.height * a.m.scale) * 2.6f).coerceAtMost(1.5f)
                    pose(a, ps, 0f, time)
                }
                if (headTop(a) < roof - 0.06f) a.duck = max(0f, a.duck - dt * 0.4f)
            } else a.duck = max(0f, a.duck - dt * 1.2f)
        }
        // the pram and the other things held
        val pr = shift.pram
        if (pr.shown) { val m = mat(); place(m, pr.x, pr.y, pr.z, pr.yaw, 1f); items.add(Item(props.pram, m, group.any { it.spec.carry == TaxiTalk.Carry.STROLLER && it.aboard })) }
        for (a in actors) {
            val m = a.m; if (m.gone) continue
            when (m.spec.carry) {
                TaxiTalk.Carry.CART -> {
                    // the cart rolls beside and a little ahead of the hand, until they sit (then it is at their feet)
                    val sit = m.anim == TaxiShift.Anim.SIT
                    val fx = cos(m.yaw); val fy = sin(m.yaw)
                    val mm = mat()
                    if (sit) place(mm, m.x + fx * 0.5f, m.y + fy * 0.5f, m.z - 0.46f, m.yaw, 1f) else place(mm, m.x + fx * 0.62f, m.y + fy * 0.62f, m.z, m.yaw, 1f)
                    items.add(Item(props.cart, mm, m.aboard))
                }
                TaxiTalk.Carry.CAMERA -> if (m.anim == TaxiShift.Anim.PHOTO) {
                    val mm = mat(); place(mm, m.x + cos(m.yaw) * 0.32f, m.y + sin(m.yaw) * 0.32f, m.z + 1.5f * m.scale, m.yaw, 1f); items.add(Item(props.camera, mm, m.aboard))
                }
                TaxiTalk.Carry.BAG -> {
                    val mm = mat(); val px = -sin(m.yaw) * 0.26f; val py = cos(m.yaw) * 0.26f
                    place(mm, m.x + px, m.y + py, m.z + (if (m.anim == TaxiShift.Anim.SIT) 0.1f else 0.85f * m.scale), m.yaw, 1f); items.add(Item(props.bag, mm, m.aboard))
                }
                else -> {}
            }
        }
    }

    /** the top of the hair, in the world (the model is scaled by the person's height) */
    private fun headTop(a: Actor): Float = a.model4[14] + a.crown * a.model4[10]
    private fun place(out: FloatArray, x: Float, y: Float, z: Float, yaw: Float, s: Float) {
        val c = cos(yaw) * s; val sn = sin(yaw) * s
        out.fill(0f); out[0] = c; out[1] = sn; out[4] = -sn; out[5] = c; out[10] = s; out[12] = x; out[13] = y; out[14] = z; out[15] = 1f
    }

    private fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    private fun pose(a: Actor, ps: Poser, dt: Float, time: Float) {
        val m = a.m; val h = a.m.look.height * m.scale
        val pz = ps.restPelvisZ; val fz = ps.restFootZ; val fx = ps.restFootX
        val sit = m.anim == TaxiShift.Anim.SIT
        var seatPelvis = pz
        val feet = arrayOf(v(fx, 0f, fz), v(-fx, 0f, fz)); val grips = arrayOf(v(0.2f, 0f, pz - 0.08f), v(-0.2f, 0f, pz - 0.08f))
        var yawH = 0f; var pitchH = 0f; var lean = 0f; var bob = 0f; var sway = 0f
        val ph = m.gait * PI.toFloat()
        val pushing = m.spec.carry == TaxiTalk.Carry.STROLLER || m.spec.carry == TaxiTalk.Carry.CART
        // bent down: the pelvis lowered (knees bending, the feet stay on the floor), the back leaning forward, the
        // head bowed - under the cabin roof and through its doors. Eased by TaxiShift along each step.
        val cr = (m.crouch + a.duck).coerceIn(0f, 1f)
        val slump = (m.crouch + a.duck - 1f).coerceIn(0f, 0.5f) + (if (sit) a.duck else 0f)
        val crouchPelvis = pz * (1f - 0.5f * cr)
        when {
            sit -> {
                // pelvis on the seat (0.46 m over the floor, in model units), thighs level, feet flat in front of the
                // knees: lowered into it over a second from the stoop it arrived in, with a little settle at the end
                val k = m.sitT.coerceIn(0f, 1f); val e = 1f - (1f - k) * (1f - k) * (1f - k)
                val settle = sin(PI.toFloat() * ((k - 0.7f) / 0.3f).coerceIn(0f, 1f)) * 0.012f
                seatPelvis = crouchPelvis + (0.46f / h - crouchPelvis) * e - settle - 0.05f * slump.coerceAtMost(1f)
                feet[0] = v(fx * 0.9f, -0.40f * e - 0.06f, fz); feet[1] = v(-fx * 0.9f, -0.40f * e - 0.06f, fz)
                grips[0] = v(0.17f, -0.24f, seatPelvis + 0.10f); grips[1] = v(-0.17f, -0.24f, seatPelvis + 0.10f)
                yawH = sin(time * 0.35f + m.seat * 2f) * 0.25f * e * (1f - 0.6f * slump.coerceAtMost(1f)); pitchH = 0.04f + 0.25f * (1f - e) * cr + 0.25f * slump; lean = 0.05f + 0.5f * (1f - e) * cr + 0.35f * slump
            }
            m.anim == TaxiShift.Anim.WALK -> {
                val sw = sin(ph); val sw2 = sin(ph + PI.toFloat())
                val stride = 0.30f / max(0.7f, h) * (1f - 0.4f * cr)
                // a foot lifts only while it swings forward (heel up, knee bending, toe clearing the ground) and is
                // planted flat the rest of the stride; the body is lowest as a heel strikes, highest over the planted
                // foot, and sways a little over it
                fun lift(q: Float): Float { val c = cos(q); return if (c > 0f) sin(PI.toFloat() * c.coerceIn(0f, 1f)).let { 0.06f + 0.07f * it } * c else 0f }
                feet[0] = v(fx, -sw * stride, fz + lift(ph) * (1f - 0.3f * cr)); feet[1] = v(-fx, -sw2 * stride, fz + lift(ph + PI.toFloat()) * (1f - 0.3f * cr))
                bob = (0.5f - 0.5f * cos(2f * ph)) * 0.022f * (1f - 0.5f * cr)
                seatPelvis = crouchPelvis
                sway = sin(ph) * 0.018f * (1f - 0.5f * cr)
                if (pushing) { grips[0] = v(0.14f, -0.55f, pz + 0.05f); grips[1] = v(-0.14f, -0.55f, pz + 0.05f) }
                else if (cr > 0.2f) {
                    // ducking along: hands out in front, one towards the roof edge / door frame, the other low for balance
                    grips[0] = v(0.24f, -0.30f, crouchPelvis + 0.18f + 0.06f * sw); grips[1] = v(-0.22f, -0.22f, crouchPelvis + 0.02f - 0.05f * sw)
                } else {
                    // arms swinging against the legs, a little out and forward on the forward swing
                    grips[0] = v(0.23f, sw2 * 0.24f - 0.03f, pz - 0.10f + max(0f, -sw2) * 0.03f); grips[1] = v(-0.23f, sw * 0.24f - 0.03f, pz - 0.10f + max(0f, -sw) * 0.03f)
                }
                // the head: steady over the stride with a small counter-sway, glancing down at the step when ducking
                yawH = sin(ph) * 0.06f + sin(time * 0.7f + m.seat) * 0.12f * (1f - cr)
                pitchH = 0.05f + 0.5f * cr
                lean = (if (pushing) 0.10f else 0.05f) + 0.85f * cr + 0.4f * slump
            }
            m.anim == TaxiShift.Anim.PHOTO -> {
                // the camera at the eye, the head back a little; the free weight on one foot
                grips[0] = v(0.07f, -0.34f, ps.restHeadZ - 0.07f); grips[1] = v(-0.07f, -0.34f, ps.restHeadZ - 0.07f)
                feet[0] = v(fx, -0.10f, fz); pitchH = -0.1f; yawH = sin(time * 0.6f) * 0.3f
            }
            else -> {
                seatPelvis = crouchPelvis
                if (pushing) { grips[0] = v(0.14f, -0.55f, pz + 0.05f); grips[1] = v(-0.14f, -0.55f, pz + 0.05f); lean = 0.1f }
                // waiting: weight shifting, the head looking about (at the boat coming in, along the quay)
                yawH = sin(time * 0.5f + m.seat * 1.7f) * 0.35f; pitchH = sin(time * 0.31f + m.seat) * 0.05f
                lean += 0.6f * cr + 0.4f * slump
                bob = sin(time * 0.9f + m.seat) * 0.004f
            }
        }
        val seat = v(sway, 0f, seatPelvis + bob)
        ps.seated(seat, grips, feet, yawH, pitchH, lean, 0.35f, a.pose)
        // model: where the person stands (a seated one: the floor under the seat is 0.46 m below the pelvis)
        val oz = if (sit) m.z - 0.46f else m.z
        val c = cos(m.yaw + PI.toFloat() / 2f) * h; val s = sin(m.yaw + PI.toFloat() / 2f) * h
        val q = a.model4; q.fill(0f)
        q[0] = c; q[1] = s; q[4] = -s; q[5] = c; q[10] = h; q[12] = m.x; q[13] = m.y; q[14] = oz; q[15] = 1f
        a.hairTop = ps.headPos[2] + 0.1f
        a.crown = ps.headPos[2] + 0.08f * sqrt(max(0f, 1f - ps.headFwd[2] * ps.headFwd[2])) + 0.13f
        a.ready = true
    }

    /** draws every posed person lit by the sun (call with the camera's matrices already known) */
    fun draw(vp: FloatArray, sunDir: FloatArray, sunCol: FloatArray, skyAmb: FloatArray, cam: FloatArray, k: Float) {
        if (broken) return
        var any = false
        for (a in actors) if (a.ready && a.model != null) { any = true; break }
        if (!any) return
        try {
            ensureTex()
            skin.use(); skin.i("uBones", 3)
            skin.mat4("uVP", vp); skin.vec3("uCam", cam[0], cam[1], cam[2])
            skin.f("uK", k); skin.f("uWorld", 1f)
            skin.vec3("uSunDir", sunDir); skin.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); skin.vec3("uSkyAmb", skyAmb[0], skyAmb[1], skyAmb[2])
            for (a in actors) {
                val mdl = a.model ?: continue
                if (!a.ready) continue
                val look = a.m.look
                boneBuf.clear(); boneBuf.put(a.pose, 0, min(a.pose.size, CharacterStudio.MAXJ * 12)); boneBuf.flip()
                glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, boneTex)
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, boneBuf.limit() / 4, 1, GL_RGBA, GL_FLOAT, boneBuf)
                skin.mat4("uModel", modelFor(a.model4, a.m.aboard))
                skin.f("uBuild", if (look.build >= 0f) look.build * 0.028f else look.build * 0.014f)
                skin.f("uHairTop", a.hairTop)
                ChrDraw.parts(skin, mdl, look, false, null)
            }
            glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, 0); glActiveTexture(GL_TEXTURE0)
        } catch (e: Throwable) { android.util.Log.e("Venice", "passengers draw", e); broken = true }
    }
}
