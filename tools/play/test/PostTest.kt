// The room's post with real clients against the room's rules: order, claims, late comers, a cut link, who is gone. Run: tools/play/test/run.sh
import com.blazebaal.venice.core.net.*

object PostTest {
    private var bad = 0
    private fun check(what: String, ok: Boolean) { println((if (ok) "ok    " else "FAIL  ") + what); if (!ok) bad++ }
    @JvmStatic fun main(a: Array<String>) { val ok = run(a[0]); println(if (ok) "PASS" else "FAIL"); System.exit(if (ok) 0 else 1) }
    private class One(url: String, name: String) { val post = Post(); val net = NetSession(url, name, 7, post); val heard = ArrayList<String>(); init { post.on("") { heard.add("${it.op} ${it.topic} ${String(it.data)}") }; net.start() } }
    fun run(port: String): Boolean {
        val url = if ("/" in port) port else "ws://127.0.0.1:$port/room/posta/ws"; val a = One(url, "Anna"); val b = One(url, "Bruno"); val all = arrayListOf(a, b)
        fun go(ms: Long, each: () -> Unit = {}) { val t = System.nanoTime(); while (System.nanoTime() - t < ms * 1_000_000L) { each(); for (o in all) o.post.pump(); Thread.sleep(4) } }
        go(1500); check("the shelf is here for both", a.post.ready && b.post.ready && a.post.epoch == b.post.epoch)
        // both take the same seat in the same moment, many times: always one yes, one no, and both know who
        var fair = 0; val yes = HashMap<String, Int>(); val said = java.util.concurrent.atomic.AtomicInteger()
        for (i in 0 until 40) { val t = "crew/x/$i"; for (o in if (i % 2 == 0) listOf(a, b) else listOf(b, a)) o.post.claim(t, o.net.name.toByteArray()) { ok -> said.incrementAndGet(); if (ok) yes[t] = (yes[t] ?: 0) + 1 } }
        go(700); for (i in 0 until 40) { val t = "crew/x/$i"; if (yes[t] == 1 && a.post.get(t)?.owner == b.post.get(t)?.owner && a.post.get(t) != null) fair++ }
        check("one seat, two takers, 40 times: always exactly one gets it ($fair, answers $said)", fair == 40 && said.get() == 80)
        a.heard.clear(); b.heard.clear(); for (i in 0 until 60) { a.post.event("say", "a$i".toByteArray()); b.post.event("say", "b$i".toByteArray()) }
        go(700); check("120 lines at once: the same order for both, none lost", a.heard == b.heard && a.heard.size == 120)
        a.post.set("inc/1", ByteArray(2500) { 7 }); for (i in 2..30) a.post.set("inc/$i", ByteArray(2000) { i.toByte() }); go(500)
        val c = One(url, "Carla"); all.add(c); go(1500); check("who comes later finds everything (${c.post.under("").size} of ${a.post.under("").size})", c.post.under("").size == a.post.under("").size && c.post.get("inc/1")?.data?.size == 2500)
        // B's link is cut while things go on
        b.post.set("p/b", "qui".toByteArray(), ttl = 2); a.post.set("p/a", "qui".toByteArray(), ttl = 2); go(300); b.heard.clear(); val e0 = a.heard.size; NetSession.wakeups++
        for (i in 0 until 20) { a.post.event("say", "durante$i".toByteArray()); b.post.event("say", "tagliato$i".toByteArray()); go(30) }
        go(3500); val sa = a.heard.drop(e0).filter { "say" in it }; val sb = b.heard.filter { "say" in it }
        check("the links cut and found again: all 40 lines, once each, in one order (${sa.size}, ${sb.size})", sa.size == 40 && sa.toSet().size == 40 && sa == sb)
        check("and what is theirs is still theirs", a.post.owns("p/a") && b.post.owns("p/b") && a.post.get("p/b") != null)
        val seat = (0 until 40).map { "crew/x/$it" }.first { b.post.owns(it) }; b.net.stop(); all.remove(b); go(1000); check("B gone for a second: his things wait", a.post.get(seat) != null)
        go(2500); check("B gone for longer: his things go with him, on every phone", a.post.get(seat) == null && c.post.get(seat) == null && a.post.get("p/b") == null && a.post.get("inc/1") != null)
        var won: Boolean? = null; c.post.claim(seat) { won = it }; go(300); check("and somebody else can have his seat", won == true && a.post.get(seat)?.owner == c.post.me)
        var late: Boolean? = null; val rev = a.post.get("inc/1")!!.rev; c.post.set("inc/1", "nuovo".toByteArray()); go(200); a.post.set("inc/1", "vecchio".toByteArray(), rev) { late = it }; go(300)
        check("a change made on an old look at it is refused", late == false && String(a.post.get("inc/1")!!.data) == "nuovo")
        for (o in all) o.net.stop(); return bad == 0
    }
}
