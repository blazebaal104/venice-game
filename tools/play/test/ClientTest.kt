// End-to-end test of the multiplayer client (core/net) against the room's rules (tools/play/room.js) served by
// test/server.mjs: three players join, the first is the host; they drive in circles and the host runs 5 NPC boats;
// checks that everyone sees everyone (interpolated), the NPCs reach the others, the clocks agree, and that when the
// host leaves another player takes over the NPCs. Run: tools/play/test/run.sh
import com.blazebaal.venice.core.net.*
import kotlin.math.*

fun main(args: Array<String>) {
    val url = "ws://127.0.0.1:${args.getOrNull(0) ?: "8787"}/room/test/ws"
    val s = List(3) { NetSession(url, "P$it") }
    s[0].start(); Thread.sleep(400); s[1].start(); s[2].start()
    val t0 = System.nanoTime()
    var worst = 0f; var samples = 0; var npcSeen = 0
    val out = ArrayList<Pair<Int, FloatArray>>()
    fun pos(k: Int, t: Double) = floatArrayOf(100f * k + 20f * cos(t / 4000).toFloat(), 20f * sin(t / 4000).toFloat())
    var handed = false
    while (System.nanoTime() - t0 < 12_000_000_000L) {
        for ((k, ss) in s.withIndex()) {
            if (k == 0 && handed) continue
            val t = ss.serverNow(); val p = pos(k, t)
            ss.state(p[0], p[1], 0f, (t / 4000).toFloat(), 0f, 0f, 5f, 0.5f, 1f, 0)
            if (ss.isHost) ss.npcsOut((1..5).toList(), (1..5).map { i -> floatArrayOf(i * 10f, 0f, 0f, 3f, 2f, 0f) })
        }
        // after 7 s the host leaves
        if (!handed && System.nanoTime() - t0 > 7_000_000_000L) { s[0].stop(); handed = true }
        if (System.nanoTime() - t0 > 2_000_000_000L) for ((k, ss) in s.withIndex()) {
            if (k == 0 && handed) continue
            val rt = ss.renderTime()
            val now = ss.serverNow(); ss.players.sample(now, out)     // (each player is drawn at now less his own delay)
            for ((id, v) in out) {
                // which player is it: by its x (100 per player)
                val who = (v[0] / 100f).roundToInt()
                val want = pos(who, now - ss.players.delayOf(id))
                worst = max(worst, hypot(v[0] - want[0], v[1] - want[1])); samples++
            }
            if (!ss.isHost) { ss.npcs.sample(rt, out); if (out.size == 5) npcSeen++ }
        }
        Thread.sleep(16)
    }
    println("ids ${s.map { it.myId }}, host now ${s[1].hostId} (was ${s[0].myId}), rtt %.1f ms".format(s[1].rttMs))
    println("players seen: $samples samples, worst interpolation error %.3f m".format(worst))
    println("npc frames seen by non-hosts: $npcSeen, names ${s[1].names}")
    s.forEach { it.stop() }; val inside = InsideTest.run(args.getOrNull(0) ?: "8787")
    val ok = s[1].hostId != -1 && s[1].hostId != s[0].myId && worst < 1.6f && npcSeen > 100 && samples > 1000
    println(if (ok && inside) "PASS" else "FAIL")
    System.exit(if (ok && inside) 0 else 1)
}
