// Every boat of the traffic with everybody aboard, on every kind of body: core/BoatLayout, core/AboardFolk, core/Outboard.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

/** what still isn't right in today's hulls, which are being rebuilt: a line goes away with its new hull */
private val KNOWN = listOf("polizia_rib" to "thigh", "sandolo" to "right forearm", "puparin" to "right hand", "daycruiser_95" to "head", "idroambulanza" to "upper arm")
private fun need2(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
fun layoutTests(assets: File, test: (String, () -> String) -> Unit) {
    val chk by lazy { AboardCheck(assets) }; val lay by lazy { chk.layouts }
    /** one of each model and way of steering it */
    val kinds by lazy { chk.cat.variants.filter { !it.covered && NpcBoats.steers(it, lay[it.model] ?: return@filter false) }.distinctBy { v -> v.model + v.parts.any { it.name == "console" } + (v.parts.firstOrNull { it.name.startsWith("ob_") }?.name?.split('_')?.get(1) ?: "") } }
    test("layout: every boat has a line, as many places as it says, one driver, and it reads back as it was written") {
        val no = chk.cat.variants.map { it.model }.distinct().filter { it !in lay }; need2(no.isEmpty()) { "no line for $no" }
        for ((n, l) in lay) { need2(l.max in 1..1 + l.seats.size) { "$n: max ${l.max} of ${l.seats.size} seats" }; val b = BoatLayout.read(listOf(BoatLayout.write(l)))[n]!!; need2(BoatLayout.write(b) == BoatLayout.write(l)) { "$n doesn't read back" }
            val all = listOf(l.helm) + l.seats; for (i in all.indices) for (j in 0 until i) need2(hypot(all[i].x - all[j].x, all[i].y - all[j].y) > 0.5f) { "$n: places $j and $i are one on top of the other" } }
        "${lay.size} models, ${lay.values.sumOf { it.max }} places, ${kinds.size} ways to be steered" }
    test("layout: every kind of boat the traffic uses can be steered or rowed by somebody (gondolas and sandoli stayed at their moorings after the boats were made again)") {
        val r = chk.cat.variants.filter { !it.covered && it.base in NpcBoats.SPEED }.groupBy { it.model }; val lost = r.filter { (_, l) -> l.none { v -> lay[v.model]?.let { NpcBoats.steers(v, it) } == true } }.keys - setOf("kayak", "vela_laguna")      // (paddled, sailed: nobody in the game can yet)
        val rowed = r.filter { (_, l) -> l.any { v -> lay[v.model]?.let { it.row != null && NpcBoats.steers(v, it) } == true } }.keys
        for (n in listOf("gondola", "sandolo", "mascareta", "sciopon", "barca_remi")) if (n !in rowed) throw Exception("nobody rows a $n: $rowed"); if (lost.isNotEmpty()) throw Exception("never leave their mooring: $lost"); "${r.size} kinds, rowed: ${rowed.joinToString(" ")}"
    }
    test("layout: everybody sits on their seat with the feet on the floor and nothing through anything, whoever they are") {
        val bodies = listOf("mhp_bruce", "mhp_jorge", "mhp_aoi", "mhp_ada", "mhp_walter", "mhp_bo"); val bad = java.util.TreeMap<String, Int>(); var n = 0; val list = kinds.distinctBy { v -> v.model + v.parts.any { it.name == "console" } }
        for (v in list) for (b in bodies) { val l = lay[v.model]!!; n += l.max; for (i in 1 until l.max) for (e in chk.check(v, l, listOf(b), only = i)) bad.merge("${v.model} $e", 1, Int::plus) }
        if (System.getenv("DBG") != null) for ((k, c) in bad) println("BAD $k x$c"); need2(bad.isEmpty()) { "${bad.size}: ${bad.keys.take(12)}" }; "$n people in ${list.size} boats" }
    test("layout: the driver has the wheel, the throttle, the horn or the tiller in hand, steering hard either way") {
        val bodies = listOf("mhp_bruce", "mhp_jorge", "mhp_aoi", "mhp_bo"); val bad = java.util.TreeMap<String, Int>(); var n = 0
        for (v in kinds) for (b in bodies) for ((s, h) in listOf(0f to false, 0.9f to false, -0.9f to false, 0f to true)) { n++; for (e in chk.check(v, lay[v.model]!!, listOf(b), s, if (s == 0f) 0.8f else 0.3f, h, 0)) if (KNOWN.none { it.first == v.model && it.second in e }) bad.merge("${v.model}/${v.hp.toInt()}${if (v.parts.any { it.name == "console" }) "c" else ""} $e", 1, Int::plus) }
        if (System.getenv("DBG") != null) for ((k, c) in bad) println("BAD $k x$c"); need2(bad.isEmpty()) { "${bad.size}: ${bad.keys.take(12)}" }; "$n times ${kinds.size} boats" }
}

/** the propeller in and out of the water: what the trim, the tilt, the waves and the load do to the boat you drive */
fun outboardTests(world: WorldMap, test: (String, () -> String) -> Unit) {
    val px = 0.70710677f
    fun placed(trim: Float = 30f): Boat { val b = Boat(-60000f, -60000f, 0f); b.trim = trim / 50f - 1f; b.engineRunning = true; return b }
    fun run(b: Boat, s: Float, thr: Float, steer: Float = 0f, each: (Boat) -> Unit = {}) { var t = 0f; while (t < s) { b.update(1f / 60f, thr, steer, world); each(b); t += 1f / 60f } }
    test("propeller: it bites with the trim anywhere up to 80 on the plane and up to 60 at rest, draws air trimmed right out at rest, and is clear with the motor tilted") { val o = StringBuilder()
        for (t in listOf(0f, 30f, 50f, 60f, 80f, 100f)) { val b = placed(t); run(b, 3f, 0f); val rest = b.propCover; val v0 = b.ventilation; run(b, 14f, 1f); o.append("trim %.0f: rest %.2f m air %.2f, flat out %.2f m air %.2f, %.0f km/h; ".format(t, rest, v0, b.propCover, b.ventilation, b.surge * 3.6f)); if (t <= 60f) need2(v0 < 0.06f) { "air at rest with trim $t: $v0" }; if (t <= 80f) need2(b.ventilation < 0.1f) { "air under way with trim $t: ${b.ventilation}" }; if (t == 100f) need2(v0 > 0.1f) { "no air trimmed right out at rest" }; need2(b.surge > 15f) { "never on the plane with trim $t: ${b.surge}" } }
        val b = placed(100f); b.tilt = 1f; run(b, 8f, 0f); need2(b.propCover < -0.3f && b.ventilation == 1f) { "tilted all the way: ${b.propCover} ${b.ventilation}" }; o.append("tilted %.2f m".format(b.propCover)); o.toString() }
    test("propeller: tilted out at speed the boat coasts and doesn't answer the helm; back in the water it takes hold again little by little") {
        val b = placed(100f); run(b, 12f, 1f); val v = b.surge; b.tilt = 1f; run(b, 7f, 1f); val v1 = b.surge; need2(b.ventilation == 1f) { "still ${b.ventilation}" }; b.yawRate = 0f; run(b, 3f, 1f, 1f); need2(abs(b.yawRate) < 0.02f) { "it still turns: ${b.yawRate}" }; val v2 = b.surge; need2(v2 < v1 && v1 < v * 0.75f) { "it doesn't slow down: $v $v1 $v2" }
        run(b, 20f, 1f); need2(abs(b.surge) < 2f) { "it goes on by itself: ${b.surge}" }; b.tilt = 0f; b.trim = -0.4f; var most = 0f; var was = b.surge; var va = b.ventilation; var jump = 0f; run(b, 9f, 1f) { most = max(most, (it.surge - was) * 60f); was = it.surge; jump = max(jump, abs(it.ventilation - va)); va = it.ventilation }
        need2(b.surge > 6f && jump < 0.12f) { "it doesn't pick up again: ${b.surge}, a jump of $jump" }; "%.0f km/h, 7 s after %.0f, 10 s %.0f; back in: %.0f km/h in 9 s, at most %.1f m/s2".format(v * 3.6f, v1 * 3.6f, v2 * 3.6f, b.surge * 3.6f, most) }
    test("propeller: a load aboard pushes it deeper, waves bring it up now and then, an inboard's stays down") {
        val a = placed(); run(a, 4f, 0f); val c = placed(); c.load(1.3f, 0.12f, 0f, 0f); run(c, 4f, 0f); need2(c.propCover > a.propCover + 0.08f) { "loaded ${c.propCover}, empty ${a.propCover}" }
        val w = placed(85f); w.weatherWaves = 6f; run(w, 25f, 0.2f); var least = 9f; var most = -9f; run(w, 20f, 0.2f) { least = min(least, it.propCover); most = max(most, it.propCover) }; need2(most - least > 0.05f) { "waves do nothing: $least..$most" }
        val i = placed(100f); i.outboard = false; i.tilt = 1f; run(i, 8f, 1f); need2(i.ventilation == 0f && i.surge > 8f) { "an inboard out of the water: ${i.ventilation} ${i.surge}" }; "empty %.2f, loaded %.2f; in waves %.2f..%.2f m".format(a.propCover, c.propCover, least, most) }
}
