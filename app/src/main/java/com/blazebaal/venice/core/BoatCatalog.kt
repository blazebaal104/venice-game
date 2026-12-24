// The moored boats' catalogue (assets/boats/catalog.txt, written by tools/procedural/boats.py): ~360 variants built
// from 15 hull types and a kit of parts. Each variant = a shared hull mesh + its own parts (outboard with its power
// on the cowling, cover, bimini, console, lights, antenna, fenders, mooring lines, registration plates), repainted
// through six paint slots (topsides, stripe, interior, bottom, canvas, cushions) set as uniforms when drawn.
package com.blazebaal.venice.core

import kotlin.math.*

class BoatCatalog(lines: List<String>) {
    class Part(val name: String, val x: Float, val y: Float, val z: Float, val yaw: Float, val pitch: Float)
    class Variant(val id: Int, val base: String, val len: Float, val beam: Float, val material: String, val propulsion: String,
                  val hp: Float, val paint: FloatArray, val parts: List<Part>, val model: String = base) {
        val covered = parts.any { it.name.startsWith("cover_") }
        /** what you hear when you hit it (Audio impact kinds) */
        val hitKind get() = when (material) { "plastic" -> 5; "wood" -> 6; "rubber" -> 7; else -> 8 }
    }

    val variants: List<Variant>
    private val models: Map<String, Variant>
    /** the first boat of a model */
    fun byModel(m: String) = models[m]
    val byBase: Map<String, List<Variant>>

    init {
        val out = ArrayList<Variant>()
        for (l in lines) {
            if (l.isBlank() || l.startsWith("#")) continue
            val sec = l.split("|")
            if (sec.size < 3) continue
            val h = sec[0].trim().split(Regex("\\s+"))
            if (h.size < 7) continue
            val paints = sec[1].trim().split(Regex("\\s+")).flatMap { it.split(",").map { v -> v.toFloat() } }
            if (paints.size != 24) continue
            val parts = sec[2].trim().split(Regex("\\s+")).filter { "@" in it }.map { p ->
                val (n, t) = p.split("@"); val v = t.split(",").map { it.toFloat() }
                Part(n, v[0], v[1], v[2], v[3], v[4])
            }
            // the base may name a model of its family ("taxi/idroambulanza"): the family drives it, the model is drawn
            val fam = h[1].substringBefore('/'); val model = h[1].substringAfter('/', fam)
            out.add(Variant(h[0].toInt(), fam, h[2].toFloat(), h[3].toFloat(), h[4], h[5], h[6].toFloat(), paints.toFloatArray(), parts, model))
        }
        variants = out
        byBase = out.groupBy { it.base }; models = out.reversed().associateBy { it.model }
    }

    companion object {
        /** the variant's parts (everything but the hull) merged into one vertex array, in boat space */
        fun mergeParts(v: Variant, load: (String) -> FloatArray?, skipCover: Boolean = false): FloatArray {
            val pieces = ArrayList<Pair<Part, FloatArray>>()
            var total = 0
            for (p in v.parts) {
                if (skipCover && p.name.startsWith("cover_")) continue
                val d = load(p.name) ?: continue
                pieces.add(p to d); total += d.size
            }
            val out = FloatArray(total); var o = 0
            for ((p, d) in pieces) {
                val cy = cos(p.yaw); val sy = sin(p.yaw); val cp = cos(p.pitch); val sp = sin(p.pitch)
                var i = 0
                while (i < d.size) {
                    // pitch about Y, then yaw about Z, then move into place (positions); normals rotate only
                    for (k in 0..1) {
                        val b = i + k * 3
                        val x0 = d[b]; val y0 = d[b + 1]; val z0 = d[b + 2]
                        val x1 = x0 * cp + z0 * sp; val z1 = -x0 * sp + z0 * cp
                        val x2 = x1 * cy - y0 * sy; val y2 = x1 * sy + y0 * cy
                        if (k == 0) { out[o + b - i] = x2 + p.x; out[o + b - i + 1] = y2 + p.y; out[o + b - i + 2] = z1 + p.z }
                        else { out[o + b - i] = x2; out[o + b - i + 1] = y2; out[o + b - i + 2] = z1 }
                    }
                    for (k in 6 until STRIDE) out[o + k] = d[i + k]
                    i += STRIDE; o += STRIDE
                }
            }
            return out
        }
    }
}

