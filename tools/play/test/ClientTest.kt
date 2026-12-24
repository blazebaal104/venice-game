// End-to-end test of the multiplayer client (core/net) against the room's rules (tools/play/room.js) served by
// test/server.mjs: three players join and drive in circles; checks that everyone sees everyone (interpolated) and the clocks agree;
// then InsideTest and TrafficTest. Run: tools/play/test/run.sh
import com.blazebaal.venice.core.net.*
import kotlin.math.*

fun main(args: Array<String>) {
    val url = "ws://127.0.0.1:${args.getOrNull(0) ?: "8787"}/room/test/ws"
    val s = List(3) { NetSession(url, "P$it") }
    s[0].start(); Thread.sleep(400); s[1].start(); s[2].start()
    val t0 = System.nanoTime()
    var worst = 0f; var samples = 0
    val out = ArrayList<Pair<Int, FloatArray>>()
    fun pos(k: Int, t: Double) = floatArrayOf(100f * k + 20f * cos(t / 4000).toFloat(), 20f * sin(t / 4000).toFloat())
    var handed = false
    while (System.nanoTime() - t0 < 12_000_000_000L) {
        for ((k, ss) in s.withIndex()) {
            if (k == 0 && handed) continue
            val t = ss.serverNow(); val p = pos(k, t)
            ss.state(p[0], p[1], 0f, (t / 4000).toFloat(), 0f, 0f, 5f, 0.5f, 1f, 0)
        }
        // after 7 s the first leaves
        if (!handed && System.nanoTime() - t0 > 7_000_000_000L) { s[0].stop(); handed = true }
        if (System.nanoTime() - t0 > 2_000_000_000L) for ((k, ss) in s.withIndex()) {
            if (k == 0 && handed) continue
            val now = ss.serverNow(); ss.players.sample(now, out)     // (each player is drawn at now less his own delay)
            for ((id, v) in out) {
                // which player is it: by its x (100 per player)
                val who = (v[0] / 100f).roundToInt()
                val want = pos(who, now - ss.players.delayOf(id))
                worst = max(worst, hypot(v[0] - want[0], v[1] - want[1])); samples++
            }
        }
        Thread.sleep(16)
    }
    println("ids ${s.map { it.myId }}, rtt %.1f ms".format(s[1].rttMs))
    println("players seen: $samples samples, worst interpolation error %.3f m".format(worst))
    println("names ${s[1].names}")
    s.forEach { it.stop() }; val inside = InsideTest.run(args.getOrNull(0) ?: "8787") and TrafficTest.run(args.getOrNull(0) ?: "8787") and PostTest.run(args.getOrNull(0) ?: "8787")
    val ok = worst < 1.6f && samples > 1000
    println(if (ok && inside) "PASS" else "FAIL")
    System.exit(if (ok && inside) 0 else 1)
}
