package baker

import com.blazebaal.venice.core.net.*
import java.util.Random

/** the room's post (core/net/Post) with several phones behind a line that is late, uneven and cut now and then */
internal class PhoneLine(seed: Long, val cuts: Double) {
    var now = 0.0; val room = PostRoom({ now }, 77); val rnd = Random(seed); val phones = ArrayList<Phone>(); var seats = 0
    inner class Phone(val name: String, secret: Long) {
        val post = Post(secret); val up = ArrayDeque<Pair<Double, ByteArray>>(); val down = ArrayDeque<Pair<Double, ByteArray>>(); var id = 0; var back = 0.0; var gone = false; val heard = ArrayList<String>()
        init { phones.add(this); post.on("") { if (!it.isCast) heard.add("${it.op}:${it.topic}:${it.rev}") } }
        fun open() { id = ++seats; val mine = id; up.clear(); down.clear(); post.linked { b -> if (id == mine) up.addLast(late(up) to b) }; room.join(id, post.secret, post.epoch, post.heard) { b -> if (id == mine) down.addLast(late(down) to b) } }
        fun cut(ms: Double) { if (id == 0) return; room.leave(id); id = 0; post.linked(null); up.clear(); back = now + ms }
    }
    private fun late(q: ArrayDeque<Pair<Double, ByteArray>>) = kotlin.math.max(q.lastOrNull()?.first ?: 0.0, now + 40 + rnd.nextDouble() * 60 + (if (rnd.nextInt(60) == 0) 700.0 else 0.0))
    fun step(each: (Phone) -> Unit = {}) {
        now += 16.0
        for (p in phones) { if (p.gone) continue; if (p.id == 0 && now >= p.back) p.open(); if (p.id != 0 && rnd.nextDouble() < cuts) { p.cut(rnd.nextDouble() * 1500); continue }
            if (p.id != 0) { while (p.up.isNotEmpty() && p.up.first().first <= now) room.message(p.id, p.up.removeFirst().second); while (p.down.isNotEmpty() && p.down.first().first <= now) p.post.receive(p.down.removeFirst().second) }
            each(p); p.post.pump() }
        room.tick()
    }
}