/** Where boats are tied up along the fondamenta of one map tile (world coordinates): x, y, heading, variant index. */
object Moorings {
    // gondola stations: San Marco / the Molo, Rialto
    private val gondolaZones = floatArrayOf(0f, 0f, 700f, -240f, 454f, 350f)

    /** taxi call points (x, y, radius): no boat is moored within the radius (set once at start from taxi_points.txt) */
    @Volatile var keepClear: FloatArray = FloatArray(0)
    private fun clearOfCalls(x: Float, y: Float): Boolean {
        val k = keepClear; var i = 0
        while (i + 2 < k.size) { val dx = x - k[i]; val dy = y - k[i + 1]; if (dx * dx + dy * dy < k[i + 2] * k[i + 2]) return false; i += 3 }
        return true
    }
    fun place(t: TileData, cat: BoatCatalog): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        if (cat.variants.isEmpty()) return out
        val placed = ArrayList<FloatArray>()                 // x, y, heading, length, beam of this tile's boats so far
        for ((wi, p) in t.walls.withIndex()) {
            val n = p.size / 2
            if (n < 2) continue
            // walk the whole quay line by arc length: boats lie along any stretch that is straight enough for them
            val cum = FloatArray(n)
            for (i in 1 until n) cum[i] = cum[i - 1] + hypot(p[i * 2] - p[i * 2 - 2], p[i * 2 + 1] - p[i * 2 - 1])
            val total = cum[n - 1]
            fun at(s: Float, o: FloatArray) {
                var i = 0
                while (i < n - 2 && cum[i + 1] < s) i++
                val l = max(cum[i + 1] - cum[i], 1e-4f); val k = ((s - cum[i]) / l).coerceIn(0f, 1f)
                o[0] = p[i * 2] + (p[i * 2 + 2] - p[i * 2]) * k; o[1] = p[i * 2 + 1] + (p[i * 2 + 3] - p[i * 2 + 1]) * k
            }
            val pa = FloatArray(2); val pb = FloatArray(2); val pm = FloatArray(2)
            var u = 2f + rnd(n + wi * 7, 1) * 6f
            while (u < total - 2f) {
                val seed = ((t.tx * 7919 + t.ty * 104729) * 31 + wi * 131 + (u * 10).toInt()) and 0x7fffffff
                // gaps between boats: not every metre of quay has a boat
                if (rnd(seed, 2) < 0.35f) { u += 3f + rnd(seed, 3) * 6f; continue }
                at(u, pm)
                val wx = t.ox + pm[0]; val wy = t.oy + pm[1]
                // the variant first (its length decides how much straight quay it needs)
                at(max(0f, u - 2f), pa); at(min(total, u + 2f), pb)
                var tx = pb[0] - pa[0]; var ty = pb[1] - pa[1]; var tl = hypot(tx, ty)
                if (tl < 1f) { u += 2f; continue }
                tx /= tl; ty /= tl
                val width = canalWidth(t, pm[0], pm[1], ty, -tx)
                if (width < 9f) { u += 5f; continue }
                val v = pick(cat, seed, wx, wy, width)
                if (v == null) { u += 4f; continue }
                if (u - v.len / 2 < 0.5f || u + v.len / 2 > total - 0.5f) { u += 2f; continue }
                at(u - v.len / 2, pa); at(u + v.len / 2, pb)
                tx = pb[0] - pa[0]; ty = pb[1] - pa[1]; tl = hypot(tx, ty)
                if (tl < v.len * 0.97f) { u += 2f + rnd(seed, 4) * 2f; continue }         // the quay bends too much here
                tx /= tl; ty /= tl
                val nx = ty; val ny = -tx                                                 // water side (as the quay mesher)
                val off = 0.35f + v.beam / 2
                val cx = (pa[0] + pb[0]) / 2 + nx * off; val cy = (pa[1] + pb[1]) / 2 + ny * off
                if (!clear(t, cx, cy, nx, ny, tx, ty, v.len, v.beam, width, placed)) { u += 3f + rnd(seed, 4) * 3f; continue }
                // 15 % fewer boats than before: some of the berths that would take one stay empty
                if (rnd(seed, 11) < KEEP) {
                    // the boat's +Y side (fenders, lines) faces the quay: heading along the wall
                    // never in front of a taxi call point: the taxi moors there (and used to sail through these)
                    if (clearOfCalls(t.ox + cx, t.oy + cy)) out.add(floatArrayOf(t.ox + cx, t.oy + cy, atan2(ty, tx), v.id.toFloat()))
                    placed.add(floatArrayOf(cx, cy, atan2(ty, tx), v.len, v.beam))
                }
                u += v.len + 0.6f + rnd(seed, 5) * 2.5f
            }
        }
        // the police's own berths: whoever would lie there makes room
        for (b in PoliceFleet.berths) {
            val v = cat.byModel(b.model) ?: continue
            if (abs(b.x - t.ox - TILE_SIZE / 2) > TILE_SIZE / 2 + 30f || abs(b.y - t.oy - TILE_SIZE / 2) > TILE_SIZE / 2 + 30f) continue
            out.removeAll { o -> val q = cat.variants[o[3].toInt()]; hypot(o[0] - b.x, o[1] - b.y) < (q.len + v.len) / 2 + 1f && Traffic.gap(o[0], o[1], o[2], q.len / 2, q.beam / 2, b.x, b.y, b.h, v.len / 2, v.beam / 2) < 0.5f }
            if (b.x >= t.ox && b.x < t.ox + TILE_SIZE && b.y >= t.oy && b.y < t.oy + TILE_SIZE) out.add(floatArrayOf(b.x, b.y, b.h, v.id.toFloat()))
        }
        return out
    }

    private fun pick(cat: BoatCatalog, seed: Int, wx: Float, wy: Float, width: Float): BoatCatalog.Variant? {
        var gz = false
        for (k in 0 until gondolaZones.size / 3) if (hypot(wx - gondolaZones[k * 3], wy - gondolaZones[k * 3 + 1]) < gondolaZones[k * 3 + 2]) gz = true
        // what you find tied up in Venice: work boats and barchini everywhere, gondolas at their stations, the big
        // ones only where the canal is wide enough for them to get out again
        val w = linkedMapOf(
            "gondola" to (if (gz) 45f else 2f), "sandolo" to 13f, "sciopon" to 4f, "dinghy" to 5f, "barchino" to 22f,
            "topa" to 16f, "motoscafo" to (if (width > 18f) 6f else 2f), "rib" to 7f,
            "cruiser" to (if (width > 24f) 5f else 0f), "barge" to (if (width > 20f) 6f else 0.5f),
            "puparin" to 5f, "caorlina" to 4f, "bragozzo" to (if (width > 14f) 3f else 0.3f), "lancia" to 6f, "passera" to 8f,
            "mototopo" to (if (width > 16f) 7f else 1f), "taxi" to (if (width > 14f) 4f else 0f))
        val tot = w.values.sum()
        var r = rnd(seed, 7) * tot
        var base = "barchino"
        for ((k, v) in w) { if (r < v) { base = k; break }; r -= v }
        val list = cat.byBase[base] ?: return null
        return list[(rnd(seed, 8) * list.size).toInt().coerceIn(0, list.size - 1)]
    }

    /** open water straight out from the quay (m), up to 40 */
    private fun canalWidth(t: TileData, x: Float, y: Float, nx: Float, ny: Float): Float {
        var d = 0.5f
        while (d < 40f) {
            val px = x + nx * d; val py = y + ny * d
            if (px < 0f || py < 0f || px > TILE_SIZE || py > TILE_SIZE) return d + 10f      // runs on into the next tile
            if (t.solidAt(px, py) > 0.5f) return d
            d += 1f
        }
        return 40f
    }

    /** the fraction of berths that get a boat (0.93 of what the checks allow = 15 % fewer boats than the first version,
     *  measured over the whole map with the same placement run in tools/procedural/moor_check.py) */
    private const val KEEP = 0.93f
    /** room kept free past the bow and the stern and on the water side of the hull (m) */
    private const val PAD = 0.15f

    /** Walks the outline of a hull (heading tx, ty; its +Y side is the quay side) from the bow tip to the stern: 17
     *  stations, both sides, `pad` metres out at the tips and on the water side. true as soon as `hit` is true somewhere. */
    private inline fun outline(cx: Float, cy: Float, tx: Float, ty: Float, len: Float, beam: Float, pad: Float, hit: (Float, Float) -> Boolean): Boolean {
        for (k in -8..8) {
            val f = k / 8f
            val hw = beam / 2 * max(0f, 1f - abs(f).pow(2.2f)).pow(0.55f)
            val u = f * (len / 2 + pad)
            val sides = if (hw > 0.05f) 2 else 1
            for (si in 0 until sides) {
                val sg = if (sides == 1) 0f else if (si == 0) -1f else 1f
                val w = sg * (hw + (if (sg < 0f) pad else 0f))
                if (hit(cx + tx * u - ty * w, cy + ty * u + tx * w)) return true
            }
        }
        return false
    }

    /** is (px, py) inside the hull of a boat centred at (cx, cy) heading h */
    private fun inHull(cx: Float, cy: Float, h: Float, len: Float, beam: Float, px: Float, py: Float): Boolean {
        val dx = px - cx; val dy = py - cy; val c = cos(h); val s = sin(h)
        val u = dx * c + dy * s; val w = -dx * s + dy * c
        val l = len / 2
        if (abs(u) >= l) return false
        return abs(w) < beam / 2 * max(0f, 1f - abs(u / l).pow(2.2f)).pow(0.55f)
    }

    private fun clear(t: TileData, cx: Float, cy: Float, nx: Float, ny: Float, tx: Float, ty: Float, len: Float, beam: Float, width: Float,
                      placed: List<FloatArray>): Boolean {
        // the whole hull, the bow and stern tips included, inside this tile and on water (not buried in the quay)
        if (outline(cx, cy, tx, ty, len, beam, PAD) { x, y -> x < 1f || y < 1f || x > TILE_SIZE - 1f || y > TILE_SIZE - 1f || t.solidAt(x, y) > 0.5f }) return false
        for (k in -4..4) if (t.solidAt(cx + tx * k * len * 0.125f, cy + ty * k * len * 0.125f) > 0.5f) return false
        // not inside a boat already tied up here (half a metre of room around each)
        val h = atan2(ty, tx)
        for (o in placed) {
            if (hypot(o[0] - cx, o[1] - cy) >= (o[3] + len) / 2 + 1f) continue
            if (outline(cx, cy, tx, ty, len, beam, 0f) { x, y -> inHull(o[0], o[1], o[2], o[3] + 0.5f, o[4] + 0.5f, x, y) }) return false
            if (outline(o[0], o[1], cos(o[2]), sin(o[2]), o[3], o[4], 0f) { x, y -> inHull(cx, cy, h, len + 0.5f, beam + 0.5f, x, y) }) return false
        }
        // and room left to get past
        if (width - beam - 0.35f < 6f) return false
        // never under or next to a bridge, at a vaporetto stop or in a landmark area
        for (br in t.bridges) for (j in 0 until br.xy.size / 2 - 1) {
            val ax = br.xy[j * 2]; val ay = br.xy[j * 2 + 1]; val ex = br.xy[j * 2 + 2] - ax; val ey = br.xy[j * 2 + 3] - ay
            val l2 = ex * ex + ey * ey; if (l2 < 1e-4f) continue
            val k = (((cx - ax) * ex + (cy - ay) * ey) / l2).coerceIn(0f, 1f)
            if (hypot(ax + ex * k - cx, ay + ey * k - cy) < len * 0.5f + 7f + br.width) return false
        }
        // nor across someone's private landing stage
        for (pr in t.piers) for (j in 0 until pr.xy.size / 2 - 1) {
            val ax = pr.xy[j * 2]; val ay = pr.xy[j * 2 + 1]; val ex = pr.xy[j * 2 + 2] - ax; val ey = pr.xy[j * 2 + 3] - ay
            val l2 = ex * ex + ey * ey; if (l2 < 1e-4f) continue
            val k = (((cx - ax) * ex + (cy - ay) * ey) / l2).coerceIn(0f, 1f)
            if (hypot(ax + ex * k - cx, ay + ey * k - cy) < len * 0.5f + 1.5f) return false
        }
        for (pp in t.pierPolys) { val q = pp.xy; for (j in 0 until q.size / 2) if (hypot(q[j * 2] - cx, q[j * 2 + 1] - cy) < len * 0.5f + 2f) return false }
        for (pt in t.points) if (pt.type == Feature.STOP && hypot(pt.x - cx, pt.y - cy) < 45f) return false
        if (Exclusions.zones.isNotEmpty() && Exclusions.inside(t.ox + cx, t.oy + cy)) return false
        return openWater(t, cx, cy, nx, ny, tx, ty, len, beam, placed) || !shutsPassage(t, cx, cy, h, len, beam, placed)
    }

    /** The quick answer for most berths: solid quay behind the whole boat and past both ends, and nothing in the water
     *  within the width a boat needs. Such a boat cannot shut anything, and the full check below is not cheap. */
    private fun openWater(t: TileData, cx: Float, cy: Float, nx: Float, ny: Float, tx: Float, ty: Float, len: Float, beam: Float, placed: List<FloatArray>): Boolean {
        val end = len / 2 + ROOM; val back = -(beam / 2 + 1.5f)
        var u = -end
        while (u <= end) { if (t.solidAt(cx + tx * u + nx * back, cy + ty * u + ny * back) <= 0.5f) return false; u += 1f }
        u = -end
        while (u <= end) {
            var v = if (abs(u) < len / 2) beam / 2 else -beam / 2 + 0.6f
            while (v <= beam / 2 + ROOM) { if (t.solidAt(cx + tx * u + nx * v, cy + ty * u + ny * v) > 0.5f) return false; v += 1f }
            u += 1f
        }
        // another boat, a pole or a pier on the water side (those along the same quay, bow to stern, do not count)
        for (o in placed) {
            val dx = o[0] - cx; val dy = o[1] - cy; if (dx * dx + dy * dy > (end + o[3]) * (end + o[3])) continue
            if (dx * nx + dy * ny > (beam + o[4]) / 2 + 0.5f) return false
        }
        val r = end + 2f
        for (p in t.points) if (p.type == Feature.BRICOLA && abs(p.x - cx) < r && abs(p.y - cy) < r) return false
        for (pr in t.piers) { val n = pr.xy.size / 2
            for (i in 0 until n) if (abs(pr.xy[i * 2] - cx) < r + 12f && abs(pr.xy[i * 2 + 1] - cy) < r + 12f) return false }
        return true
    }
    /** the way a big boat needs past a moored one (m): twice shutsPassage's widest, and a little */
    private const val ROOM = 4.9f

    /** Would a boat tied up here close a way through that was open? `width` is measured straight out from the quay: at
     *  the corner of a side canal it looks along the canal and finds plenty, and the boat ended up across its mouth.
     *  So: the water around it on a half-metre grid, where the middle of a passing boat can be (`way` metres from
     *  anything), without this boat and with it. If a piece of water comes apart, nobody ties up here. */
    private fun shutsPassage(t: TileData, cx: Float, cy: Float, h: Float, len: Float, beam: Float, placed: List<FloatArray>): Boolean {
        val r = len / 2 + 12f; val n = (r * 4).toInt(); val x0 = cx - r; val y0 = cy - r
        val solid = BooleanArray(n * n)
        val near = placed.filter { sqrt((it[0] - cx).pow(2) + (it[1] - cy).pow(2)) < r * 1.42f + it[3] / 2 }
        val posts = t.points.filter { it.type == Feature.BRICOLA && abs(it.x - cx) < r + 1f && abs(it.y - cy) < r + 1f }
        val mine = BooleanArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            val x = x0 + (i + 0.5f) * 0.5f; val y = y0 + (j + 0.5f) * 0.5f; val k = j * n + i
            solid[k] = t.solidAt(x, y) > 0.5f || near.any { inBox(it[0], it[1], it[2], it[3], it[4], x, y) } ||
                posts.any { abs(it.x - x) < 0.75f && abs(it.y - y) < 0.75f }
            mine[k] = inBox(cx, cy, h, len, beam, x, y)
        }
        for (pr in t.piers) for (i in 0 until pr.xy.size / 2 - 1) {
            val ax = pr.xy[i * 2]; val ay = pr.xy[i * 2 + 1]; val ex = pr.xy[i * 2 + 2] - ax; val ey = pr.xy[i * 2 + 3] - ay
            val l = sqrt(ex * ex + ey * ey); val m = max(1, (l / 0.4f).toInt()); val w = (pr.width / 2).coerceIn(0.6f, 4f) + 0.25f
            if (abs((ax + ex / 2) - cx) > r + l / 2 + w || abs((ay + ey / 2) - cy) > r + l / 2 + w) continue
            for (q in 0..m) { val px = ax + ex * q / m; val py = ay + ey * q / m
                for (j in ((py - w - y0) * 2).toInt().coerceAtLeast(0)..((py + w - y0) * 2).toInt().coerceAtMost(n - 1)) for (k in ((px - w - x0) * 2).toInt().coerceAtLeast(0)..((px + w - x0) * 2).toInt().coerceAtMost(n - 1)) solid[j * n + k] = true }
        }
        val before = clearance(solid, n)
        for (k in mine.indices) if (mine[k]) solid[k] = true
        val after = clearance(solid, n)
        // a small boat's way and a big one's: a canal only the small ones fit is theirs to keep
        for (way in floatArrayOf(1.6f, 2.3f)) if (comesApart(before, after, n, way)) return true
        return false
    }

    private fun inBox(x: Float, y: Float, h: Float, len: Float, beam: Float, px: Float, py: Float): Boolean {
        val dx = px - x; val dy = py - y; val c = cos(h); val s = sin(h)
        return abs(dx * c + dy * s) < len / 2 && abs(-dx * s + dy * c) < beam / 2
    }

    /** metres from every free cell to the nearest solid one (chamfer, half-metre cells); the window's edge is open */
    private fun clearance(solid: BooleanArray, n: Int): FloatArray {
        val d = FloatArray(n * n) { if (solid[it]) 0f else 99f }; val a = 0.5f; val b = 0.7071f
        for (j in 0 until n) for (i in 0 until n) { val k = j * n + i; var v = d[k]
            if (i > 0) v = min(v, d[k - 1] + a); if (j > 0) { v = min(v, d[k - n] + a); if (i > 0) v = min(v, d[k - n - 1] + b); if (i < n - 1) v = min(v, d[k - n + 1] + b) }; d[k] = v }
        for (j in n - 1 downTo 0) for (i in n - 1 downTo 0) { val k = j * n + i; var v = d[k]
            if (i < n - 1) v = min(v, d[k + 1] + a); if (j < n - 1) { v = min(v, d[k + n] + a); if (i > 0) v = min(v, d[k + n - 1] + b); if (i < n - 1) v = min(v, d[k + n + 1] + b) }; d[k] = v }
        return d
    }

    private fun comesApart(before: FloatArray, after: FloatArray, n: Int, way: Float): Boolean {
        val a = label(before, n, way); val b = label(after, n, way)
        // for each piece of water before: how many real pieces (3 m2 and up) it is in after
        val size = HashMap<Int, Int>(); val of = HashMap<Int, Int>()
        for (k in b.indices) if (b[k] > 0) { size[b[k]] = (size[b[k]] ?: 0) + 1; of[b[k]] = a[k] }
        val pieces = HashMap<Int, Int>()
        for ((p, s) in size) if (s >= 12) { val o = of[p]!!; val c = (pieces[o] ?: 0) + 1; if (c > 1) return true; pieces[o] = c }
        // or one that is gone altogether
        val was = HashMap<Int, Int>(); for (v in a) if (v > 0) was[v] = (was[v] ?: 0) + 1
        return was.any { (p, s) -> s >= 12 && p !in pieces }
    }

    private fun label(d: FloatArray, n: Int, way: Float): IntArray {
        val l = IntArray(n * n); val q = IntArray(n * n); var c = 0
        for (s in d.indices) { if (l[s] != 0 || d[s] <= way) continue
            c++; var h = 0; var e = 0; q[e++] = s; l[s] = c
            while (h < e) { val k = q[h++]; val i = k % n; val j = k / n
                for (dj in -1..1) for (di in -1..1) { val x = i + di; val y = j + dj; if (x < 0 || y < 0 || x >= n || y >= n) continue
                    val m = y * n + x; if (l[m] == 0 && d[m] > way) { l[m] = c; q[e++] = m } } } }
        return l
    }

    private fun rnd(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xffffff) / 16777215f
    }
}
