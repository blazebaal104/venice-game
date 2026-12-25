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
    test("layout: everybody sits on their seat with the feet on the floor and nothing through anything, whoever they are") {
        val bodies = listOf("mhp_bruce", "mhp_jorge", "mhp_aoi", "mhp_ada", "mhp_walter", "mhp_bo"); val bad = java.util.TreeMap<String, Int>(); var n = 0; val list = kinds.distinctBy { v -> v.model + v.parts.any { it.name == "console" } }
        for (v in list) for (b in bodies) { val l = lay[v.model]!!; n += l.max; for (i in 1 until l.max) for (e in chk.check(v, l, listOf(b), only = i)) bad.merge("${v.model} $e", 1, Int::plus) }
        if (System.getenv("DBG") != null) for ((k, c) in bad) println("BAD $k x$c"); need2(bad.isEmpty()) { "${bad.size}: ${bad.keys.take(12)}" }; "$n people in ${list.size} boats" }
    test("layout: the driver has the wheel, the throttle, the horn or the tiller in hand, steering hard either way") {
        val bodies = listOf("mhp_bruce", "mhp_jorge", "mhp_aoi", "mhp_bo"); val bad = java.util.TreeMap<String, Int>(); var n = 0
        for (v in kinds) for (b in bodies) for ((s, h) in listOf(0f to false, 0.9f to false, -0.9f to false, 0f to true)) { n++; for (e in chk.check(v, lay[v.model]!!, listOf(b), s, if (s == 0f) 0.8f else 0.3f, h, 0)) if (KNOWN.none { it.first == v.model && it.second in e }) bad.merge("${v.model}/${v.hp.toInt()}${if (v.parts.any { it.name == "console" }) "c" else ""} $e", 1, Int::plus) }
        if (System.getenv("DBG") != null) for ((k, c) in bad) println("BAD $k x$c"); need2(bad.isEmpty()) { "${bad.size}: ${bad.keys.take(12)}" }; "$n times ${kinds.size} boats" }
}
