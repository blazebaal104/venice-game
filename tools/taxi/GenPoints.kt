// Picks the places where a taxi can be called: assets/taxi_points.txt (x y nx ny kind name; n = unit vector from the
// quay out to the water, kind 0 = quay, 1 = ACTV landing stage). Run with the game's own core classes (see README).
// A quay edge counts when the water in front of it is open: the other bank (or the lagoon) 20 m or more away, so
// the Grand Canal, the Giudecca canal, the basin and the lagoon edges - not the narrow rii inside the city.
import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.*

fun dist(a: Float, b: Float): Float = sqrt(a * a + b * b)
fun inPoly(xy: FloatArray, n: Int, x: Float, y: Float): Boolean {
    var c = false; var j = n - 1
    for (i in 0 until n) { val xi = xy[i * 2]; val yi = xy[i * 2 + 1]; val xj = xy[j * 2]; val yj = xy[j * 2 + 1]
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c; j = i }
    return c
}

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
    // the buildings in world metres (tile-local in the map), for "the people wait on a quay, not inside a palazzo"
    val blds = ArrayList<Pair<FloatArray, Int>>()
    for (ty in 0 until map.tilesY) for (tx in 0 until map.tilesX) { val t = map.load(tx, ty) ?: continue
        for (b in t.buildings) if (b.ringSizes.isNotEmpty()) blds.add(Pair(FloatArray(b.xy.size) { if (it % 2 == 0) b.xy[it] + t.ox else b.xy[it] + t.oy }, b.ringSizes[0])) }
    val grid = HashMap<Long, ArrayList<Int>>()
    for ((i, b) in blds.withIndex()) { var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f
        for (k in 0 until b.second) { x0 = min(x0, b.first[k * 2]); x1 = max(x1, b.first[k * 2]); y0 = min(y0, b.first[k * 2 + 1]); y1 = max(y1, b.first[k * 2 + 1]) }
        for (gx in floor(x0 / 32f).toInt()..floor(x1 / 32f).toInt()) for (gy in floor(y0 / 32f).toInt()..floor(y1 / 32f).toInt()) grid.getOrPut(gx.toLong() * 100000 + gy) { ArrayList() }.add(i) }
    fun inBld(x: Float, y: Float): Boolean { val l = grid[floor(x / 32f).toInt().toLong() * 100000 + floor(y / 32f).toInt()] ?: return false; return l.any { inPoly(blds[it].first, blds[it].second, x, y) } }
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
            // the ground behind the edge, where the people wait and walk off, is open quay: not a building's wall
            var wall = false
            for (d in floatArrayOf(0.6f, 1.2f, 2f, 3f)) for (sd in floatArrayOf(-1.5f, 0f, 1.5f)) if (inBld(bx - wx * d + px * sd, by - wy * d + py * sd)) wall = true
            if (wall) continue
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
