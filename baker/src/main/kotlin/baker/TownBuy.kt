// Customers before the market's stalls: a finished plan gets people who stand at the counters while the market is open. Whoever used to pass through the very spot goes
// out of the plan; a spot too many pass through stays free. args: the folder of tools/town/place.py (places.txt), assets, what share of the places
package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.hypot

object TownBuy {
    @JvmStatic fun main(a: Array<String>) {
        val file = File(a[1], "town/plan_${TownDump.AREA.name}.bin"); val p = file.inputStream().use { TownPlan(it) }; val rnd = Random(17); val share = a.getOrNull(2)?.toFloat() ?: 0.55f
        val spots = File(a[0], "places.txt").readLines().filter { it.startsWith("buyer") }.map { l -> l.trim().split(' ').drop(1).map { it.toFloat() } }
        val by = Array(spots.size) { HashSet<Int>() }; val pose = TownPlan.Pose()
        for (r in p.runs) { if (spots.none { it[0] > r.minX - 1f && it[0] < r.maxX + 1f && it[1] > r.minY - 1f && it[1] < r.maxY + 1f }) continue; var t = 0f; while (t < r.length) { if (p.pose(r, t, pose)) for ((i, s) in spots.withIndex()) if (hypot(pose.x - s[0], pose.y - s[1]) < 0.46f) by[i].add(r.id); t += 0.2f } }
        val posts = p.posts.filterTo(ArrayList()) { it.what != TownPlan.BUY }; val gone = HashSet<Int>(); var n = 0
        for ((i, s) in spots.withIndex()) { if (rnd.nextFloat() > share || by[i].count { it !in gone } > 14 || posts.any { hypot(it.x - s[0], it.y - s[1]) < 0.5f }) continue; gone.addAll(by[i]); n++
            posts.add(TownPlan.Post(s[0], s[1], s[2], TownPlan.wrap(s[3] + (rnd.nextFloat() - 0.5f) * 0.5f), TownPlan.BUY, rnd.nextInt(100) < 42, 0f, TownMake.H_MARKET, 0)) }
        TownMake.save(file, p.runs.filter { it.id !in gone }, posts, p.flocks.toList()); println("${spots.size} places, $n customers, ${gone.size} passers-by fewer")
    }
}
