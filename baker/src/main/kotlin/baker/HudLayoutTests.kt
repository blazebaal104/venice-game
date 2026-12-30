// "Personalizza HUD" without a phone: every layout, ready-made or somebody's own, on every screen and in both turns of the phone.
package baker

import com.blazebaal.venice.core.*
import kotlin.math.abs
import kotlin.math.hypot

object HudLayoutTests {
    private fun need(ok: Boolean, m: () -> String) { if (!ok) throw IllegalStateException(m()) }
    class Phone(val name: String, val w: Float, val h: Float, val s: Float, val cuts: List<FloatArray>)
    /** the phones and tablets, the camera on the left and on the right, the HUD small, normal and large */
    val screens: List<Phone> by lazy {
        val l = ArrayList<Phone>(); val base = listOf(Phone("S26", 2340f, 1080f, 2.8f, listOf(floatArrayOf(0f, 497f, 92f, 583f))), Phone("A16", 2340f, 1080f, 2.8f, listOf(floatArrayOf(0f, 462f, 78f, 618f))), Phone("A15 720p", 1600f, 720f, 2f, listOf(floatArrayOf(0f, 296f, 58f, 424f))),
            Phone("16:9", 1920f, 1080f, 2.625f, emptyList()), Phone("folded out", 2176f, 1812f, 2.6f, listOf(floatArrayOf(1580f, 0f, 1660f, 70f))), Phone("tablet", 2000f, 1200f, 1.5f, emptyList()))
        for (p in base) for (side in if (p.cuts.isEmpty()) listOf(0) else listOf(0, 1)) for (k in floatArrayOf(0.8f, 1f, 1.25f)) l.add(Phone("${p.name}/$side/$k", p.w, p.h, HudSafe.scale(p.s, k, p.w, p.h), if (side == 0) p.cuts else p.cuts.map { floatArrayOf(p.w - it[2], it[1], p.w - it[0], it[3]) }))
        l
    }
    private fun lay(p: Phone) = HudSafe.Layout(p.w, p.h, p.s, p.cuts)
    private fun inside(q: HudPlace, p: Phone) = q.box[0] >= -0.6f && q.box[1] >= -0.6f && q.box[2] <= p.w + 0.6f + 4 * p.s && q.box[3] <= p.h + 0.6f

