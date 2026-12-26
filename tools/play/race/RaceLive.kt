// Whole races with real clients (NetSession, RaceClient) on bad lines, through the rooms' own code in a Node server: tools/play/race/live.sh
import com.blazebaal.venice.core.*
import java.io.File
import com.blazebaal.venice.core.hypot
import kotlin.math.*

private var bad = 0
private fun check(what: String, ok: Boolean, more: () -> String = { "" }) { println((if (ok) "ok    " else "FAIL  ") + what + (if (ok) "" else "  " + more())); if (!ok) bad++ }
private fun until(l: List<RaceBot>, secs: Double, each: () -> Unit = {}, done: () -> Boolean): Boolean { val t0 = System.nanoTime(); var p = t0; while (true) { val n = System.nanoTime(); val dt = (n - p) / 1e9f; p = n; l.forEach { it.frame(min(0.1f, dt)) }; each(); if (done()) return true; if (n - t0 > secs * 1e9) return false; Thread.sleep(25) } }

fun main(a: Array<String>) {
    RaceRoute.all = RaceRoute.parse(File(a[0], "race/routes.txt").readLines()); fun url(p: String, room: String) = "ws://127.0.0.1:$p/room/$room/ws"
    val near = "8787"; val lag = "8788"; val awful = "8789"; val sprint = RaceRoute.all.filter { it.kind == RaceRoute.Kind.SPRINT && it.canals.isEmpty() && it.seats >= 6 }.minByOrNull { it.length }!!; println("${sprint.name}, ${sprint.length.toInt()} m, ${sprint.total} gates")
    // ---- six on the grid: two on good lines, two on 120 ms, two on 300; one goes too early, one loses the link and comes back, one leaves for good
    val b = List(6) { i -> RaceBot("Bot$i", url(if (i < 2) near else if (i < 4) lag else awful, "corsa"), "%016x".format(0x1111111111111111L * (i + 1)), listOf("starter", "adriatic", "shadow", "asmarine", "albatro", "topa")[i], 27f + i * 1.7f) }; val late = RaceBot("Tardi", url(near, "corsa"), "aaaaaaaaaaaaaaaa", "topa", 20f)
    check("everybody is greeted", until(b, 12.0) { b.all { it.ready } }); b[0].client.create(sprint.id, true, false); check("the lobby is seen by all", until(b, 6.0) { b.all { q -> q.client.races.values.any { it.lobby } } }); val id = b[0].client.races.keys.first()
    for (i in 1..5) b[i].client.join(id); check("six are in", until(b, 6.0) { b.all { it.client.race?.men?.size == 6 } }) { b.map { it.client.race?.men?.size }.toString() }; val had = b.map { it.cents }; check("a lobby costs nothing", had.all { it == 5_000_000L }); b[2].hasty = true; b.forEach { it.client.ready(true) }
    check("the countdown starts for all", until(b, 6.0) { b.all { it.client.race?.counting == true } }); val fee = RacePrize.fee(sprint.par, sprint.hard, false); val at = b.map { it.client.race!!.startAt }; check("the same start for all", at.all { it == at[0] })
    var worst = 0.0; until(b, 30.0) { val n = b.map { it.net.serverNow() }; worst = max(worst, n.max() - n.min()); b[0].net.serverNow() > at[0] - 3000 }; println("      clocks apart by at most ${worst.roundToInt()} ms"); check("clocks agree within 200 ms", worst < 200.0); check("the fee, once", b.all { it.cents == 5_000_000L - fee }) { b.map { it.cents }.toString() }
    var close = 99f; for (i in 0..5) for (j in 0 until i) close = min(close, hypot(b[i].x - b[j].x, b[i].y - b[j].y)); check("nobody on top of another on the grid (%.1f m)".format(close), close > 3.5f)
    // the others' boats seen between their packets: how far they jump from frame to frame against what they should
    val out = ArrayList<Pair<Int, FloatArray>>(); val was = HashMap<Int, FloatArray>(); var jump = 0f; var n = 0; var t = System.nanoTime(); var cut = 0L; var back = false; var gone = false
    check("the race is run", until(b, 150.0, {
        val now = b[1].net.serverNow(); val dt = (System.nanoTime() - t) / 1e9f; t = System.nanoTime(); b[1].net.players.sample(now, out); if (now > at[0] + 4000 && dt < 0.06f) for ((k, s) in out) { val w = was[k]; if (w != null) { val d = hypot(s[0] - w[0], s[1] - w[1]); if (d < 100f) { jump = max(jump, abs(d - s[6] * dt)); n++ } } }; for ((k, s) in out) was[k] = s.copyOf()
        if (cut == 0L && now > at[0] + 9000) { cut = System.nanoTime(); b[3].drop() }; if (cut != 0L && !back && System.nanoTime() - cut > 4_000_000_000L) { back = true; b[3].again() }; if (!gone && now > at[0] + 12000) { gone = true; b[5].drop() } }) { listOf(0, 1, 2, 3, 4).all { b[it].results.isNotEmpty() } }) { b.map { q -> "${q.name}: ${q.client.me?.done}/${sprint.total} ${q.client.me?.out} ${q.results.size}" }.toString() }
    println("      a rival's worst jump between two frames %.2f m over %d frames".format(jump, n)); check("rivals move smoothly", jump < 2.2f && n > 500)
    val r = b.take(5).map { it.results[0] }; println("      " + r.mapIndexed { i, q -> "${b[i].name} ${q.place}° ${q.ms / 1000f}s ${q.prize / 100}€" }); check("places 1 to 5, all different", r.map { it.place }.sorted() == listOf(1, 2, 3, 4, 5)); check("the faster the better", r.sortedBy { it.place }.let { q -> q.zipWithNext().all { (x, y) -> x.ms <= y.ms } })
    check("the hasty one has his five seconds", b[2].client.races[id]!!.men.first { it.name == "Bot2" }.pen == 5000); check("prizes are in the wallet, once", r.withIndex().all { (i, q) -> b[i].cents == 5_000_000L - fee + q.prize }) { b.map { it.cents }.toString() }; check("the winner gets more than the fee", r.first { it.place == 1 }.prize > fee); check("who fell off the net came back and finished", r[3].place > 0)
    check("who left for good is out, and the race went on", until(b.take(5), 40.0) { b[0].client.races[id]?.let { it.over && it.men.first { m -> m.name == "Bot5" }.out.isNotEmpty() } == true })
    b[5].again(); check("and learns it when he is back", until(b, 12.0) { b[5].results.isNotEmpty() }); check("he got nothing, and paid once", b[5].results.firstOrNull()?.prize == 0L && b[5].cents == 5_000_000L - fee)
    // ---- one arrives late: he sees it, cannot join; a gate left out does not count, and one put on the finish by a cheat neither
    b[0].client.leave(); b.forEach { it.client.leave() }; until(b, 1.0) { false }; b[0].client.create(sprint.id, false, false); until(b, 3.0) { b[1].client.races.values.any { it.lobby } }; val id2 = b[1].client.races.values.first { it.lobby }.id; b[1].client.join(id2); until(b, 2.0) { b[0].client.race?.men?.size == 2 }; b[0].skip = 1; b[0].hasty = false; b[2].hasty = false; b[0].client.ready(true); b[1].client.ready(true)
    until(b + late, 25.0) { b[0].client.race?.let { it.running } == true && late.ready }; check("a latecomer sees the race", late.client.races[id2]?.running == true); late.client.join(id2); until(b + late, 2.0) { late.client.refused.isNotEmpty() }; check("and is told it has started", late.client.refused == "partita") { late.client.refused }
    until(b, 60.0) { b[0].missed > 0 && b[1].results.size > 1 }; check("a gate left out is told", b[0].missed > 0); val stuck = b[0].client.races[id2]!!.men.first { it.name == "Bot0" }; check("and nothing counts after it", stuck.done == 1 && stuck.end == 0) { "${stuck.done} ${stuck.end}" }; check("the other one wins", b[1].results.last().place == 1)
    b.forEach { it.drop() }; late.drop(); println(if (bad == 0) "PASS" else "FAIL $bad"); System.exit(if (bad == 0) 0 else 1)
}
