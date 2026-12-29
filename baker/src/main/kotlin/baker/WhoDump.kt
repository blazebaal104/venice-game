// Who is where in a plan at an hour: args: assets, plan, x, y, radius, hour...
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.hypot

object WhoDump { @JvmStatic fun main(a: Array<String>) {
    val p = TownPlan(File(a[1]).inputStream()); val x = a[2].toFloat(); val y = a[3].toFloat(); val r = a[4].toFloat()
    val near = p.posts.filter { hypot(it.x - x, it.y - y) < r }; println("${p.posts.size} posts, near ${near.size}: " + near.groupBy { it.what }.mapValues { it.value.size })
    val pose = TownPlan.Pose(); for (h in a.drop(5)) { val now = 5000.0; var walk = 0; var halt = IntArray(16); for (q in p.runs) { val t = p.into(q, now); if (t < q.length && p.pose(q, t, pose) && hypot(pose.x - x, pose.y - y) < r) { if (pose.halt >= 0) halt[q.halts[pose.halt].what]++ else walk++ } }
        println("hour $h: runs walking $walk, halted ${halt.toList()}") } } }
