package baker

import com.blazebaal.venice.core.net.*
import kotlin.math.*

/** Two phones in one room must see the same boats in the same places, and run into nothing that isn't in their picture (core/net/SameBoats). Each has his own idea of the
 *  vaporetti (another delay, some trips the other hasn't, one of them no timetable at all) and boats only he makes (whoever he is after, the patrols of his radio) */
fun sameTests(test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    class Ph(val p: PhoneLine.Phone, val l: PhoneLine, val late: Float, val skip: Int, val able: Boolean, val x: Float, val y: Float) {
        val same = SameBoats(p.post) { l.now }; val shown = HashMap<Int, FloatArray>(); val solid = HashMap<Int, FloatArray>(); val own = HashMap<Int, FloatArray>(); var shift = HashMap<Int, Float>(); var on = true
        /** where his own timetable has vaporetto k: round a bend of the canal at 3 m/s */
        fun mine(k: Int): FloatArray { val t = (l.now / 1000).toFloat() - (shift[k] ?: late) + k * 37f; val a = t * 0.03f; return floatArrayOf(cos(a) * 100f + k * 15f, sin(a) * 100f, a + PI.toFloat() / 2f, 3f) }
        fun frame(share: Boolean, others: List<Ph>) {
            shown.clear(); solid.clear(); val o = FloatArray(4); val all = (others + this).map { floatArrayOf(it.x, it.y) }
            if (share) same.lead(able)
            if (share && same.led) for (t in same.heard()) { t.at(l.now, o); shown[t.id] = o.copyOf(); shift[t.id] = t.late }
            else if (able) { for (k in 0 until 14) if (k != skip) shown[k] = mine(k); if (share) same.tell(shown.map { (k, q) -> SameBoats.Vap(k, q[0], q[1], q[2], q[3], 0, 2, .5f, shift[k] ?: late, "1") }, all) }
            for ((k, q) in own) shown[100 + k] = q
            if (share) { same.tellOwn(own.keys.toList(), own.values.toList(), own.map { floatArrayOf(4f, 2f) }, others.map { floatArrayOf(it.x, it.y) }); for (t in same.ownBoats()) shown[100 + t.kind] = t.pose.copyOf() }
            solid.putAll(shown) } }
    /** how many boats are only in one of the pictures, and the farthest apart of those in both */
    fun gap(a: Ph, b: Ph): Pair<Int, Float> { var d = 0f; for ((k, q) in a.shown) b.shown[k]?.let { d = max(d, hypot(q[0] - it[0], q[1] - it[1])) }; return (a.shown.keys - b.shown.keys).size + (b.shown.keys - a.shown.keys).size to d }
    fun room(seed: Long, cuts: Double) = PhoneLine(seed, cuts).let { l -> l to listOf(Ph(l.Phone("Anna", seed * 10 + 1), l, 0f, 3, true, 0f, 0f), Ph(l.Phone("Bruno", seed * 10 + 2), l, 41f, 8, true, 120f, 40f), Ph(l.Phone("senza orari", seed * 10 + 3), l, 0f, -1, false, 60f, -80f)) }
    fun run(l: PhoneLine, ph: List<Ph>, s: Float, share: Boolean, f: () -> Unit = {}) { repeat((s * 62.5f).toInt()) { l.step(); for (q in ph) if (q.on) { q.own.forEach { (k, v) -> v[2] = (l.now / 1000).toFloat() * 0.2f + k; v[0] = 40f + sin(v[2]) * 40f; v[1] = 30f - cos(v[2]) * 40f; v[4] = 8f }; q.frame(share, ph.filter { it !== q && it.on }) }; f() } }
    test("same boats: as it was, two phones each with his own: other boats, in other places") {
        val (l, ph) = room(1, 0.0); ph[0].own[1] = FloatArray(16); run(l, ph, 5f, false); val (n, d) = gap(ph[0], ph[1]); need(n >= 3 && d > 50f) { "nothing to mend? $n, $d m" }; "$n boats in one picture only, the others up to ${d.toInt()} m apart" }
    test("same boats: one fleet for the room: the same ones, in the same places, also without a timetable, on a bad line") {
        var worst = 0f; var alone = 0; var looks = 0; var most = 0
        for (seed in 1L..6L) { val (l, ph) = room(seed, 0.0); ph[0].own[1] = FloatArray(16); ph[1].own[2] = FloatArray(16); run(l, ph, 6f, true)
            run(l, ph, 40f, true) { for (b in ph.drop(1)) { val (n, d) = gap(ph[0], b); looks++; if (n > 0) alone++; most = max(most, n); worst = max(worst, d) } }; need(ph.count { it.same.boss } == 1) { "$seed: ${ph.count { it.same.boss }} sail the fleet" }; need(ph[2].shown.size == 15) { "$seed: ${ph[2].shown.size} boats" } }
        need(worst < 2.5f) { "$worst m apart" }; need(alone * 100 < looks) { "$alone of $looks looks with a boat in one picture only" }; "at most ${"%.2f".format(worst)} m apart, $alone of $looks looks with a boat the other hasn't (at most $most)" }
    test("same boats: whoever sails them hangs up, or falls asleep: another goes on from where they are, and none jumps") {
        var jump = 0f; var wait = 0f
        for (seed in 1L..8L) { val (l, ph) = room(seed, 0.0); run(l, ph, 8f, true); val boss = ph.first { it.same.boss }; val rest = ph.filter { it !== boss }; val was = HashMap<Pair<Ph, Int>, FloatArray>()
            boss.on = false; if (seed % 2 == 0L) { boss.p.gone = true; l.room.leave(boss.p.id) }; var t = 0f; var had = false
            run(l, ph, 20f, true) { for (q in rest) for ((k, v) in q.shown) { was[q to k]?.let { jump = max(jump, hypot(v[0] - it[0], v[1] - it[1])) }; was[q to k] = v }; if (!had) { t += 0.016f; had = rest.any { it.same.boss } } }
            need(had) { "$seed: nobody goes on" }; wait = max(wait, t); val (n, d) = gap(rest[0], rest[1]); need(n == 0 && d < 2.5f) { "$seed: $n, $d m" } }
        need(jump < 4f) { "a jump of $jump m" }; "at most $wait s without anybody, no step over ${"%.2f".format(jump)} m" }
    test("same boats: the boat a phone alone makes is the others' too, and gone with it, picture and hull together") {
        val (l, ph) = room(5, 0.0); val pose = FloatArray(16) { it.toFloat() }; ph[0].own[1] = pose; run(l, ph, 4f, true); for (b in ph.drop(1)) { val q = b.shown[101] ?: error("not seen"); need(q[3] == 3f && q[15] == 15f) { "another boat" }; need(b.solid.keys == b.shown.keys) { "solid and unseen" } }
        ph[0].own.clear(); var t = 0f; while (ph[1].shown.containsKey(101) && t < 5f) { run(l, ph, 0.1f, true); t += 0.1f }; need(t < 1.7f) { "$t s still there" }; ph[0].own[1] = pose; run(l, ph, 2f, true); ph[0].on = false; run(l, ph, 2.6f, true); need(!ph[1].shown.containsKey(101)) { "left behind by one who is gone" }; "gone ${"%.1f".format(t)} s after it is over" }
    test("same boats: the line cut now and then: a second later they agree again") {
        var bad = 0; var n = 0; for (seed in 1L..6L) { val (l, ph) = room(seed, 0.0008); run(l, ph, 60f, true) { if (ph.all { it.p.id != 0 && it.p.post.ready }) { n++; val (m, d) = gap(ph[0], ph[1]); if (m > 0 || d > 4f) bad++ } } }; need(bad * 8 < n) { "$bad of $n looks" }; "${"%.1f".format(100f * bad / n)}% of the looks differ, right after a cut" }
}

