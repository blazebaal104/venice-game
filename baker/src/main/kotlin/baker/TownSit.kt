// The cafés filled: a finished plan (plan_<area>.bin) gets its customers. Whoever comes, sits and goes stays at some of the tables; at the others people are simply there,
// more at noon and at the aperitivo (core/TownLife.density), as many a table as a real one has. No new way is looked for: it takes seconds, and can be run again.
// args: the folder of tools/town/place.py (places.txt), assets, what share of the tables
package baker

import com.blazebaal.venice.core.*
import java.io.*
import java.util.*
import kotlin.math.hypot
import kotlin.math.min

object TownSit {
    @JvmStatic fun main(a: Array<String>) {
        val file = File(a[1], "town/plan_${TownDump.AREA.name}.bin"); val p = file.inputStream().use { TownPlan(it) }; val share = a.getOrNull(2)?.toFloat() ?: 0.6f; val rnd = Random(41)
        val seats = File(a[0], "places.txt").readLines().filter { it.startsWith("seat") }.map { l -> l.trim().split(' ').drop(1).map { it.toFloatOrNull() ?: 0f } }.filter { it[4].toInt() != 3 }.groupBy { it[5].toInt() }
        // (whom TownMake or an earlier run of this put at a table for good makes room first)
        fun far(l: List<List<Float>>, x: Float, y: Float): Float { var b = 1e9f; for (q in l) b = min(b, hypot(q[0] - x, q[1] - y)); return b }
        val posts = p.posts.filterTo(ArrayList()) { it.what != TownPlan.EAT && it.what != TownPlan.DRINK }
        val sitters = HashMap<Int, ArrayList<TownPlan.Run>>(); for (r in p.runs) for (h in r.halts) if (h.what == TownPlan.EAT || h.what == TownPlan.DRINK) { val t = seats.entries.minByOrNull { e -> far(e.value, h.sx, h.sy) } ?: continue; if (far(t.value, h.sx, h.sy) < 0.3f) sitters.getOrPut(t.key) { ArrayList() }.add(r) }
        val gone = HashSet<Int>(); var tables = 0
        for ((id, l) in seats.toSortedMap()) { val mine = sitters[id]; if (rnd.nextFloat() > share) continue; tables++; mine?.forEach { gone.add(it.id) }; val rank = rnd.nextFloat() * 0.96f; val leave = if (l.size > 2 && rnd.nextInt(3) == 0 || rnd.nextInt(7) == 0) rnd.nextInt(l.size) else -1
            for ((k, s) in l.withIndex()) if (k != leave) posts.add(TownPlan.Post(s[0], s[1], s[2], s[3], if (s[6].toInt() == 1 && rnd.nextInt(5) > 0) TownPlan.EAT else TownPlan.DRINK, rnd.nextBoolean(), rank, TownMake.H_CAFE, id)) }
        val runs = p.runs.filter { it.id !in gone }; TownMake.save(file, runs, posts, p.flocks.toList())
        println("${TownDump.AREA.name}: ${seats.size} tables, $tables with people who are there, ${gone.size} comings and goings fewer; ${posts.size} posts, ${runs.size} runs, ${file.length()} bytes")
    }
}
