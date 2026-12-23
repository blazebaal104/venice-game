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
                if (hud == 1f) for ((k, q) in mapOf("prepare" to b.prepare, "sell" to b.sell, "net" to b.net, "trap" to b.trap)) { need(q[2] - q[0] > (if (k == "net" || k == "trap") 78 else 120) * d) { "$k is narrow $at" }; for ((o, z) in hudBoxes + ("banner" to lay.banner(true, true, true).box)) need(!HudSafe.overlaps(q, z)) { "$k covers $o $at" }; n++ }
                need(!HudSafe.overlaps(b.prepare, b.sell)) { "sell on prepare" }; need(!HudSafe.overlaps(b.net, b.sell) && !HudSafe.overlaps(b.net, b.trap)) { "net on sell or trap" }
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
    test("fishing gear: a net from the moving boat and a trap, left, saved, hauled hand over hand and sorted") {
        if (!FishData.loaded) FishData.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0)
        val z = FishData.zones.first(); var fish = 0; var good = 0; var secs = 0f; val now = 1_800_000_000_000L; val soaks = FloatArray(2)
        for (seed in 1..40) {
            var g = SetGear(seed * 7919L); val ev = ArrayList<SetGear.Ev>(); g.railX = -0.4f; g.railY = 1f; var x = z.x; val y = z.y
            need(g.lay(x, y, ev)) { "no net" }; var t = 0f; while (g.laying && t < 60f) { x += 2f * 0.05f; t += 0.05f; g.update(0.05f, x, y, 0f, 2f, now, ev) }
            need(g.set.size == 1 && g.set[0].length in 30f..40f) { "the net is ${g.set.map { it.length }}" }; need(g.left(SetGear.Kind.NET) == 0 && !g.lay(x, y, ev)) { "a second net out of nothing" }
            need(g.drop(x, y + 30f, 0f, 4f)) { "no trap" }; t = 0f; while (g.busy && t < 30f) { t += 0.05f; g.update(0.05f, x, y + 30f, 0f, 0f, now, ev) }; need(g.set.size == 2 && !g.busy) { "the trap: ${g.set.size}, ${g.step}" }
            // closed and opened again
            val s = g.saveText(); g = SetGear(seed * 104729L); for (l in s.lines()) g.load(l); g.railX = -0.4f; g.railY = 1f; need(g.set.size == 2) { "lost in the save: $s" }
            for (k in SetGear.Kind.entries) {
                val p = g.set.first { it.kind == k }; val late = now + 600_000L; need(g.haul(p.ex, p.ey + 1f, 0f, 4f, late, 7, 5, z)) { "can't haul $k" }; need(k == SetGear.Kind.NET || !g.reversed) { "a trap from its far end" }
                t = 0f; var lx = g.bx; while (g.step != SetGear.Step.SORT && t < 120f) { t += 0.03f; if (g.step == SetGear.Step.HAUL && g.pull > 0.75f) g.tug(); g.update(0.03f, g.bx, g.by, g.bh, 0f, late, ev); need(abs(g.bx - lx) < 1.2f && !g.bx.isNaN()) { "the boat jumps ${g.bx - lx} m" }; lx = g.bx }
                need(g.step == SetGear.Step.SORT && g.items.all { it.aboard }) { "$k never came up: ${g.step} ${g.pulls}/${g.need}" }; secs = maxOf(secs, t); fish += g.items.size; soaks[k.ordinal] += g.items.sumOf { it.c.value(late, 3f, 1f).toDouble() }.toFloat()
                val kept = g.sort(false, 100f, ev); need(kept.none { it.banned || it.sp.junk }) { "kept what must go back" }; good += kept.size; t = 0f; while (g.busy && t < 9f) { t += 0.05f; g.update(0.05f, g.bx, g.by, 0f, 0f, late, ev) }
            }
            need(g.set.isEmpty() && g.step == SetGear.Step.OUT) { "left behind: ${g.set.size}" }
            // too fast
            g.lay(0f, 0f, ev); g.update(0.05f, 1f, 0f, 0f, 9f, now, ev); need(!g.laying) { "laid at full speed" }
        }
        need(soaks[0] / 40 in 15f..260f && soaks[1] / 40 in 3f..90f) { "worth ${soaks[0] / 40} and ${soaks[1] / 40}" }
        "${fish / 40f} fish a round, ${good / 40f} to keep, net ${(soaks[0] / 40).toInt()} EUR, trap ${(soaks[1] / 40).toInt()} EUR, hauled in ${secs.toInt()} s"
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
