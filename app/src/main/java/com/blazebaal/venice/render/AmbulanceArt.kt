// The player's water ambulance on screen: the hull of tools/blender/jobs/ambulance.py with its doors, wheel, stretcher,
// flashing lamps and whatever the upgrades have added, and everybody of the rescue (core/AmbulanceScene says where they
// are, render/Actor draws them). Meshes and atlas are read on a worker; until they are up the boat isn't drawn at all, which
// is under the black of the shift's start.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.*

class AmbulanceArt(private val ctx: Context) {
    /** the crew's and the others' looks (core/Look codes), set by the job; empty = nobody */
    var meCode = ""; var paraCode = ""; var nurseCode = ""; var patientCode = ""; val otherCodes = arrayOf("", "")
    /** upgrade levels 0..5; the lamps are flashing; the driver's wheel (rad, + anticlockwise) */
    var engine = 0; var medical = 0; var suspension = 0; var flashing = false; var wheel = 0f
    /** the dash draws a wheel whose spokes leave the dials in view (core/Dashes) */
    var ownWheel = true
    /** the scene to draw and the moored boat's place (x, y, heading) it is told in; NaN: nobody ashore */
    /** instead of a scene of the job's: the one that comes for somebody who was shot (core/Medevac) */ var medevac: Medevac? = null
    var scene: AmbulanceScene? = null; var berth: FloatArray? = null

