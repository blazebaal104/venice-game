// The traffic's rules in the real room (tools/play/room.js), with real clients: one player at a time has a boat, the first who asks; a boat whose player goes
// is let go for him; the police may take one from somebody who only minds it; whoever joins later is told; a version without the timetable, or with
// another one, hears nothing of it, and the phones that can still be a host are only the old ones. Run: tools/play/test/run.sh
import com.blazebaal.venice.core.TrafficNote
import com.blazebaal.venice.core.net.*
import java.util.concurrent.ConcurrentLinkedQueue

object TrafficTest {
    private var bad = 0
    private fun check(what: String, ok: Boolean) { println((if (ok) "ok    " else "FAIL  ") + what); if (!ok) bad++ }
    @JvmStatic fun main(a: Array<String>) { val ok = run(a[0]); println(if (ok) "PASS" else "FAIL"); System.exit(if (ok) 0 else 1) }
    private class Man(url: String, name: String, v: Int) { val s = NetSession(url, name, v); val heard = ConcurrentLinkedQueue<TrafficNote>(); init { s.onTraffic = { heard.addAll(it) }; s.start() }
        fun say(id: Int, op: Int, a: Float = 0f, b: Float = 1f, c: Float = 0f) = s.tellTraffic(listOf(TrafficNote(id, op, s.serverNow(), a, b, c, 0f))) }
    fun run(port: String): Boolean {
        val url = if ("/" in port) port else "ws://127.0.0.1:$port/room/boats/ws"; val a = Man(url, "Anna", 7); Thread.sleep(400); val b = Man(url, "Bruno", 7); val z = Man(url, "Altra", 8); Thread.sleep(900)
        val heard = ConcurrentLinkedQueue<ByteArray>(); val old = WsClient(url, { heard.add(it) }) { }; old.connect(); old.send(Protocol.hello("Vecchio")); Thread.sleep(500)
        fun wait(ms: Long, f: () -> Boolean): Boolean { val t = System.nanoTime(); while (System.nanoTime() - t < ms * 1_000_000L) { if (f()) return true; Thread.sleep(10) }; return f() }
        check("everybody is in", a.s.online && b.s.online && z.s.online && old.open); val w = heard.firstOrNull { it[0].toInt() == Protocol.WELCOME }; check("the old version is the host, though it came last: it still needs one", w != null && w[1] == w[2])
        check("each hears how many have another traffic", a.s.odd == 2 && b.s.odd == 2 && z.s.odd == 3)
        a.say(5, TrafficNote.HOLD, 1f, .5f, 2f); check("B hears who has boat 5, and how it goes", wait(1000) { b.heard.any { it.id == 5 && it.owner == a.s.myId && it.op == TrafficNote.HOLD && it.a == 1f && it.b == .5f && it.c == 2f } })
        a.heard.clear(); b.heard.clear(); b.say(5, TrafficNote.HOLD, 9f); check("B asks for it too: refused, A keeps it", wait(1000) { b.heard.any { it.id == 5 && it.owner == a.s.myId && it.a == 1f } } && a.heard.isEmpty())
        b.say(5, TrafficNote.HIT, c = 1.2f); check("B rams it: A is told", wait(1000) { a.heard.any { it.op == TrafficNote.HIT && it.id == 5 && it.c == 1.2f } })
        val both = ArrayList<Int>(); for (k in 100 until 120) { a.say(k, TrafficNote.HOLD); b.say(k, TrafficNote.HOLD) }; Thread.sleep(600); for (k in 100 until 120) { val na = a.heard.lastOrNull { it.id == k }?.owner; val nb = b.heard.lastOrNull { it.id == k }?.owner; val own = if (nb == a.s.myId) a.s.myId else b.s.myId; if ((na ?: a.s.myId) != own && !(na == null && own == a.s.myId)) both.add(k) }; check("twenty boats asked for at the same moment: always one has it, and both know who $both", both.isEmpty())
        val c = Man(url, "Carla", 7); check("whoever joins later is told", wait(2500) { c.heard.any { it.id == 5 && it.owner == a.s.myId } })
        a.heard.clear(); a.say(5, TrafficNote.HOLD, 1f); b.say(5, TrafficNote.FREE, 100f, 200f, 1f); check("the police take it from who only minds it", wait(1000) { a.heard.any { it.id == 5 && it.op == TrafficNote.FREE && it.owner == b.s.myId && it.a == 100f } })
        c.heard.clear(); a.heard.clear(); c.say(5, TrafficNote.FREE, 1f, 1f); check("a second patrol is refused", wait(1000) { c.heard.any { it.id == 5 && it.owner == b.s.myId } })
        a.heard.clear(); b.say(5, TrafficNote.BACK, 12f, .4f, 1f); check("let go: everybody hears how, and nobody has it", wait(1000) { a.heard.any { it.id == 5 && it.op == TrafficNote.BACK && it.owner == 0 && it.a == 12f } })
        a.say(6, TrafficNote.HOLD, 3f, 0f); Thread.sleep(200); b.heard.clear(); check("its player says nothing for a while: let go in his place, three seconds later than it was", wait(5000) { b.heard.any { it.id == 6 && it.owner == 0 && it.op == TrafficNote.BACK && it.a > 4f } })
        a.say(8, TrafficNote.HOLD, 0f, .5f); Thread.sleep(200); b.heard.clear(); a.s.stop(); check("its player leaves: let go at once", wait(1500) { b.heard.any { it.id == 8 && it.owner == 0 } })
        check("another timetable hears none of it", z.heard.isEmpty()); check("the old version was sent only what it knows", heard.all { it[0].toInt() in 10..18 })
        old.close(); listOf(b, c, z).forEach { it.s.stop() }; return bad == 0
    }
}