/** a call as a friend aboard has it (core/net/Mirror): the same, field by field, and it goes on in the same thing */
fun mirrorTests(world: com.blazebaal.venice.core.WorldMap, points: List<com.blazebaal.venice.core.CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("crew: a chase, a check and a big call arrive whole on the other phone") {
    val m = Mirror(listOf(world)); val C = com.blazebaal.venice.core.PoliceCalls; val ev = ArrayList<com.blazebaal.venice.core.Pursuit.Ev>(); var big = 0; var small = 0
    val call = C.next(5L, 9, 110f, 2026, 12, null, true, com.blazebaal.venice.core.PoliceCall.Kind.SMUGGLE); val p = com.blazebaal.venice.core.Pursuit(world, call, points); p.begin(0f, 0f, 0f, 60f); val c = com.blazebaal.venice.core.Citizens.of(77L, 40, 6f, 2026, 12, false)
    com.blazebaal.venice.core.Pursuit::class.java.getDeclaredField("check").also { it.isAccessible = true }.set(p, com.blazebaal.venice.core.PatrolCheck(c, 2026, 12, 14f, true)); val g = com.blazebaal.venice.core.Instinct(p.check!!, c.seed); var copy: Any? = null; var first: Any? = null
    for (k in 0 until 200) { p.update(0.05f, 20f, 5f, 0f, 2f, ev); if (k == 10) p.order(ev); if (k == 20) p.check!!.start(com.blazebaal.venice.core.PatrolCheck.Act.values()[0]); p.check!!.update(0.05f)
        if (k % 8 == 0) { val b = m.write(Pair(p, g)); val z = Mirror.pack(b); big = max(big, z.size); small = b.size; val q = m.read(Mirror.unpack(z), null) as Pair<*, *>; copy = m.read(m.write(p), copy); if (first == null) first = copy; need(copy === first) { "another one every time" }
            val r = q.first as com.blazebaal.venice.core.Pursuit; need(r.phase == p.phase && r.boat.x == p.boat.x && r.arrest == p.arrest && r.world === world && r.call.papers.name == p.call.papers.name && r.check!!.log.map { it.text } == p.check!!.log.map { it.text } && r.check!!.c.fullName == c.fullName) { "$k: not the same" }; need(m.write(r).contentEquals(m.write(p))) { "$k: not whole" } } }
    for (kind in com.blazebaal.venice.core.PoliceMission.Kind.values()) { val q = com.blazebaal.venice.core.PoliceMission(kind, world, points.filter { it.name.isNotBlank() }, 5L, 0f, 0f, true); val z = Mirror.pack(m.write(q)); big = max(big, z.size); val r = m.read(Mirror.unpack(z)) as com.blazebaal.venice.core.PoliceMission; need(r.step == q.step && r.tx == q.tx && r.swimmers.size == q.swimmers.size && m.write(r).contentEquals(m.write(q))) { "$kind" } }
    need(big < 5200) { "$big bytes" }; var no = false; try { m.read(m.write("x").also { it[0] = 2 }) } catch (e: Exception) { no = true }; need(no) { "took rubbish" }; "at most $big bytes ($small before packing)"
}

/** the weapons' table (core/Weapons): the file over what is built in, and what is fitted against the numbers */
fun weaponTests(assets: java.io.File, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    val W = com.blazebaal.venice.core.Weapons; val A = com.blazebaal.venice.core.Arm.values()
    test("weapons: a line of the file wins, a new attachment comes in, rubbish is passed over") {
        W.bad.clear(); W.read("# prova\nweapon rifle \"Carabina nuova\" mag=25 price=900\natt optic_new optic \"Nuovo\" for=rifle zoom=6 price=10 rank=2\nanchor rifle muzzle 0.5 0 0.09\nanchor rifle\natt x\nweapon cannone \"No\" mag=1\n")
        val d = W.defs[com.blazebaal.venice.core.Arm.RIFLE]!!; need(d.name == "Carabina nuova" && d.base.mag == 25 && d.base.auto && d.base.every == 0.105f && d.rank == 1) { "${d.name} ${d.base.mag} ${d.base.every}" }; val n = W.att("optic_new")!!; need(W.stats(d.arm, listOf(n)).zoom == 6f && W.point(d.arm, "muzzle")[0] == 0.5f) { "not in" }
        need(W.of(W.mask(listOf(n, W.att("mag_ext")!!))).map { it.id }.toSet() == setOf("optic_new", "mag_ext")) { "mask" }; val b = W.bad.size; W.read(""); need(b == 2 && W.att("optic_new") == null) { "$b bad lines" }; "${W.atts.size} attachments built in" }
    test("weapons: the real file is whole, every shape has its file or a stand-in, nothing is out of its hands") {
        val f = java.io.File(assets, "jobs/gun/weapons.txt"); W.bad.clear(); W.read(if (f.exists()) f.readText() else ""); need(W.bad.isEmpty()) { "not understood: ${W.bad}" }; var real = 0; var stand = 0
        val names = A.flatMap { listOf(it.id, it.id + "_mag", it.id + "_case") } + listOf("pistol_slide", "rifle_bolt", "sniper_bolt", "rack", "armory_wall") + W.atts.map { it.part }
        for (n in names) { if (java.io.File(assets, "jobs/gun/$n.mesh").exists()) real++ else { val q = com.blazebaal.venice.core.Guns.stand(n); need(q != null && q.isNotEmpty() && q.all { it.isFinite() }) { "neither a file nor a stand-in: $n" }; stand++ } }
        for (a in A) { val s = W.stats(a); need(s.mag in 1..200 && s.load > 0.4f) { "$a" }; val g = W.point(a, "grip_l"); need(g[0] in -0.1f..0.5f && kotlin.math.abs(g[1]) < 0.1f && g[2] in -0.15f..0.2f) { "$a: the second hand at ${g.toList()}" }; val m = W.point(a, "muzzle"); need(m[0] in 0.08f..1.3f) { "$a muzzle" }
            for (o in W.atts.filter { a in it.on && it.slot == com.blazebaal.venice.core.Weapons.Slot.OPTIC }) { val z = W.sight(a, listOf(o)); need(z[2] in 0.06f..0.26f) { "$a with ${o.id}: the eye ${z[2]} m over the grip" } } }
        "$real files, $stand stand-ins" }
    test("weapons: rounds, recoil and the bolt go by what is fitted") {
        val ev = ArrayList<com.blazebaal.venice.core.Sidearm.Ev>(); val o = StringBuilder(); for (a in A) for (fit in listOf(emptyList(), W.atts.filter { a in it.on }.distinctBy { it.slot })) { val st = W.stats(a, fit); val g = com.blazebaal.venice.core.Sidearm(3, a, st); g.draw(ev); repeat(60) { g.update(1f / 60, 0f, ev) }; var n = 0; var t = 0f; var top = 0f; var bolt = 0f
            while (g.rounds > 0 && t < 60f) { if (g.trigger(ev)) n++; g.update(1f / 60, 0f, ev); t += 1f / 60; top = max(top, g.kick); bolt = max(bolt, g.bolt) }; need(n == st.mag) { "$a: $n of ${st.mag}" }; g.startReload(ev); t = 0f; while (g.reload >= 0f && t < 12f) { g.update(1f / 60, 0f, ev); t += 1f / 60 }; need(g.rounds == st.mag && kotlin.math.abs(t - st.load) < 0.1f) { "$a reload $t" }
            need((bolt > 0.9f) == (a == com.blazebaal.venice.core.Arm.SNIPER)) { "$a bolt $bolt" }; o.append("${a.id}${if (fit.isEmpty()) "" else "+"} ${st.mag} rounds, kick ${"%.2f".format(top)}; ") }; W.read(""); o.toString() }
}