fun postTests(test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    test("post: three phones on a bad line: every message once, one order, one owner for every seat, the same shelf at the end") {
        var claims = 0; var cuts = 0
        for (seed in 1L..12L) {
            val l = PhoneLine(seed, 0.004); repeat(3) { l.Phone("p$it", seed * 100 + it) }; val won = HashMap<String, ArrayList<String>>(); val said = HashMap<String, Int>(); val asked = HashMap<String, Int>(); var sent = 0; val got = l.phones.associateWith { ArrayList<String>() }
            for (p in l.phones) p.post.on("say") { if (it.isEvent) got[p]!!.add(String(it.data)) }
            while (l.phones.any { !it.post.ready }) l.step()                 // (what was said before you came isn't yours to hear)
            for (k in 0 until 2500) { val was = l.seats
                l.step { p -> if (l.rnd.nextInt(25) == 0) { p.post.event("say", "${p.name} ${sent++}".toByteArray()) }
                    if (k % 90 == 0) { val t = "seat/${k / 90}"; asked[t] = (asked[t] ?: 0) + 1; p.post.claim(t, ttl = 60) { ok -> said[t] = (said[t] ?: 0) + 1; if (ok) won.getOrPut(t) { ArrayList() }.add(p.name) } }
                    if (l.rnd.nextInt(40) == 0) p.post.set("s/${l.rnd.nextInt(9)}", ByteArray(l.rnd.nextInt(300)) { 1 }) }
                if (l.seats > was) cuts++ }
            // everybody is back and it is quiet
            for (k in 0 until 400) { for (p in l.phones) if (p.id == 0) p.back = 0.0; l.now += 16.0; for (p in l.phones) { if (p.id == 0) p.open(); while (p.up.isNotEmpty() && p.up.first().first <= l.now) l.room.message(p.id, p.up.removeFirst().second); while (p.down.isNotEmpty() && p.down.first().first <= l.now) p.post.receive(p.down.removeFirst().second); p.post.pump() } }
            val a = got.values.first(); for ((p, g) in got) { need(g.size == sent && g.toSet().size == sent) { "seed $seed ${p.name}: ${g.size} (${g.toSet().size} different) of $sent lines" }; need(g == a) { "seed $seed: another order at ${p.name}" } }
            for ((t, n) in said) { need(n == asked[t]) { "$t: $n answers to ${asked[t]}" }; need(won[t]?.size == 1) { "seed $seed $t: won by ${won[t]}" }; claims++; val o = l.phones.map { it.post.get(t)?.owner }.toSet(); need(o.size == 1 && o.first() == l.phones.first { it.name == won[t]!![0] }.post.me) { "$t: whose is it? $o" } }
            val s = l.phones.map { p -> p.post.under("").map { "${it.topic} ${it.rev} ${it.owner}" }.toSet() }; need(s.toSet().size == 1 && s[0].size == l.room.size) { "seed $seed: the shelves differ ${s.map { it.size }} ${l.room.size}" }
        }
        "$claims seats, $cuts links"
    }
    test("post: what is a player's goes when he does, waits when he is only cut off, and comes back with him") {
        val l = PhoneLine(5, 0.0); val a = l.Phone("a", 1); val b = l.Phone("b", 2); repeat(60) { l.step() }
        a.post.claim("inc/1/boss", ttl = 1); a.post.set("inc/1", ByteArray(3)); a.post.set("p/a", ByteArray(1), ttl = 5); repeat(40) { l.step() }; need(b.post.get("inc/1/boss")?.owner == a.post.me) { "no boss" }
        a.cut(3000.0); repeat(60) { l.step() }; need(b.post.get("inc/1/boss") != null) { "too soon" }; repeat(60) { l.step() }; need(b.post.get("inc/1/boss") == null && b.post.get("p/a") != null && b.post.get("inc/1") != null) { "the boss should be gone, his card not yet" }
        var got = false; b.post.claim("inc/1/boss", ttl = 1) { got = it }; repeat(150) { l.step() }; need(got && a.post.get("inc/1/boss")?.owner == b.post.me && !a.post.owns("inc/1/boss")) { "b has it, and a knows when he is back" }; need(a.post.owns("p/a")) { "a's card" }
        a.cut(1e9); a.gone = true; repeat(500) { l.step() }; need(b.post.get("p/a") == null) { "a is gone and his card is still there" }; "ok"
    }
    test("post: cards, crews, incidents and pings come back as they were, also from a phone that knows more") {
        val c = Card(-5, 3, "Ada", Role.OFFICER, "c1", "Sansovino", "Lima 2", 0.4f, 1f, 2f); val d = Card.read(c.write())!!; need(d.who == -5 && d.seat == 3 && d.name == "Ada" && d.role == Role.OFFICER && d.crew == "c1" && d.place == "Sansovino" && d.sign == "Lima 2" && d.health == 0.4f && d.y == 2f) { "card" }
        val i = Incident(7, Incident.Type.SMUGGLING, "Rio di Noale", 10f, 20f, Incident.Stage.SHOOTOUT, 12.5, listOf(Suspect(0, 99, Suspect.State.DOWN, 0f, 1, 42), Suspect(1, 98)), listOf(42, -7), Incident.Outcome.NONE, 2, 1234)
        val j = Incident.read(i.write() + byteArrayOf(1, 2, 3))!!; need(j.id == 7 && j.type == i.type && j.stage == i.stage && j.place == i.place && j.since == 12.5 && j.boats == 2 && j.seed == 1234 && j.suspects[0].by == 42 && j.suspects[0].state == Suspect.State.DOWN && j.suspects[1].seed == 98 && j.officers == listOf(42, -7)) { "incident" }
        val w = Crew.read(Crew("c1", 42, "Lima 2", "launch", 7, false).write())!!; need(w.id == "c1" && w.driver == 42 && w.incident == 7 && !w.open) { "crew" }; need(Ping.read(Ping(Ping.Kind.HELP, 3f, 4f).write())!!.kind == Ping.Kind.HELP) { "ping" }
        need(Incident.read(ByteArray(4)) == null) { "rubbish" }; val far = c.write(); far[7 + 5] = 99; need(Card.read(far)?.role == Role.NONE) { "a role from a later version is nothing here" }; "ok"
    }
    test("post: alone it works the same, and going online and back loses nothing of yours") {
        var ok: Boolean? = null; var n = 0; val stop = Wire.post.on("t/") { n++ }; Wire.name = "Ada"; Wire.role = Role.OFFICER; Wire.frame(null); Wire.post.claim("t/1") { ok = it }; Wire.post.event("t/2"); Wire.frame(null); Wire.frame(null)
        need(ok == true && n == 2 && Wire.post.owns("t/1")) { "$ok $n" }; need(Card.read(Wire.post.get(Wire.card.topic)!!.data)!!.role == Role.OFFICER && Wire.others().isEmpty()) { "my card" }; stop(); Wire.post.drop("t/1"); Wire.frame(null); Wire.frame(null); need(Wire.post.get("t/1") == null) { "dropped" }; Wire.role = Role.NONE; "ok"
    }
}