    // ------------------------------------------------------------------ loading
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "ambulance").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val data = ConcurrentHashMap<String, FloatArray>(); private val asked = HashSet<String>(); private val meshes = HashMap<String, Mesh>()
    /** something the boat cannot do without could not be read: the renderer ends the shift (GameRenderer.ambSafe) */
    @Volatile private var broken: Throwable? = null
    @Volatile private var picture: Sheet? = null; private var pictureAsked = false; private var atlas = 0
    private var uploads = 0
    /** a mesh if it is up (one or two are uploaded a frame), else null while the worker reads it */
    private fun mesh(name: String): Mesh? {
        meshes[name]?.let { return it }
        val d = data[name]
        if (d != null) { if (uploads >= 3) return null; uploads++; data.remove(name); return Mesh(d).also { meshes[name] = it } }
        if (asked.add(name)) worker.execute { try { FleetBake.readMesh(ctx.assets.open("jobs/ambulance/$name.mesh")).also { MeshIndex.prepare(it); data[name] = it } } catch (e: Throwable) { android.util.Log.e("Venice", "ambulance $name", e); if (name == "amb_hull_0") broken = e } }
        return null
    }
    private fun texture(): Boolean {
        if (atlas != 0) return true
        val b = picture
        if (b == null) { if (!pictureAsked) { pictureAsked = true; worker.execute { try { picture = Sheet.read(ctx, "jobs/ambulance/amb.jpg") } catch (e: Throwable) { android.util.Log.e("Venice", "ambulance atlas", e); broken = e } } }; return false }
        glActiveTexture(GL_TEXTURE6); atlas = b.upload(); picture = null; return true
    }
    /** begin reading everything the shift needs */
    fun warm() { texture(); for (n in PARTS) mesh("amb_${n}_0") }

    // ------------------------------------------------------------------ the boat
    private val frame = FloatArray(16); private val quay = FloatArray(16); private val mix = FloatArray(16); private val bedM = FloatArray(16); private val a = FloatArray(16); private val b = FloatArray(16); private val c = FloatArray(16)
    private fun lod(d: Float, reflection: Boolean, simple: Boolean) = if (reflection) 3 else if (d < (if (simple) 14f else 26f)) 0 else if (d < 55f) 1 else if (d < 120f) 2 else 3
    private fun part(p: Program, name: String, l: Int, m: FloatArray) { val q = mesh("amb_${name}_$l") ?: mesh("amb_${name}_0") ?: return; p.mat4("uModel", m); q.draw() }

    /** in the main pass (the generic program bound, its uniforms set); [bm] the boat's matrix this frame */
    fun draw(p: Program, bm: FloatArray, camX: Float, camY: Float, camZ: Float, time: Float, reflection: Boolean, simple: Boolean) {
        if (bm[15] == 0f) return
        broken?.let { throw IllegalStateException("ambulance art", it) }
        if (!reflection) uploads = 0
        if (!texture()) return
        bm.copyInto(frame); quayFrame(); android.opengl.GLES30.glUniform1f(p.loc("uDither"), 0f); p.f("uFadeDist", 0f); p.f("uCut", 0f)
        glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, atlas); p.i("uAtlas", 6)
        val d = sqrt((camX - bm[12]).pow(2) + (camY - bm[13]).pow(2) + (camZ - bm[14]).pow(2)); val l = lod(d, reflection, simple); val s = scene
        part(p, "hull", l, frame); part(p, "engine$engine", l, frame)
        if (l < 2) {
            // the instruments: each level adds its own; the simple monitor makes way for the big one
            for (k in 0..medical) if (!(k == 0 && medical >= 2)) part(p, "med$k", l, frame)
        }
        for (k in 1..suspension) if (!(k == 2 && suspension >= 5) && (l < 2 || k == 5 || k == 2)) part(p, "susp$k", l, frame)
        val open = s?.doors ?: medevac?.doors ?: 0f
        for (q in 0..1) { door(q, open); if (q == 1) glFrontFace(GL_CW); part(p, "door", l, c); if (q == 1) glFrontFace(GL_CCW) }
        if (l < 2 && ownWheel) { wheelMatrix(); part(p, "wheel", l, c) }
        if (s != null && (l < 3 || !reflection)) {
            if (s.bedShown) { between(s.bedAboard); bedMatrix(s, mix, bedM); part(p, "stretcher", l, bedM); part(p, if (s.patientOnBed) "strapson" else "straps", l, bedM) }
            if (s.rescue && s.sitting && s.relatives > 0 && !reflection && berth != null) { val q = s.chair; place(q[0], q[1], q[2], q[3], a); Mat4.mul(quay, a, c); part(p, "chair", l, c) }
        }
        if (s == null && l < 3) medevac?.let { q -> place(q.bed[0], q.bed[1], q.bed[2], 0f, a); Mat4.mul(frame, a, bedM); part(p, "stretcher", l, bedM); part(p, if (q.onBed) "strapson" else "straps", l, bedM) }
        if (flashing) {
            // two groups of blue lamps, each a double flash in its turn; drawn a hair in front of their dark glass
            val t = (time * 1.35f) % 1f; val group = if (t < 0.5f) "lampa" else "lampb"; val u = (t % 0.5f) / 0.5f
            if (u < 0.26f || u in 0.40f..0.66f) { glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(-2f, -6f); part(p, group, 0, frame); glDisable(GL_POLYGON_OFFSET_FILL) }
        }
        p.mat4("uModel", frame)
    }
    /** the hull into the shadow map ([p] the depth program); false while it is still being read */
    fun shadow(p: Program, bm: FloatArray): Boolean { if (bm[15] == 0f) return false; val m = meshes["amb_hull_2"] ?: meshes["amb_hull_0"] ?: return false; p.mat4("uModel", bm); m.draw(); return true }
    /** which group of lamps is lit now (0, 1; -1 none), for their glow (GameRenderer.drawNavLights) */
    fun lit(time: Float): Int { if (!flashing) return -1; val t = (time * 1.35f) % 1f; val u = (t % 0.5f) / 0.5f; return if (u < 0.26f || u in 0.40f..0.66f) (if (t < 0.5f) 0 else 1) else -1 }

    private fun place(x: Float, y: Float, z: Float, yaw: Float, out: FloatArray) { val cs = cos(yaw); val sn = sin(yaw); out.fill(0f); out[0] = cs; out[1] = sn; out[4] = -sn; out[5] = cs; out[10] = 1f; out[12] = x; out[13] = y; out[14] = z; out[15] = 1f }
    private fun quayFrame() { val q = berth; if (q == null || q[0].isNaN()) frame.copyInto(quay) else place(q[0], q[1], 0f, q[2], quay) }
    /** the frame of someone [k] aboard: the moving boat's .. the still quay's (nearly the same while it is moored) */
    private fun between(k: Float) { for (i in 0..15) mix[i] = quay[i] + (frame[i] - quay[i]) * k }
    /** a leaf of the stern doors on its hinge; the starboard one is the port one mirrored */
    private fun door(i: Int, open: Float) {
        val sg = if (i == 0) 1f else -1f; val r = -3.0f * open; val cs = cos(r); val sn = sin(r)
        a.fill(0f); a[0] = cs; a[1] = sn * sg; a[4] = -sn; a[5] = cs * sg; a[10] = 1f; a[12] = AmbBoat.AFT - 0.03f; a[13] = sg * AmbBoat.DOOR; a[15] = 1f; Mat4.mul(frame, a, c)
    }
    private fun wheelMatrix() {
        // its axle (local x) along (0.864, 0, -0.503), turned about it: what is up goes to the left as you steer to port
        val dx = 0.864f; val dz = -0.503f; val cs = cos(-wheel); val sn = sin(-wheel)
        a.fill(0f); a[0] = dx; a[2] = dz; a[4] = -dz * sn; a[5] = cs; a[6] = dx * sn; a[8] = -dz * cs; a[9] = -sn; a[10] = dx * cs; a[12] = WHEEL[0]; a[13] = WHEEL[1]; a[14] = WHEEL[2]; a[15] = 1f; Mat4.mul(frame, a, c)
    }
    private fun bedMatrix(s: AmbulanceScene, f: FloatArray, out: FloatArray) {
        val cy = cos(s.bedYaw); val sy = sin(s.bedYaw); val cp = cos(s.bedPitch); val sp = sin(s.bedPitch)
        a.fill(0f); a[0] = cy * cp; a[1] = sy * cp; a[2] = sp; a[4] = -sy; a[5] = cy; a[8] = -cy * sp; a[9] = -sy * sp; a[10] = cp; a[12] = s.bed[0]; a[13] = s.bed[1]; a[14] = s.bed[2]; a[15] = 1f; Mat4.mul(f, a, out)
    }

    // ------------------------------------------------------------------ the people
    private val me = Actor(ctx); private val para = Actor(ctx); private val nurse = Actor(ctx); private val patient = Actor(ctx); private val other = Array(2) { Actor(ctx) }
    /** the scene has you out of your seat and there is somebody to draw for it: the driver steps aside */
    val meAway get() = scene?.meAway == true && me.ready
    val meEye get() = me.eye
    private fun body(q: Actor, p: AmbPerson, code: String, dt: Float, last: Boolean) {
        if (last) q.want(code); if (code.isEmpty() || !p.shown) return
        between(p.aboard); if (last) q.update(mix, p.act, dt) else q.between(mix, p.act, dt)
    }
    /** the scene's clock (core/Ambulance.pace): while it is hurried the bodies go through the same small steps as the scene, never through one long one */
    var pace: SceneClock? = null
    /** poses everybody for this frame ([bm] the boat's matrix); before the camera, which may look out of your eyes */
    fun pose(bm: FloatArray, dt: Float, camX: Float, camY: Float) {
        val s = scene ?: return; if (bm[15] == 0f) return
        bm.copyInto(frame); quayFrame(); val near = berth.let { it != null && !it[0].isNaN() && hypot(it[0] - camX, it[1] - camY) < 160f }
        val p = pace; if (p == null) { everybody(s, dt, near, true); return }
        p.play(dt) { sec, back, last -> if (p.running && p.steps > 1) s.before(back); everybody(s, sec, near, last) }
    }
    private fun everybody(s: AmbulanceScene, dt: Float, near: Boolean, last: Boolean) {
        body(me, s.me, meCode, dt, last); body(para, s.para, paraCode, dt, last); body(nurse, s.nurse, nurseCode, dt, last)
        if (last) patient.want(patientCode)
        if (patientCode.isNotEmpty() && s.patient.shown) {
            between(s.patient.aboard); var f = mix
            if (s.patientOnBed && abs(s.bedPitch) > 0.002f) {
                // lying on a stretcher that slopes: the frame turned about the hips, so the change is never a jump
                val v = s.patient.act; val cy = cos(s.bedYaw); val sy = sin(s.bedYaw); val cp = cos(s.bedPitch); val sp = sin(s.bedPitch)
                // rotation by the slope about the axis across the stretcher (-sy, cy, 0)
                val ux = -sy; val uy = cy; val t = 1f - cp; val sn = -sp
                b.fill(0f); b[0] = t * ux * ux + cp; b[1] = t * ux * uy; b[2] = -sn * uy; b[4] = t * ux * uy; b[5] = t * uy * uy + cp; b[6] = sn * ux; b[8] = sn * uy; b[9] = -sn * ux; b[10] = cp; b[15] = 1f
                for (i in 0..2) b[12 + i] = -(b[i] * v.x + b[4 + i] * v.y + b[8 + i] * v.z) + (if (i == 0) v.x else if (i == 1) v.y else v.z)
                Mat4.mul(mix, b, c); f = c
            }
            if (last) patient.update(f, s.patient.act, dt) else patient.between(f, s.patient.act, dt)
            patient.chestUp()?.let { s.chest = it }
        }
        for (i in 0..1) if (near) body(other[i], if (s.rescue) s.kin[i] else s.doc[i], otherCodes[i], dt, last)
    }
    private fun show(q: Actor, p: AmbPerson, code: String, vp: FloatArray, noHead: Boolean, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, cam: FloatArray) { if (code.isNotEmpty() && p.shown && q.ready) q.draw(vp, noHead, sun, sunCol, sky, cam, 1f) }
    fun people(vp: FloatArray, helmView: Boolean, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, cam: FloatArray) {
        val s = scene ?: return
        if (s.meAway) show(me, s.me, meCode, vp, helmView, sun, sunCol, sky, cam)
        show(para, s.para, paraCode, vp, false, sun, sunCol, sky, cam); show(nurse, s.nurse, nurseCode, vp, false, sun, sunCol, sky, cam); show(patient, s.patient, patientCode, vp, false, sun, sunCol, sky, cam)
        val q = berth ?: return; if (q[0].isNaN() || hypot(q[0] - cam[0], q[1] - cam[1]) > 160f) return
        for (i in 0..1) show(other[i], if (s.rescue) s.kin[i] else s.doc[i], otherCodes[i], vp, false, sun, sunCol, sky, cam)
    }

    // ------------------------------------------------------------------ the glass, over the people
    private val pane by lazy { try { Program(VS, FS, "ambulance glass") } catch (e: Throwable) { android.util.Log.e("Venice", "ambulance glass", e); null } }
    fun glass(vp: FloatArray, cam: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, night: Float) {
        val p = pane ?: return; val g = mesh("amb_glass_0") ?: return; if (frame[15] == 0f) return
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        p.use(); p.mat4("uVP", vp); p.vec3("uCam", cam[0], cam[1], cam[2]); p.vec3("uSun", sun[0], sun[1], sun[2]); p.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); p.vec3("uSky", sky[0], sky[1], sky[2]); p.f("uNight", night)
        p.mat4("uModel", frame); g.draw()
        val open = scene?.doors ?: medevac?.doors ?: 0f; mesh("amb_doorglass_0")?.let { d -> for (i in 0..1) { door(i, open); p.mat4("uModel", c); d.draw() } }
        glDepthMask(true); glDisable(GL_BLEND)
    }

    /** the shift is over (GL thread): the people go, the boat's meshes too */
    fun release() {
        for (q in arrayOf(me, para, nurse, patient, other[0], other[1])) q.release()
        for (m in meshes.values) m.release(); meshes.clear(); asked.clear(); data.clear(); scene = null; berth = null; frame[15] = 0f
        if (atlas != 0) { glDeleteTextures(1, intArrayOf(atlas), 0); atlas = 0 }; pictureAsked = false; picture = null
        worker.shutdownNow()          // this object is not used again: the next shift makes its own
    }
    /** the GL context is gone and everything in it */
    fun dropContext() { for (q in arrayOf(me, para, nurse, patient, other[0], other[1])) q.dropContext(); worker.shutdownNow() }

    companion object {
        val WHEEL = floatArrayOf(1.48f, -0.42f, 1.26f, 0.19f)
        private val PARTS = listOf("hull", "glass", "door", "doorglass", "wheel", "stretcher", "straps", "strapson")
        /** where the lamps of each group are, for their glow (tools/blender/jobs/ambulance.py flashers) */
        val LAMPS = arrayOf(floatArrayOf(-0.30f, -0.50f, 2.42f, -0.30f, 0.26f, 2.42f, -2.66f, 0.72f, 2.28f), floatArrayOf(-0.30f, -0.26f, 2.42f, -0.30f, 0.50f, 2.42f, -2.66f, -0.72f, 2.28f))
        private const val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uModel; uniform vec3 uCam;
out vec3 vN; out vec3 vV; out float vF;
void main() { vec4 w = uModel * vec4(aP, 1.0); vN = mat3(uModel) * aN; vV = uCam - w.xyz; vF = aA.x > -1.5 ? 1.0 : 0.0; gl_Position = uVP * w; }
"""
        // clear panes: a faint sheen of the sky; frosted ones (three quarters up): milky, lit from outside by day, from
        // inside by the cabin's lamps after dark
        private const val FS = """#version 300 es
precision mediump float;
in vec3 vN; in vec3 vV; in float vF;
uniform vec3 uSun; uniform vec3 uSunCol; uniform vec3 uSky; uniform float uNight;
out vec4 o;
void main() {
    vec3 n = normalize(vN); vec3 v = normalize(vV); float f = pow(1.0 - abs(dot(n, v)), 3.0);
    vec3 h = normalize(v + uSun); float s = pow(abs(dot(n, h)), 90.0);
    vec4 clear = vec4(vec3(0.010, 0.016, 0.018) + uSky * 0.42 * f + uSunCol * 0.35 * s, 0.16 + 0.34 * f + 0.4 * s);
    vec3 milk = vec3(0.74, 0.78, 0.79) * (uSky * 0.62 + uSunCol * 0.16 * abs(dot(n, uSun))) + vec3(0.62, 0.56, 0.44) * uNight * 0.55;
    o = mix(clear, vec4(milk, 0.86), step(0.5, vF));
}
"""
    }
}
