// What closed the game on real phones, looked for in the game's own source: these faults only show on a phone whose driver, memory or
// background is unlike the emulator's, so no picture of ours would ever have them.
package baker

import java.io.File

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun stabilityTests(assets: File, test: (String, () -> String) -> Unit) {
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
        val i = gr.indexOf("private fun fastPrograms()"); val body = gr.substring(i, gr.indexOf("private var fastWhy", i))
        need(!Regex("[(,=]\\s*Program\\(").containsMatchIn(body.substringAfter("val f = "))) { "a fast program is made without a fallback" }; need(Regex("make\\(").findAll(body).count() >= 13) { "programs made another way" }
        need(!gr.contains("lateinit var waterFast")) { "waterFast is back" }; "ok"
    }
    test("coming back: a new page or a new GL context stops the old city's threads and its place online") {
        val q = gr.substring(gr.indexOf("private fun quitCity()")).lineSequence().first()
        for (w in listOf("streamer.shutdown()", "live.shutdown()", "npcBoats?.stop()", "net = null")) need(q.contains(w)) { "$w is missing: it would go on behind the new city" }
        need(gr.substringAfter("override fun onSurfaceCreated").substringBefore("GameState.bootProgress = 0f").contains("quitCity()")) { "a new context doesn't stop the old city" }
        need(gr.substringAfter("fun shutdown()").lineSequence().first().contains("quitCity()")) { "closing the page doesn't" }; "ok"
    }
}
