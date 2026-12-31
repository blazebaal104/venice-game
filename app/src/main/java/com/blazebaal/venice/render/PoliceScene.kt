// Everything the police job puts in the picture: the launch with what the upgrades bolt on to it, its wheel, lever, radar and
// searchlight moving, the blue lamps; the boat it is after - one of the game's own hulls with somebody at its wheel, looking
// back, ducking, hands up - the crates it throws over the side, the line between the two boats, and the officer on their feet
// while the papers are looked at. The models are tools/blender/jobs/police_boat.py's; the numbers below are its anchors.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.JobBook
import com.blazebaal.venice.jobs.PoliceRun
import com.blazebaal.venice.core.hypot
import kotlin.math.*

class PoliceScene(private val ctx: Context) {
    // ---------------------------------------------------------------- the models: read on a worker, one put on the GPU a frame
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "police-models").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    private val parts = HashMap<String, Mesh>(); private var asked = false; private var atlas = 0
    @Volatile private var gen = 0
    private val names = listOf("launch_2", "launch_1", "launch_0", "door_1", "door_0", "glass", "doorglass", "wheel", "lever", "eng_single", "eng_twin", "eng_1", "eng_2", "eng_4", "eng_5", "gear_1", "gear_2", "gear_3", "gear_4", "gear_5", "radarbar",
        "fenders", "hull_1", "hull_2", "hull_3", "hull_4", "hull_5", "lamp", "lampon", "lens_l", "lens_r", "sweep", "blip", "crate", "laser", "papers", "interior_1", "interior_0", "tl_arm", "tl_screen", "tl_btn")
    private fun load() {
        if (asked) return
        asked = true; val g = gen
        worker.execute {
            try {
                val b = Sheet.read(ctx, "boats/police/launch.jpg")
                made.add { if (g == gen && b != null) { glActiveTexture(GL_TEXTURE6); atlas = b.upload() } }
            } catch (e: Throwable) { android.util.Log.e("Venice", "police atlas", e) }
            for (n in names) { if (g != gen) return@execute; val d = readMeshFloats(ctx, "boats/police/$n.mesh") ?: continue; if (n == "glass") screens(d, g); MeshIndex.prepare(d); made.add { if (g == gen) parts[n] = Mesh(d) } }
        }
    }
    /** the shift is over: all of it given back (GL thread) */
    fun release() {
        if (!asked && hull == null && officer == null) return
        folk.release(); art.release(); snap = 0; grab = false; leaving = 0; opening = false
        gen++; made.clear(); parts.values.forEach { it.release() }; parts.clear(); if (atlas != 0) glDeleteTextures(1, intArrayOf(atlas), 0); atlas = 0; asked = false
        hull?.release(); hull = null; hullFor = ""; outboard?.release(); outboard = null; outboardAsked = false
        kits.forEach { it.drop(true) }; mateKits.values.forEach { it.drop(true) }; mateKits.clear(); helmsman?.kit = null; helmsman = null
        dropCast(); fitLook.release(); crew?.release(); crew = null; prisoner?.release(); prisoner = null; prisonerLook = ""; custody = null; sat.values.forEach { it.body.release() }; sat.clear(); cuffsM?.release(); cuffsM = null; dropHandle(true); suspect?.shutdown(); suspect = null; mate?.release(); mate = null; officer?.release(); officer = null; feet = false; seated(); beamP = null; beamM?.release(); beamM = null
    }
    /** the GL context is gone, and everything in it */
    fun lost() { folk.lost(); art.lost(); players.forEach { it.dropContext() }; players.clear(); acts.clear(); ways.clear(); castOf = null; kits.forEach { it.drop(false) }; mateKits.values.forEach { it.drop(false) }; mateKits.clear(); helmsman = null; fitLook.lost(); crew?.dropContext(); crew = null; prisoner?.dropContext(); prisoner = null; sat.values.forEach { it.body.dropContext() }; sat.clear(); cuffsM = null; dropHandle(false); gen++; made.clear(); parts.clear(); atlas = 0; asked = false; hull = null; hullFor = ""; outboard = null; outboardAsked = false; suspect?.dropContext(); suspect = null; mate?.dropContext(); mate = null; officer?.dropContext(); officer = null; seated(); beamP = null; beamM = null }

    // ---------------------------------------------------------------- the frame
    private val BAR = floatArrayOf(0.92f, 0f, 2.052f); private val LAMP = floatArrayOf(1.36f, 0f, 2.017f); private val RBAR = floatArrayOf(-0.46f, 0.50f, 2.457f)
    private val LEVER = floatArrayOf(1.02f, -0.80f, 1.075f)
    // the radar's screen (tools/blender/jobs/police_cabin.py RADAR): its way right, up and out, and the middle of its rings
    private val RR = floatArrayOf(sin(0.41888f), -cos(0.41888f), 0f); private val RN = floatArrayOf(-cos(0.41888f) * 0.966f, -sin(0.41888f) * 0.966f, 0.26f).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }
    private val RU = floatArrayOf(RN[1] * RR[2] - RN[2] * RR[1], RN[2] * RR[0] - RN[0] * RR[2], RN[0] * RR[1] - RN[1] * RR[0])
    private val SCREEN = FloatArray(3) { floatArrayOf(1.49f, 0.235f, 1.355f)[it] - RR[it] * 0.030f + RU[it] * 0.006f + RN[it] * 0.003f }
    private val SOLE = 0.36f
    private val me = FloatArray(16); private var have = false
    private val tmp = FloatArray(16); private val loc = FloatArray(16)
    private val his = FloatArray(16); private val hisHull = FloatArray(16); private val eng = FloatArray(16)
    private val xf = Mat4.HullTransform()
    private var time = 0f; private var wheel = 0f; private var throttle = 0f; private var aimYaw = 0f; private var aimPitch = 0f; private var hisWheel = 0f; private var lampOn = false
    private var flashL = false; private var flashR = false
    /** from the wheel to the rail and back, through the cabin's door */
    private val helmWalk = HelmWalk()
    private fun seated() { helmWalk.reset(); PoliceRun.away = false }
    /** the officer has left the helm: the driver isn't drawn */
    var feet = false; private set
    /** the wheel is empty: whoever went over is the one who drives (not the friend who rides) */ val helmEmpty get() = feet && !(PoliceRun.on && PoliceRun.mateBoards) && com.blazebaal.venice.jobs.SceneRun.land?.rider != true || PoliceRun.on && com.blazebaal.venice.jobs.CrewRun.riding && com.blazebaal.venice.jobs.SceneRun.afoot(com.blazebaal.venice.jobs.CrewRun.driverWho)
    /** the player who is on his feet over there: his own figure isn't drawn anywhere else. 0: the driver, -1: nobody */ val walker get() = if (!feet || !PoliceRun.on) -1 else if (PoliceRun.shown == null && com.blazebaal.venice.jobs.SceneRun.land?.rider == true) com.blazebaal.venice.core.net.Wire.me else PoliceRun.boarder
    /** the clothes of whoever goes over, when it isn't the one at the wheel (set by the renderer) */ var boarderLook: (() -> String)? = null; /** your own clothes, when it is somebody else who steers */ var selfLook: () -> String = { "" }
    val on get() = PoliceRun.on
    /** whoever sits on the bench is there to be seen */ val benchReady get() = prisoner?.ready == true && prisonerLook.isNotEmpty() || sat.values.any { it.body.ready }
    val hullReady get() = hull?.mesh != null
    /** the cabin's door slides for whoever goes through it on foot */ fun door(dt: Float) { helmWalk.push(dt); slid = 0.6f }; private var slid = 0f

    /** once a frame before anything is drawn. [frame] the launch's matrix (MooredBoats.playerModel); [look] the player in uniform */
    fun update(dt: Float, frame: FloatArray, wheelTurn: Float, thr: Float, look: String, visible: (Float, Float, Float) -> Boolean) {
        if (!on) { PoliceRun.overThere = false; if (asked || hull != null) release(); have = false; return }
        load(); made.poll()?.invoke()
        if (slid > 0f) slid -= dt else if (!helmWalk.away && relief == null) helmWalk.close(dt); time += dt; wheel = wheelTurn; throttle += (thr - throttle) * min(1f, dt * 6f)
        frame.copyInto(me); have = frame[15] != 0f
        val p = PoliceRun.shown
        PoliceRun.overThere = feet && PoliceRun.mineToBoard && p != null
        crewAct(p, dt, look)
        val f = PoliceRun.flashing; val t = (time * 1.9f) % 1f
        flashL = f && (t < 0.09f || t in 0.16f..0.25f || t in 0.32f..0.38f); flashR = f && (t in 0.5f..0.59f || t in 0.66f..0.75f || t in 0.82f..0.88f)
        aim(p, dt)
        if (p == null || p.phase != Pursuit.Phase.CHECK) { if (PoliceRun.swim.active) PoliceRun.swim.stop(); tipAt = null; p?.overboard = false }
        if (p?.armed == null && second != null) { second?.release(); second = null; onFeet = false }
        if (p == null || p.phase > Pursuit.Phase.LEAVE) { relief = null; PoliceRun.relief = false }          // (the boats have parted: nobody is left walking where a deck was)
        if (p == null || p.phase > Pursuit.Phase.LEAVE) { custody = null; p?.custody = false }
        if (p == null && have && !broken) com.blazebaal.venice.jobs.SceneRun.land?.let { g -> dropCast(); outer = 0f; seated0 = true; onLand(g, dt, if (g.rider) selfLook() else look); return }
        if (seated0) { seated0 = false; talk = 0f; talkEye[0] = Float.NaN }
        if (p == null) { outer = 0f; dropCast(); feet = false; seated(); officer?.release(); officer = null; return }
        val b = p.boat
        // ---- the boat it is after
        xf.set(b.x, b.y, b.z + b.porpZ, b.heading, -(b.pitch + b.porpPitch), b.roll, 1f, 0f, his); p.call.pose?.let { q -> q[0] = b.x; q[1] = b.y; q[2] = b.heading; q[4] = b.surge; castV = hullFrame?.invoke(q, his, castNow) }
        if (p.call.pose != null) { if (hull != null) { hull?.release(); hull = null; hullFor = "" }; cast(p, dt) } else { dropCast(); wantHull(p.call.model) }
        hull?.let { h -> if (h.mesh != null) fitLook.update(p.call.boat, p.call.fit, h.data, 1f, p.call.kind != PoliceCall.Kind.LIGHTS) }
        val c = hull?.centre ?: 0f
        xf.set(b.x, b.y, b.z + b.porpZ, b.heading, -(b.pitch + b.porpPitch), b.roll, 1f, c, hisHull)
        hisWheel += (p.pilot.steer * 1.7f - hisWheel) * min(1f, dt * 7f)
        people(p, dt, look, c, visible)
    }

    // ---------------------------------------------------------------- ashore, among the people of an event (core/GoAshore)
    private var seated0 = false; /** the officer's frame ashore: the launch's own, or the same lying still, or on the way from one to the other */ val landM = FloatArray(16); private val stillM = FloatArray(16); private val armLead = Arrest(1, 0); private var askedDeck = false
    /** whoever you hold by the arm: their body as it is now, in [landM]; set by render/SceneArt */ var held: BodyPose? = null
    private var treadX = Float.NaN; private var treadY = 0f
    /** a footfall every two thirds of a metre walked: [kind] 0 her deck, 1 the quay */
    private fun tread(x: Float, y: Float, kind: Int) { val d = if (treadX.isNaN()) 9f else hypot(x - treadX, y - treadY); if (d < 0.68f) return; treadX = x; treadY = y; if (d < 1.6f) com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_STEP, 0.8f, kind = kind.toFloat()) }
    private fun onLand(g: GoAshore, dt: Float, look: String) {
        if (ownDecks == null && !askedDeck) { askedDeck = true; worker.execute { try { ownDecks = readMeshFloats(ctx, "boats/police/launch_1.mesh")?.let { Decks(it, STRIDE) } } catch (e: Throwable) { android.util.Log.e("Venice", "decks", e) } } }
        val o = officer ?: Actor(ctx).also { officer = it }; o.want(look); o.bodyNow?.let { g.helm.tall = it.headUp }; act.hold = -1; act.soft = false; act.clip = null; act.clipLegs = 0f; act.clipBack = 0f
        val R = com.blazebaal.venice.jobs.SceneRun; val l = R.lead?.c
        if (l != null) { g.led = l.step == Custody.Step.WALK; if (l.step != Custody.Step.HELD || g.still) { g.face[0] = l.him.x; g.face[1] = l.him.y; g.face[2] = l.him.z + (if (l.step <= Custody.Step.CUFF) 1.02f else 1.35f) }
            // walking him off one looks past his shoulder, where they are going: not into his back
            if (l.step == Custody.Step.WALK) { val y = l.him.yaw; g.face[0] = l.him.x + cos(y) * 2.6f - sin(y) * 1.05f; g.face[1] = l.him.y + sin(y) * 2.6f + cos(y) * 1.05f; g.face[2] = l.him.z + 1.15f } }
        g.update(dt, act, ownDecks); for (c in R.cuffs.values) c.c.update(dt)
        if (l != null) { l.hands(act, held); if (l.step == Custody.Step.WALK) held?.let { armLead.lead(it, act) } }
        else if (R.writing >= 0 && g.still) { act.clip = Mocap.clip("text"); act.clipT = time; act.clipBack = 1f; act.clipLegs = 0f; act.clipHead = 0.8f }
        if (g.helm.sound == 1) com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_DOOR, 0.9f, me[12], me[13]) else if (g.helm.sound == 2) com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_DOOR, 1f, me[12], me[13], 1f); g.helm.sound = 0; g.you().let { q -> if (g.held) tread(q[0], q[1], if (g.helm.away && !g.ashore) 0 else 1) }
        if (!g.rider) helmWalk.mirror(g.helm); g.frame(stillM); mix(me, stillM, g.ground, landM); o.update(landM, act, dt); holding = false
        feet = o.ready && g.helm.away; PoliceRun.away = feet
        if (feet && !o.eye[0].isNaN()) { talk = min(1f, talk + dt / 0.9f); g.gaze(act, act.z + 1.62f, lookV); val l0 = lookV; val dl = max(0.2f, hypot(l0[0], l0[1])); val q = 1f - exp(-dt * 5f)
            for (i in 0..2) { eyeTo[i] = o.eye[i] + (if (i < 2) (landM[i] * l0[0] + landM[4 + i] * l0[1]) / dl * 0.07f else 0f); val v = landM[i] * l0[0] + landM[4 + i] * l0[1] + landM[8 + i] * l0[2]; talkDir[i] += (v - talkDir[i]) * (if (talk < 0.05f) 1f else q); talkEye[i] = if (talkEye[i].isNaN() || talk < 0.05f) eyeTo[i] else talkEye[i] + (eyeTo[i] - talkEye[i]) * (1f - exp(-dt * 12f)) } }
        else { talk = max(0f, talk - dt / 0.6f); if (talk <= 0f) talkEye[0] = Float.NaN }
    }
    /** between two frames that are nearly the same */
    private fun mix(a: FloatArray, b: FloatArray, k: Float, o: FloatArray) { for (i in 0..15) o[i] = a[i] + (b[i] - a[i]) * k; for (c in 0..2) { val n = max(1e-4f, sqrt(o[c * 4] * o[c * 4] + o[c * 4 + 1] * o[c * 4 + 1] + o[c * 4 + 2] * o[c * 4 + 2])); for (i in 0..2) o[c * 4 + i] /= n } }

    // ---------------------------------------------------------------- the searchlight on the roof
    /** it burns: the lights' switch, the FARO button of a chase, or somebody being looked for in the dark */
    val lit get() = lampOn && have
    private val spot = FloatArray(3)
    /** a motor turns it: after the boat you chase, over the water when somebody is missing, else ahead, leading the bends */
    private fun aim(p: Pursuit?, dt: Float) {
        if (!have) { lampOn = false; return }
        val live = p != null && PoliceRun.run != null && p.phase <= Pursuit.Phase.CHECK; val hunt = PoliceRun.run == null && PoliceRun.searching
        val rb = if (PoliceRun.run == null) com.blazebaal.venice.jobs.RaidRun.lit else null
        val held = com.blazebaal.venice.jobs.CrewLink.lampHeld; lampOn = com.blazebaal.venice.jobs.CrewLink.lampOn || held || com.blazebaal.venice.ui.Controls.lightsOn || hunt || rb != null || live && p!!.lamp && p.phase >= Pursuit.Phase.ORDER && p.dist < 160f
        val m = at(me, LAMP[0], LAMP[1], LAMP[2] + 0.085f); val ax = m[12]; val ay = m[13]; val az = m[14]; val head = atan2(me[1], me[0])
        val who = if (hunt) PoliceRun.mission?.swimmers?.filter { !it.aboard }?.minByOrNull { hypot(it.x - ax, it.y - ay) }?.takeIf { hypot(it.x - ax, it.y - ay) < 48f } else null
        val seen = live && p!!.phase >= Pursuit.Phase.SPOT && p.dist < 160f
        val tx = if (rb != null) rb.x else if (seen) p!!.boat.x else who?.x ?: Float.NaN; val ty = if (rb != null) rb.y else if (seen) p!!.boat.y else who?.y ?: Float.NaN
        val yaw: Float; val far: Float
        if (held) { yaw = com.blazebaal.venice.jobs.CrewLink.lamp[0]; far = (2.1f / tan(max(0.03f, -com.blazebaal.venice.jobs.CrewLink.lamp[1]))).coerceIn(4f, 90f) }
        else if (!tx.isNaN()) { yaw = Pilot.wrap(atan2(ty - ay, tx - ax) - head); far = max(4f, hypot(tx - ax, ty - ay)) }
        else { yaw = if (hunt) 0.75f * sin(time * 0.6f) else -wheel.coerceIn(-2.5f, 2.5f) * 0.10f; far = if (hunt) 42f else 55f }
        val e = Pilot.wrap(yaw - aimYaw); aimYaw = Pilot.wrap(aimYaw + (e * 5f).coerceIn(-2.4f, 2.4f) * dt)
        // held level by its mount while the hull pitches under it
        val want = atan2(az - 0.5f, far) + asin(me[2].coerceIn(-1f, 1f)) * cos(aimYaw); aimPitch += (want - aimPitch) * min(1f, dt * 7f)
        val cp = cos(aimPitch); val lx = cos(aimYaw) * cp; val ly = sin(aimYaw) * cp; val lz = -sin(aimPitch)
        val dx = me[0] * lx + me[4] * ly + me[8] * lz; val dy = me[1] * lx + me[5] * ly + me[9] * lz; val dz = me[2] * lx + me[6] * ly + me[10] * lz; val n = max(1e-4f, sqrt(dx * dx + dy * dy + dz * dz))
        ray[0] = ax; ray[1] = ay; ray[2] = az; ray[3] = dx / n; ray[4] = dy / n; ray[5] = dz / n
        // where it falls on the water, as far as its cone is drawn
        val t = if (ray[5] < -0.012f) min(85f, (az - 0.25f) / -ray[5]) else 85f; spot[0] = ax + ray[3] * t; spot[1] = ay + ray[4] * t; spot[2] = az + ray[5] * t
    }
    private val ray = FloatArray(6)
    /** for the world's light (GameRenderer.boatLights): where from, which way, how wide */
    fun lightAt(p: FloatArray, d: FloatArray) { p[0] = ray[0] + ray[3] * 0.3f; p[1] = ray[1] + ray[4] * 0.3f; p[2] = ray[2]; d[0] = ray[3]; d[1] = ray[4]; d[2] = ray[5]; d[3] = 0.945f }

    private fun at(m: FloatArray, x: Float, y: Float, z: Float): FloatArray { loc.fill(0f); loc[0] = 1f; loc[5] = 1f; loc[10] = 1f; loc[15] = 1f; loc[12] = x; loc[13] = y; loc[14] = z; Mat4.mul(m, loc, tmp); return tmp }
    /** columns X, Y, Z of a turn, at (x, y, z) in the frame [m] */
    private fun place(m: FloatArray, p: FloatArray, xx: Float, xy: Float, xz: Float, yx: Float, yy: Float, yz: Float, zx: Float, zy: Float, zz: Float): FloatArray {
        loc[0] = xx; loc[1] = xy; loc[2] = xz; loc[3] = 0f; loc[4] = yx; loc[5] = yy; loc[6] = yz; loc[7] = 0f; loc[8] = zx; loc[9] = zy; loc[10] = zz; loc[11] = 0f; loc[12] = p[0]; loc[13] = p[1]; loc[14] = p[2]; loc[15] = 1f
        Mat4.mul(m, loc, tmp); return tmp
    }
    private fun bindAtlas(p: Program) { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, atlas); p.i("uAtlas", 6) }

    /** another officer's launch at frame [m], [d] metres away; false: the models aren't there yet. A closed door, the plain fit-out, a crew of its own */
    fun launchAt(p: Program, m: FloatArray, d: Float, reflection: Boolean, blue: Boolean, kit: com.blazebaal.venice.jobs.OwnerKit.Kit? = null): Boolean {
        val far = parts["launch_2"]; val body = (if (reflection || d > 130f) far else if (d < 22f && !com.blazebaal.venice.ui.Settings.simple) parts["launch_0"] else parts["launch_1"]) ?: parts["launch_1"] ?: far ?: return false
        bindAtlas(p); glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f); p.mat4("uModel", m); body.draw(); parts["door_1"]?.draw(); val e = kit?.engine ?: 0; val g = kit?.gear ?: 0; val h = kit?.hull ?: 0; parts[if (e >= 3) "eng_twin" else "eng_single"]?.draw(); if (d < 130f && !reflection) { for (k in 1..e) parts[ENG[k]]?.draw(); for (k in 1..g) parts[GEAR[k]]?.draw(); for (k in 1..h) parts[HULL[k]]?.draw() }; if (d < 60f && !reflection) { parts["interior_1"]?.draw(); if (h == 0) parts["fenders"]?.draw(); parts["wheel"]?.draw() }
        if (blue) { val t = (time * 1.9f) % 1f; if (t < 0.09f || t in 0.16f..0.25f) parts["lens_l"]?.draw(); if (t in 0.5f..0.59f || t in 0.66f..0.75f) parts["lens_r"]?.draw() }; return true
    }
    /** the launch, with program [p] ([p] === the generic one, or the shadow's: [shadow]) */
    fun launch(p: Program, reflection: Boolean, simple: Boolean, shadow: Boolean = false) {
        if (!have || Scope.outside || com.blazebaal.venice.jobs.RaidRun.hides) return           // (nor a shadow of a boat that isn't shown: that lay on the water all by itself) (seen through the scanner your own boat isn't there)
        val body = (if (reflection || shadow) parts["launch_2"] else if (simple) parts["launch_1"] else parts["launch_0"]) ?: parts["launch_1"] ?: parts["launch_2"] ?: return
        if (!shadow) { bindAtlas(p); glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f) }
        p.mat4("uModel", me); body.draw()
        // the cabin's sliding door
        (if (body === parts["launch_0"]) parts["door_0"] else parts["door_1"])?.let { p.mat4("uModel", at(me, -helmWalk.shift, -HelmWalk.DOOR_W * helmWalk.door, 0f)); it.draw(); p.mat4("uModel", me) }
        if (shadow) return
        if (!reflection) (if (near && !simple) parts["interior_0"] ?: parts["interior_1"] else parts["interior_1"])?.draw()
        val kit = com.blazebaal.venice.jobs.OwnerKit.mine; val e = kit.engine; val g = kit.gear; val h = kit.hull
        parts[if (e >= 3) "eng_twin" else "eng_single"]?.draw()
        for (k in 1..e) parts[ENG[k]]?.draw()
        for (k in 1..g) parts[GEAR[k]]?.draw()
        for (k in 1..h) parts[HULL[k]]?.draw()
        if (h == 0) parts["fenders"]?.draw()
        parts["lamp"]?.let { l ->
            val cy = cos(aimYaw); val sy = sin(aimYaw); val cp = cos(aimPitch); val sp = sin(aimPitch)
            p.mat4("uModel", place(me, LAMP, cy * cp, sy * cp, -sp, -sy, cy, 0f, cy * sp, sy * sp, cp)); l.draw(); if (lampOn) parts["lampon"]?.draw()
        }
        if (g >= 3) parts["radarbar"]?.let { r -> val a = time * 2.6f; p.mat4("uModel", place(me, RBAR, cos(a), sin(a), 0f, -sin(a), cos(a), 0f, 0f, 0f, 1f)); r.draw() }
        if (reflection) { p.mat4("uModel", me); if (flashL) parts["lens_l"]?.draw(); if (flashR) parts["lens_r"]?.draw(); return }
        p.mat4("uModel", me); if (flashL) parts["lens_l"]?.draw(); if (flashR) parts["lens_r"]?.draw()
        scannerParts(p)
        parts["lever"]?.let { l -> val a = throttle * 0.62f; p.mat4("uModel", place(me, LEVER, cos(a), 0f, -sin(a), 0f, 1f, 0f, sin(a), 0f, cos(a))); l.draw() }
        // the radar's screen: the ray going round, the boats about where they really are, the one it is after bigger and beating
        parts["sweep"]?.let { r -> val a = -time * 2.6f; val s = sin(a); val q = cos(a); p.mat4("uModel", place(me, SCREEN, -RN[0], -RN[1], -RN[2], -RR[0] * q + RU[0] * s, -RR[1] * q + RU[1] * s, -RR[2] * q + RU[2] * s, RR[0] * s + RU[0] * q, RR[1] * s + RU[1] * q, RR[2] * s + RU[2] * q)); r.draw() }
        val run = PoliceRun.run
        fun blip(x: Float, y: Float, k: Float) {
            val dx = x - me[12]; val dy = y - me[13]; val lx = me[0] * dx + me[1] * dy; val ly = me[4] * dx + me[5] * dy; val s = 0.1055f / max(330f, hypot(lx, ly))
            for (i in 0..2) blipAt[i] = SCREEN[i] + RU[i] * lx * s - RR[i] * ly * s + RN[i] * 0.002f
            p.mat4("uModel", place(me, blipAt, -RN[0], -RN[1], -RN[2], -RR[0] * k, -RR[1] * k, -RR[2] * k, RU[0] * k, RU[1] * k, RU[2] * k)); parts["blip"]?.draw()
        }
        if (run == null) { val l = PoliceRun.tracks; for (i in 0 until min(16, l.size)) blip(l[i].x, l[i].y, if (l[i] === PoliceRun.lock) 1.15f + 0.45f * sin(time * 6f) else 0.75f) }
        if (run != null) {
            blip(run.boat.x, run.boat.y, 1.2f + 0.5f * sin(time * 7f)); val dx = run.boat.x - me[12]; val dy = run.boat.y - me[13]; val lx = me[0] * dx + me[1] * dy; val ly = me[4] * dx + me[5] * dy
            // the speed gun on the console, on the boat it measures
            if (run.call.kind == PoliceCall.Kind.SPEED && run.phase == Pursuit.Phase.SPOT && crew?.ready != true) { val a = atan2(ly + 0.3f, lx + 0.95f); p.mat4("uModel", place(me, GUN, cos(a), sin(a), 0f, -sin(a), cos(a), 0f, 0f, 0f, 1f)); parts["laser"]?.draw() }
        }
        for (q in lasers()) { p.mat4("uModel", q); parts["laser"]?.draw() }
        crew?.let { k -> if (k.ready && gunUp) { val a = crewAct.yaw; p.mat4("uModel", place(me, k.handR, cos(a), sin(a), 0f, -sin(a), cos(a), 0f, 0f, 0f, 1f)); parts["laser"]?.draw() } }
        p.mat4("uModel", me)
    }
    // ---------------------------------------------------------------- the scanner (core/Telelaser): its arm, its case, its button; the screen
    private var near = false; private val art = TelelaserArt(ctx); private val sp = FloatArray(12); private val sv = FloatArray(3)
    private fun scannerParts(p: Program) {
        val s = Telelaser; val b = s.button; at(me, s.BUTTON[0], s.BUTTON[1], s.BUTTON[2] + 0.006f * b); p.mat4("uModel", tmp); parts["tl_btn"]?.draw()
        s.pose(false, sp); p.mat4("uModel", place(me, floatArrayOf(sp[9], sp[10], sp[11]), sp[0], sp[1], sp[2], sp[3], sp[4], sp[5], sp[6], sp[7], sp[8])); parts["tl_arm"]?.draw()
        s.pose(true, sp); p.mat4("uModel", place(me, floatArrayOf(sp[9], sp[10], sp[11]), sp[0], sp[1], sp[2], sp[3], sp[4], sp[5], sp[6], sp[7], sp[8])); parts["tl_screen"]?.draw()
    }
    /** how far the eyes are in the screen, 0..1; where they and what they look at are then (world) */
    val focus get() = Scope.lean
    val focusEye = FloatArray(3); val focusAt = FloatArray(3)
    /** the machine's eye over the roof (world) */
    val scopeEye = FloatArray(3)
    private val seen = ArrayList<Scope.Seen>(); private var boxT = 0f
    /** the last picture of the scope, for the screen it shrinks back into: asked for, there */
    var grab = false; private set; private var leaving = 0
    fun grabbed(tex: Int) { art.feed = tex; grab = false }
    /** before the camera is placed: the scope's own time, where it looks, how far the eyes are in it */
    fun lean(dt: Float, heading: Float, aspect: Float, driver: Driver?) {
        PoliceRun.hudFault?.let { PoliceRun.hudFault = null; throw IllegalStateException("scope hud", it) }
        val s = Scope; if (!have) return
        for (i in 0..2) scopeEye[i] = me[i] * s.EYE[0] + me[4 + i] * s.EYE[1] + me[12 + i]; scopeEye[2] = me[14] * 0.35f + s.EYE[2]       // (its own gyro: it doesn't roll with the boat)
        if (Telelaser.ready && !s.active && opening) { opening = false; s.begin(heading) }
        if (!s.active) return
        if (PoliceRun.tapOut != 0) { if (s.outside && leaving == 0) { leaving = PoliceRun.tapOut; grab = true }; PoliceRun.tapOut = 0 }
        if (leaving != 0 && !grab) { val chase = leaving == 2; leaving = 0; s.out(chase); if (s.pursue) { PoliceRun.tapPursue = true } }
        seen.clear(); for (k in PoliceRun.tracks) { val dx = k.x - scopeEye[0]; val dy = k.y - scopeEye[1]; val d = hypot(dx, dy); if (d > 2f) seen.add(Scope.Seen(k.id, atan2(dy, dx), atan2(0.75f - scopeEye[2], d), d, k.len, k.seen, k.plain)) }
        s.update(dt, heading, seen, aspect, driver?.busy != true)
        if (s.outside) PoliceRun.scopeOn(s.id)
        for (e in s.events) when (e) {
            Scope.Ev.WIPE -> snd(com.blazebaal.venice.audio.Audio.EV_BEEP, 0.8f); Scope.Ev.LOCKING -> snd(com.blazebaal.venice.audio.Audio.EV_BEEP, 0.45f); Scope.Ev.LOCKED -> snd(com.blazebaal.venice.audio.Audio.EV_BEEP, 1f)
            Scope.Ev.LINE -> snd(com.blazebaal.venice.audio.Audio.EV_KEY, 0.22f); Scope.Ev.OK -> snd(com.blazebaal.venice.audio.Audio.EV_BEEP, 0.8f); Scope.Ev.ALARM -> snd(com.blazebaal.venice.audio.Audio.EV_BEEP, 1.5f); Scope.Ev.OUT -> { snd(com.blazebaal.venice.audio.Audio.EV_KEY, 0.5f); if (s.pursue && !com.blazebaal.venice.ui.Controls.engineOn) com.blazebaal.venice.ui.Controls.keyRequest = true }
            Scope.Ev.FOLD -> { if (Telelaser.open) Telelaser.press(); PoliceRun.boxes = emptyList() }
            Scope.Ev.SWITCH -> { val i = s.switch; driver?.flick(s.SWITCHES[i], s.PANEL_N, s.PANEL_U, i != 1, if (i == 2) 0.22f else 0.05f, 0.30f) { snd(com.blazebaal.venice.audio.Audio.EV_KEY, 0.7f) } }
            Scope.Ev.DONE -> { PoliceRun.sailed(); PoliceRun.scopeOn(-1) }
        }
        s.events.clear()
        // the eyes in front of the glass, so near that there is nothing else
        Telelaser.pose(true, sp)
        for ((o, d) in listOf(focusAt to 0f, focusEye to Telelaser.GLASS[3] / (0.42447f * aspect))) { Telelaser.point(0.5f, 0.5f, sp, sv, d); for (i in 0..2) o[i] = me[i] * sv[0] + me[4 + i] * sv[1] + me[8 + i] * sv[2] + me[12 + i] }
    }
    /** a point of the launch in the world */
    fun at(p: FloatArray, o: FloatArray) { for (i in 0..2) o[i] = me[i] * p[0] + me[4 + i] * p[1] + me[8 + i] * p[2] + me[12 + i] }
    private fun snd(e: Float, k: Float) = com.blazebaal.venice.audio.Audio.event(e, k)
    private var opening = false
    /** the scanner's frame, after the picture: its button, the way down and up, the squares round the boats; [driver] the hand that reaches for it */
    fun scanner(dt: Float, vp: FloatArray, world: WorldMap, driver: Driver?, helm: Boolean) {
        val s = Telelaser; near = have && helm || nearCam(vp)
        if (PoliceRun.tapScan && !com.blazebaal.venice.jobs.CrewRun.riding) {
            PoliceRun.tapScan = false
            if (!Scope.active) {
                com.blazebaal.venice.ui.Controls.cameraMode = 2; val up = s.open; val go = driver?.flick(s.BUTTON, floatArrayOf(0f, 0f, -1f), floatArrayOf(1f, 0f, 0f), true, if (up) 0.15f else 0.30f, if (up) 0.45f else Telelaser.REACH) { if (up) s.press() } == true
                if (!up || !go) s.press(); opening = s.open && !up; leaving = 0; grab = false; art.feed = 0
            }
        }
        val l = PoliceRun.lock; val q = if (l != null && Scope.outside && Scope.id == l.id) Telelaser.Target(l.id, l.name, l.hull, l.kmh, l.limit, l.water, l.dist, l.live && l.seen, PoliceRun.record?.let { r -> if (r.readable) r.lines[0].second else null }, l.hp, l.len, PoliceRun.record?.stolen == true, PoliceRun.record?.theft ?: "", true, 0f) else null
        val cal = java.util.Calendar.getInstance(); val clock = String.format("%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE)); s.update(dt, q, clock)
        for (e in s.events) when (e) {
            Telelaser.Ev.BUTTON -> snd(com.blazebaal.venice.audio.Audio.EV_KEY, 0.8f); Telelaser.Ev.MOTOR -> snd(com.blazebaal.venice.audio.Audio.EV_REEL, 0.5f); Telelaser.Ev.LOCKED -> snd(com.blazebaal.venice.audio.Audio.EV_KEY, 1f); Telelaser.Ev.READY -> snd(com.blazebaal.venice.audio.Audio.EV_BEEP, 0.7f)
            Telelaser.Ev.SHUTTER -> { snd(com.blazebaal.venice.audio.Audio.EV_KEY, 0.6f); PoliceRun.scanSaved(s.target?.kmh ?: 0f); snap = s.shots.firstOrNull()?.n ?: 0 }
            else -> { }
        }
        s.events.clear()
        waterT -= dt; if (waterT <= 0f) { waterT = 1.5f; if (s.ready) water = Waterways.at(world, me[12], me[13]).label }
        art.update(dt, helm && have && !Scope.outside, clock, atan2(me[1], me[0]), water)
        // ---- the squares: where the boats were when it last looked
        boxT -= dt
        if (Scope.outside && boxT <= 0f) {
            boxT = Scope.LOOK_S; val o = ArrayList<FloatArray>(); val r = java.util.Random((time * 8f).toLong())
            for (k in PoliceRun.tracks) {
                if (!k.live || !k.seen) continue
                val c = cos(k.pose[2]); val n = sin(k.pose[2]); val a = k.len * 0.5f; val b = k.beam * 0.5f; val h = if (k.len > 8.5f && !k.plain) 2.3f else 1.55f; var x0 = 9f; var y0 = 9f; var x1 = -9f; var y1 = -9f; var ok = true
                for (i in 0..7) { val u = if (i and 1 == 0) a else -a; val v = if (i and 2 == 0) b else -b; val z = if (i and 4 == 0) 0f else h; val x = k.x + u * c - v * n; val y = k.y + u * n + v * c; val w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]; if (w < 0.5f) { ok = false; break }
                    val sx = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w * 0.5f + 0.5f; val sy = 0.5f - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w * 0.5f; x0 = min(x0, sx); y0 = min(y0, sy); x1 = max(x1, sx); y1 = max(y1, sy) }
                if (!ok || x1 < 0f || x0 > 1f || y1 < 0f || y0 > 1f) continue
                // never quite the same twice
                val jx = (x1 - x0) * 0.025f; val jy = (y1 - y0) * 0.05f; val sure = ((if (k.plain) 0.90f else 0.97f) - k.dist * 0.0006f + 0.025f * (r.nextFloat() - 0.5f)).coerceIn(0.4f, 0.99f)
                o.add(floatArrayOf(x0 - jx * r.nextFloat(), y0 - jy * r.nextFloat(), x1 + jx * r.nextFloat(), y1 + jy * r.nextFloat(), k.id.toFloat(), k.dist, sure, if (k.plain) 1f else 0f))
            }
            PoliceRun.boxes = o
        }
    }
    private var waterT = 0f; private var water = ""
    /** the number of a photograph still to be taken off the picture, 0: none */
    var snap = 0
    fun photo(b: android.graphics.Bitmap) { if (snap != 0) { PHOTOS[snap] = b; for (k in PHOTOS.keys) if (k < snap - 24) PHOTOS.remove(k) }; snap = 0 }
    private fun nearCam(vp: FloatArray): Boolean { val w = vp[3] * me[12] + vp[7] * me[13] + vp[11] * (me[14] + 1.2f) + vp[15]; return have && w < 9f }
    /** the screen's glass, after the rest of the boat */
    fun screen(vp: FloatArray, aspect: Float, cam: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, k: Float, night: Float) { if (have) art.draw(vp, me, cam, sun, sunCol, sky, k, night, aspect) }
    private val blipAt = FloatArray(3); private val GUN = floatArrayOf(1.62f, -0.26f, 1.27f)
    /** the glass once more in bits, for when one of the front panes is shot out: what isn't windscreen, then each of its panes */
    private fun screens(d: FloatArray, g: Int) { try { com.blazebaal.venice.core.WindscreenLife.fit(d)?.let { l -> for ((k, b) in l.withIndex()) { if (b.isEmpty()) continue; MeshIndex.prepare(b); made.add { if (g == gen) parts["glass_$k"] = Mesh(b) } } } } catch (e: Throwable) { android.util.Log.e("Venice", "windscreen", e) } }
    private fun panes() { val w = com.blazebaal.venice.core.WindscreenLife; if (parts["glass_0"] == null || (0..2).none { w.gone(it) }) { parts["glass"]?.draw(); return }; parts["glass_0"]?.draw(); for (k in 0..2) if (!w.gone(k)) parts["glass_${k + 1}"]?.draw() }
    /** the cabin's panes and the spray screen (the tint program bound, uVP set) */
    fun glass(p: Program) { if (!have || Scope.outside) return; p.mat4("uModel", me); p.f("uDark", 0.12f); panes(); parts["doorglass"]?.let { p.mat4("uModel", at(me, -helmWalk.shift, -HelmWalk.DOOR_W * helmWalk.door, 0f)); it.draw() } }

    // ---------------------------------------------------------------- the other boat
    private var hull: HullModel? = null; private var hullFor = ""; private var outboard: Mesh? = null; private var outboardAsked = false
    private fun wantHull(m: BoatModels.Model) {
        val g = gen
        if (hullFor != m.mesh) {
            hullFor = m.mesh; hull?.release(); hull = null; val want = m.mesh
            worker.execute { try { HullModel.load(ctx, want)?.let { h -> MeshIndex.prepare(h.data); h.glass?.let { MeshIndex.prepare(it) }; made.add { if (g == gen && hullFor == want) { h.upload(); hull = h } } } } catch (e: Throwable) { android.util.Log.e("Venice", "suspect's hull", e) } }
        }
        if (!outboardAsked) { outboardAsked = true; worker.execute { readMeshFloats(ctx, "dealer/outboard.mesh")?.let { d -> val (low, top) = Handle.split(d, STRIDE); MeshIndex.prepare(d); MeshIndex.prepare(low); MeshIndex.prepare(top); made.add { if (g == gen) { motorData = d; outboard = Mesh(d); lowM = Mesh(low); cowlM = Mesh(top) } } } } }
    }
    /** the suspect's boat and the crates in the water, with the generic program */
    fun others(p: Program, reflection: Boolean, camX: Float, camY: Float, t: Float, amp: Float, visible: (Float, Float, Float) -> Boolean) {
        val s = PoliceRun.shown ?: return; val h = hull; val b = s.boat
        val d = hypot(b.x - camX, b.y - camY)
        if (h?.mesh != null && d < (if (reflection) 60f else 420f) && visible(b.x, b.y, 7f)) {
            glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
            val rc = fitLook.recolor
            if (rc.n > 0) { p.f("uPaintOn", 1f); p.f("uRecolor", 1f); glUniform4fv(p.loc("uRecolorFrom"), 6, rc.from, 0); glUniform4fv(p.loc("uPaint"), 6, rc.to, 0) }
            p.mat4("uModel", hisHull); h.mesh?.draw()
            if (rc.n > 0) { p.f("uPaintOn", 0f); p.f("uRecolor", 0f) }
            h.glassMesh?.draw()
            if (d < 160f) { bindAtlas(p); fitLook.drawExtras(p, hisHull, 6) }
            val m = s.call.model; val e = h.engines(m.engines); val k = h.engineScale(m.maxHp / max(1, m.engines)); val st = if (s.armed != null && s.engine <= 0f) 0.55f else -s.pilot.steer * 0.35f; var i = 0
            // the one whose cowling is off: the engine bare, the cowling where your hands have it
            val off = handle.cowl; if (off != null && engI >= 0 && engI * 3 + 2 < e.size) { val j = engI * 3; val c = cos(st) * k; val q = sin(st) * k; blipAt[0] = e[j]; blipAt[1] = e[j + 1]; blipAt[2] = e[j + 2]; p.mat4("uModel", place(hisHull, blipAt, c, q, 0f, -q, c, 0f, 0f, 0f, k)); lowM?.draw()
                val plate = if (s.call.citizen?.motor == Citizen.Motor.UNCAPPED) 0 else 1; if (blockFor != plate) { blockM?.release(); blockM = PoliceKit.engine(plate == 1).let { MeshIndex.prepare(it); Mesh(it) }; blockFor = plate }; blockM?.draw()
                val y = off[3]; val c2 = cos(y) * k; val q2 = sin(y) * k; p.mat4("uModel", place(me, off, c2, q2, 0f, -q2, c2, 0f, 0f, 0f, k)); cowlM?.draw() }
            outboard?.let { ob -> while (i < e.size) { if (off != null && i == engI * 3) { i += 3; continue }
                 blipAt[0] = e[i]; blipAt[1] = e[i + 1]; blipAt[2] = e[i + 2]; val c = cos(st) * k; val q = sin(st) * k; p.mat4("uModel", place(hisHull, blipAt, c, q, 0f, -q, c, 0f, 0f, 0f, k)); ob.draw(); i += 3 } }
        }
        parts["crate"]?.let { cr ->
            if (s.crates.isNotEmpty()) bindAtlas(p)
            for (c in s.crates) {
                if (c.got || hypot(c.x - camX, c.y - camY) > (if (reflection) 40f else 220f)) continue
                // it drops in, bobs up, and lies in the water with the waves
                val z = Waves.height(c.x, c.y, t, amp) + (if (c.t < 0.45f) 0.9f - 9f * c.t * c.t * 0.5f else -0.10f + exp(-(c.t - 0.45f) * 2.2f) * (0.09f * cos((c.t - 0.45f) * 6f) - 0.3f * sin((c.t - 0.45f) * 6f)))
                val r = 0.10f * sin(t * 1.4f + c.yaw) + 0.5f * exp(-c.t * 1.5f); val cy = cos(c.yaw + c.t * 0.05f); val sy = sin(c.yaw + c.t * 0.05f); val cr2 = cos(r); val sr = sin(r)
                loc[0] = cy; loc[1] = sy; loc[2] = 0f; loc[3] = 0f; loc[4] = -sy * cr2; loc[5] = cy * cr2; loc[6] = sr; loc[7] = 0f; loc[8] = sy * sr; loc[9] = -cy * sr; loc[10] = cr2; loc[11] = 0f; loc[12] = c.x; loc[13] = c.y; loc[14] = z; loc[15] = 1f
                p.mat4("uModel", loc); cr.draw()
            }
        }
        if (!reflection && feet) handled(p)
        if (!reflection && feet && holding) parts["papers"]?.let { pp ->
            // the boat's papers, open in the officer's hand, turned to their eyes
            val o = officer; if (o != null && o.ready) { bindAtlas(p); val sd = side; val c = 0.80f; val q = 0.60f; p.mat4("uModel", place(me, o.handR, 0f, sd * c, -q, -sd, 0f, 0f, 0f, sd * q, c)); pp.draw() }
        }
        p.mat4("uModel", me)
    }
    /** the line from the launch's cleat to the other boat's: [f](x along the launch, its side, the end in the world, how far it is out) */
    inline fun rope(f: (Float, Float, Float, Float, Float, Float) -> Unit) {
        val s = PoliceRun.shown ?: return
        if (s.line <= 0.01f || s.phase < Pursuit.Phase.BOARD) return
        if (s.phase == Pursuit.Phase.TOW && s.auto == null) { val q = bowOf(s); f(-3.95f, 0f, q[0], q[1], q[2], 1f); return }
        val e = ropeEnd(s); f(0.55f, s.side, e[0], e[1], e[2], s.line)
    }
    private val end = FloatArray(3)
    fun bowOf(s: Pursuit): FloatArray { val k = s.call.model.lengthM * 0.45f; for (i in 0..2) end[i] = his[i] * k + his[8 + i] * 0.75f + his[12 + i]; return end }
    fun ropeEnd(s: Pursuit): FloatArray {
        // the near side of the other hull, a little ahead of its middle
        val dx = me[12] - his[12]; val dy = me[13] - his[13]; val sd = if (his[4] * dx + his[5] * dy > 0f) 1f else -1f; val along = if (me[0] * his[0] + me[1] * his[1] > 0f) 1.2f else -0.6f; val y = sd * s.call.model.beamM * 0.44f
        for (i in 0..2) end[i] = his[i] * along + his[4 + i] * y + his[8 + i] * 0.72f + his[12 + i]
        return end
    }
    /** where its engine smokes from when it has been hurt (world), null: it doesn't */
    fun smoke(): FloatArray? { val s = PoliceRun.shown ?: return null; if (s.engine > 0.72f || hull == null) return null; val x = -s.call.model.lengthM * 0.46f; for (i in 0..2) end[i] = his[i] * x + his[8 + i] * 1.0f + his[12 + i]; return end }

    // ---------------------------------------------------------------- the people
    private var suspect: Driver? = null; private var suspectLook = ""; private var lookFor: Pursuit? = null; private var mateLook = ""; private var broken = false
    private var mate: Actor? = null; private val mateAct = Act()
    private var officer: Actor? = null; private val act = Act(); private var side = 1f; private var holding = false; private var stood = 0f
    private val hand = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.012f, Grip.Kind.PINCH)
    private val cal = java.util.Calendar.getInstance(); private val year = cal.get(java.util.Calendar.YEAR); private val month = cal.get(java.util.Calendar.MONTH) + 1; private val light get() = com.blazebaal.venice.ui.Settings.simple
    /** the people of the radio's calls, dressed for it (core/Casting) */
    private fun someone(r: java.util.Random, k: PoliceCall.Kind): String {
        val d = when (k) { PoliceCall.Kind.POACH -> Casting.Dress.FISHERMAN; PoliceCall.Kind.PARTY -> Casting.Dress.STUDENT; PoliceCall.Kind.WAKE, PoliceCall.Kind.SPEED -> Casting.Dress.SPORT; PoliceCall.Kind.TOW -> if (r.nextBoolean()) Casting.Dress.RETIRED else Casting.Dress.TOURIST; PoliceCall.Kind.SMUGGLE, PoliceCall.Kind.ENGINES -> Casting.Dress.WORKER; else -> Casting.Dress.CASUAL }
        val age = when (d) { Casting.Dress.RETIRED -> 67 + r.nextInt(12); Casting.Dress.STUDENT, Casting.Dress.SPORT -> 19 + r.nextInt(12); else -> 22 + r.nextInt(38) }
        return Casting.look(r, r.nextFloat() < 0.3f, age, d, month, light).encode()
    }
    // ---- the people of a boat of the traffic, once you are near enough to see them: each where the traffic's simple figure was
    private val players = ArrayList<Actor>(); private val acts = ArrayList<Act>(); private val ways = ArrayList<Demeanour>(); private var castOf: Pursuit? = null; private var castLooks = emptyList<String>()
    fun folkOf(id: Int): AboardFolk? = castOf?.takeIf { it.call.npc == id && it.phase != Pursuit.Phase.CHECK }?.let { castFolk }
    val castReady get() = players.isNotEmpty() && players.all { it.ready }
    /** the traffic's people near by, who come over with their boat and go back with it */ var folkNear: NearFolk? = null
    private fun dropCast() { if (players.isNotEmpty()) { val g = castOf; val n = folkNear; if (g != null && n != null && g.call.npc >= 0 && g.freed) n.give(g.call.npc, players.toList(), castFolk, his) else players.forEach { it.release() }; players.clear(); acts.clear(); ways.clear() }; castOf = null; castFolk = null }
    /** the stopped boat's own places and helm (core/AboardFolk), and how it rides */ private var castFolk: AboardFolk? = null; private val castNow = AboardFolk.Now(); private var castT = 0f; private var castV: BoatCatalog.Variant? = null
    /** a boat of the traffic's frame exactly as it is drawn, with how it is being steered: set by the renderer */ var hullFrame: ((FloatArray, FloatArray, AboardFolk.Now) -> BoatCatalog.Variant?)? = null
    /** where the driver has come out to (their boat's frame), null: at the wheel */ private var out: FloatArray? = null
    private val facing = FloatArray(MOST) { Float.NaN }; private val turned = BooleanArray(MOST)
    private fun cast(p: Pursuit, dt: Float) {
        val q = p.call.pose ?: return; val c = p.call.citizen ?: return; val far = hypot(p.boat.x - me[12], p.boat.y - me[13])
        if (broken || far > 75f) { if (far > 95f) dropCast(); return }
        val n = min(MOST, (q.size - 6) / NpcBoats.RIDER_F); castT += dt; if (castFolk == null) castV?.let { v -> BoatLayout.of(v.model)?.let { l -> castFolk = AboardFolk(v, l) } }; val fk = castFolk
        if (castOf !== p) { dropCast(); castOf = p; facing.fill(Float.NaN); castV?.let { v -> castFolk = BoatLayout.of(v.model)?.let { l -> AboardFolk(v, l) } }; castLooks = List(n) { i -> Casting.look(c, i, year, month, light).encode() }; val had = folkNear?.take(p.call.npc); for (i in 0 until n) { players.add(had?.getOrNull(i) ?: Actor(ctx)); acts.add(Act()); ways.add(Demeanour(c, i)) } }
        val dr = if (p.taken && p.over && relief == null) crewLook else castLooks[0]
        for (i in 0 until players.size) {
            val o = 6 + i * NpcBoats.RIDER_F; val a = acts[i]; val u = if (i == 0 && (p.phase == Pursuit.Phase.CHECK || p.phase == Pursuit.Phase.LEAVE && p.ended == PatrolCheck.Verdict.ARREST && custodyOf !== p)) out else null; val stand = q[o] > 0.5f || u != null; a.body = if (stand) Act.Body.STAND else Act.Body.SIT; a.x = q[o + 1]; a.y = q[o + 2]; a.z = q[o + 3]; a.yaw = q[o + 4]; u?.let { a.x = it[0]; a.y = it[1]; a.z = it[2] }; a.seat = fk?.takeIf { i < it.count }?.spot(i)?.let { if (it.stand) null else (it.z - it.floor).coerceIn(0.2f, 0.7f) } ?: 0.46f; a.roof = null; a.bend = 0.04f + 0.4f * p.duck; a.stance = 0.32f
            // what they do with themselves (core/Demeanour); at the wheel under way they only look back
            val under = p.phase < Pursuit.Phase.YIELD || p.phase > Pursuit.Phase.CHECK; val m = ways[i]; val asked = p.phase == Pursuit.Phase.CHECK
            val pl = players[i]; if (stand && pl.ready && !pl.eye[0].isNaN()) { val z = pl.eye[2] - (his[2] * a.x + his[6] * a.y + his[10] * a.z + his[14]); if (z in 1.35f..1.85f) m.eyes += (z - m.eyes) * min(1f, dt) }
            m.update(dt, if (asked) p.check else null, p.hands > 0.3f && p.clock > 0f && p.phase <= Pursuit.Phase.BOARD)   // hands up after a chase only: before a check nothing gives anybody away
            if (under && fk != null && i < fk.count && u == null) { castNow.speed = p.boat.surge; val s = if (i == 0) fk.driver(castNow, dt, castT) else a.also { fk.other(i, it, castNow, dt, castT) }; val back = Pilot.wrap(p.lookBack - s.yaw).coerceIn(-1.2f, 1.2f); if (abs(p.lookBack) > 0.05f) { s.lookYaw = back; s.lookPitch = 0f }; s.bend += 0.4f * p.duck
                facing[i] = Float.NaN; turned[i] = false; players[i].want(if (i == 0) dr else castLooks[i]); players[i].update(his, s, dt); continue }
            if (under) { a.clip = null; a.stand = null; a.clipLegs = 0f; a.clipBack = 0f; a.left = null; a.right = null; a.twist = 0f; a.lean = 0f; a.side = 0f; a.lookPitch = 0f; a.lookYaw = Pilot.wrap(p.lookBack - a.yaw).coerceIn(-1.2f, 1.2f) }
            else { val ux = if (walk.over) walk.x else -1.95f; val uy = if (walk.over) walk.y else 0f; val ox = me[0] * ux + me[4] * uy + me[12] - his[12]; val oy = me[1] * ux + me[5] * uy + me[13] - his[13]; val to = atan2(his[4] * ox + his[5] * oy - a.y, his[0] * ox + his[1] * oy - a.x)
                // on their feet they turn round to whoever speaks to them, a step at a time, not only the head
                var turning = false; if (stand && p.phase >= Pursuit.Phase.BOARD) { if (facing[i].isNaN()) facing[i] = a.yaw; val off = Pilot.wrap(to - facing[i]); if (abs(off) > (if (turned[i]) 0.75f else 0.12f)) { turned[i] = false; facing[i] = Pilot.wrap(facing[i] + off.coerceIn(-2.1f * dt, 2.1f * dt)); turning = true } else turned[i] = true; a.yaw = facing[i] }
                m.pose(a, to, PI.toFloat()); if (turning) { a.stand = null; a.clipLegs = 0f }
                if (i == 0 && handle.busy && walk.over) { val s = toMine(a.x, a.y, if (stand) a.z else a.z - 0.75f); s.copyInto(themP); handle.theirs(a, walk, s[0], s[1], s[2], inHis) } else if (i == 0) toMine(a.x, a.y, if (stand) a.z else a.z - 0.75f).copyInto(themP) }
            if (under) { facing[i] = Float.NaN; turned[i] = false }
            players[i].want(if (i == 0) dr else castLooks[i]); players[i].update(his, a, dt)
        }
    }
    private fun people(p: Pursuit, dt: Float, look: String, centre: Float, visible: (Float, Float, Float) -> Boolean) {
        if (broken) return
        if (lookFor !== p) { lookFor = p; val r = java.util.Random(p.call.seed); suspectLook = someone(r, p.call.kind); mateLook = someone(r, p.call.kind) }
        val b = p.boat; val d = hypot(b.x - me[12], b.y - me[13])
        val h = hull
        run { if (h != null && d < 170f) {
            val helm = helmOf(p.call.model, h)
            val dr = suspect ?: Driver(ctx).also { suspect = it }
            dr.want(if (p.taken && p.over) crewLook.ifEmpty { look } else suspectLook); dr.helm = helm; dr.taxi = false; dr.duck = p.duck; dr.handsUp = p.hands
            dr.update(his, hisWheel, p.lookBack, 0.1f, dt, b.surge, visible(b.x, b.y, 4f))
            if (p.armed != null && helm != null) { armedPair(p, p.armed!!, helm, dt, d); return@run }
            if (p.call.passenger && helm != null && !(p.taken && p.over) && d < 90f) {
                val m = mate ?: Actor(ctx).also { mate = it }; m.want(mateLook)
                val st = helm.seat; mateAct.body = Act.Body.SIT; mateAct.x = st[0]; mateAct.y = if (abs(st[1]) > 0.25f) -st[1] else st[1] + 0.46f; mateAct.z = st[2] - 0.02f; mateAct.seat = 0.44f
                mateAct.lookYaw = (p.lookBack * 0.8f).coerceIn(-1.2f, 1.2f); mateAct.twist = p.lookBack * 0.25f; mateAct.bend = 0.45f * p.duck; mateAct.side = 0f; mateAct.right = null
                val party = p.call.kind == PoliceCall.Kind.PARTY && p.phase < Pursuit.Phase.STOPPED; val wave = p.call.kind.help && p.phase <= Pursuit.Phase.STOPPED
                if (party || wave) {
                    // to the music, one arm up; or waving for help
                    val q = time * (if (party) 7.6f else 5f); mateAct.side = if (party) 0.12f * sin(q * 0.5f) else 0f; mateAct.twist = 0.18f * sin(q * 0.5f)
                    armUp.p[0] = mateAct.x + 0.12f; armUp.p[1] = mateAct.y - 0.24f + 0.12f * sin(q); armUp.p[2] = mateAct.z + 1.02f + 0.05f * cos(q); mateAct.right = armUp
                }
                m.update(his, mateAct, dt)
            } else mate?.let { it.release(); mate = null }
        } else if (d > 210f) { suspect?.release(); mate?.let { it.release(); mate = null }; second?.let { it.release(); second = null; onFeet = false } } }
        // ---- the officer gets up to throw the line and look at the papers, then goes back to the wheel
        val up = p.phase == Pursuit.Phase.BOARD || p.phase == Pursuit.Phase.CHECK
        if (p.phase == Pursuit.Phase.YIELD || p.phase == Pursuit.Phase.STOPPED || up || feet || helmWalk.away) {
            val o = officer ?: Actor(ctx).also { officer = it }; o.want(if (PoliceRun.boarder != 0) boarderLook?.invoke()?.ifEmpty { null } ?: look else look)
            side = p.side; stood = if (up) stood + dt else 0f; act.ground = null; act.hold = -1; act.soft = false; act.clip = null; act.clipLegs = 0f; act.clipBack = 0f; val crossing = cross(p, dt, up)
            // out to the rail as the boats come together, back to the wheel when it is over
            val hw = helmWalk; o.bodyNow?.let { hw.tall = it.headUp }
            val mt = PoliceRun.mateBoards; if (up && !hw.away) { if (p.phase == Pursuit.Phase.CHECK || crossing || mt) hw.atRail(side) else if (o.ready && p.phaseT >= p.getUp) hw.out(side) }
            else if (hw.busy && crossing) hw.atRail(side)
            else if (hw.step == HelmWalk.Step.RAIL && !up && !crossing) { if (mt) hw.reset() else hw.home(act.x, act.y, act.yaw) }
            if (!crossing && !hw.away) sit()
            hw.update(dt, act); if (hw.sound == 1) com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_DOOR, 0.9f, me[12], me[13]) else if (hw.sound == 2) com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_DOOR, 1f, me[12], me[13], 1f); hw.sound = 0; if (hw.busy) tread(hw.x, hw.y, 0)
            PoliceRun.away = hw.away && o.ready && !mt; if (hw.away && p.phase == Pursuit.Phase.LEAVE) p.waiting = true
            if (crossing) { }
            else if (hw.busy || !hw.away) holding = false
            else if (up) {
                act.body = Act.Body.STAND; act.x = -1.95f; act.y = side * 0.66f; act.z = SOLE; act.yaw = if (out != null) atan2(faceP[1] - side * 0.66f, faceP[0] + 1.95f) else side * PI.toFloat() / 2f; act.stance = 0.34f
                holding = p.phase == Pursuit.Phase.CHECK && p.phaseT > 1.4f
                act.lookPitch = if (holding) 0.55f else 0.1f; act.bend = if (p.phase == Pursuit.Phase.BOARD) 0.10f else 0.03f
                act.left = null
                if (p.phase == Pursuit.Phase.BOARD) {
                    // the coil swung back, then out over the rail with the line
                    val k = p.line; val q = sin(k * PI.toFloat()); hand.p[0] = -1.72f; hand.p[1] = side * (0.78f + 0.42f * k); hand.p[2] = 1.18f + 0.45f * q; hand.back[0] = 0f; hand.back[1] = 0f; hand.back[2] = 1f; hand.axis[0] = 1f; hand.axis[1] = 0f; hand.axis[2] = 0f; act.right = hand
                } else {
                    val out = p.phaseT < 1.4f                       // reaching across for them, then reading
                    hand.p[0] = -1.95f + side * 0.10f; hand.p[1] = side * (if (out) 1.18f else 1.00f); hand.p[2] = if (out) 1.28f else 1.36f; hand.back[0] = 0f; hand.back[1] = side; hand.back[2] = 0f; hand.axis[0] = 0f; hand.axis[1] = 0f; hand.axis[2] = 1f; act.right = hand
                }
            } else {
                holding = false
            }
            if (have) o.update(me, act, dt)
            feet = o.ready && (hw.away || walk.over || p.custody)
            // the eyes: yours, wherever your feet are
            if (feet && PoliceRun.mineToBoard && !o.eye[0].isNaN() && (com.blazebaal.venice.ui.Controls.cameraMode == 2 || p.phase == Pursuit.Phase.CHECK || p.custody)) { talk = min(1f, talk + dt / 0.9f); val l = lookV; outer = (outer + dt / (if (swimming) 0.55f else -0.7f)).coerceIn(0f, 1f); if (swimming) chase(dt, chaseE, l) else if (hw.busy) hw.gaze(act, l) else if (crossing) walk.gaze(faceP[0], faceP[1], faceP[2], act.z + 1.62f, l) else if (out != null) { val gx = faceP[0] - act.x; val gy = faceP[1] - act.y; val gz = faceP[2] - 0.05f - (act.z + 1.62f); val gn = max(0.3f, sqrt(gx * gx + gy * gy + gz * gz)); l[0] = gx / gn; l[1] = gy / gn; l[2] = gz / gn }      // whoever came out to you, wherever they stand
                else { l[0] = cos(act.yaw); l[1] = sin(act.yaw); l[2] = -0.12f }
                val q = 1f - exp(-dt * (if (swimming) 14f else 5f)); val ok = outer * outer * (3f - 2f * outer); if (outer > 0f) for (i in 0..2) eyeTo[i] = o.eye[i] + ((me[i] * chaseE[0] + me[4 + i] * chaseE[1] + me[8 + i] * chaseE[2] + me[12 + i]) - o.eye[i]) * ok else o.eye.copyInto(eyeTo); val fw = 0.07f * (1f - ok); val dl = max(0.2f, hypot(l[0], l[1])); eyeTo[0] += (me[0] * l[0] + me[4] * l[1]) / dl * fw; eyeTo[1] += (me[1] * l[0] + me[5] * l[1]) / dl * fw; for (i in 0..2) { val g = me[i] * l[0] + me[4 + i] * l[1] + me[8 + i] * l[2]; talkDir[i] += (g - talkDir[i]) * (if (talk < 0.05f) 1f else q); talkEye[i] = if (talkEye[i].isNaN() || talk < 0.05f) eyeTo[i] else talkEye[i] + (eyeTo[i] - talkEye[i]) * (1f - exp(-dt * (if (outer > 0f) 20f else 12f))) } }
            else talk = max(0f, talk - dt / 0.6f)
        } else { talk = 0f; talkEye[0] = Float.NaN; val pq = p.call.pose; if (relief != null && pq != null) { relieve(p, decks, pq, min(MOST, (pq.size - 6) / NpcBoats.RIDER_F), dt); p.waiting = relief != null } else decksFor = null; feet = false; seated(); if (!up) officer?.let { it.release(); officer = null } }
    }
    /** in the seat, the hands on the wheel, ready to get up */
    private fun sit() { val q = HelmWalk.SEAT; act.body = Act.Body.SIT; act.x = q[0]; act.y = q[1]; act.z = q[2]; act.seat = q[2] - SOLE; act.yaw = 0f; act.left = null; act.right = null; act.bend = 0.10f; act.twist = 0f; act.lean = 0f; act.side = 0f; act.lookYaw = 0f; act.lookPitch = 0.1f; act.stance = 0.26f }
    // ---------------------------------------------------------------- armed (core/Armed): one at the wheel, one with the gun; then both on their feet, giving up
    /** what draws guns, flashes and holes, from the renderer */ var armed: ArmedScene? = null; private val faces: () -> List<String> = { listOf(mateLook, suspectLook) }
    private var second: Actor? = null; private val gives = arrayOf(Surrender(0), Surrender(1)); private val giveActs = arrayOf(Act(), Act()); private val fell = BooleanArray(2); private var onFeet = false; private var givesOf: Armed? = null
    private fun armedPair(p: Pursuit, a: Armed, helm: Helms.Helm, dt: Float, d: Float) {
        if (com.blazebaal.venice.jobs.ArmedRun.facesOf !== faces) com.blazebaal.venice.jobs.ArmedRun.facesOf = faces
        if (givesOf !== a) { givesOf = a; fell.fill(false); onFeet = false }
        val st = helm.seat; val floor = st[2] - 0.46f; val m = mate ?: Actor(ctx).also { mate = it }; m.want(mateLook)
        val ox = me[12] - his[12]; val oy = me[13] - his[13]; val lx = his[0] * ox + his[1] * oy; val ly = his[4] * ox + his[5] * oy; val low = -p.call.model.lengthM * 0.30f
        // the one with the gun: aft of the wheel, low behind the side
        val g = giveActs[0]; g.x = max(low, st[0] - 1.25f); g.y = min(0.36f, p.call.model.beamM * 0.17f); g.z = floor; val to = atan2(ly - g.y, lx - g.x); a.shooter[0] = g.x + 0.30f * cos(to); a.shooter[1] = g.y + 0.30f * sin(to); a.shooter[2] = floor + 0.95f
        val w = giveActs[1]; if (a.step >= Armed.Step.STOPPED) { w.x = max(low, st[0] - 1.87f); w.y = -min(0.36f, p.call.model.beamM * 0.17f) } else { w.x = max(low + 0.9f, st[0] - 0.42f); w.y = -0.30f }; w.z = floor; val to2 = atan2(ly - w.y, lx - w.x); val o1 = atan2(w.y - g.y, w.x - g.x); val o2 = atan2(g.y - w.y, g.x - w.x)
        val s0 = a.yielding(0); val s1 = a.yielding(1)
        if (s0 >= 0f) gives[0].give(g, dt, s0, to, o1) else if (a.step == Armed.Step.STOPPED) gives[0].rise(g, dt, a.stepT, to) else gives[0].fight(g, dt, to, atan2(me[14] + 1.2f - his[14] - floor - 0.95f, max(3f, d)), a.raise, max(0f, 1f - a.theirShot / 0.16f))
        if (s0 < 0f && a.step <= Armed.Step.FIGHT) gunHands[0].before(m, g, his, to, atan2(me[14] + 1.2f - his[14] - floor - 0.95f, max(3f, d)), a.raise, Arm.PISTOL, false, dt)
        m.update(his, g, dt)
        // the other: at the wheel until the engine goes, then up from there
        if (a.step >= Armed.Step.BURST) { val o = second ?: Actor(ctx).also { second = it }; o.want(suspectLook); if (s1 >= 0f) gives[1].give(w, dt, s1, to2, o2) else if (a.step == Armed.Step.STOPPED) gives[1].rise(w, dt, a.stepT, to2) else gives[1].fight(w, dt, to2, 0f, 0f, 0f); o.update(his, w, dt); if (o.ready) onFeet = true }
        val sc = armed ?: return
        for (i in 0..1) { val x = (if (i == 0) m else second) ?: continue; if (!x.ready || i == 1 && !onFeet) continue; val h = x.handR; val at = FloatArray(3) { his[it] * h[0] + his[4 + it] * h[1] + his[8 + it] * h[2] + his[12 + it] }
            if (gives[i].dropped > 0f && (if (i == 0) s0 else s1) >= 0f) { if (!fell[i]) { fell[i] = true; val y = (if (i == 0) g else w).yaw - 1.2f; val c = cos(y) * 1.5f; val n = sin(y) * 1.5f; sc.dropped(at, his[0] * c + his[4] * n, his[1] * c + his[5] * n) }; continue }
            gunHands[i].after(x, his, dt, sc) }
    }
    private val gunHands = Array(2) { GunHand() }
    /** their boat's mesh: frame, numbers, glass (for the rounds) */
    private var motorData: FloatArray? = null
    /** their engines, to shoot at: the mesh and where each hangs this frame, as they are drawn */
    fun motors(): List<Pair<FloatArray, FloatArray>> { val s = PoliceRun.shown ?: return emptyList(); val h = hull ?: return emptyList(); val o = motorData ?: return emptyList(); if (h.mesh == null || handle.cowl != null) return emptyList(); val m = s.call.model; val e = h.engines(m.engines); val k = h.engineScale(m.maxHp / max(1, m.engines)); val st = if (s.armed != null && s.engine <= 0f) 0.55f else -s.pilot.steer * 0.35f; val c = cos(st) * k; val q = sin(st) * k
        return List(e.size / 3) { i -> o to place(hisHull, floatArrayOf(e[i * 3], e[i * 3 + 1], e[i * 3 + 2]), c, q, 0f, -q, c, 0f, 0f, 0f, k).copyOf() } }
    fun theirHull(): Triple<FloatArray, FloatArray, FloatArray?>? = hull?.takeIf { it.mesh != null }?.let { Triple(hisHull, it.data, it.glass) }
    // ---------------------------------------------------------------- over to the other boat (core/Boarding)
    /** your eyes while you are on your feet (world), where they look, how much the picture is theirs 0..1 */
    private val noNeck = floatArrayOf(Float.NaN, 0f, 0f); /** the officer's on his feet, whose eyes these are */ val neck get() = officer?.takeIf { it.ready }?.neck() ?: noNeck; val nape get() = officer?.takeIf { it.ready }?.nape() ?: noNeck
    val talkEye = floatArrayOf(Float.NaN, 0f, 0f); val talkDir = FloatArray(3); var talk = 0f; private set
    private val lookV = FloatArray(3); private val eyeTo = FloatArray(3); private val walk = Boarding(); private val faceP = FloatArray(3); private var decksFor: Pursuit? = null; @Volatile private var decks: Decks? = null; private var gone = false
    /** a point of the other boat in your own boat's frame */
    private fun toMine(x: Float, y: Float, z: Float): FloatArray { val v = FloatArray(3); for (i in 0..2) v[i] = his[i] * x + his[4 + i] * y + his[8 + i] * z + his[12 + i] - me[12 + i]; return FloatArray(3) { me[it * 4] * v[0] + me[it * 4 + 1] * v[1] + me[it * 4 + 2] * v[2] } }
    private fun toHis(x: Float, y: Float): FloatArray { val v = FloatArray(3); for (i in 0..2) v[i] = me[i] * x + me[4 + i] * y + me[8 + i] * SOLE + me[12 + i] - his[12 + i]; return FloatArray(2) { his[it * 4] * v[0] + his[it * 4 + 1] * v[1] + his[it * 4 + 2] * v[2] } }
    /** true: you are over there, or on the way, and [act] says how */
    private fun cross(p: Pursuit, dt: Float, up: Boolean): Boolean {
        val q = p.call.pose; val name = PoliceRun.hisHull; val n = if (q == null) 0 else min(MOST, (q.size - 6) / NpcBoats.RIDER_F)
        if (q == null || n == 0 || name.isEmpty() || !have) { p.waiting = false; return false }
        if (decksFor !== p) { decksFor = p; decks = null; gone = false; out = null; PoliceRun.swim.stop(); handle.reset(); p.walking = false; custody = null; custodyWait = 0f; tipAt = null; dunk = p.check?.let { Overboard(it.c, com.blazebaal.venice.live.Weather.rainIntensity(), it.c.hashCode().toLong() xor System.nanoTime()) }; walk.reset(-1.95f, p.side * 0.66f, SOLE, p.side * PI.toFloat() / 2f); worker.execute { try { decks = readMeshFloats(ctx, "boats/parts/hull_$name.mesh")?.let { Decks(it, STRIDE) }; if (ownDecks == null) ownDecks = readMeshFloats(ctx, "boats/police/launch_1.mesh")?.let { Decks(it, STRIDE) } } catch (e: Throwable) { android.util.Log.e("Venice", "decks", e) } } }
        val d = decks; val k = p.check
        // the driver's face
        val o = 6; val u = out; val f = if (u != null) toMine(u[0], u[1], u[2] + 1.58f) else toMine(q[o + 1], q[o + 2], q[o + 3] + (if (q[o] > 0.5f) 1.58f else 0.72f)); f.copyInto(faceP)
        if (p.phase == Pursuit.Phase.CHECK && k != null && d != null && !gone && p.phaseT > 1.2f) { gone = true; if (dunk == null) dunk = Overboard(k.c, com.blazebaal.venice.live.Weather.rainIntensity(), System.nanoTime()); walk.reset(-1.95f, side * 0.66f, SOLE, side * PI.toFloat() / 2f); plan(p, d, q, n, Boarding.Place.DRIVER)
            // a closed cabin and no deck for two: they come out to you, and you talk from rail to rail
            out = if (walk.over) null else d.outside(if (his[4] * (me[12] - his[12]) + his[5] * (me[13] - his[13]) > 0f) 1f else -1f) }      // (the side is only settled as you come alongside)
        if (p.phase == Pursuit.Phase.CHECK && k != null && d != null && walk.over && !walk.walking && !(handle.busy && k.doing == null)) { val to = k.doing?.let { Boarding.placeOf(it.where) } ?: Boarding.Place.DRIVER; val w = if (to == Boarding.Place.OWN) walk.place else to; if (w != walk.place) plan(p, d, q, n, w) }
        // under arrest: cuffed there and brought over; nobody walks away and leaves them at the wheel
        val held = custody
        relieve(p, d, q, n, dt)
        if (held != null) {
            if (relief == null && reliefOf !== p && held.step >= Custody.Step.SIT && d != null && crew?.ready == true) { reliefOf = p; relief = Boarding().also { it.reset(0.02f, 0.10f, SOLE, PI.toFloat()); it.walk(Boarding.Place.OWN, listOf(floatArrayOf(-0.08f, 0.30f, SOLE), floatArrayOf(-0.62f, 0.40f, SOLE), floatArrayOf(-1.12f, 0.40f, SOLE), floatArrayOf(-1.50f, side * 0.45f, SOLE), floatArrayOf(-1.95f, side * 0.62f, SOLE))) }; reliefAt = 0 }
            if (PoliceRun.skipCustody) { PoliceRun.skipCustody = false; if (skipAt < 0f) skipAt = 0f }; if (skipAt >= 0f) { val was = skipAt; skipAt += dt; com.blazebaal.venice.ui.GameState.black = if (skipAt < 0.35f) skipAt / 0.35f else if (skipAt < 0.7f) 1f else 0f; if (was < 0.35f && skipAt >= 0.35f) held.skip() }
            held.update(dt); faceP[0] = held.him.x; faceP[1] = held.him.y; faceP[2] = held.him.z + (if (held.step <= Custody.Step.CUFF) 1.02f else 1.5f); walk.update(dt, held.him.x, held.him.y); holding = false; walk.pose(act, null, hand); act.ground = steps; held.hands(act, prisoner?.bodyNow); p.custodyText = held.text
            for (e in held.events) if (e == Custody.Ev.CLICK) com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_CUFFS, 0.8f, me[12], me[13]); val end = Custody.Ev.DONE in held.events; held.events.clear()
            if (end) { skipAt = -1f; custody = null; p.custody = false }; p.waiting = walk.over || p.custody || relief != null; return true
        }
        if (p.phase == Pursuit.Phase.LEAVE && p.ended == PatrolCheck.Verdict.ARREST && custodyOf !== p && (walk.over || out != null) && k != null && d != null && castOf === p && players.isNotEmpty()) {
            p.custody = true; p.waiting = true; custodyWait += dt; p.custodyText = "Si giri. Mani dietro la schiena."
            if (custodyWait > 14f) { custodyOf = p; p.custody = false }
            else if (!walk.walking && !walk.hopping) {
                // (who came out of a closed cabin is standing on their deck: over to them there)
                val fz = decks?.height(q[o + 1], q[o + 2]) ?: Float.NaN; val s = if (u != null) toMine(u[0], u[1], u[2]) else toMine(q[o + 1], q[o + 2], if (q[o] > 0.5f || fz.isNaN()) q[o + 3] - (if (q[o] > 0.5f) 0f else 0.46f) else fz)
                if (walk.place != Boarding.Place.DRIVER) { plan(p, d, q, n, Boarding.Place.DRIVER); if (walk.place != Boarding.Place.DRIVER) custodyWait = 99f }
                else if (hypot(walk.x - s[0], walk.y - s[1]) > 1.7f || abs(walk.z - s[2]) > 0.6f) custodyWait = 99f
                else { custodyOf = p; prisonerOf = p; prisonerLook = castLooks[0]; cuffed = true; val a = acts[0]; val hx = his[0] * cos(a.yaw) + his[4] * sin(a.yaw); val hy = his[1] * cos(a.yaw) + his[5] * sin(a.yaw); players[0].let { b -> b.reframe(his, me); prisoner?.release(); prisoner = b; players[0] = Actor(ctx) }; custody = Custody(walk, side, s[0], s[1], s[2], atan2(me[4] * hx + me[5] * hy, me[0] * hx + me[1] * hy)) }
            }
        }
        // it is decided: back over the rail before the boats part
        if (p.phase >= Pursuit.Phase.LEAVE && !p.custody && walk.over && walk.place != Boarding.Place.OWN && !walk.hopping) walk.back(side)
        p.waiting = walk.over || p.overboard || p.custody || relief != null
        if (p.overboard) { swims(p, dt); return true }
        if (!walk.over) return false
        if (PoliceRun.mineToBoard && !com.blazebaal.venice.jobs.CrewLink.sharing && !com.blazebaal.venice.jobs.CrewRun.riding && k != null && d != null && p.phase == Pursuit.Phase.CHECK && !walk.walking) dunk?.due(dt, k.patience, k.doing != null || handle.busy || k.ask != null || k.log.size < 3)?.let { if (tip(d, k, it)) { p.overboard = true; swims(p, dt); return true } }
        // what the check is done with (core/Handle): it starts once you are there
        val doing = k?.doing; p.walking = doing != null && walk.walking && p.phase == Pursuit.Phase.CHECK; val there = doing != null && !walk.walking
        if (there && doing == PatrolCheck.Act.ENGINE && !handle.busy && !handle.hasEngine) atEngine(p)
        handle.update(dt, if (there) doing else null, k?.doingT ?: 0f, if (k == null || k.refusedBreath) Float.NaN else k.c.alcohol)
        for (e in handle.events) when (e) { Handle.Ev.BEEP -> com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_BEEP, 0.6f); Handle.Ev.LATCH -> com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_KEY, 0.7f, me[12], me[13]); Handle.Ev.DOWN -> com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SLAP, 0.4f, me[12], me[13]); else -> { } }; handle.events.clear()
        val eng = handle.act == PatrolCheck.Act.ENGINE; walk.update(dt, if (eng) engAt[0] else faceP[0], if (eng) engAt[1] else faceP[1]); holding = walk.pose(act, if (handle.busy) null else doing, hand); act.ground = steps
        if (handle.busy) { handle.yours(act, walk, themP[0], themP[1], themP[2]); if (eng) engAt.copyInto(faceP) else if (handle.papers == Handle.Where.YOURS || handle.tester == Handle.Where.YOURS && handle.t > 6f) act.right?.p?.let { faceP[0] = it[0]; faceP[1] = it[1]; faceP[2] = it[2] + 0.06f } }
        return true
    }
    // ---------------------------------------------------------------- into the canal and out again (core/Swim)
    private var skipAt = -1f; private var custody: Custody? = null; private var custodyOf: Pursuit? = null; private var custodyWait = 0f; private var cuffed = false; private var cuffsM: Mesh? = null
    private val hisSteps: (Float, Float) -> Float = { x, y -> custody?.him?.ground(x, y, theirs) ?: SOLE }
    private var dunk: Overboard? = null; private var tipAt: FloatArray? = null; private var tipT = 0f; private var outer = 0f; private var look3 = 0f; private var camD = 3f; private val gripL = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f, Grip.Kind.FLAT); private val gripR = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f, Grip.Kind.FLAT)
    /** is it a wall there (world); set by the renderer. Splashes it is to draw: x, y, size */
    var solid: (Float, Float) -> Boolean = { _, _ -> false }; val wet = ArrayList<FloatArray>()
    /** the picture turned by the player's finger while you swim */
    fun lookBy(a: Float) { look3 = Pilot.wrap(look3 + a) }
    val swimming get() = PoliceRun.swim.active
    private var hulls: List<FloatArray> = emptyList()
    private val free: (Float, Float) -> Boolean = { x, y -> Swim.clear(x, y, hulls) && !solid(me[0] * x + me[4] * y + me[12], me[1] * x + me[5] * y + me[13]) }
    /** pushed, or slipped: false when there is no water to fall into */
    private fun tip(d: Decks, k: PatrolCheck, why: Overboard.Why): Boolean {
        val b = d.box; val m = toMine(b[0], b[1], 0f); hulls = listOf(floatArrayOf(0.1f, 0f, 4.55f, 1.25f), floatArrayOf(m[0], m[1], b[2], b[3]))
        if (!free(Swim.EDGE - 0.9f, 0f) || !free(Swim.EDGE - 0.9f, side * 1.2f)) return false
        val e = Overboard.side(walk.x, walk.y, walk.z, side, theirs, free) ?: return false; tipAt = e; tipT = 0f
        k.log.add(PatrolCheck.Said(Instinct.WHO, if (why == Overboard.Why.SHOVE) "Mi ha spinto! Questa la paga: decidi sapendo che ha messo le mani addosso a un agente." else "Il legno è fradicio, mi è partito il piede."))
        com.blazebaal.venice.ui.Events.post(if (why == Overboard.Why.SHOVE) "TI HA SPINTO!" else "SCIVOLI!", com.blazebaal.venice.ui.Events.WARN, "", cooldownMs = 0)
        val go = e[1] - 0.42f; if (go > 0.05f) walk.walk(walk.place, listOf(floatArrayOf(walk.x + cos(e[0]) * go, walk.y + sin(e[0]) * go, walk.z)))
        return true
    }
    private fun swims(p: Pursuit, dt: Float) {
        val s = PoliceRun.swim; val e = tipAt; holding = false; act.ground = null
        if (e != null) {
            // two quick steps to keep your balance, and the side of the boat is there
            tipT += dt; walk.update(dt * 1.5f, walk.x + cos(e[0]), walk.y + sin(e[0])); walk.pose(act, null, hand); act.bend = 0.18f; act.ground = steps
            if (!walk.walking && abs(Pilot.wrap(e[0] - walk.yaw)) < 0.35f || tipT > 2.5f) { tipAt = null; look3 = walk.yaw; camD = 3f; s.fall(walk.x, walk.y, walk.z, walk.yaw, side, e[2]); PoliceRun.swimOn = false; PoliceRun.tapHaul = false; PoliceRun.tapHook = false }
            return
        }
        // the arms pull where you look
        s.update(dt, Pilot.wrap(look3 - s.yaw) * 1.7f, PoliceRun.swimOn, free)
        if (PoliceRun.tapHaul) { PoliceRun.tapHaul = false; s.grab() }; if (PoliceRun.tapHook) { PoliceRun.tapHook = false; s.help() }; s.climb()
        for (v in s.events) { fun at(z: Float) { wet.add(floatArrayOf(me[0] * s.x + me[4] * s.y + me[12], me[1] * s.x + me[5] * s.y + me[13], z)) }; when (v) { Swim.Ev.SPLASH -> at(1f); Swim.Ev.STROKE -> at(0.16f); Swim.Ev.OUT -> at(0.25f); else -> { } } }
        val done = Swim.Ev.DONE in s.events; s.events.clear()
        val gx = Swim.EDGE - s.x; val gy = -s.y; PoliceRun.ladderM = hypot(gx, gy); PoliceRun.ladderAt = Pilot.wrap(atan2(gy, gx) - look3)
        if (done || !s.active) { p.overboard = false; walk.reset(Swim.HOME, side * 0.60f, SOLE, walk.yaw); gone = false; return }
        s.pose(act, gripL, gripR)
    }
    /** the picture from behind and above, while you are in the water: the eye into [e], the way it looks into [l] (your boat's frame) */
    private fun chase(dt: Float, e: FloatArray, l: FloatArray) {
        val s = PoliceRun.swim; val home = s.step.ordinal >= Swim.Step.REACH.ordinal
        if (home) look3 += Pilot.wrap((if (s.step == Swim.Step.ABOARD) 0.35f * side else -0.45f) - look3) * (1f - exp(-dt * 1.6f))
        // over the side: the picture swings round to the way aft, clear of their hull, and that is where you swim
        else if (s.step == Swim.Step.FALL || s.step == Swim.Step.SINK) look3 += Pilot.wrap(side * 2.95f - look3) * (1f - exp(-dt * 2.4f))
        val tz = max(0.25f, s.hips + 0.35f); val c = cos(look3); val q = sin(look3); val h = if (s.step == Swim.Step.WATER) 1.15f else 1.45f
        // nearer when there is a wall or a cabin behind you
        var d = 0.9f; while (d < 3.2f) { val x = s.x - c * (d + 0.3f); val y = s.y - q * (d + 0.3f); if (solid(me[0] * x + me[4] * y + me[12], me[1] * x + me[5] * y + me[13]) || s.step == Swim.Step.WATER && !Swim.clear(x, y, hulls)) break; d += 0.15f }
        camD += (d - camD) * (1f - exp(-dt * (if (d < camD) 9f else 2f))); val up = h + max(0f, 2.4f - camD) * 0.7f
        e[0] = s.x - c * camD; e[1] = s.y - q * camD; e[2] = tz + up; l[0] = s.x + c * 0.7f - e[0]; l[1] = s.y + q * 0.7f - e[1]; l[2] = tz - e[2]; val n = sqrt(l[0] * l[0] + l[1] * l[1] + l[2] * l[2]); for (i in 0..2) l[i] /= n
    }
    private val chaseE = FloatArray(3)
    // ---------------------------------------------------------------- the papers, the breath tester, the cowling (core/Handle)
    private val handle = Handle(); private val themP = FloatArray(3); private val engAt = FloatArray(3); private var engI = -1; private var engK = 1f; private var lowM: Mesh? = null; private var cowlM: Mesh? = null; private var blockM: Mesh? = null; private var blockFor = -1; private var testM: Mesh? = null; private var digitM: Mesh? = null; private var digitFor = Float.NaN; private val o9 = FloatArray(9)
    private fun dropHandle(gl: Boolean) { if (gl) { lowM?.release(); cowlM?.release(); blockM?.release(); testM?.release(); digitM?.release() }; lowM = null; cowlM = null; blockM = null; blockFor = -1; testM = null; digitM = null; digitFor = Float.NaN; handle.reset() }
    /** a point of your own boat's frame in the other's */
    private val inHis: (Float, Float, Float) -> FloatArray = { x, y, z -> val v = FloatArray(3) { me[it] * x + me[4 + it] * y + me[8 + it] * z + me[12 + it] - his[12 + it] }; FloatArray(3) { his[it * 4] * v[0] + his[it * 4 + 1] * v[1] + his[it * 4 + 2] * v[2] } }
    /** the outboard you are standing at, if your hands get round its cowling and there is a place to put it down */
    private fun atEngine(p: Pursuit) {
        engI = -1; val h = hull ?: return; if (h.mesh == null || outboard == null || cowlM == null) return; val m = p.call.model; val e = h.engines(m.engines); val k = h.engineScale(m.maxHp / max(1, m.engines)); var best = 9f; val st = -p.pilot.steer * 0.35f
        val hx = his[0] * cos(st) + his[4] * sin(st); val hy = his[1] * cos(st) + his[5] * sin(st); val yaw = atan2(me[4] * hx + me[5] * hy, me[0] * hx + me[1] * hy)
        for (i in 0 until e.size / 3) { val a = toMine(e[i * 3], e[i * 3 + 1], e[i * 3 + 2]); val d = hypot(a[0] - walk.x, a[1] - walk.y); if (d < best && Handle.within(walk, a[0], a[1], a[2], yaw, k)) { val s = Handle.beside(walk, a[0] - cos(yaw) * 0.3f * k, a[1] - sin(yaw) * 0.3f * k, theirs) ?: continue
            best = d; engI = i; engK = k; handle.engine(a[0], a[1], a[2], yaw, k, s[0] + cos(yaw) * 0.44f * k, s[1] + sin(yaw) * 0.44f * k, s[2] - Handle.SEAM * k); engAt[0] = a[0] - cos(yaw) * 0.36f * k; engAt[1] = a[1] - sin(yaw) * 0.36f * k; engAt[2] = a[2] + 0.45f * k } }
    }
    /** the things in people's hands, with the generic program */
    private fun handled(p: Program) {
        val o = officer; val a = players.firstOrNull(); val q = handle; if (!q.busy || o == null || !o.ready) return
        fun held(w: Handle.Where, up: Float, tilt: Boolean, f: () -> Unit) {
            val them = w == Handle.Where.THEIRS; if (w == Handle.Where.NONE || them && a?.ready != true) return; val h = if (them) a!!.handR else o.handR; val m = if (them) his else me; val y = if (them) acts[0].yaw else act.yaw; val fx = m[0] * cos(y) + m[4] * sin(y); val fy = m[1] * cos(y) + m[5] * sin(y)
            if (tilt) q.hold(them, fx, fy, o9) else { o9[0] = fx * 0.8f; o9[1] = fy * 0.8f; o9[2] = -0.6f; o9[3] = -fy; o9[4] = fx; o9[5] = 0f; o9[6] = fx * 0.6f; o9[7] = fy * 0.6f; o9[8] = 0.8f }
            val u = if (them) -up * 2.6f else up; for (i in 0..2) { loc[i] = o9[i]; loc[4 + i] = o9[3 + i]; loc[8 + i] = o9[6 + i]; loc[12 + i] = h[i] + o9[6 + i] * u }; loc[3] = 0f; loc[7] = 0f; loc[11] = 0f; loc[15] = 1f; p.mat4("uModel", loc); f()
        }
        held(q.papers, 0f, false) { bindAtlas(p); parts["papers"]?.draw() }
        held(q.tester, 0.03f, true) { val m = testM ?: PoliceKit.tester().let { MeshIndex.prepare(it); Mesh(it) }.also { testM = it }; m.draw()
            val v = q.reading; if (!v.isNaN()) { if (digitFor != v) { digitM?.release(); digitM = PoliceKit.digits(v, v > Citizen.LIMIT).let { MeshIndex.prepare(it); Mesh(it) }; digitFor = v }; digitM?.draw() } }
    }
    // ---- your colleague takes the boat you stopped away: out of the cabin, over the two rails, to its wheel, before the boats part
    private var relief: Boarding? = null; private var reliefOf: Pursuit? = null; private var reliefAt = 0; private var reliefT = 0f
    private fun relieve(p: Pursuit, d: Decks?, q: FloatArray, n: Int, dt: Float) {
        val r = relief ?: run { PoliceRun.relief = false; return }; PoliceRun.relief = custody == null; reliefT = if (reliefAt == 0 && r.x > -0.1f) 0f else reliefT + dt; if (r.x in -1.6f..0.1f && reliefAt == 0) helmWalk.push(dt); r.update(dt, Float.NaN, 0f)
        if (PoliceRun.relief && PoliceRun.skipCustody || reliefT > 25f || d == null || reliefOf !== p) { PoliceRun.skipCustody = false; relief = null; PoliceRun.relief = false; return }
        if (r.walking || r.hopping) return
        if (reliefAt == 0) { reliefAt = 1; plan(p, d, q, n, Boarding.Place.DRIVER, r); if (!r.walking) relief = null } else relief = null
        if (relief == null) PoliceRun.relief = false
    }
    private fun plan(p: Pursuit, d: Decks, q: FloatArray, n: Int, to: Boarding.Place, walk: Boarding = this.walk) {
        val folk = List(n) { val u = if (it == 0) out else null; if (u != null) floatArrayOf(u[0], u[1]) else floatArrayOf(q[6 + it * NpcBoats.RIDER_F + 1], q[6 + it * NpcBoats.RIDER_F + 2]) }; val a = toHis(-2.55f, side * 0.7f); val b = toHis(-1.45f, side * 0.7f); val hisSide = if ((a[1] + b[1]) > 0f) 1f else -1f
        val tr = hull?.transomX; val eng = to == Boarding.Place.STERN && p.check?.doing == PatrolCheck.Act.ENGINE && tr != null
        val t = when (to) { Boarding.Place.STERN -> if (eng) floatArrayOf(tr!! - 0.24f, 0f) else floatArrayOf(-9f, 0f); Boarding.Place.MIDDLE -> floatArrayOf(folk[0][0] + 1.6f, 0f); else -> folk[0] }
        // (a long hull may have nothing under the rail there: then a step further along it)
        var w: List<FloatArray>? = null; for (more in floatArrayOf(0f, 0.6f, 1.3f)) { w = d.way(hisSide, min(a[0], b[0]) - more, max(a[0], b[0]) + more, t[0], t[1], if (to == Boarding.Place.DRIVER) 0.85f else if (eng) 0.62f else 0.3f, folk, if (to == Boarding.Place.DRIVER) (out?.let { it[2] + 1.58f } ?: (q[9] + (if (q[6] > 0.5f) 1.58f else 0.72f))) else Float.NaN); if (w != null) break }
        if (w == null) return
        walk.visit(to, w.map { toMine(it[0], it[1], it[2]) }, side, ownDecks)
    }
    private val steps: (Float, Float) -> Float = { x, y -> walk.ground(x, y, theirs) }
    private val theirs: (Float, Float) -> Float = { u, v -> val h = toHis(u, v); val z = decks?.height(h[0], h[1]) ?: Float.NaN; if (z.isNaN()) z else toMine(h[0], h[1], z)[2] }
    private var ownDecks: Decks? = null
    // ---------------------------------------------------------------- the colleague aboard, and whoever has been arrested
    private val fitLook = BoatLook()
    private val armUp = Grip(FloatArray(3), floatArrayOf(0f, 1f, 0f), floatArrayOf(-1f, 0f, 0f), 0.02f)
    private var crew: Actor? = null; private val crewAct = Act(); private var crewLook = ""; private var crewFor = ""; private var gunUp = false
    private val gr = PoliceCrew.grip(0.018f); private val gl = PoliceCrew.grip(0.022f)
    private val tiedL = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.03f, slips = false); private val tiedR = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.03f, slips = false)
    private var prisoner: Actor? = null; private val prisonerAct = Act(); private var prisonerLook = ""; private var prisonerOf: Pursuit? = null
    private fun crewAct(p: Pursuit?, dt: Float, look: String) {
        if (broken || !have) return
        if (crewLook.isEmpty() || crewFor != look) {
            // somebody else than you, in the same uniform; the same colleague for the whole shift
            crewFor = look; val mine = try { Look.decode(look).preset } catch (e: Exception) { "" }
            val l = Presets.all.filter { it.metahuman && it.id != mine }; val r = java.util.Random(PoliceRun.shift); val c = Look(preset = l[r.nextInt(l.size)].id)
            crewLook = (JobRules.uniforms["polizia"]?.on(c) ?: c).encode()
        }
        // after an arrest it is the colleague who takes the other boat to the quay
        val away = p != null && p.taken && p.over && !p.custody && relief == null || com.blazebaal.venice.jobs.CrewRun.let { it.riding || it.aboard.isNotEmpty() } || com.blazebaal.venice.jobs.RaidRun.mateAway      // real colleagues are aboard: he stays ashore
        if (away) { crew?.release(); crew = null; gunUp = false }
        else {
            val k = crew ?: Actor(ctx).also { crew = it }; k.want(crewLook); val a = crewAct
            var to = 0f; var near = false
            if (p != null) { val dx = p.boat.x - me[12]; val dy = p.boat.y - me[13]; to = atan2(me[4] * dx + me[5] * dy, me[0] * dx + me[1] * dy); near = p.dist < 260f && p.seen }
            val c = PoliceRun.crate ?: p?.crates?.filter { !it.got }?.minByOrNull { hypot(it.x - me[12], it.y - me[13]) }; var sd = 1f; val cd = if (c == null) 99f else { val dx = c.x - me[12]; val dy = c.y - me[13]; if (me[4] * dx + me[5] * dy < 0f) sd = -1f; hypot(dx, dy) }
            val duty = when {
                cd < 11f -> PoliceCrew.Duty.CRATE
                p != null && p.phase == Pursuit.Phase.TOW -> PoliceCrew.Duty.TOW
                p != null && p.call.kind == PoliceCall.Kind.SPEED && p.phase == Pursuit.Phase.SPOT && p.measured == 0f && near && p.dist < p.laserReach -> PoliceCrew.Duty.GUN
                p != null && (p.phase == Pursuit.Phase.ORDER || p.phase == Pursuit.Phase.YIELD) && near -> PoliceCrew.Duty.POINT
                else -> PoliceCrew.Duty.WATCH
            }
            gunUp = duty == PoliceCrew.Duty.GUN; a.ground = null; a.soft = false
            val w = relief; if (w != null) { w.pose(a, null, gr); a.right = null; a.left = null; a.ground = { x, y -> w.ground(x, y, theirs) } } else PoliceCrew.pose(a, gr, gl, duty, to, near, sd, time)
            k.update(me, a, dt)
        }
        // ---- on the bench across the stern until the next call
        if (away && p != null && p.taken && prisonerOf !== p) { prisonerOf = p; cuffed = p!!.ended == PatrolCheck.Verdict.ARREST || p.verdict == Papers.Verdict.ARREST; prisonerLook = if (p.call.citizen != null && castOf === p && castLooks.isNotEmpty()) castLooks[0] else if (lookFor === p) suspectLook else "" }
        com.blazebaal.venice.jobs.SceneRun.let { q -> if (q.mineLook.isNotEmpty()) { prisonerLook = q.mineLook; cuffed = true; prisonerOf = PoliceRun.run; q.mineLook = "" } }
        benched(dt)
        if (prisonerLook.isNotEmpty()) {
            val q = prisoner ?: Actor(ctx).also { prisoner = it }; q.want(prisonerLook); val a = prisonerAct
            val h = custody; a.ground = null; a.hold = -1; a.soft = false
            if (h != null) { h.pose(a, q.bodyNow); if (a.body != Act.Body.SIT) a.ground = hisSteps } else { a.lean = 0f; a.side = 0f; a.twist = 0f; a.left = null; a.right = null; PoliceCrew.prisoner(a, time, freeY()); if (cuffed) Custody.behind(a, tiedL, tiedR, true, q.bodyNow) }
            q.update(me, a, dt)
        }
    }
    // ---------------------------------------------------------------- the uniform's cap, vest and radio (core/PoliceKit)
    /** one officer's: fitted to the character on the worker, again whenever that one changes */
    private inner class Worn {
        private var of: ChrData? = null; private var kit: PoliceKit.Kit? = null; private var cap: Mesh? = null; private var radio: Mesh? = null; private var helmet: Mesh? = null; private var plates: Mesh? = null; private var gear = 0
        fun drop(gl: Boolean) { if (gl) { cap?.release(); radio?.release(); helmet?.release(); plates?.release() }; helmet = null; plates = null; cap = null; radio = null; kit = null; of = null }
        /** the shader's numbers for [c], null until they are there */
        fun fit(c: ChrData?, build: Float, /** core/net/MateBody's HELMET, ARMOUR */ gear: Int = 0): FloatArray? { this.gear = gear
            if (c == null) return null
            if (c !== of) {
                drop(true); of = c; val g = gen
                worker.execute {
                    try {
                        val rig = BodyRig(Array(c.joints.size) { c.joints[it].name }, IntArray(c.joints.size) { c.joints[it].parent }, FloatArray(c.joints.size * 3) { c.joints[it / 3].rest[12 + it % 3] })
                        val f = PoliceKit.Fit(rig); for (p in c.parts) {
                            f.add(p.kind, p.verts, p.nVerts)
                            if (p.kind == ChrData.TOP || p.kind == ChrData.OUTFIT || p.kind == ChrData.RB_BODY) { val ix = p.idx.duplicate().order(java.nio.ByteOrder.nativeOrder()); f.cover(p.verts, p.nIdx) { if (p.idx32) ix.getInt(it * 4) else ix.getShort(it * 2).toInt() and 0xffff } }
                        }
                        val k = f.build(build)
                        if (k != null) { MeshIndex.prepare(k.cap); MeshIndex.prepare(k.radio); MeshIndex.prepare(k.helmet); MeshIndex.prepare(k.plates); made.add { if (g == gen && of === c) { cap = Mesh(k.cap); radio = Mesh(k.radio); helmet = Mesh(k.helmet); plates = Mesh(k.plates); kit = k } } }
                    } catch (e: Throwable) { android.util.Log.e("Venice", "police cap", e) }
                }
            }
            return kit?.shader?.also { it[PoliceKit.ARMOUR] = if (gear and com.blazebaal.venice.core.net.MateBody.ARMOUR != 0) 1f else 0f }
        }
        inline fun draw(p: Program, at: (Int) -> Boolean) {
            val k = kit ?: return
            if (at(k.head)) { p.mat4("uModel", kitM); (if (gear and com.blazebaal.venice.core.net.MateBody.HELMET != 0) helmet else cap)?.draw() }
            if (at(k.chest)) { p.mat4("uModel", kitM); radio?.draw(); if (gear and com.blazebaal.venice.core.net.MateBody.ARMOUR != 0) plates?.draw() }
        }
    }
    // ---- everybody who sits on the bench across the stern (jobs/StationRun.hold): each in his own place, whoever comes after him
    private class Sat(val body: Actor) { val act = Act(); val l = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.030f, Grip.Kind.WRAP, slips = false); val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.030f, Grip.Kind.WRAP, slips = false); var cuffed = false; var here = false }
    private val sat = LinkedHashMap<Int, Sat>()
    /** the middle of the first place nobody has */ private fun freeY() = com.blazebaal.venice.jobs.StationRun.let { it.SEAT_Y[it.free().coerceAtLeast(0)] }
    private fun benched(dt: Float) {
        val R = com.blazebaal.venice.jobs.StationRun; val l = R.seen; for (q in sat.values) q.here = false
        for (h in l) {
            // the one whose handcuffs have just gone on here is him: the same body goes on sitting where it sat down
            if (h.look.isEmpty() && prisonerLook.isNotEmpty() && h.raid == 0) h.look = prisonerLook; if (h.look.isEmpty()) continue
            if (h.off || h === R.aboard && R.swapped) { h.shown = false; continue }
            val s = sat.getOrPut(h.uid) { val p = prisoner; if (h.raid == 0 && p != null && prisonerLook.isNotEmpty() && (custody == null || custody!!.step == Custody.Step.DONE)) { prisoner = null; prisonerLook = ""; custody = null; Sat(p) } else Sat(Actor(ctx)) }
            s.here = true; s.cuffed = h.cuffed; s.body.want(h.look); val a = s.act; a.ground = null; a.hold = -1; a.soft = false; a.lean = 0f; a.side = 0f; a.twist = 0f; a.left = null; a.right = null; PoliceCrew.prisoner(a, time + h.uid * 1.7f, R.SEAT_Y[h.seat]); if (h.cuffed) Custody.behind(a, s.l, s.r, true, s.body.bodyNow); s.body.update(me, a, dt); h.shown = s.body.ready
        }
        val i = sat.entries.iterator(); while (i.hasNext()) { val q = i.next().value; if (!q.here) { q.body.release(); i.remove() } }
        // (one who was let go, or who never came to sit there)
        if (prisonerLook.isNotEmpty() && custody == null && PoliceRun.run != null && PoliceRun.run !== prisonerOf) { prisonerLook = ""; prisoner?.release(); prisoner = null }
    }
    private val kitM = FloatArray(16); private val kits = Array(3) { Worn() }; private var helmsman: Driver? = null
    /** whoever is carried on this launch or another (render/CrewScene), and whether he is to be seen */ var mates: () -> List<Triple<Actor, Boolean, Int>> = { emptyList() }; /** the speed guns in their hands */ var lasers: () -> List<FloatArray> = { emptyList() }; private val mateKits = HashMap<Actor, Worn>()
    /** caps and radios with the generic program [p]: the colleague's, the officer's on their feet, and those of the player at the
     *  helm ([d], null: not drawn; [inside]: the camera is in their head). Before those people are drawn: it dresses them too */
    fun kit(p: Program, d: Driver?, inside: Boolean, visible: (Float, Float, Float) -> Boolean) {
        if (!have || broken) return
        val a = crew; val o = officer
        a?.kit = kits[0].fit(a?.chr, a?.wears?.build ?: 0f); o?.kit = kits[1].fit(o?.chr, o?.wears?.build ?: 0f, com.blazebaal.venice.jobs.Armory.gear)
        if (helmsman !== d) { helmsman?.kit = null; helmsman = d }
        d?.kit = kits[2].fit(d?.chr, d?.look?.build ?: 0f, com.blazebaal.venice.jobs.CrewRun.let { if (it.riding) it.body(it.driverWho)?.flags ?: 0 else com.blazebaal.venice.jobs.Armory.gear })
        if (!visible(me[12], me[13], 6f) || Scope.outside) return
        glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        if (a != null) kits[0].draw(p) { a.jointMatrix(it, kitM) }
        // and everybody who rides: the same cap, radio and vest on them as on whoever drives
        val m0 = mates(); mateKits.keys.retainAll { q -> m0.any { it.first === q }.also { on -> if (!on) mateKits[q]?.drop(true) } }
        for ((q, on, w) in m0) { val k = mateKits.getOrPut(q) { Worn() }; q.kit = k.fit(q.chr, q.wears.build, w); if (on && !q.hidden) k.draw(p) { q.jointMatrix(it, kitM) } }
        // the cuffs, between the prisoner's wrists as soon as the first has clicked
        fun cuffsOn(t: Actor, u: Float) {
            val m = cuffsM ?: PoliceKit.cuffs().let { MeshIndex.prepare(it); Mesh(it) }.also { cuffsM = it }; val a = t.handL; val b = t.handR; var dx = a[0] - b[0]; var dy = a[1] - b[1]; val n = hypot(dx, dy)
            if (n > 0.02f && n < 0.4f) { dx /= n; dy /= n; loc[0] = dy; loc[1] = -dx; loc[2] = 0f; loc[3] = 0f; loc[4] = dx; loc[5] = dy; loc[6] = 0f; loc[7] = 0f; loc[8] = 0f; loc[9] = 0f; loc[10] = 1f; loc[11] = 0f; loc[12] = (a[0] + b[0]) / 2; loc[13] = (a[1] + b[1]) / 2; loc[14] = (a[2] + b[2]) / 2 + 0.075f; loc[15] = 1f
                Mat4.mul(me, loc, tmp); p.mat4("uModel", tmp); m.draw() }
        }
        prisoner?.let { t -> if (t.ready && prisonerLook.isNotEmpty() && cuffed && (custody?.closed ?: 2) > 0) cuffsOn(t, prisonerAct.yaw) }; for (q in sat.values) if (q.body.ready && q.cuffed) cuffsOn(q.body, 0f)
        if (o != null && feet && !o.hidden && (talk <= 0.45f || outer > 0.35f)) kits[1].draw(p) { o.jointMatrix(it, kitM) }
        if (d != null && !feet && !inside && !d.hidden && !com.blazebaal.venice.jobs.RaidRun.taking) kits[2].draw(p) { d.jointMatrix(it, kitM) }
        p.mat4("uModel", me)
    }
    private var helmFor: HullModel? = null; private var helmIs: Helms.Helm? = null
    private fun helmOf(m: BoatModels.Model, h: HullModel): Helms.Helm? {
        if (helmFor !== h) { helmFor = h; val e = h.engines(1); helmIs = Helms.forBoat(m.id, h.centre, e[0], e[2], h.engineScale(m.maxHp / max(1, m.engines))) }
        return helmIs
    }
    private val folk = PoliceFolk(ctx)
    /** the mission's people; [t], [amp]: the sea's */
    fun folk(dt: Float, t: Float, amp: Float) { if (!broken && have) try { folk.update(me, dt, t, amp) } catch (e: Throwable) { android.util.Log.e("Venice", "mission people", e); broken = true } }
    fun draw(vp: FloatArray, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) {
        PoliceRun.markMission(vp, me[12], me[13])
        if (!broken) try {
            if (!Scope.outside) folk.draw(vp, sunDir, sun, sky, cam, visible)
            if (!Scope.outside) { crew?.let { if (it.ready) it.draw(vp, false, sunDir, sun, sky, cam, 1f) }; prisoner?.let { if (it.ready) it.draw(vp, false, sunDir, sun, sky, cam, 1f) } }
        } catch (e: Throwable) { android.util.Log.e("Venice", "police crew", e); broken = true }
        val p = PoliceRun.shown
        if (p == null && seated0 && feet && !broken) try { officer?.draw(vp, talk > 0.45f, sunDir, sun, sky, cam, 1f) } catch (e: Throwable) { android.util.Log.e("Venice", "police ashore", e); broken = true }
        if (p == null || broken) return
        try {
            if (visible(p.boat.x, p.boat.y, 4f)) { suspect?.let { if (it.ready && hull?.mesh != null && !(p.armed != null && onFeet)) it.draw(vp, false, sunDir, sun, sky, cam, 1f) }; if (p.armed != null && onFeet) second?.draw(vp, false, sunDir, sun, sky, cam, 1f); mate?.let { if (it.ready && hull?.mesh != null) it.draw(vp, false, sunDir, sun, sky, cam, 1f) } }
            if (castReady && visible(p.boat.x, p.boat.y, 4f)) for (i in players.indices) if (i > 0 || prisonerOf !== p || p.over && relief == null || prisoner?.ready != true && relief == null) players[i].draw(vp, false, sunDir, sun, sky, cam, 1f)
            if (feet) officer?.draw(vp, talk > 0.45f && outer <= 0.35f, sunDir, sun, sky, cam, 1f)
        } catch (e: Throwable) { android.util.Log.e("Venice", "police people", e); broken = true }
        // where it is in the picture, for the HUD's mark
        val x = p.boat.x; val y = p.boat.y; val z = 2.6f; val w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
        if (w > 1f && PoliceRun.run != null) { PoliceRun.markX = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w * 0.5f + 0.5f; PoliceRun.markY = 0.5f - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w * 0.5f } else PoliceRun.markX = Float.NaN
    }

    // ---------------------------------------------------------------- light
    private fun glow(n: NavLights, x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, s: Float) = n.light(me[0] * x + me[4] * y + me[8] * z + me[12], me[1] * x + me[5] * y + me[9] * z + me[13], me[2] * x + me[6] * y + me[10] * z + me[14], r, g, b, s)
    /** the blue lamps by day and night, the navigation lights after dark ([k] 0..1) */
    fun lights(n: NavLights, k: Float) {
        // the other patrols on their way with the blue lamps going
        PoliceRun.radio?.let { r -> val t = (time * 1.9f) % 1f; for (i in r.patrols.indices) { val p = r.patrols[i]; if (!p.siren || hypot(p.x - me[12], p.y - me[13]) > MooredBoats.SEEN_M) continue; val a = (t + i * 0.37f) % 1f; val on = a < 0.12f || a in 0.2f..0.32f; val s = if (on) 1.2f else 0f; if (s > 0f) n.light(p.x, p.y, 2.5f, 0.12f * s, 0.34f * s, 1.5f * s, 0.34f) } }
        com.blazebaal.venice.jobs.ArmedRun.a?.let { a -> val t = (time * 1.9f) % 1f; for ((i, m) in a.mates.withIndex()) { val q = (t + i * 0.41f) % 1f; if (q < 0.12f || q in 0.2f..0.32f) n.light(m.boat.x, m.boat.y, 2.5f, 0.16f, 0.45f, 1.9f, 0.36f) } }
        if (!have || Scope.outside || com.blazebaal.venice.jobs.RaidRun.hides) return
        val s = 0.75f + 0.55f * k
        if (flashL) glow(n, BAR[0], 0.40f, BAR[2], 0.12f * s, 0.34f * s, 1.5f * s, 0.30f)
        if (flashR) glow(n, BAR[0], -0.40f, BAR[2], 0.12f * s, 0.34f * s, 1.5f * s, 0.30f)
        if (k > 0f) { glow(n, 3.08f, 0.83f, 1.06f, k, 0.08f * k, 0.05f * k, 0.09f); glow(n, 3.08f, -0.83f, 1.06f, 0.06f * k, 0.9f * k, 0.35f * k, 0.09f); glow(n, -0.60f, 0.50f, 2.39f, k, 0.92f * k, 0.78f * k, 0.10f) }
        if (k > 0f && com.blazebaal.venice.jobs.OwnerKit.mine.gear >= 2) for (i in -3..3 step 2) glow(n, 1.52f, 0.155f * i, 2.01f, 0.8f * k, 0.8f * k, 0.72f * k, 0.08f)
    }
    private var beamP: Program? = null; private var beamM: Mesh? = null
    /** the searchlight's beam through the damp air and its pool of light round the other boat; [k] how dark it is */
    private var beamBad = false
    fun beam(vp: FloatArray, camX: Float, camY: Float, camZ: Float, k: Float, mist: Float = 0f, heli: FloatArray? = null) {
        val own = lit; if (!own && heli == null || beamBad || k <= 0.02f) return
        if (beamP == null) { try { beamP = Program(BEAM_VS, BEAM_FS, "beam"); beamM = Mesh(cone(28), 5, intArrayOf(3, 2)) } catch (e: Throwable) { android.util.Log.e("Venice", "beam", e); beamBad = true; return } }
        val q = beamP ?: return
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDepthMask(false); glDisable(GL_CULL_FACE)
        // the air shows it: a little on a clear night, a solid shaft in the mist
        q.use(); q.mat4("uVP", vp); q.vec3("uCam", camX, camY, camZ); val air = (0.012f + 0.085f * mist.coerceIn(0f, 1f)) * k           // a breath in clear air, a soft veil in the fog: the light is what it falls on, not a cone
        if (own) { q.vec3("uA", ray[0], ray[1], ray[2]); q.vec3("uB", spot[0], spot[1], spot[2]); q.f("uK", air); q.vec3("uW", 0.09f, 0.085f, 1f); beamM?.draw() }
        if (heli != null) { q.vec3("uA", heli[0], heli[1], heli[2]); q.vec3("uB", heli[3], heli[4], heli[5]); q.f("uK", air * 0.8f); q.vec3("uW", 0.30f, 0.20f, 0f); beamM?.draw() }
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }

    companion object {
        const val BAR_X = 0.92f; const val BAR_Z = 2.052f
        /** the scanner's photographs by their number (ui/ScopeHud shows them) */
        val PHOTOS = java.util.concurrent.ConcurrentHashMap<Int, android.graphics.Bitmap>()
        /** people of a stopped boat with real bodies */ private const val MOST = 6
        private val ENG = Array(6) { "eng_$it" }; private val GEAR = Array(6) { "gear_$it" }; private val HULL = Array(6) { "hull_$it" }
        /** (cos, sin, along 0..1; along, round) */
        private fun cone(n: Int): FloatArray {
            val d = FloatArray(n * 6 * 5); var o = 0
            fun v(i: Int, t: Float) { val a = i.toFloat() / n * 2f * PI.toFloat(); d[o++] = cos(a); d[o++] = sin(a); d[o++] = t; d[o++] = t; d[o++] = i.toFloat() / n }
            for (i in 0 until n) { v(i, 0f); v(i + 1, 0f); v(i + 1, 1f); v(i, 0f); v(i + 1, 1f); v(i, 1f) }
            return d
        }
        private const val BEAM_VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec2 aUv;
uniform mat4 uVP; uniform vec3 uA; uniform vec3 uB; uniform vec3 uCam; uniform highp vec3 uW;   // half its width at the lamp, how it widens, 1: dies out along the way (0: reaches the water)
out highp float vT; out highp float vE; out highp float vN; out highp float vK2;
void main() {
    vec3 d = uB - uA; float l = length(d); d /= max(l, 0.01);
    vec3 s = normalize(cross(d, vec3(0.0, 0.0, 1.0))), u = cross(s, d);
    vec3 n = s * aP.x + u * aP.y; vec3 w = uA + d * l * aP.z + n * (uW.x + l * uW.y * aP.z);
    vec3 v = uCam - w; float far = length(v); v /= max(far, 0.01); float along = dot(v, d); vK2 = 1.0 - 0.72 * along * along * along * along;   // looked along, it doesn't blind
    vec3 side = v - d * along; vE = abs(dot(n, side / max(length(side), 0.05)));   // full in the middle of the shaft, nothing at its rim
    vN = clamp(far * 0.25, 0.0, 1.0); vT = aP.z; gl_Position = uVP * vec4(w, 1.0);
}
"""
        private const val BEAM_FS = """#version 300 es
precision mediump float;
in highp float vT; in highp float vE; in highp float vN; in highp float vK2; uniform float uK; uniform highp vec3 uW; out vec4 o;
void main() {
    float e = vE * vE; float a = (e * e * 0.42 + e * e * e * e * 0.50) * mix(1.0, (1.0 - vT) * (1.0 - vT * 0.55), uW.z) / (0.30 + vT * 1.6) * 0.42;
    o = vec4(vec3(1.0, 0.96, 0.88) * a * uK * vN * vK2, 1.0);
}
"""
    }
}
