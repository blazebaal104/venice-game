// The fish finder: the bottom under the boat and the fish between it and the surface, as its screen scrolls by. The bottom
// is the grounds' own depth, falling and rising a little, shallow by the shores. What it finds is what is there: arches
// come where a shoal is, as many as it has fish left. Pure logic; ui/FinderPaint draws it in the HUD and on the dash.
package com.blazebaal.venice.core

import kotlin.math.*

class Sounder(seed: Long = 9L) {
    private val rnd = java.util.Random(seed)
    /** the picture's columns, the newest at [head]: the depth, and the fish in it (depth, size; 0: none) */
    val depth = FloatArray(N); val fishZ = FloatArray(N); val fishK = FloatArray(N); @Volatile var head = 0; private set
    /** under the boat now (m), the screen's full height (m), how many fish are in sight, the species it names at the best level ("" none) */
    @Volatile var now = 3f; private set; @Volatile var range = 5f; private set; @Volatile var seen = 0; private set; @Volatile var name = ""; private set
    private var left = 0f; private var next = 1f
    fun update(dt: Float, x: Float, y: Float, zones: FishZones, level: Int, world: (Float, Float) -> Float) {
        left -= dt; if (left > 0f) return
        left = STEP; val h = (head + 1) % N; now = bottom(x, y, world); depth[h] = now; fishK[h] = 0f; fishZ[h] = 0f
        val s = zones.at(x, y)
        if (s != null) { next -= STEP; if (next <= 0f) {
            // a better one sees more of them: its beam is wider, its eye finer
            next = (3.4f - 0.42f * level) * (0.5f + rnd.nextFloat()) * 6f / max(1, s.stock); fishK[h] = 0.35f + 0.65f * rnd.nextFloat() * rnd.nextFloat(); fishZ[h] = now * (0.30f + 0.58f * rnd.nextFloat()) } }
        head = h; var n = 0; var most = 0f; for (i in 0 until N) { if (fishK[i] > 0f) n++; most = max(most, depth[i]) }; seen = n
        val want = SCALES.firstOrNull { it > most * 1.12f } ?: SCALES.last(); range = want
        name = if (s != null && level >= 4) s.ground.likely[0].it else ""
    }
    companion object {
        const val N = 72; const val STEP = 0.16f; private val SCALES = floatArrayOf(3f, 5f, 8f, 12f, 20f)
        /** the depth of the water (m): the nearest grounds', less by the shore ([solid] 1 on land) */
        fun bottom(x: Float, y: Float, solid: (Float, Float) -> Float): Float {
            var a = 0f; var w = 0f; val l = FishData.zones
            for (i in l.indices) { val z = l[i]; val d2 = (z.x - x) * (z.x - x) + (z.y - y) * (z.y - y); val k = 1f / (d2 + 12000f); val q = k * k; a += z.depth * q; w += q }
            var d = if (w > 0f) a / w else 3f; var near = 0f
            for (i in 0 until 6) { val c = cos(i * 1.0472f); val s = sin(i * 1.0472f); if (solid(x + c * 7f, y + s * 7f) > 0.5f) near += 1f else if (solid(x + c * 18f, y + s * 18f) > 0.5f) near += 0.4f }
            d = d * (1f - 0.11f * min(4f, near)) + 0.14f * d * (sin(x * 0.043f + 1.3f) * cos(y * 0.037f) + 0.5f * sin(x * 0.11f - y * 0.09f)); return d.coerceIn(0.8f, 19f)
        }
    }
}
