// Picks the places where a taxi can be called: assets/taxi_points.txt (x y nx ny kind name; n = unit vector from the
// quay out to the water, kind 0 = quay, 1 = ACTV landing stage). Run with the game's own core classes (see README).
// A quay edge counts when the water in front of it is open: the other bank (or the lagoon) 20 m or more away, so
// the Grand Canal, the Giudecca canal, the basin and the lagoon edges - not the narrow rii inside the city.
import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.*

fun dist(a: Float, b: Float): Float = sqrt(a * a + b * b)

fun main(args: Array<String>) {
    val map = MapData(File(args[0]).inputStream().buffered(1 shl 16)); val world = WorldMap(map)
    val rnd = Random(20261215L)
    class P(val x: Float, val y: Float, val nx: Float, val ny: Float, val kind: Int, val name: String)
    val out = ArrayList<P>()
    fun nameAt(x: Float, y: Float) = Places.nameAt(x, y, map.lat0, map.lon0)
    // ---- the ACTV landing stages (every one is fine for a taxi)
    for (l in File(args[1]).readLines()) {
        val t = l.split('\t'); if (t.size < 3) continue
        val x = t[1].toFloat(); val y = t[2].toFloat()
        if (x < -3100f || x > 2600f || y < -1700f || y > 2100f) continue
        out.add(P(x, y, 0f, 0f, 1, t[0].replace("\"", "")))
    }
    val stops = out.size
    // ---- quay edges with open water in front
    val cand = ArrayList<P>()
    var gx = -3000f
    while (gx < 2500f) {
        var gy = -1600f
        while (gy < 2000f) {
            val x = gx + rnd.nextFloat() * 5f; val y = gy + rnd.nextFloat() * 5f
            gy += 5f
            if (world.solid(x, y) > 0.05f) continue
            // the nearest quay edge, 8 directions up to 7 m
            var best = 1e9f; var bx = 0f; var by = 0f; var dx = 0f; var dy = 0f
            for (k in 0 until 16) {
                val ux = cos(k * PI.toFloat() / 8f); val uy = sin(k * PI.toFloat() / 8f)
                var s = 1f
                while (s < 7f && world.solid(x + ux * s, y + uy * s) < 0.6f) s += 0.5f
                if (s < 7f && s < best) { best = s; bx = x + ux * s; by = y + uy * s; dx = ux; dy = uy }
            }
            if (best >= 1e9f) continue
            // it must be a straight stretch of quay: the quay is solid on both sides along it
            val px = -dy; val py = dx
            if (world.solid(bx + px * 3f - dx * 0.6f, by + py * 3f - dy * 0.6f) > 0.3f && world.solid(bx - px * 3f - dx * 0.6f, by - py * 3f - dy * 0.6f) > 0.3f) continue
            if (world.solid(bx + dx * 1.5f, by + dy * 1.5f) < 0.6f) continue
            // out from the quay: the direction away from it, open water for 26 m (the opposite bank no nearer)
            val wx = -dx; val wy = -dy
            var open = 0f
            while (open < 40f && world.solid(bx + wx * (open + 1f), by + wy * (open + 1f)) < 0.3f && world.marsh(bx + wx * (open + 1f), by + wy * (open + 1f)) < 0.3f) open += 2f
            if (open < 20f) continue
            // room to come alongside along the quay, and no building wall straight behind that is not a quay
            var free = true
            for (s in intArrayOf(-8, 8)) if (world.solid(bx + px * s + wx * 4f, by + py * s + wy * 4f) > 0.2f) free = false
            if (!free) continue
            cand.add(P(bx + wx * 0.4f, by + wy * 0.4f, wx, wy, 0, ""))
        }
        gx += 5f
    }
    println("stops $stops, quay candidates ${cand.size}")
    // ---- 500 in all, spread: greedy with a minimum distance that shrinks until they are all found
    cand.shuffle(rnd)
    var minD = 160f
    val pick = ArrayList<P>(out)
    while (pick.size < 500 && minD >= 40f) {
        for (c in cand) {
            if (pick.size >= 500) break
            if (pick.any { dist(it.x - c.x, it.y - c.y) < minD }) continue
            pick.add(c)
        }
        minD -= 15f
    }
    println("picked ${pick.size} (min distance ended at ${minD + 15f} m)")
    File(args[2]).printWriter().use { w ->
        w.println("# x y nx ny kind name  (taxi call points, tools/taxi/GenPoints.kt)")
        for (p in pick) w.println(String.format(java.util.Locale.ROOT, "%.1f %.1f %.3f %.3f %d %s", p.x, p.y, p.nx, p.ny, p.kind, if (p.name.isEmpty()) nameAt(p.x, p.y) else p.name))
    }
}
