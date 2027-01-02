// Every weapon, with everything that can be fitted to it, in everybody's hands (the game's own poses: core/DeckBody, core/GunCarry, core/GunHold,
// core/HelmGun), standing, leaning, sitting, on a knee, in the cabin, walking, looking all round, loading: a hand that is not where it holds the gun fails.
// The same poses are drawn by tools/actor/GunSheet.
package baker

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import java.io.File
import kotlin.math.*

object GripPlay {
    /** the pictures a second: a phone that struggles has them too */ var DT = 1f / 30f
    /** the sights at the eye, for the rows that begin with me: */ var SIGHT = 0f
    class Pose(val name: String, val spot: Spot = Spot.FEET, val look: (Float) -> Float = { 0f }, val pitch: Float = 0f, val up: Float = 1f, val x: Float = -1.95f, val y: Float = 0f, val legs: Float = 0f, val reload: Float = -1f, val kneel: Boolean = false, val walk: Boolean = false)
    val POSES = listOf(Pose("aim"), Pose("low", up = 0f), Pose("high", pitch = 0.6f), Pose("down", pitch = -0.45f), Pose("left", look = { 1.9f }, legs = 0.8f), Pose("right", look = { -1.9f }, legs = -0.8f), Pose("turn", look = { 1.2f * sin(it * 1.6f) }, legs = 1f), Pose("walk", walk = true), Pose("walklow", walk = true, up = 0f), Pose("kneel", kneel = true),
        Pose("sit", spot = Spot.BENCH_L, look = { 0.7f }), Pose("seat", spot = Spot.CABIN, look = { -0.5f }), Pose("lean", spot = Spot.LEAN_L), Pose("leanside", spot = Spot.LEAN_R, look = { -1.5f }), Pose("cabin", x = 0.1f, y = 0.06f), Pose("rel1", reload = 0.5f), Pose("rel2", reload = 1.05f), Pose("rel3", reload = 1.5f), Pose("half", up = 0.5f),
        Pose("seatleft", spot = Spot.CABIN, look = { 1.9f }), Pose("seatright", spot = Spot.CABIN, look = { -1.9f }), Pose("sithigh", spot = Spot.BENCH_L, look = { 0.3f }, pitch = 0.5f), Pose("sitdown", spot = Spot.BENCH_L, pitch = -0.4f), Pose("kneelhigh", kneel = true, pitch = 0.5f), Pose("walkleft", walk = true, look = { 1.3f }), Pose("lowleft", up = 0.1f, look = { 2.8f }, legs = 0.9f), Pose("lowright", up = 0f, look = { -1f }, legs = -0.9f), Pose("lowturn", up = 0f, look = { 1.2f * sin(it * 1.6f) }, legs = 1f), Pose("raised", up = 0.9f))
    /** played for [secs] and left as it is then */
    fun play(b: BodyPose, p: Pose, arm: Arm, fit: List<Weapons.Att>, secs0: Float = 2.6f, mine: Boolean = false, each: ((GunCarry, Float) -> Unit)? = null): GunCarry {
        val f = Fighter(3); val d = DeckBody(f); val g = GunCarry(); val dt = DT; var t = 0f; val load = Weapons.stats(arm, fit).load / 1.65f; val secs = if (p.reload < 0f) secs0 else max(secs0, 1f + p.reload * load + 0.1f); b.reset(); val e = FloatArray(3); val z = FloatArray(3); val w = FloatArray(3)
        while (t < secs) { t += dt; val l = p.look(t); val x = if (p.walk) p.x + 0.45f * sin(t * 1.5f) else p.x; d.pose(dt, p.spot, x, p.y, DeckBody.SOLE, if (p.walk) (if (cos(t * 1.5f) > 0f) 0f else 3.1f) else l + p.legs, l, -p.pitch, p.kneel, false, true, if (p.spot == Spot.BENCH_L) 0.45f else 0f)
            if (mine) { // your own, as render/ArmedScene holds it
                if (!b.fresh0) { b.eyeIn(e); val up = p.up * min(1f, t * 3f); g.hold.fit(arm, fit); g.hold.aim(e, l, p.pitch, up, 0f, if (p.reload < 0f) -1f else min(p.reload * load, max(0f, t - 1f)), load, arm, true, p.kneel, dt, if (arm.long) SIGHT else if (p.reload < 0f) min(1f, max(0f, (up - 0.55f) / 0.45f)) else 0f, sightZ = Weapons.sight(arm, fit)[2]); g.hold.into(f.act) }
                b.update(f.act, dt, 1f); b.handTurn(1, z, w); g.hold.hang(b.hands[1], z, w, dt); if (t > 2f) each?.invoke(g, t); continue }
            g.before(b, f.act, l, p.pitch, p.up, arm, p.kneel, dt, if (p.reload < 0f) -1f else min(p.reload * load, max(0f, t - 1f)), 0f, fit); b.update(f.act, dt, 1f); g.after(b, dt); if (t > 2.4f) each?.invoke(g, t) }
        return g }
    /** at the wheel: [yaw], [pitch] the aim, [reload] s (of the pistol's time) or -1 */
    fun helm(rig: BodyRig, arm: Arm, fit: List<Weapons.Att>, yaw: (Float) -> Float, pitch: Float, up: Float = 1f, reload: Float = -1f, sight: Float = SIGHT, each: ((HelmGun, Float) -> Unit)? = null): HelmGun {
        val H = Helms.PILOTINA; val g = HelmGun(BodyPose(rig)); val skin = FloatArray(rig.n * 12); val load = Weapons.stats(arm, fit).load; var t = 0f; g.fit = fit; val dt = DT
        while (t < 2.6f) { t += dt; g.arm = arm; g.sightZ = Weapons.sight(arm, fit)[2]; g.sight = if (arm.long) sight else 1f; g.yaw = yaw(t); g.pitch = pitch; g.up = min(up, t * 2f); g.load = load; g.reload = if (reload >= 0f) min(reload * load / 1.65f, max(0f, t - 1f)) else -1f; skin.fill(0f); g.update(dt, 1f, H.seat, H.feet[1] - 0.09f, H.wheel!!, H.up, H.toward, 0.3f * sin(t * 2f), skin); if (t > 2f) each?.invoke(g, t) }
        return g }
}

