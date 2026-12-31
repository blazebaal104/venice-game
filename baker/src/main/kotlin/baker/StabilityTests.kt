// What closed the game on real phones, looked for in the game's own source: these faults only show on a phone whose driver, memory or
// background is unlike the emulator's, so no picture of ours would ever have them.
package baker

import java.io.File

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun stabilityTests(assets: File, world: com.blazebaal.venice.core.WorldMap, test: (String, () -> String) -> Unit) {
    val java = File(assets, "../java/com/blazebaal/venice"); val gr = File(java, "render/GameRenderer.kt").readText()
    test("start-up: nothing is promised for later (lateinit) that a loading step doesn't make for certain (Galaxy A15, build 640)") {
        val i = gr.indexOf("private val boot: List"); val j = gr.indexOf("override fun onSurfaceCreated"); need(i in 1 until j) { "the loading steps have moved" }; val boot = gr.substring(i, j)
        val names = Regex("lateinit var (\\w+)").findAll(gr).map { it.groupValues[1] }.toList(); need(names.size > 20) { "only ${names.size} found" }
        for (n in names) { val set = Regex("(?<![\\w.])$n = ")
            need(set.containsMatchIn(boot)) { "$n is not made by any loading step: whoever reads it first closes the game" }
            // made only when something else goes well = missing when it doesn't
            for (l in boot.lines()) set.find(l)?.let { m -> val b = l.substring(0, m.range.first); need(!b.contains("try {") && !Regex("\\bif \\(").containsMatchIn(b)) { "$n is made on a condition: ${l.trim().take(90)}" } } }
        "${names.size} values, each made by a step that can't skip it"
    }
    test("start-up: a program the phone's driver refuses is replaced by the one it stands in for") {
        val i = gr.indexOf("private suspend fun SequenceScope<Unit>.fastPrograms()"); val body = gr.substring(i, gr.indexOf("private var fastWhy", i))
        need(!Regex("[(,=]\\s*Program\\(").containsMatchIn(body.substringAfter("val f = "))) { "a fast program is made without a fallback" }; need(Regex("make\\(").findAll(body).count() >= 13) { "programs made another way" }
        need(!gr.contains("lateinit var waterFast")) { "waterFast is back" }; "ok"
    }
    test("start-up: the loading hands the screen back between one thing and the next, and nothing heavy waits for the first frame that needs it") {
        // Android calls the game frozen when the drawing thread doesn't answer for five seconds (build 767: the bridges alone took nine, in one go)
        fun fn(n: String) = gr.substringAfter("private suspend fun SequenceScope<Unit>.$n() {").substringBefore("\n    }\n")
        for (n in listOf("loadBridges", "loadLandmarks", "loadStops", "fastPrograms")) need(fn(n).contains("yield(Unit)")) { "$n never hands the screen back" }
        for (n in listOf("Compilo gli shader della città", "Compilo luce ed effetti", "Ultimi ritocchi")) { val b = gr.substringAfter("stage(\"$n\") {").substringBefore("\n        }"); need(Regex("yield\\(Unit\\)").findAll(b).count() >= (if (n == "Ultimi ritocchi") 1 else 3)) { "$n: too much at once" } }
        need(gr.contains("iterator { step() }")) { "the stages are run whole again" }
        for (n in listOf("genericFull", "facadeFull", "groundFull")) need(Regex("$n = Program\\([^\\n]*later = true\\)").containsMatchIn(gr)) { "$n is compiled on phones that never draw with it" }; "ok"
    }
    test("coming back: a new page or a new GL context stops the old city's threads and its place online") {
        val q = gr.substring(gr.indexOf("private fun quitCity()")).lineSequence().first()
        for (w in listOf("streamer.shutdown()", "live.shutdown()", "npcBoats?.stop()", "net = null")) need(q.contains(w)) { "$w is missing: it would go on behind the new city" }
        need(gr.substringAfter("override fun onSurfaceCreated").substringBefore("GameState.bootProgress = 0f").contains("quitCity()")) { "a new context doesn't stop the old city" }
        need(gr.substringAfter("fun shutdown()").lineSequence().first().contains("quitCity()")) { "closing the page doesn't" }; "ok"
    }
    test("coming back: nothing that lives as long as the app keeps a closed page (its context) with its whole city") {
        var n = 0; val bad = ArrayList<String>()
        java.walkTopDown().filter { it.extension == "kt" }.forEach { f -> val t = f.readText(); if (!Regex("(?m)^(internal )?object ").containsMatchIn(t) || Regex("(?m)^(internal )?class \\w+\\([^)]*ctx: Context").containsMatchIn(t)) return@forEach
            Regex("(?<![\\w.])(?:this\\.)?(ctx|appCtx) = (\\w+)(\\.applicationContext)?(?![\\w(])").findAll(t).forEach { m -> if (m.groupValues[2] != "null") { n++; if (m.groupValues[3].isEmpty()) bad += "${f.name}: ${m.value}" } } }
        need(bad.isEmpty()) { "kept: $bad" }; need(n >= 6) { "only $n found" }; "$n contexts kept, all of them the app's"
    }
    test("memory: the route planners search in one room between them, and the enormous one of a long trip isn't kept") {
        val a = com.blazebaal.venice.core.RoutePlanner(world); val b = com.blazebaal.venice.core.RoutePlanner(world); com.blazebaal.venice.core.PlanRoom.forget()
        // from the start to the first open water down the Grand Canal
        var tx = 0f; var ty = 0f; search@ for (r in 6..60) for (k in 0 until 32) { val x = -330f + kotlin.math.cos(k * 0.196f) * r * 20f; val y = 380f + kotlin.math.sin(k * 0.196f) * r * 20f; if (r > 40 && (0..8).all { world.solid(x + kotlin.math.cos(it * 0.7f) * 12f, y + kotlin.math.sin(it * 0.7f) * 12f) < 0.05f } && a.plan(-330f, 380f, x, y) != null) { tx = x; ty = y; break@search } }
        val p = a.plan(-330f, 380f, tx, ty); need(p != null) { "no way" }; val k = com.blazebaal.venice.core.PlanRoom.kept; need(k in 1..com.blazebaal.venice.core.PlanRoom.KEEP) { "kept $k" }
        val q = b.plan(-330f, 380f, tx, ty); need(q != null && q.contentEquals(p!!)) { "another way in a used room" }; need(com.blazebaal.venice.core.PlanRoom.kept == k) { "a second room" }
        // both at once: each its own, the same answer
        val o = arrayOfNulls<FloatArray>(2); val t = listOf(a, b).mapIndexed { i, r -> Thread { for (n in 0 until 3) o[i] = r.plan(-330f, 380f, tx, ty) }.also { it.start() } }; t.forEach { it.join() }; need(o.all { it != null && it.contentEquals(p!!) }) { "two at once disturb each other" }
        a.plan(-330f, 380f, 3800f, 5200f); need(com.blazebaal.venice.core.PlanRoom.kept <= com.blazebaal.venice.core.PlanRoom.KEEP) { "kept ${com.blazebaal.venice.core.PlanRoom.kept}" }
        "${k * 33 / 1_000_000} MB for all of them"
    }
}
