// Inside a building, with real clients against the room's rules: A and B are this version, OLD speaks the wire of before INSIDE. A sails, goes into
// a workshop, loses the link in there, comes out at the door, goes in again and closes the game. Nobody may see A's boat while A is in, nobody may be
// told of a wreck, and the old version must only ever get messages it knows. Run: tools/play/test/run.sh
import com.blazebaal.venice.core.net.*
import java.util.concurrent.ConcurrentLinkedQueue

object InsideTest {
    private var bad = 0
    private fun check(what: String, ok: Boolean) { println((if (ok) "ok    " else "FAIL  ") + what); if (!ok) bad++ }
    /** [port] of the local test rooms, or a whole address (wss://…/room/p-…/ws) for the real server */
    @JvmStatic fun main(a: Array<String>) { val ok = run(a[0]); println(if (ok) "PASS" else "FAIL"); System.exit(if (ok) 0 else 1) }
    fun run(port: String): Boolean {
        val url = if ("/" in port) port else "ws://127.0.0.1:$port/room/indoors/ws"; val a = NetSession(url, "Anna"); val b = NetSession(url, "Bruno")
        val heard = ConcurrentLinkedQueue<ByteArray>()
        val old = WsClient(url, { heard.add(it) }) { }; old.connect(); old.send(Protocol.hello("Vecchio").let { it.copyOf(it.size - 1) })
        a.start(); Thread.sleep(200); b.start(); val out = ArrayList<Pair<Int, FloatArray>>(); var x = 100f; var flags = 0f
        var pinged = 0L
        fun go(ms: Long, aSails: Boolean = true, each: () -> Unit = {}) { val t = System.nanoTime(); while (System.nanoTime() - t < ms * 1_000_000L) { if (aSails) { x += 0.1f; a.state(x, 50f, 0f, 0f, 0f, 0f, 6f, 0.5f, 1f, 0) }; b.state(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0.5f, 0f, 0); b.players.sample(b.serverNow(), out); out.forEach { flags = maxOf(flags, kotlin.math.abs(it.second[9])) }; if (System.nanoTime() - pinged > 1_500_000_000L) { pinged = System.nanoTime(); old.send(Protocol.ping(0.0)) }; each(); Thread.sleep(16) } }
        fun sees() = out.any { it.first == a.myId }
        fun oldStates() = heard.count { it[0].toInt() == Protocol.SNAP && it[10].toInt() == a.myId }
        go(1500); check("B sees A's boat", sees()); check("the old version gets A's boat", oldStates() > 10)
        a.inside = Protocol.Indoors(Protocol.WORKSHOP, 500f, 600f, "Officina Toffoli"); go(700, true)
        var ghost = 0; heard.clear(); go(1500, true) { if (sees()) ghost++ }
        check("A inside: B never sees the boat, though A's game goes on giving its place ($ghost frames)", ghost == 0)
        val q = b.indoors[a.myId]; check("A inside: B knows the building and its door", q != null && q.name == "Officina Toffoli" && q.x == 500f && q.y == 600f && q.kind == Protocol.WORKSHOP)
        check("A inside: the old version gets no boat", oldStates() == 0); check("A is still in the room", b.names.values.contains("Anna"))
        val c = NetSession(url, "Carla"); c.start(); Thread.sleep(1800); check("whoever joins later is told too", c.indoors[a.myId]?.name == "Officina Toffoli"); c.stop()
        val was = a.myId; NetSession.wakeups++; go(3500, true) { if (out.any { it.second[0] > 60f }) ghost++ }
        check("the link lost and found in there: still inside (id $was, then ${a.myId})", a.online && b.indoors[a.myId]?.name == "Officina Toffoli" && b.indoors.size == 1); check("... and no boat meanwhile", ghost == 0)
        heard.clear(); x = 505f; a.state(x, 600f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0); a.inside = null; var first = Float.NaN; go(1200, true) { if (first.isNaN()) out.firstOrNull { it.first == a.myId }?.let { first = it.second[0] } }
        check("out again: B sees the boat, at the door from the first frame (x $first)", sees() && first in 500f..515f); check("out again: off B's list", b.indoors.isEmpty())
        a.inside = Protocol.Indoors(Protocol.POLICE, 1f, 2f, "Commissariato"); go(400); a.stop(); go(500, false); check("the game closed in there: off the list", b.indoors.isEmpty() && !b.names.values.contains("Anna"))
        check("nobody was ever told of a wreck or a taxi (flags $flags)", flags == 0f)
        check("the old version was sent only what it knows", heard.all { it[0].toInt() in 10..17 }); check("the old version's link is up", old.open); old.close(); b.stop(); return bad == 0
    }
}
