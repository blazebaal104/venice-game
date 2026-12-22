// The fisherman's controls on every screen: nothing on anything else, thumbs' areas big enough, and the hands' noises on time.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.abs

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun fishHudTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    test("fishing hud: the controls clear of each other, the banner, the buttons and the camera hole on six screens") {
        var n = 0
        for ((w, h, d0) in listOf(Triple(2340f, 1080f, 3f), Triple(2400f, 1080f, 2.625f), Triple(1600f, 720f, 2f), Triple(1480f, 720f, 2f), Triple(3120f, 1440f, 3.5f), Triple(1280f, 720f, 2f)))
            for (hud in listOf(1f, 1.15f)) for (cut in listOf(emptyList(), listOf(floatArrayOf(0f, h * 0.45f, 90f, h * 0.55f)), listOf(floatArrayOf(w - 90f, h * 0.45f, w, h * 0.55f)))) {
                val d = d0 * hud; val lay = HudSafe.Layout(w, h, d, cut); val b = FishBoxes(lay); val at = "on $w x $h at $d"
                val hudBoxes = lay.boxes(true)
                // at the wheel
                if (hud == 1f) for ((k, q) in mapOf("prepare" to b.prepare, "sell" to b.sell)) { need(q[2] - q[0] > 120 * d) { "$k is narrow $at" }; for ((o, z) in hudBoxes + ("banner" to lay.banner(true, true, true).box)) need(!HudSafe.overlaps(q, z)) { "$k covers $o $at" }; n++ }
                need(!HudSafe.overlaps(b.prepare, b.sell)) { "sell on prepare" }
                // away from it, moment by moment
                val banner = lay.banner(false, true, false).box; val buttons = hudBoxes.getValue("buttons"); val card = b.card(banner[3])
                val always = mapOf("ice" to b.ice, "banner" to banner, "buttons" to buttons)
                for ((name, m) in mapOf(
                    "cast" to mapOf("quit" to b.quit, "learn" to b.learn, "arc" to b.arc), "wait" to mapOf("quit" to b.quit, "learn" to b.learn, "retrieve" to b.retrieve),
                    "bite" to mapOf("quit" to b.quit, "learn" to b.learn, "pull" to b.pull), "fight" to mapOf("quit" to b.quit, "learn" to b.learn, "reel" to b.reel, "rod" to b.rod, "gauge" to b.gauge), "card" to mapOf("card" to card))) {
                    val all = (always + m).entries.toList()
                    for (i in all.indices) {
                        val q = all[i].value; need(q[0] >= 0f && q[1] >= 0f && q[2] <= w && q[3] <= h && q[2] > q[0] && q[3] > q[1]) { "$name: ${all[i].key} is ${q.toList()} $at" }
                        for (j in 0 until i) need(!HudSafe.overlaps(q, all[j].value)) { "$name: ${all[i].key} covers ${all[j].key} $at" }
                        if (all[i].key in m && all[i].key !in listOf("arc", "gauge", "learn")) for (c in cut) need(!HudSafe.overlaps(q, c)) { "$name: ${all[i].key} on the camera hole $at" }
                        n++
                    }
                }
                need(b.reel[2] - b.reel[0] >= 100 * d && b.rod[2] - b.rod[0] >= 160 * d && b.gauge[2] - b.gauge[0] >= 150 * d) { "the fight is cramped $at" }
                val p = b.pic(card); need(p[3] - p[1] >= 56 * d && p[2] - p[0] > 120 * d) { "the fish's window is ${p.toList()} $at" }
                for (q in listOf(b.keep(card), b.free(card))) need(q[0] >= card[0] && q[2] <= card[2] && q[3] <= card[3] && q[2] - q[0] > 80 * d && q[1] > p[3]) { "the card's buttons $at" }
                need(!HudSafe.overlaps(b.keep(card), b.free(card))) { "keep on free $at" }
            }
        "$n boxes"
    }
    test("fishing hud: the drag aims and steers to its own side, and the hands are heard once each") {
        need(FishBoxes.aim(-500f, 2340f) > 0.5f && FishBoxes.aim(5000f, 2340f) == -Fishing.AIM && FishBoxes.aim(0f, 2340f) == 0f) { "the aim" }
        need(FishBoxes.rod(-300f, 300f) == 1f && FishBoxes.rod(300f, 300f) == -1f && abs(FishBoxes.rod(-60f, 300f) - 0.278f) < 0.01f) { "the rod" }
        if (!FishData.loaded) FishData.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0)
        val f = Fishing(5L); val z = FishData.zones.first(); f.zones.open(z.x, z.y); val ev = ArrayList<Fishing.Ev>(); val got = ArrayList<Fishing.What>()
        val sh = f.zones.list.first(); f.update(0.03f, sh.x, sh.y, 0f, 0f, 9, 6, ev); need(f.prepare(ev)) { "no shoal under the boat: ${f.phase}" }
        fun run(s: Float) { var t = 0f; while (t < s) { t += 0.03f; ev.clear(); f.update(0.03f, sh.x, sh.y, 0f, 0f, 9, 6, ev); for (e in ev) if (e is Fishing.Ev.Cue) got.add(e.kind) } }
        run(FishStage.PREPARE_S + 0.2f); need(got == listOf(Fishing.What.GRIP, Fishing.What.BAIL)) { "preparing sounds like $got" }
        "$got"
    }
}