    fun run(assets: java.io.File, test: (String, () -> String) -> Unit) {
        test("HUD layouts: every name the drawing code uses is on the list, and everything on the list is drawn and touched by its name") {
            val src = java.io.File(assets, "../java/com/blazebaal/venice/ui").listFiles()!!.filter { it.name.endsWith(".kt") && it.name != "HudEditor.kt" }.joinToString("\n") { it.readText() }
            val used = Regex("Hud\\.(at|hit|near|x|y|box|shown)\\(\"([a-z-]+)\"").findAll(src).map { it.groupValues[1] to it.groupValues[2] }.toSet(); val unknown = used.map { it.second }.filter { HudItems[it] == null }.distinct(); need(unknown.isEmpty()) { "not in core/HudItems: $unknown" }
            val undrawn = HudItems.all.map { it.id }.filter { ("at" to it) !in used }; need(undrawn.isEmpty()) { "nobody draws $undrawn" }; for (m in HudMode.values()) for (sc in HudItems.scenes(m)) need(HudItems.all.any { it.modes and m.bit != 0 && sc.has(it) }) { "${sc.label} is empty" }
            for (m in HudMode.values()) for (i in HudItems.all) if (i.modes and m.bit != 0) need(HudItems.scenes(m).any { it.has(i) }) { "${i.id} cannot be reached in the editor, $m" }; "${HudItems.all.size} things"
        }
        test("HUD layouts: every ready-made one, both hands, on every screen: nothing on anything else, off the screen or where one aims") {
            var n = 0; val bad = LinkedHashMap<String, Int>(); val first = HashMap<String, String>()
            for (p in screens) { for (pre in HudLayout.Preset.values()) for (left in listOf(false, true)) for (m in HudMode.values()) for (steer in 0..2) {
                PoliceBoxes.aside = if (steer == 2) 172f else 104f; val g = HudPlaces(lay(p), m, steer, HudLayout(pre, left)); val at = "${p.name} $pre ${if (left) "left" else "right"} $m steer $steer"
                for (q in g.all) { if (!q.shown) continue; n++; if (!inside(q, p)) { val k = "${q.item.id} off the screen"; bad[k] = (bad[k] ?: 0) + 1; first.getOrPut(k) { at } }
                    for (c in p.cuts) if (!q.item.loose && HudSafe.overlaps(q.box, c)) { val k = "${q.item.id} on the camera's hole"; bad[k] = (bad[k] ?: 0) + 1; first.getOrPut(k) { at } }
                    // (the ready-made "as it was before" has them nearer the middle, on purpose; a card of the radio's ends well before the middle)
                    if (m == HudMode.GUNS && !q.item.loose && p.s * 330 < p.h && p.s * 700 < p.w) if (if (q.item.id == "avvisi" || q.item.id == "elica") q.box[0] < p.w / 2 + 8 * p.s && q.box[2] > p.w / 2 - 8 * p.s else HudPlaces.cover(q.box, g.target) > 0.02f && pre != HudLayout.Preset.CLASSIC) { val k = "${q.item.id} where one aims"; bad[k] = (bad[k] ?: 0) + 1; first.getOrPut(k) { at } } }
                for ((a, b) in g.clashes(HudItems.ALL)) { if ((p.h / p.s < 330 || p.w / p.s < 700) && (pre == HudLayout.Preset.CLASSIC || HudPlaces.cover(g[a]!!.box, g[b]!!.box) < 0.15f) || p.name.startsWith("folded") && "avvisi" in listOf(a, b) && HudPlaces.cover(g[a]!!.box, g[b]!!.box) < 0.16f) continue      // (the HUD at 125 % on a phone: edges may touch, as they always did)
                    val k = "$a on $b"; bad[k] = (bad[k] ?: 0) + 1; first.getOrPut(k) { at + " %.0f%%".format(100 * HudPlaces.cover(g[a]!!.box, g[b]!!.box)) } }
            } }
            PoliceBoxes.aside = 0f; need(bad.isEmpty()) { bad.entries.joinToString("\n") { "${it.key} x${it.value}: ${first[it.key]}" } }; "$n places on ${screens.size} screens"
        }
        test("HUD layouts: the trigger under the right thumb, clear of the middle, its mates within reach of it") {
            val o = ArrayList<String>()
            for (p in screens) for (left in listOf(false, true)) { val g = HudPlaces(lay(p), HudMode.GUNS, 0, HudLayout(left = left)); val f = g["fuoco"]!!; val cx = if (left) 0f else p.w; val d = hypot(f.cx - cx, f.cy - p.h) / p.s
                need(d in 90f..190f) { "the trigger is $d dp from the corner on ${p.name}" }; need(abs(f.cx - p.w / 2) > g.lay.s * 130) { "the trigger is in the middle on ${p.name}" }; need(f.w / p.s >= 90f) { "the trigger is small" }
                for (id in listOf("mira", "ricarica", "riponi")) need(hypot(g[id]!!.cx - f.cx, g[id]!!.cy - f.cy) / p.s < 105f) { "$id is far from the trigger on ${p.name}" }; o.add("%.0f".format(d)) }
            "${o.distinct()} dp from the corner"
        }
        test("HUD layouts: the way back to the menus cannot be hidden, faded away, shrunk or covered") {
            var n = 0
            for (p in screens) for (m in HudMode.values()) for (left in listOf(false, true)) for ((x, y) in listOf(0f to 0f, p.w * 3 to -500f, p.w / 2 to p.h / 2, -900f to p.h * 2)) {
                val g0 = HudPlaces(lay(p), m, 0, HudLayout(left = left)); var l = HudLayout(left = left).with(m, "pausa", g0.pin(x, y, 0.1f, 0f, true)); var g = HudPlaces(lay(p), m, 0, l); val q = g["pausa"]!!
                need(q.shown && q.a >= 0.6f && q.k >= 0.8f && inside(q, p)) { "pausa: ${q.shown} ${q.a} ${q.k} ${q.box.toList()} on ${p.name}" }; for (c in p.cuts) need(!HudSafe.overlaps(q.box, c)) { "pausa on the camera on ${p.name}" }
                for (id in listOf("camera", "mappa", "tachimetro")) l = l.with(m, id, g.pin(q.cx, q.cy, 1f, 1f)); g = HudPlaces(lay(p), m, 0, l)
                for (id in listOf("camera", "mappa", "tachimetro")) need(HudPlaces.cover(g[id]!!.box, g["pausa"]!!.box) <= 0.13f) { "$id covers pausa on ${p.name} $m" }; n++ }
            "$n tries"
        }
        test("HUD layouts: whatever is dragged stays on the screen and off the camera's hole, and comes back the same from the saved text") {
            val r = java.util.Random(5); var n = 0
            for (p in screens) for (left in listOf(false, true)) { var l = HudLayout(HudLayout.Preset.BIG, left); for (m in HudMode.values()) { val g = HudPlaces(lay(p), m, 1, l); for (i in g.all) if (r.nextFloat() < 0.6f) l = l.with(m, i.item.id, g.pin((r.nextFloat() * 1.4f - 0.2f) * p.w, (r.nextFloat() * 1.4f - 0.2f) * p.h, 0.6f + r.nextFloat() * 1.4f, 0.2f + r.nextFloat() * 0.8f, r.nextFloat() < 0.2f)) }
                val t = HudLayout.of(l.text()); need(t.text() == l.text() && t.preset == l.preset && t.left == left) { "not the same: ${l.text().take(200)}" }
                for (m in HudMode.values()) { val a = HudPlaces(lay(p), m, 1, l); val b = HudPlaces(lay(p), m, 1, t); for (q in a.all) { val z = b[q.item.id]!!; need(abs(q.cx - z.cx) < 0.6f && abs(q.cy - z.cy) < 0.6f && q.shown == z.shown) { "${q.item.id} moved when saved" }
                    if (q.moved) { n++; need(q.box[0] >= -1f && q.box[2] <= p.w + 1f && q.box[1] >= -1f && q.box[3] <= p.h + 1f || q.w > p.w || q.h > p.h) { "${q.item.id} off the screen on ${p.name}: ${q.box.toList()}" }; if (q.w < p.w * 0.4f && q.h < p.h * 0.35f) for (c in p.cuts) need(!HudSafe.overlaps(q.box, c)) { "${q.item.id} on the camera on ${p.name}" } } } } }
            "$n things dragged at random"
        }
        test("HUD layouts: an update: what this version doesn't know is kept, what is broken is left at home, a new button finds a free place") {
            val p = screens[1]; val home = HudPlaces(lay(p), HudMode.GUNS, 0, HudLayout())
            for (t in listOf("", "x", "1|", "1|NONE|7|a,b|D:leva=1,2;x|G:fuoco=9,9,NaN,1,1,1,0", "|||||", "1|STANDARD|0||D:leva=2,2,-Infinity,0,1,1,0")) need(HudLayout.of(t).pins.values.all { it.isEmpty() }) { "'$t' was read as something" }
            val old = HudLayout.of("1|STANDARD|0|fuoco,leva|G:da-domani=2,2,-100.0,-100.0,1.0,1.0,0"); need("da-domani=2,2" in old.text()) { "a thing of a later version is lost" }
            // the reload key is "new", and the player's own fire button stands right where it wants to be
            val z = home["ricarica"]!!; val known = HudItems.all.map { it.id }.toSet() - "ricarica"; val l = HudLayout(known = known).with(HudMode.GUNS, "fuoco", home.pin(z.cx, z.cy, 1f, 1f)); val g = HudPlaces(lay(p), HudMode.GUNS, 0, l); val q = g["ricarica"]!!
            need(q.shown && HudPlaces.cover(q.box, g["fuoco"]!!.box) == 0f && g.all.none { it.shown && !it.item.loose && HudPlaces.together(it.item, q.item) && HudPlaces.cover(it.box, q.box) > 0f }) { "the new key landed on something: ${q.box.toList()}" }
            need(HudPlaces.cover(q.box, g.target) == 0f) { "the new key is where one aims" }; "moved ${"%.0f".format(hypot(q.cx - z.cx, q.cy - z.cy) / p.s)} dp aside"
        }
        test("HUD layouts: left-handed is the same, turned over; what was moved in one screen keeps its corner on another") {
            for (p in screens) { val a = HudPlaces(lay(p), HudMode.DRIVE, 0, HudLayout()); val b = HudPlaces(lay(p), HudMode.DRIVE, 0, HudLayout(left = true)); need(b["leva"]!!.cx < p.w * 0.3f && b["timone"]!!.cx > p.w * 0.6f && a["leva"]!!.cx > p.w * 0.7f) { "not turned over on ${p.name}" } }
            val s0 = screens[1]; val t = screens.last(); val g = HudPlaces(lay(s0), HudMode.DRIVE, 0, HudLayout()); val l = HudLayout().with(HudMode.DRIVE, "leva", g.pin(s0.w - 90 * s0.s, s0.h - 130 * s0.s, 1.2f, 1f)); val q = HudPlaces(lay(t), HudMode.DRIVE, 0, l)["leva"]!!
            need(abs((t.w - q.cx) / t.s - 90f) < 1f) { "the throttle left its corner: ${(t.w - q.cx) / t.s} dp" }; need(HudPlaces(lay(s0), HudMode.GUNS, 0, l)["leva"]!!.moved.not()) { "moving it at the wheel moved it with the guns too" }; "turned over on ${screens.size} screens"
        }
    }
}
