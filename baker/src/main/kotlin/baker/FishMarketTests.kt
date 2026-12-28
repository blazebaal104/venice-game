// The fisherman's market, shoals and ladders: every boat moors there either way round, everybody's walk and hands and the
// camera without a jump, the receipt to the cent, what shows a shoal, and each ladder changing what it says it changes.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
private fun off(a: FloatArray, b: FloatArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
/** the hands' distance from their shoulders, bent and turned as the body is */
private fun reach(a: Act): Float {
    val ca = cos(a.yaw + a.twist); val sa = sin(a.yaw + a.twist); val down = a.bend * 1.15f; val fw = a.lean * 0.9f + sin(down) * 0.62f; var far = 0f
    for ((g, l) in listOf(a.left to 1f, a.right to -1f)) if (g != null) far = max(far, off(g.p, floatArrayOf(a.x + cos(a.yaw) * fw - sa * l * 0.19f, a.y + sin(a.yaw) * fw + ca * l * 0.19f, a.z + 0.88f - a.bend * 0.28f + cos(down) * 0.55f)))
    return far
}

fun fishMarketTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    fun data() { FishData.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0); JobRules.parse(File(assets, "jobs/jobs.txt").readText()) }
    test("fishing: what must go back is worth nothing and is fined, rubbish pays its walk, costs come off, a trophy is rare, the tide breathes, and all of it is saved") {
        FishData.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0); val now = 1_800_000_000_000L; val mk = FishData.markets.first(); val sp = FishData.sp("branzin"); val eel = FishData.sp("bisato")
        need(sp.legal == 25f && eel.guarded && FishData.junk.size == 3) { "the rules aren't read" }
        val small = Fishing.Catch(sp, 21f, 0.1f, now, "nord"); val big = Fishing.Catch(sp, 31f, 0.35f, now, "nord"); val giant = Fishing.Catch(sp, 78.5f, 6f, now, "bocca"); val e = Fishing.Catch(eel, 70f, 0.6f, now, "nord")
        need(small.banned && e.banned && !big.banned && giant.trophy && !big.trophy && small.value(now, 1f, 1f) == 0f && e.value(now, 1f, 1f) == 0f && big.value(now, 1f, 1f) > 1f) { "worth" }
        var fined = 0; for (s in 0 until 60) { val f = Fishing(s * 0x5DEECE66DL + 77L * s * s); f.hold.addAll(listOf(small, big, e)); need(f.weigh(mk, now).sumOf { it.n } == 1) { "the stall buys what it shouldn't" }; val ev = ArrayList<Fishing.Ev>(); val x = f.inspect(ev); if (x > 0f) { fined++; need(x == FishData.fine * 2) { "fined $x" } }; need(f.hold.size == 1 && ev.size == 1) { "${f.hold.size} left, $ev" } }; need(fined in 24..48) { "$fined of 60 checked" }
        val f = Fishing(4L); f.hold.add(big); f.spent = 2f; val ev = ArrayList<Fishing.Ev>(); val g = f.price(big, mk, now); need(abs(f.sell(mk, 3, 10, now, ev) - (g - min(2f, g / 2))) < 0.011f && f.spent == 0f) { "costs" }
        // the save
        f.heavy["branzin"] = 0.35f; f.where["branzin"] = "nord"; f.cleaned = 3; f.freed = 5; f.spent = 1.5f; f.hold.add(giant); val h = Fishing(5L); h.loadText(f.saveText()); need(h.heavy == f.heavy && h.where == f.where && h.cleaned == 3 && h.freed == 5 && h.spent == 1.5f && h.hold.size == 1 && h.hold[0].trophy) { "not saved whole" }
        // prices breathe day by day, never wildly; the water stands still and runs four times a day
        for (q in FishData.species) { var a = 9f; var b = 0f; for (d in 0L until 200L) { val k = FishData.today(q, d); a = min(a, k); b = max(b, k) }; need(a > 0.80f && b < 1.22f && b - a > 0.2f) { "${q.id} $a..$b" } }
        var turns = 0; var hi = -999f; var lo = 999f; for (i in 0 until 24 * 60 * 15 step 10) { val ms = now + i * 60_000L; val a = Tide.flow(ms); if (a * Tide.flow(ms + 600_000L) < 0f) turns++; hi = max(hi, Tide.height(ms)); lo = min(lo, Tide.height(ms)); need(Tide.mood(ms, 0f, 5f) in 0.6f..1.3f) { "mood" } }; need(turns in 30..62 && hi - lo in 60f..115f) { "$turns turns in 15 days, ${hi - lo} cm" }
        // on the hook: how often too small, rubbish, a trophy; and the session with rubbish goes on
        val n = IntArray(4); for (s in 0 until 700) { val k = Fishing(s * 0x9E3779B97F4AL + 3L); k.landed = 30; k.zones.open(0f, 0f); val z = k.zones.list[0]; val v = ArrayList<Fishing.Ev>(); k.update(0.02f, z.x, z.y, 0f, 0f, 7, 5, v); k.prepare(v); var c = 0
            while (k.phase != Fishing.Phase.CARD && c++ < 20000) { k.tipX = z.x; k.tipY = z.y + 2f; k.update(0.02f, z.x, z.y, 0f, 0f, 7, 5, v); if (k.phase == Fishing.Phase.LAND) k.landing.pilot(); if (k.phase == Fishing.Phase.STANCE) k.charge(); if (k.phase == Fishing.Phase.CHARGE && k.power > 0.85f) k.release(0f, v); if (k.phase == Fishing.Phase.BITE) k.strike(v); if (k.phase == Fishing.Phase.FIGHT) { val w = k.fight.hint(k.reeling, k.rod); k.reeling = w != FishFight.Hint.GIVE && w != FishFight.Hint.JUMP; k.rodWant = if (w == FishFight.Hint.ROD_LEFT) 1f else if (w == FishFight.Hint.ROD_RIGHT) -1f else 0f } }
            val got = k.current ?: continue; n[0]++; if (got.banned) n[1]++; if (got.sp.junk) { n[2]++; need(k.keep(v) && k.hold.isEmpty() && k.cleaned == 1 && v.any { it is Fishing.Ev.Ashore }) { "rubbish isn't taken" } }; if (got.trophy) n[3]++ }
        need(n[0] > 600 && n[1] in n[0] / 14..n[0] / 4 && n[2] in n[0] / 40..n[0] / 10 && n[3] in 4..n[0] / 12) { "of ${n[0]}: ${n[1]} to go back, ${n[2]} rubbish, ${n[3]} trophies" }
        "of ${n[0]}: ${n[1]} to go back, ${n[2]} rubbish, ${n[3]} trophies; $fined of 60 checks fined; tide ${lo.toInt()}..${hi.toInt()} cm"
    }
    test("fishing: the catch ages only while you play") {
        data(); val H = 3_600_000L; val t0 = 1_800_000_000_000L; val f = Fishing(1L); f.holdLv = 1; val ice = f.iceH; f.seen(t0); f.hold.add(Fishing.Catch(FishData.species[0], 25f, 0.4f, t0, "nord"))
        var t = t0; while (t < t0 + H) { t += 5_000L; f.seen(t) }                     // an hour of play: it ages as before
        val played = f.hold[0].fresh(t + H, ice); val same = Fishing.Catch(FishData.species[0], 25f, 0.4f, t0, "nord").fresh(t + H, ice); need(abs(played - same) < 1e-4f) { "ages wrongly in play: $played, not $same" }
        val g = Fishing(2L); g.holdLv = 1; g.loadText(f.saveText()); val a = f.hold[0].fresh(t, ice); g.seen(t + 9 * H)      // closed, opened again nine hours later
        need(abs(g.hold[0].fresh(t + 9 * H, ice) - a) < 1e-3f) { "nine hours away cost it ${a - g.hold[0].fresh(t + 9 * H, ice)}" }
        g.seen(t + 9 * H + 4_000L); g.seen(t + 12 * H); need(g.hold[0].fresh(t + 12 * H, ice) > a - 0.01f) { "it aged in the background" }
        var u = t + 12 * H; while (u < t + 14 * H) { u += 5_000L; g.seen(u) }; need(g.hold[0].fresh(u, ice) < 0.35f) { "two more hours of play don't count: ${g.hold[0].fresh(u, ice)}" }
        val old = Fishing(3L); old.holdLv = 1; old.loadText("n|1|0|0.0\nh|${FishData.species[0].id}|25.0|0.4|$t0|nord|3\n"); old.seen(t0 + 8 * H); need(old.hold.size == 1 && old.hold[0].fresh(t0 + 8 * H, ice) == 1f) { "a save from before" }
        "ok"
    }
    test("fish market: the stage of the Pescheria takes every boat either way round, by water from the base and every shoal") {
        data(); val mk = FishData.markets.first(); val p = Pescheria.point(); need(hypot(mk.x - p.x, mk.y - p.y) < 6f && FishData.marketAt(p.cx, p.cy) != null) { "the market is ${hypot(mk.x - p.x, mk.y - p.y)} m from its stage" }
        val q = File(assets, "landmarks/landmarks.txt").readLines().first { it.startsWith("rialto_pescheria") }.split(" "); need(abs(q[1].toFloat() - Pescheria.x) < 0.01f && abs(q[2].toFloat() - Pescheria.y) < 0.01f && abs(Math.toRadians(q[3].toDouble()) - Pescheria.rot) < 0.001) { "the landmark is elsewhere" }
        var n = 0
        for (id in FishDeck.ids) for (way in floatArrayOf(0f, PI.toFloat())) {
            val v = MarketVisit(); val h = Pescheria.rot + way + 0.1f; val x = p.x + p.nx * 4f; val y = p.y + p.ny * 4f
            need(v.missing(x, y, h, 1f).isEmpty() && v.missing(x, y, h + 1.2f, 1f).isNotEmpty() && v.missing(x, y, h, 8f).isNotEmpty() && v.missing(p.x + p.nx * 30f, p.y + p.ny * 30f, h, 1f) == MarketVisit.FAR) { "the rule of mooring" }
            need(!v.moor(x, y, h, 1f, id, emptyList())) { "moored with nothing to sell" }
            need(v.moor(x, y, h, 1f, id, listOf(MarketVisit.Load(FishData.species[0], 1, 0.3f, 10f, 20f)))) { "$id can't moor" }
            var end = false; while (!end) { v.update(1 / 60f) {}; end = v.phase == MarketVisit.Phase.UNLOAD }
            // the hull off the stage by a fender, all of it on open water
            val m = BoatModels.FOR_SALE.firstOrNull { it.id == id }; val hl = (m?.lengthM ?: 5.6f) / 2f; val hb = FishDeck.side(id)[0]
            for (i in -8..8) for (s in floatArrayOf(-1f, 0f, 1f)) { val lx = hl * i / 8f * 0.98f; val ly = s * hb; val wx = v.bx + cos(v.bh) * lx - sin(v.bh) * ly; val wy = v.by + sin(v.bh) * lx + cos(v.bh) * ly
                need(world.solid(wx, wy) < 0.5f) { "$id lies on the quay" }; val a = (wx - Pescheria.x) * cos(Pescheria.rot) + (wy - Pescheria.y) * sin(Pescheria.rot); val b = -(wx - Pescheria.x) * sin(Pescheria.rot) + (wy - Pescheria.y) * cos(Pescheria.rot); need(b < Pescheria.EDGE + 0.02f || a < Pescheria.X0 || a > Pescheria.X1) { "$id lies in the stage: $a $b" } }
            need(v.side == if (way == 0f) 1f else -1f) { "$id: the stage is on the other side" }; n++
        }
        // the way there, with the stage in the water
        val was = Obstacles.stops; try { Obstacles.stops = was + Pescheria.box(); val pl = RoutePlanner(world); val st = JobRules.start("pesca", CallPoint.parse(File(assets, "taxi_points.txt").readLines()), 0f, 0f)!!
            for ((x, y) in listOf(st.x to st.y) + FishData.zones.map { it.x to it.y }) { val r = pl.routeTaxi(x, y, p.cx, p.cy); need(r != null && hypot(r[r.size - 2] - p.cx, r[r.size - 1] - p.cy) < 6f) { "no way to the market from $x, $y" } } } finally { Obstacles.stops = was }
        "$n moorings"
    }
    test("fish market: from the lines to casting off nobody jumps, the hands reach, the receipt is what is paid") {
        data(); val mk = FishData.markets.first(); var most = 0f; var where = ""; var longest = 0f; val out = ArrayList<String>()
        for (id in FishDeck.ids) for (way in floatArrayOf(0f, PI.toFloat())) for (count in intArrayOf(1, 7, 40)) {
            val f = Fishing(3L); f.holdLv = 5; val r = java.util.Random(count * 7L); val now = 1_800_000_000_000L
            repeat(count) { val sp = FishData.species[r.nextInt(FishData.species.size)]; val cm = sp.minCm + (sp.maxCm - sp.minCm) * r.nextFloat(); f.hold.add(Fishing.Catch(sp, cm, sp.grams(cm) / 1000f, now - r.nextInt(9_000_000), "nord", 1 + r.nextInt(5))) }
            f.hold.removeAll { it.banned }; val count2 = f.hold.size; if (count2 == 0) continue; val kg = f.holdKg; val loads = f.weigh(mk, now); need(loads.sumOf { it.n } == count2 && abs(loads.sumOf { it.kg.toDouble() } - kg) < 0.01) { "the scale lost a fish" }
            val v = MarketVisit(); val p = Pescheria.point(); need(v.moor(p.x + p.nx * 3f, p.y + p.ny * 3f, Pescheria.rot + way, 0.5f, id, loads)) { "no mooring" }
            val st = FishStage(FishDeck.of(id)); st.seat[0] = -0.5f; st.seat[1] = 0f; val dt = 1f / 60f; val was = HashMap<String, FloatArray>(); val held = HashMap<String, Float>(); var t = 0f; var paid = 0; var cues = 0; var seen = 0; var cut = -1
            fun near(what: String, q: FloatArray, lim: Float) { was[what]?.let { val d = off(it, q); need(d < lim) { "$id $count: $what jumps $d m in ${v.phase} at ${v.t}" } }; was[what] = q.copyOf() }
            fun hands(who: String, a: Act) { val d = reach(a); held[who] = if (a.left == null && a.right == null) 0f else (held[who] ?: 0f) + dt; if (held[who]!! > 0.4f && d > most) { most = d; where = "$id $who ${v.phase} ${"%.1f".format(v.t)}" } }
            while (v.busy) {
                t += dt; need(t < 120f) { "it never ends: ${v.phase}" }; if (v.update(dt) { cues = cues or (1 shl it.ordinal) }) { paid++; val ev = ArrayList<Fishing.Ev>(); val e = f.sell(mk, 3, 10, now, ev); need(abs(e - v.total) < 0.001f && f.hold.isEmpty() && e > 0f) { "paid $e, the receipt says ${v.total}" } }
                seen = seen or (1 shl v.phase.ordinal); if (v.phase == MarketVisit.Phase.PAID && v.t > 4f) v.leave()
                if (v.phase == MarketVisit.Phase.OUT) break
                near("the boat", floatArrayOf(v.bx, v.by, 0f), 0.12f); v.pose(dt); st.visit = v; st.update(dt, f, FloatArray(3))
                if (v.ashore) { was.remove("you aboard"); was.remove("the crate aboard"); held["you aboard"] = 0f } else { was.remove("you"); was.remove("the crate") }
                if (v.aboard) { need(st.up) { "not up" }; if (st.act.body == Act.Body.STAND) near("you aboard", floatArrayOf(st.act.x, st.act.y, st.act.z), 0.075f); near("the crate aboard", st.crate, 0.08f); if (v.t > 3.0f && !v.home || v.home && v.homeT < 1.1f) hands("you aboard", st.act) }
                if (v.ashore) {
                    near("you", floatArrayOf(v.me.x, v.me.y, v.me.z), 0.08f); near("the crate", v.crate, 0.08f); near("the fishmonger", floatArrayOf(v.monger.x, v.monger.y, v.monger.z), 0.05f); hands("you", v.me); hands("the fishmonger", v.monger)
                    if (v.cut == cut) { near("the camera", v.eye, 0.12f) } else { was.remove("the camera"); was["the camera"] = v.eye.copyOf() }; cut = v.cut
                    // on the stage, the steps or the quay, never in the canal or through the bench
                    if (v.me.y > Pescheria.EDGE + 0.1f) need(v.me.x > Pescheria.X0 + 0.2f && v.me.x < Pescheria.X1 - 0.2f && v.me.y < Pescheria.BENCH_Y - 0.5f) { "$id: you walk off at ${v.me.x} ${v.me.y}" }
                    if (v.me.y > -0.24f && v.me.y < 0.05f) need(v.me.x in 7.5f..10.5f) { "$id: not by the steps, ${v.me.x}" }
                    if (v.fish >= 0) near("fish ${v.fish}", v.fishP, 0.10f); if (v.money) near("the money", v.moneyP, 0.10f)
                }
            }
            need(paid == 1 && cues == (1 shl MarketVisit.Cue.values().size) - 1 - (1 shl MarketVisit.Cue.BUMP.ordinal) && seen and 0x7e == 0x7e) { "$id: paid $paid times, heard $cues, saw $seen" }
            if (t > longest) longest = t; if (id == "starter" && way == 0f) out.add("$count fish, ${loads.size} lines, ${"%.0f".format(t)} s")
        }
        need(most < 0.95f) { "a hand $most m from its shoulder: $where" }
        need(longest < 72f) { "a visit of $longest s" }
        // given up half way: nothing sold, nothing lost
        val f = Fishing(1L); f.hold.add(Fishing.Catch(FishData.species[0], 20f, 0.3f, 0L, "nord")); val v = MarketVisit(); val p = Pescheria.point(); v.moor(p.x + p.nx * 3f, p.y + p.ny * 3f, Pescheria.rot, 0f, "starter", f.weigh(mk, 0L)); repeat(600) { v.update(1 / 60f) {} }; v.abort(); need(!v.busy && !v.linesOn && f.hold.size == 1) { "given up" }
        "${out.joinToString("; ")}; farthest hand ${"%.2f".format(most)} m ($where)"
    }
    test("fishing: what shows a shoal stays in it, near you and never in the way, and its light can be seen from afar") {
        data(); val z = FishZones(java.util.Random(2)); val g = FishData.zones[0]; z.open(g.x, g.y); need(z.list.size >= 3) { "shoals" }; var jumps = 0; var rings = 0
        for (s in z.list) {
            val l = ShoalLife(4L); val on = BooleanArray(ShoalLife.JUMPS); repeat(60 * 60) { l.update(1 / 60f, z.list, s.x + 20f, s.y, false, false); for ((i, j) in l.jumps.withIndex()) { if (j.on && !on[i]) { jumps++; need(hypot(j.x - s.x, j.y - s.y) <= s.r && hypot(j.x - s.x - 20f, j.y - s.y) > 11.9f && j.sp!!.shape == "fish") { "a jump out of place" } }; if (j.on) need(j.z > -0.1f && j.z < 1.2f) { "it flies ${j.z} m high" }; on[i] = j.on } }
            need(l.near === s) { "another shoal" }; for (i in 0 until ShoalLife.RINGS) if (l.ringT[i] < ShoalLife.RING_S) rings++
            need(hypot(ShoalLife.buoyX(s) - s.x, ShoalLife.buoyY(s) - s.y) < s.r * 0.8f) { "the marker is outside" }
            val far = ShoalLife(4L); repeat(600) { far.update(1 / 60f, z.list, 1e6f, 1e6f, false, false) }; need(far.near == null && far.ringT.all { it > 5f }) { "alive with nobody there" }
            var lit = 0f; for (i in 0 until 240) lit += ShoalLife.flash(s, i / 100f) / 240f; need(lit in 0.08f..0.5f) { "it is lit $lit of the time" }
        }
        need(jumps >= 4 * z.list.size && rings > 0) { "$jumps jumps, $rings rings" }; "$jumps jumps in ${z.list.size} minutes"
    }
    test("fishing: each ladder changes what the job runs on, and the fish finder reads the ground") {
        data(); val z = FishData.zones.first { it.id == "misericordia" }
        fun wait(set: (Fishing) -> Unit): Float { var sum = 0f; repeat(300) { val f = Fishing(it.toLong()); set(f); f.zones.open(z.x, z.y); val s = f.zones.list[0]; f.update(0.02f, s.x, s.y, 0f, 0f, 9, 5, ArrayList()); sum += f.nextWait(9, 5) }; return sum / 300 }
        val w0 = wait {}; for (l in 1..5) { need(wait { it.baitLv = l } < wait { it.baitLv = l - 1 }) { "bait $l" }; need(wait { it.finderLv = l } < wait { it.finderLv = l - 1 }) { "finder $l" } }
        val a = Fishing(1L); val b = Fishing(1L); for (l in 1..5) { a.gearLv = l - 1; b.gearLv = l; a.holdLv = l - 1; b.holdLv = l; need(b.reach > a.reach && b.lineMax > a.lineMax && FishData.lv(FishData.reel, l) > FishData.lv(FishData.reel, l - 1) && FishData.lv(FishData.bite, l) > FishData.lv(FishData.bite, l - 1) && b.holdCap > a.holdCap && b.iceH > a.iceH) { "level $l" } }
        // the screen: deep where it is deep, shallow by the quay, fish only over a shoal, more on a better one
        val solid = { x: Float, y: Float -> world.solid(x, y) }; val deep = FishData.zones.maxByOrNull { it.depth }!!; val low = FishData.zones.minByOrNull { it.depth }!!; val dd = Sounder.bottom(deep.x, deep.y, solid); val dl = Sounder.bottom(low.x, low.y, solid); need(dd > 9f && dl < 3f) { "$dd m and $dl m" }
        val p = Pescheria.point(); need(Sounder.bottom(p.cx, p.cy, solid) < Sounder.bottom(p.cx + p.nx * 25f, p.cy + p.ny * 25f, solid)) { "deep by the quay" }
        fun count(l: Int, over: Boolean): Int { val f = FishZones(java.util.Random(1)); f.open(z.x, z.y); val s = f.list[0]; val o = Sounder(3L); var n = 0; var last = -1; repeat(60 * 120) { o.update(1 / 60f, if (over) s.x else p.cx, if (over) s.y else p.cy, f, l, solid); if (o.head != last) { last = o.head; if (o.fishK[last] > 0f) { n++; need(o.fishZ[last] < o.depth[last]) { "a fish in the mud" } } } }; return n }
        val few = count(1, true); val many = count(5, true); need(count(5, false) == 0 && few > 5 && many > few * 1.3f) { "fish on the screen: $few, $many" }
        "wait ${"%.1f".format(w0)} s stock, $few and $many fish in two minutes"
    }
}