private fun off(a: FloatArray, b: FloatArray) = sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))

/** how far the right hand's hold is from the gun's own grip, as it lies now */
private fun first(b: BodyPose, h: GunHold): Float { val g = h.gun; return off(b.hands[1], FloatArray(3) { g[12 + it] - g[8 + it] * GunHold.PALM_Z + g[it] * GunHold.PALM_X }) }
/** how far the second hand is from its place on the gun. The handguard is a length, not a point: along it (4 cm) the hand may lie where the arm gets to */
private fun second(b: BodyPose, h: GunHold, arm: Arm, post: Boolean): Float { val at = FloatArray(3); h.fore(at); val p = b.hands[0]; val g = h.gun; val d = FloatArray(3) { p[it] - at[it] }; if (arm.long && !post) { val a = (d[0] * g[0] + d[1] * g[1] + d[2] * g[2]).coerceIn(-0.04f, 0.04f); for (i in 0..2) d[i] -= g[i] * a }; return sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]) }

fun gripTests(assets: File, check: (String, () -> String) -> Unit) {
    fun all() { for (f in listOf("jobs/ambulance/mocap.bin", "jobs/police/mocap.bin", "jobs/police/fight.bin")) File(assets, f).takeIf { it.isFile }?.inputStream()?.use { Mocap.load(it) }; Weapons.read(File(assets, "jobs/gun/weapons.txt").readText()) }
    fun rig(n: String) = File(assets, "characters/$n.chr").inputStream().use { BodyRig.read(it, ArrayList()) }
    /** each weapon bare, and with each thing that changes where a hand goes or how the gun lies at the eye */
    fun fits(arm: Arm): List<List<Weapons.Att>> = listOf(emptyList<Weapons.Att>()) + Weapons.atts.filter { arm in it.on && (it.slot == Weapons.Slot.UNDER || it.slot == Weapons.Slot.MAG || it.slot == Weapons.Slot.STOCK || it.slot == Weapons.Slot.OPTIC) }.map { listOf(it) } + Weapons.atts.filter { arm in it.on && it.slot == Weapons.Slot.UNDER }.map { u -> listOf(u) + Weapons.atts.filter { arm in it.on && it.slot == Weapons.Slot.OPTIC }.takeLast(1) }
    /** 2.5 cm; while he shifts his weight or turns on a step one moment in a thousand may be over it, none over 3 */
    class Sum { var n = 0; var far = 0; var bad = 0; var worst = 0f; val by = java.util.TreeMap<String, Float>()
        fun add(name: String, l: Float, r: Float, turned: Float) { n++; val w = max(l, r); worst = max(worst, w); val b = w > 0.025f || turned > 0.14f; if (w > 0.03f) far++; if (b) { bad++; by[name] = max(by[name] ?: 0f, max(w, if (turned > 0.14f) turned else 0f)) } }
        fun told(): String { require(far == 0 && bad * 1000 <= n) { "$bad of $n, worst %.1f cm: ".format(worst * 100) + by.entries.sortedByDescending { it.value }.take(30).joinToString("; ") { "%s %.2f".format(it.key, it.value) } }; return "$n moments, $bad over 2.5 cm, at most %.1f cm".format(worst * 100) } }
    fun aimed(g: FloatArray, yaw: Float, pitch: Float): Float { val d = g[0] * cos(yaw) * cos(pitch) + g[1] * sin(yaw) * cos(pitch) + g[2] * sin(pitch); return acos(d.coerceIn(-1f, 1f)) }
    fun measure(s: Sum, name: String, b: BodyPose, h: GunHold, arm: Arm, post: Boolean, yaw: Float, pitch: Float, straight: Boolean) { s.add(name, second(b, h, arm, post), first(b, h), if (straight) aimed(h.gun, yaw, pitch) else 0f) }
    val whos = listOf("mhp_bruce", "mhp_ada", "mhp_cameron")
    check("hands: a partner with every weapon, everything fitted, in every pose: both hands on it and the barrel where he aims") { all(); val s = Sum()
        for (w in whos) { val b = BodyPose(rig(w)); for (arm in Arm.values()) for (f in fits(arm)) for (p in GripPlay.POSES) { if (p.reload >= 0f || f.isNotEmpty() && f.none { it.slot == Weapons.Slot.UNDER } && p.name !in listOf("aim", "low", "turn")) continue
            GripPlay.play(b, p, arm, f, 3.4f) { g, t -> measure(s, "$w ${arm.id}${f.joinToString("") { "+" + it.id }} ${p.name}", b, g.hold, arm, f.any { it.slot == Weapons.Slot.UNDER }, p.look(t), p.pitch, p.up >= 1f && p.name != "turn") } } }; s.told() }
    check("hands: every body in the game, big and small, as a partner and as yourself, on a phone that keeps up and on one that struggles") { all(); val o = ArrayList<String>()
        // (at eight pictures a second a body jumps half a step between two of them: there the hand may be late while he walks, never away from the gun)
        for ((fps, most) in listOf(30f to 0.025f, 8f to 0.05f)) { var n = 0; var over = 0; var worst = 0f; var where = ""; GripPlay.DT = 1f / fps; try {
            for (w in File(assets, "characters").list()!!.filter { it.endsWith(".chr") }.sorted()) { val b = BodyPose(rig(w.dropLast(4))); for ((arm, f) in listOf(Arm.RIFLE to "", Arm.RIFLE to "under_grip", Arm.RIFLE to "under_angled", Arm.SNIPER to "", Arm.PISTOL to "")) for (p in GripPlay.POSES) { if (p.reload >= 0f) continue
                for (mine in listOf(false, true)) GripPlay.play(b, p, arm, listOfNotNull(Weapons.att(f)), 3f, mine) { g, _ -> val m = max(second(b, g.hold, arm, f != ""), first(b, g.hold)); n++; if (m > most) over++; if (m > worst) { worst = m; where = "$w ${arm.id}+$f ${p.name}" } } } } } finally { GripPlay.DT = 1f / 30f }
            o.add("%.0f a second: %d moments, %d over %.0f cm, at most %.1f (%s)".format(fps, n, over, most * 100, worst * 100, where)); val limit = if (fps > 20f) 0.03f else 0.10f; require(over * 1000 <= n && worst <= limit) { o.toString() } }
        o.joinToString("; ") }
    check("hands: your own gun, from the hip and at the eye, on your feet, leaning and seated: both hands on it, the barrel where you look") { all(); val s = Sum()
        for (w in whos) { val b = BodyPose(rig(w)); for (sight in floatArrayOf(0f, 1f)) for (arm in Arm.values()) for (f in fits(arm)) for (p in GripPlay.POSES) { if (p.reload >= 0f || sight > 0f && p.up < 1f || f.isNotEmpty() && f.none { it.slot == Weapons.Slot.UNDER } && p.name !in listOf("aim", "high")) continue; GripPlay.SIGHT = sight
            GripPlay.play(b, p, arm, f, 2.9f, true) { g, t -> measure(s, "$w ${if (sight > 0f) "sight " else ""}${arm.id}${f.joinToString("") { "+" + it.id }} ${p.name}", b, g.hold, arm, f.any { it.slot == Weapons.Slot.UNDER }, p.look(t), p.pitch, p.up >= 1f && p.name != "turn") } } }; GripPlay.SIGHT = 0f; s.told() }
    check("hands: at the wheel with every weapon, aiming all round, high and low: the right on the grip, the left on the gun or on the rim") { all(); val s = Sum()
        for (w in whos) { val r = rig(w); for (sight in floatArrayOf(0f, 1f)) for (arm in Arm.values()) for (f in fits(arm).filter { l -> l.isEmpty() || l.any { it.slot == Weapons.Slot.UNDER } }) for (y in floatArrayOf(0f, 0.8f, 1.6f, 2.6f, -0.8f, -1.6f, -2.6f)) for (p in floatArrayOf(0f, 0.5f, -0.35f)) { if (!arm.long && (sight == 0f || abs(y) > 2f)) continue
            GripPlay.helm(r, arm, f, { y }, p, sight = sight) { g, _ -> val b = g.body; val h = g.hold; val l = if (arm.long) second(b, h, arm, f.isNotEmpty()) else off(b.hands[0], g.act.left!!.p); s.add("$w ${if (sight > 0f) "sight " else ""}${arm.id}${f.joinToString("") { "+" + it.id }} $y/$p", l, first(b, h), aimed(h.gun, y, p)) } } }; s.told() }
    check("hands: loading, the second hand goes to the magazine, holds it and comes back on the gun") { all(); val s = Sum()
        for (w in whos) { val b = BodyPose(rig(w)); for (arm in Arm.values()) for (f in fits(arm).filter { l -> l.isEmpty() || l.any { it.slot == Weapons.Slot.MAG || it.slot == Weapons.Slot.UNDER } }) for (mine in listOf(false, true)) for (q in listOf(0.55f, 0.8f, 1.05f, 2.2f)) { val p = GripPlay.Pose("rel", reload = q); val g = GripPlay.play(b, p, arm, f, 1.2f, mine); s.add("$w ${if (mine) "own " else ""}${arm.id}${f.joinToString("") { "+" + it.id }} $q", off(b.hands[0], g.hold.left.p), first(b, g.hold), 0f) } }; s.told() }
    check("hands: she goes at 100 km/h and turns: where the boat is in the world is no part of how a gun is held") { all(); val b = BodyPose(rig("mhp_bruce")); val e = FloatArray(3); val p = GripPlay.POSES.first { it.name == "turn" }; var most = 0f
        // what render/Actor does with the boat's frame, and what the partner's gun was told before: the eye of the last picture out of the boat of this one
        var x = 3000f; var hd = 0.4f; var lx = Float.NaN; var ly = 0f; GripPlay.play(b, p, Arm.RIFLE, emptyList(), 2.9f) { _, _ -> b.eyeIn(e); val c = cos(hd); val n = sin(hd); val wx = x + c * e[0] - n * e[1]; val wy = n * e[0] + c * e[1]; if (!lx.isNaN()) { val dx = lx - x; val dy = ly; most = max(most, hypot(c * dx + n * dy - e[0], -n * dx + c * dy - e[1])) }; lx = wx - 27.8f / 30f * 0f; ly = wy; x += 27.8f / 30f; hd += 0.01f }
        require(most > 0.4f) { "the old way is no longer wrong: %.2f".format(most) }; "the old way was %.0f cm off at 30 pictures a second, this one has no place for it".format(most * 100) }
}
