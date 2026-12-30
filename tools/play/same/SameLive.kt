// Two phones, two processes, the game's own fleet (render/LiveBoats) and a real room (tools/play/test/server.mjs): what one shows is what the other shows.
// args: port, "uno"|"due", seconds, file to write what is seen to. Run: tools/play/same/run.sh
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.net.*
import com.blazebaal.venice.render.LiveBoats
import com.blazebaal.venice.ui.GameState
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

object SameLive {
    @JvmStatic fun main(a: Array<String>) {
        if (a[0] == "compare") { compare(File(a[1]).readLines(), File(a[2]).readLines(), a[3] == "shared"); return }
        val uno = a[1] == "uno"; val share = a[4] == "shared"; val assets = File("app/src/main/assets"); val wt = baker.Waters(assets); val w = wt.world; LiveBoats.bundled = { File(assets, FleetBake.ASSET).takeIf { it.exists() }?.inputStream() }; LiveBoats.cacheDir = File("/tmp/same_${a[1]}").also { it.mkdirs() }
        val live = LiveBoats(w); live.setStops(wt.stops.stops); com.blazebaal.venice.live.Vaporetti.loading = false; live.prepare(10L) { _, _ -> }
        val post = Wire.post; val net = NetSession("ws://127.0.0.1:${a[0]}/room/same/ws", a[1], Traffic.VERSION, post); net.start(); if (share) live.same = SameBoats(post) { net.serverNow() }
        // Grand Canal: one lies near Rialto, the other goes by
        val out = File(a[3]).printWriter(); val t0 = System.nanoTime(); var next = 0L; val sec = a[2].toInt(); val pts = ArrayList<Pair<Int, FloatArray>>(); var late = false
        while (true) { val t = (System.nanoTime() - t0) / 1e9; if (t > sec) break; val x = if (uno) 0f else 60f + 40f * sin(t.toFloat() * 0.05f); val y = if (uno) 0f else -40f; GameState.x = x; GameState.y = y
            net.state(x, y, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0); post.pump(); net.players.sample(net.serverNow(), pts); live.players = pts.map { floatArrayOf(it.second[0], it.second[1]) }
            // the second phone heard something else from ACTV: every boat of his runs later
            if (!uno && !late && t > 3) { late = true; for (b in live.boats.values) { b.delay += 45f; b.delayFrom += 45f; b.tEff -= 45f } }
            live.update(0.033f, x, y); val now = net.serverNow().toLong(); if (now / 500 != next) { next = now / 500; if (t > 12) out.println("$next " + live.visibleBoats.filter { hypot(it.px, it.py) < 380f }.joinToString(" ") { "${it.id}:${it.px}:${it.py}" } + " |" + Obstacles.boats.filter { hypot(it[0], it[1]) < 380f }.joinToString(" ") { " ${it[0]}:${it[1]}" }) }
            Thread.sleep(25) }
        out.close(); println("${a[1]}: ${if (live.same?.boss == true) "sails them for all" else "follows"}, ${live.boats.size} trips"); net.stop(); System.exit(0)
    }
    private fun compare(a: List<String>, b: List<String>, shared: Boolean) {
        fun at(l: List<String>) = l.associate { s -> s.substringBefore(' ') to s.substringAfter(' ').substringBefore('|').trim().split(' ').filter { ':' in it }.associate { q -> val p = q.split(':'); p[0] to floatArrayOf(p[p.size - 2].toFloat(), p[p.size - 1].toFloat()) } }
        val p = at(a); val q = at(b); var n = 0; var one = 0; var worst = 0f; var sum = 0.0; for ((k, m) in p) { val o = q[k] ?: continue; one += (m.keys - o.keys).size + (o.keys - m.keys).size; for ((i, v) in m) o[i]?.let { val d = hypot(v[0] - it[0], v[1] - it[1]); n++; sum += d; worst = max(worst, d) } }
        println("${if (shared) "one fleet" else "each his own"}: $n places compared, ${"%.2f".format(sum / max(1, n))} m apart on average, ${"%.1f".format(worst)} at most; $one times a boat only one of them had")
        val ok = if (shared) n > 60 && sum / n < 1.5 && one * 30 < n else true; println(if (ok) "PASS" else "FAIL"); System.exit(if (ok) 0 else 1)
    }
}
