package baker

import com.blazebaal.venice.core.net.*

/** several friends in one boat (core/net/Party, Rides) */
fun partyTests(test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    test("party: who is in my boat, a friend's own one or the police's, as the room's server sees it too") {
        val l = PhoneLine(5, 0.0); val p = List(5) { l.Phone("p$it", 900L + it) }; val h = p.map { it.post.me }; fun go() = repeat(40) { l.step() }
        fun of(i: Int) = Party.together(p[i].post, h[i]).map { h.indexOf(it.first) to it.second }.sortedBy { it.first }
        go(); need(p.indices.all { of(it).isEmpty() }) { "alone ${of(0)}" }
        p[0].post.set("host/a", byteArrayOf(1), ttl = 6); go(); need(of(0).isEmpty()) { "an empty boat ${of(0)}" }
        p[1].post.claim("host/a/1", ttl = 6) { }; p[2].post.claim("host/a/2", ttl = 6) { }; go()
        need(of(0) == listOf(1 to false, 2 to false) && of(1) == listOf(0 to true, 2 to false) && of(3).isEmpty()) { "${of(0)} ${of(1)} ${of(3)}" }
        p[2].post.drop("host/a/2"); p[3].post.set("crew/x", byteArrayOf(1), ttl = 6); p[2].post.claim("crew/x/gunner", ttl = 6) { }; p[3].post.set("crew/x/at", byteArrayOf(1), ttl = 6); go()
        need(of(0) == listOf(1 to false) && of(2) == listOf(3 to true) && of(3) == listOf(2 to false)) { "${of(0)} ${of(2)} ${of(3)}" }
        p[0].cut(1e9); p[0].gone = true; repeat(700) { l.step() }; need(of(1).isEmpty()) { "the host gone ${of(1)}" }
        "friends and police, in and out, the host lost"
    }
    test("party: where a head is, told from one thread and asked from another, and never an old one") {
        val o = FloatArray(3) { 9f }; need(!Party.head(77, o) && o.all { it == 9f }) { "somebody never seen" }; Party.sees(77, 1f, 2f, 3f); need(Party.head(77, o) && o[2] == 3f) { "seen" }; Party.sees(77, Float.NaN, 0f, 0f); need(Party.head(77, o) && o[0] == 1f) { "a bad number" }
        var torn = 0; val t = Thread { for (i in 1..200000) { val v = i.toFloat(); Party.sees(77, v, v, v) } }; t.start(); while (t.isAlive) { Party.head(77, o); if (o[0] != o[1] && o[2] != 3f || o[1] != o[2] && o[2] != 3f) torn++ }; need(torn == 0) { "$torn torn" }; Thread.sleep(560); need(!Party.head(77, o)) { "an old one" }; "whole every time"
    }
}
