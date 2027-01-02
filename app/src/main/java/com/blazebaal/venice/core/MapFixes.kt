// Fixes to the map data itself, applied to every tile as it is read (core/WorldMap.tile, so the game, the baker's
// pre-baked tiles and the editor all see them). Each is a rotated rectangle of water to clear: the quay pieces
// (walls) whose middle is in it are dropped and the land mask under it is made water.
package com.blazebaal.venice.core

import kotlin.math.*

object MapFixes {
    /** x, y, rotation (rad), half length, half width */
    val water = listOf(
        // the Arsenale's water gate towards the Bacini: OSM's walkway piles were drawn as a row of quay blocks
        // across the whole channel (a barrier); the gate is now the wall with its arch (render/ArsenaleGate)
        floatArrayOf(997.1f, 509.0f, Math.toRadians(-13.85).toFloat(), 31f, 2.2f),
        // the gate of the Arsenale's east dock basin (the long basin inside the east wall, x 1744..1832,
        // y 453..699): the mask seals it with a ~6 m strip of land at its south end, so the taxi call points
        // on its quays were in water no route could reach -- the only sealed component in the whole mask that
        // contains taxi or vaporetto points (flood-fill audit, 2026-12-17). A boat-width cut along the
        // basin's axis through that strip. (The Marittima basin west of Santa Croce needs no cut: its south
        // mouth, the west mouth past Tronchetto's south tip and the canal east under the Tronchetto bridge
        // are all wide open in the mask and on satellite; routes there failed in the planner's search box,
        // not in the mask -- see RoutePlanner.)
        floatArrayOf(1802f, 450f, Math.toRadians(-81.0).toFloat(), 14f, 6f),
        // the vaporetto stops before Santa Lucia: the map has the pontoons as little islands; the real pontoons float there
        // (landmarks/actv.txt), so the ground under them is water again
        floatArrayOf(-1315.8f, 784.2f, Math.toRadians(33.7).toFloat(), 7.6f, 3.6f),   // A
        floatArrayOf(-1328.4f, 774.6f, Math.toRadians(38.6).toFloat(), 7.6f, 3.6f),   // B
        floatArrayOf(-1391.6f, 694.4f, Math.toRadians(54.0).toFloat(), 7.6f, 3.6f),   // D
    )

    /** Canals the map data had as land or pinched shut, each a centre line of (x, y, half width): water in the mask, new
     *  quays along both banks. Found by flooding the whole city at a boat's width and comparing the land with
     *  OpenStreetMap's canals (docs/canals.md); the centre lines run in the middle of the gap between the houses. */
    val canals = listOf(
        // Rio de Ca' Michiel, from the Canal Grande to Corte dei Orfei: 100 m of canal that was missing
        floatArrayOf(-609.1f, 200.9f, 2.00f, -607.6f, 197.2f, 1.91f, -605.5f, 193.7f, 1.99f, -603.4f, 190.2f, 1.91f,
            -601.4f, 186.7f, 2.00f, -599.3f, 183.2f, 2.00f, -597.2f, 179.7f, 2.00f, -595.1f, 176.2f, 2.00f,
            -593.0f, 172.7f, 2.00f, -590.8f, 169.2f, 2.00f, -588.1f, 166.2f, 2.00f, -585.4f, 163.2f, 2.00f,
            -582.9f, 159.9f, 2.00f, -580.4f, 156.7f, 2.00f, -578.0f, 153.5f, 2.00f, -575.4f, 150.3f, 2.00f,
            -573.0f, 147.1f, 2.00f, -570.7f, 143.7f, 2.00f, -568.5f, 140.3f, 2.00f, -565.8f, 137.2f, 2.00f,
            -563.1f, 134.2f, 2.00f, -560.4f, 131.1f, 2.00f, -557.7f, 128.1f, 1.83f, -555.0f, 125.0f, 1.71f,
            -552.5f, 121.8f, 1.83f, -550.2f, 118.5f, 1.87f),
        // Rio del Vin, the neck towards Rio de San Provolo
        floatArrayOf(258.4f, 136.4f, 1.60f, 262.1f, 138.7f, 2.00f, 265.0f, 142.0f, 2.00f, 267.9f, 145.3f, 2.00f,
            270.5f, 148.8f, 2.00f, 273.3f, 152.2f, 2.00f, 276.3f, 155.4f, 1.60f, 279.6f, 158.2f, 1.83f,
            283.0f, 160.9f, 2.00f, 286.1f, 163.9f, 2.00f, 289.5f, 166.7f, 2.00f),
        // Rio del Cappello: a little footbridge was a strip of land across it
        floatArrayOf(-63.1f, 105.5f, 2.00f, -63.4f, 101.2f, 2.00f, -62.0f, 97.1f, 2.00f, -60.0f, 93.3f, 2.00f,
            -58.1f, 89.4f, 2.00f, -55.5f, 86.1f, 1.60f),
        // Rio dei Ferai, the neck behind Santa Croce degli Armeni
        floatArrayOf(-108.8f, 181.4f, 2.00f, -104.9f, 179.6f, 2.00f, -100.5f, 180.3f, 1.54f, -96.0f, 180.4f, 2.00f,
            -91.5f, 180.9f, 2.00f),
        // Rio delle Due Torri side canal at San Stae: the neck at its south mouth
        floatArrayOf(-757.5f, 591.9f, 1.99f, -755.4f, 595.5f, 1.87f, -752.8f, 599.0f, 1.75f, -750.1f, 602.5f, 1.67f,
            -747.6f, 606.1f, 1.60f, -745.4f, 609.8f, 2.00f, -743.3f, 613.6f, 1.71f, -740.9f, 617.2f, 1.99f,
            -738.6f, 620.9f, 2.00f, -736.3f, 624.6f, 2.00f, -734.7f, 628.5f, 1.50f),
        // Rio dei Meloni, its mouth on the Canal Grande
        floatArrayOf(-526.5f, 296.8f, 2.00f, -525.3f, 300.1f, 1.67f, -527.3f, 303.8f, 1.91f, -529.2f, 307.5f, 2.00f,
            -531.7f, 310.7f, 1.38f, -532.5f, 313.8f, 1.67f, -533.4f, 317.9f, 2.00f, -534.5f, 321.9f, 2.00f,
            -536.6f, 325.5f, 2.00f),
        // Rio dei Meloni, the north end
        floatArrayOf(-609.4f, 436.8f, 2.00f, -608.3f, 433.3f, 1.60f, -605.9f, 430.0f, 1.60f, -603.7f, 426.7f, 1.60f,
            -601.3f, 423.4f, 1.71f, -598.9f, 420.3f, 1.67f, -597.0f, 416.8f, 1.71f, -594.6f, 413.6f, 1.60f,
            -592.4f, 410.3f, 1.75f, -590.1f, 406.9f, 1.67f, -588.1f, 403.5f, 1.60f),
        // the rio beside Palazzo Mocenigo
        floatArrayOf(-703.5f, 726.1f, 2.00f, -700.5f, 729.0f, 2.00f, -697.7f, 732.2f, 2.00f, -694.7f, 735.2f, 2.00f,
            -691.9f, 738.4f, 2.00f, -688.9f, 741.4f, 2.00f, -686.1f, 744.6f, 2.00f, -683.3f, 747.8f, 2.00f,
            -681.7f, 751.5f, 1.60f),
        // the rio of Ca' Cappello
        floatArrayOf(-718.5f, 249.3f, 2.00f, -715.2f, 251.7f, 2.00f, -712.7f, 254.9f, 1.87f, -710.8f, 258.5f, 1.91f,
            -709.2f, 262.2f, 1.60f, -708.0f, 266.1f, 2.00f, -705.6f, 269.4f, 2.00f, -703.3f, 272.7f, 2.00f,
            -702.7f, 276.7f, 2.00f, -699.9f, 279.6f, 1.60f, -697.9f, 283.2f, 1.75f, -696.3f, 286.9f, 1.87f,
            -694.4f, 290.5f, 2.00f),
        // the rio between Palazzo Barbaro and the Istituto Veneto, from the Canal Grande
        floatArrayOf(-725.9f, -253.5f, 1.91f, -724.7f, -249.5f, 1.91f, -723.3f, -245.5f, 2.00f, -721.9f, -241.6f, 1.91f,
            -720.4f, -237.6f, 1.91f, -719.1f, -233.6f, 2.00f, -717.7f, -229.6f, 2.00f, -716.3f, -225.7f, 2.00f,
            -714.2f, -222.0f, 1.54f, -712.6f, -218.1f, 1.60f, -710.2f, -214.7f, 2.00f, -708.9f, -210.7f, 2.00f,
            -707.7f, -206.7f, 2.00f, -706.5f, -202.6f, 2.00f, -705.9f, -198.5f, 2.00f),
        // the rio of Santo Stefano to Campo Sant'Anzolo: the game had the wing of a house on it
        floatArrayOf(-589.7f, -39.5f, 2.60f, -587.0f, -36.4f, 2.60f, -584.1f, -33.5f, 2.60f, -581.2f, -30.6f, 2.60f,
            -578.3f, -27.7f, 2.60f, -575.4f, -24.8f, 2.60f, -572.3f, -22.1f, 2.60f, -569.4f, -19.2f, 2.60f,
            -566.5f, -16.3f, 2.60f, -563.5f, -13.5f, 2.60f),
        // Rio del Vin behind the Riva: two walkways high over it (the Danieli's) were strips of land
        floatArrayOf(251.7f, 35.5f, 2.60f, 252.3f, 31.3f, 2.60f, 252.6f, 27.0f, 2.60f, 253.0f, 22.7f, 2.60f,
            253.3f, 18.4f, 2.60f, 253.6f, 14.1f, 2.60f, 253.9f, 9.8f, 2.60f, 254.0f, 5.5f, 2.60f),
        // Rio de San Provolo, the neck west of its bridge
        floatArrayOf(292.2f, 166.5f, 2.00f, 296.1f, 168.3f, 2.00f, 300.3f, 169.3f, 1.70f, 304.9f, 170.5f, 1.70f, 308.9f, 172.6f, 1.60f),
        // Rio de le Burchielle at Piazzale Roma: a covered passage over it was land
        floatArrayOf(-1766f, 264.8f, 3.40f, -1757f, 267.3f, 3.40f, -1748f, 270f, 3.40f),
        // the little dock off Rio de Santa Marta, cut in two the same way
        floatArrayOf(-1822f, 319.8f, 3.20f, -1816f, 322f, 3.20f, -1808f, 325.8f, 3.20f),
        // Canals of the Lido and the farm islands that ran dry under their own bridge: OpenStreetMap's water stops there and only its
        // waterway goes on (baker.CanalBot: a bridge over nothing, water shut in by land beside it). In brackets the bridge's line
        floatArrayOf(-106.8f, -7083.6f, 4.25f, -104.5f, -7092.8f, 4.25f),        // Alberoni, the canal by the Murazzi (5)
        floatArrayOf(2205.8f, -2895.4f, 5.50f, 2210.5f, -2890.1f, 5.50f, 2214.5f, -2884.0f, 5.50f),        // Malamocco, the mouth of the canal round the village (215)
        floatArrayOf(3186.0f, -737.0f, 7.00f, 3180.6f, -734.0f, 7.00f, 3175.1f, -731.0f, 7.00f),        // Lido, a canal's mouth under the lagoon road (448)
        floatArrayOf(4189.8f, 1290.8f, 3.00f, 4184.4f, 1294.1f, 3.00f, 4179.0f, 1297.5f, 3.00f, 4173.7f, 1300.8f, 3.00f),        // Le Vignole (851)
        floatArrayOf(5236.8f, 2567.8f, 3.00f, 5235.1f, 2573.4f, 3.00f, 5233.4f, 2579.0f, 3.00f, 5231.7f, 2584.5f, 3.00f),        // Sant'Erasmo (864)
        floatArrayOf(5381.7f, 2663.6f, 1.80f, 5376.7f, 2667.2f, 1.80f, 5371.7f, 2670.9f, 1.80f, 5366.8f, 2674.5f, 1.80f),        // Sant'Erasmo (865)
        floatArrayOf(5730.9f, 2954.4f, 4.00f, 5727.4f, 2960.5f, 4.00f, 5723.9f, 2966.5f, 4.00f),        // Sant'Erasmo (867)
        floatArrayOf(5851.2f, 3081.1f, 3.25f, 5845.3f, 3083.8f, 3.25f, 5839.4f, 3086.5f, 3.25f, 5833.5f, 3089.3f, 3.25f),        // Sant'Erasmo (869)
        floatArrayOf(6691.6f, 3234.8f, 1.80f, 6695.9f, 3231.6f, 1.80f, 6700.2f, 3228.5f, 1.80f, 6704.5f, 3225.3f, 1.80f),        // Sant'Erasmo (870)
        floatArrayOf(6534.5f, 2996.0f, 1.80f, 6538.6f, 2992.4f, 1.80f, 6542.8f, 2988.8f, 1.80f),        // Sant'Erasmo (871)
        floatArrayOf(6419.6f, 2837.1f, 1.80f, 6424.5f, 2839.5f, 1.80f, 6429.4f, 2842.0f, 1.80f, 6434.3f, 2844.5f, 1.80f),        // Sant'Erasmo (872)
        floatArrayOf(6785.9f, 3869.9f, 4.25f, 6788.1f, 3879.2f, 4.25f),        // Sant'Erasmo (875)
        floatArrayOf(6938.9f, 4264.5f, 1.80f, 6941.2f, 4270.3f, 1.80f, 6943.6f, 4276.2f, 1.80f, 6945.9f, 4282.1f, 1.80f)        // Sant'Erasmo (876)
    )
    /** houses that reached over a canal: a corner that tells which house (neighbours share the others), then the corners
     *  to pull back, x, y -> x, y */
    private class Pull(val x: Float, val y: Float, vararg val moves: Float)
    private val pulls = arrayOf(
        Pull(276.97f, 151.51f, 278.11f, 156.86f, 279.0f, 156.12f, 274.97f, 153.02f, 275.9f, 152.32f),   // Rio del Vin
        Pull(302.06f, 185.32f, 299.58f, 169.35f, 299.9f, 171.2f, 301.99f, 170.50f, 302.4f, 172.2f, 307.35f, 173.04f, 307.2f, 173.6f),   // San Provolo
        // the covered passage over Rio de le Burchielle, and the one over the dock of Santa Marta
        Pull(-1757.14f, 260.99f, -1752.79f, 264.75f, -1752.3f, 262.9f, -1752.93f, 265.22f, -1752.4f, 263.1f, -1754.74f, 271.56f, -1752.6f, 263.3f, -1759.68f, 270.13f, -1757.6f, 262.2f),
        Pull(-1818.10f, 324.02f, -1813.98f, 317.75f, -1816.0f, 326.2f, -1809.92f, 318.93f, -1812.6f, 328.0f),
        // the wing across the rio of Santo Stefano
        Pull(-584.2f, -37.2f, -568.5f, -14.1f, -564.75f, -17.95f, -578.5f, -23.5f, -574.7f, -27.35f))

    /** the boat workshops (core/Workshop): the whole box of each building, from just in front of its door to its back
     *  wall, is cleared to open water - land, quay walls, piers, props, buildings - so nothing of the city pokes through
     *  the hall and the boat drives in on water */
    val workshops: List<FloatArray> by lazy {
        Workshop.SITES.map { st ->
            // from well out in front of the door (the quay strip that ran across it is gone: the boat goes from open
            // water straight under the shutter) to the back wall
            val d0 = -7.5f; val d1 = st.depth + 0.5f; val dc = (d0 + d1) / 2f
            floatArrayOf(st.wx(dc, 0f), st.wy(dc, 0f), st.rot, (d1 - d0) / 2f, st.halfWide + 0.6f)
        } + listOf(
            // the dealer's showroom out on the lagoon (core/Dealer.ABS_X/Y): no briccola or pole standing in its hall
            floatArrayOf(Dealer.absX(3f, 0f), Dealer.absY(3f, 0f), Dealer.ABS_ROT, 41f, 21f))
    }

    private fun inside(z: FloatArray, x: Float, y: Float): Boolean {
        val dx = x - z[0]; val dy = y - z[1]; val c = cos(z[2]); val s = sin(z[2])
        return abs(dx * c + dy * s) < z[3] && abs(-dx * s + dy * c) < z[4]
    }

    /** the part of the segment a -> b inside the box [z] as [t0, t1] (0..1 along it, the box widened by 0.3 m), or null */
    private fun segIn(z: FloatArray, ax: Float, ay: Float, bx: Float, by: Float): FloatArray? {
        val c = cos(z[2]); val s = sin(z[2])
        val u0 = (ax - z[0]) * c + (ay - z[1]) * s; val v0 = -(ax - z[0]) * s + (ay - z[1]) * c
        val u1 = (bx - z[0]) * c + (by - z[1]) * s; val v1 = -(bx - z[0]) * s + (by - z[1]) * c
        var t0 = 0f; var t1 = 1f
        fun clip(p0: Float, p1: Float, h: Float): Boolean {
            val d = p1 - p0
            if (abs(d) < 1e-6f) return abs(p0) < h
            var a = (-h - p0) / d; var b = (h - p0) / d
            if (a > b) { val x = a; a = b; b = x }
            t0 = max(t0, a); t1 = min(t1, b); return t0 < t1
        }
        if (!clip(u0, u1, z[3] + 0.3f) || !clip(v0, v1, z[4] + 0.3f)) return null
        return floatArrayOf(t0, t1)
    }

    /** metres from the canal's edge at (x, y): negative in its water */
    fun canalEdge(p: FloatArray, x: Float, y: Float): Float {
        var best = Float.MAX_VALUE; var i = 0
        while (i + 5 < p.size) {
            val ex = p[i + 3] - p[i]; val ey = p[i + 4] - p[i + 1]
            val k = (((x - p[i]) * ex + (y - p[i + 1]) * ey) / max(ex * ex + ey * ey, 1e-6f)).coerceIn(0f, 1f)
            val dx = p[i] + ex * k - x; val dy = p[i + 1] + ey * k - y
            best = min(best, sqrt(dx * dx + dy * dy) - (p[i + 2] + (p[i + 5] - p[i + 2]) * k)); i += 3
        }
        return best
    }

    /** the outline of a canal, clockwise (its water on the right of the way it runs, as the quay mesher wants) */
    private fun outline(p: FloatArray): FloatArray {
        val n = p.size / 3; val out = ArrayList<Float>()
        fun dir(i: Int): Float { val a = max(i - 1, 0) * 3; val b = min(i + 1, n - 1) * 3; return atan2(p[b + 1] - p[a + 1], p[b] - p[a]) }
        fun add(i: Int, ang: Float) { out.add(p[i * 3] + cos(ang) * p[i * 3 + 2]); out.add(p[i * 3 + 1] + sin(ang) * p[i * 3 + 2]) }
        val h = (PI / 2).toFloat()
        for (i in 0 until n) add(i, dir(i) + h)
        for (k in 1..5) add(n - 1, dir(n - 1) + h - k * h / 3f)
        for (i in n - 1 downTo 0) add(i, dir(i) - h)
        for (k in 1..5) add(0, dir(0) - h - k * h / 3f)
        out.add(out[0]); out.add(out[1])
        return out.toFloatArray()
    }

    fun applyTo(t: TileData): TileData = dropGangways(dropPiers(dropProps(cutCanals(clearBoxes(t)))))

    /** street props standing where a hand-built stair comes down: x, y, radius */
    private val propFree = arrayOf(floatArrayOf(-797.0f, -291.0f, 4.5f), floatArrayOf(-813.8f, -281.6f, 4.5f), floatArrayOf(-767.6f, -218.6f, 3.5f))

    private fun dropProps(t: TileData): TileData {
        val hit = propFree.filter { it[0] > t.ox - 5f && it[0] < t.ox + TILE_SIZE + 5f && it[1] > t.oy - 5f && it[1] < t.oy + TILE_SIZE + 5f }
        if (hit.isEmpty()) return t
        val keep = t.points.indices.filter { i -> val p = t.points[i]
            p.type == Feature.STOP || hit.none { val dx = t.ox + p.x - it[0]; val dy = t.oy + p.y - it[1]; dx * dx + dy * dy < it[2] * it[2] } }
        if (keep.size == t.points.size) return t
        val ids = arrayOf(t.buildings.indices.map { t.idOf(0, it) }, keep.map { t.idOf(1, it) }, t.bridges.indices.map { t.idOf(2, it) },
            t.piers.indices.map { t.idOf(3, it) }, t.pierPolys.indices.map { t.idOf(4, it) })
        return TileData(t.tx, t.ty, t.ox, t.oy, t.hard, t.marsh, t.cls, t.walls, t.buildings, keep.map { t.points[it] }, t.bridges, t.piers, t.pierPolys).also { it.ids = ids }
    }

    /** landing stages the map has and the city does not: the middle of each, x, y, radius */
    val piersGone = arrayOf(
        // a wooden dock along the quay before Santa Lucia station: open water in the maintainer's video of 24 December 2026
        floatArrayOf(-1354.6f, 751.3f, 6f))

    /** gangways of those stops the map has as bridges: x, y, radius round their middles */
    val gangways = arrayOf(floatArrayOf(-1323.1f, 783.1f, 16f))

    private fun dropGangways(t: TileData): TileData {
        val hit = gangways.filter { it[0] > t.ox - 30f && it[0] < t.ox + TILE_SIZE + 30f && it[1] > t.oy - 30f && it[1] < t.oy + TILE_SIZE + 30f }
        if (hit.isEmpty() || t.bridges.isEmpty()) return t
        // only the short ones lying wholly inside: a real bridge reaches out of the circle
        val keep = t.bridges.indices.filter { i -> val q = t.bridges[i].xy; hit.none { h -> (0 until q.size / 2).all { val dx = t.ox + q[it * 2] - h[0]; val dy = t.oy + q[it * 2 + 1] - h[1]; dx * dx + dy * dy < h[2] * h[2] } } }
        if (keep.size == t.bridges.size) return t
        val ids = arrayOf(t.buildings.indices.map { t.idOf(0, it) }, t.points.indices.map { t.idOf(1, it) }, keep.map { t.idOf(2, it) }, t.piers.indices.map { t.idOf(3, it) }, t.pierPolys.indices.map { t.idOf(4, it) })
        return TileData(t.tx, t.ty, t.ox, t.oy, t.hard, t.marsh, t.cls, t.walls, t.buildings, t.points, keep.map { t.bridges[it] }, t.piers, t.pierPolys).also { it.ids = ids }
    }

    private fun dropPiers(t: TileData): TileData {
        val hit = piersGone.filter { it[0] > t.ox - 20f && it[0] < t.ox + TILE_SIZE + 20f && it[1] > t.oy - 20f && it[1] < t.oy + TILE_SIZE + 20f }
        if (hit.isEmpty()) return t
        fun gone(xy: FloatArray): Boolean { var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (i in 0 until xy.size / 2) { x0 = min(x0, xy[i * 2]); x1 = max(x1, xy[i * 2]); y0 = min(y0, xy[i * 2 + 1]); y1 = max(y1, xy[i * 2 + 1]) }
            return hit.any { val dx = t.ox + (x0 + x1) / 2 - it[0]; val dy = t.oy + (y0 + y1) / 2 - it[1]; dx * dx + dy * dy < it[2] * it[2] } }
        val keep = t.piers.indices.filter { !gone(t.piers[it].xy) }
        if (keep.size == t.piers.size) return t
        val ids = arrayOf(t.buildings.indices.map { t.idOf(0, it) }, t.points.indices.map { t.idOf(1, it) }, t.bridges.indices.map { t.idOf(2, it) },
            keep.map { t.idOf(3, it) }, t.pierPolys.indices.map { t.idOf(4, it) })
        return TileData(t.tx, t.ty, t.ox, t.oy, t.hard, t.marsh, t.cls, t.walls, t.buildings, t.points, t.bridges, keep.map { t.piers[it] }, t.pierPolys).also { it.ids = ids }
    }

    private fun cutCanals(t: TileData): TileData {
        val hit = canals.filter { p ->
            var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (i in 0 until p.size / 3) { x0 = min(x0, p[i * 3]); x1 = max(x1, p[i * 3]); y0 = min(y0, p[i * 3 + 1]); y1 = max(y1, p[i * 3 + 1]) }
            x1 > t.ox - 4f && x0 < t.ox + TILE_SIZE + 4f && y1 > t.oy - 4f && y0 < t.oy + TILE_SIZE + 4f
        }
        val old = t.hard
        if (hit.isEmpty() || old == null) return t
        fun edge(x: Float, y: Float): Float { var b = Float.MAX_VALUE; for (p in hit) b = min(b, canalEdge(p, x, y)); return b }
        val hard = old.copyOf(); val cls = t.cls?.copyOf()
        for (j in 0 until MASK_N) for (i in 0 until MASK_N) {
            val d = edge(t.ox + i - 0.5f, t.oy + j - 0.5f); if (d > 0.5f) continue
            val k = j * MASK_N + i
            // a soft edge one cell wide: the bank stays where the centre line's width puts it, not on the 1 m grid
            hard[k] = min(old[k].toInt() and 0xff, ((d + 0.5f).coerceIn(0f, 1f) * 255f).toInt()).toByte()
            if (d < 0f) cls?.set(k, 0)
        }
        val walls = ArrayList<FloatArray>()
        // the quays that stood where the water is now go, half a metre at a time
        for (w in t.walls) {
            val n = w.size / 2
            if ((0 until n).none { edge(t.ox + w[it * 2], t.oy + w[it * 2 + 1]) < 12f } && (0 until n - 1).none { i -> edge(t.ox + (w[i * 2] + w[i * 2 + 2]) / 2, t.oy + (w[i * 2 + 1] + w[i * 2 + 3]) / 2) < hypot(w[i * 2 + 2] - w[i * 2], w[i * 2 + 3] - w[i * 2 + 1]) / 2 + 1f }) { walls.add(w); continue }
            var run = ArrayList<Float>()
            fun flush() { if (run.size >= 4) walls.add(run.toFloatArray()); run = ArrayList() }
            for (i in 0 until n - 1) {
                val ax = w[i * 2]; val ay = w[i * 2 + 1]; val dx = w[i * 2 + 2] - ax; val dy = w[i * 2 + 3] - ay
                val m = max(1, ceil(hypot(dx, dy) / 0.5f).toInt()); var clean = true
                for (k in 0 until m) if (edge(t.ox + ax + dx * (k + 0.5f) / m, t.oy + ay + dy * (k + 0.5f) / m) < 0f) clean = false
                if (clean) { if (run.isEmpty()) { run.add(ax); run.add(ay) }; run.add(ax + dx); run.add(ay + dy); continue }
                for (k in 0 until m) {
                    if (edge(t.ox + ax + dx * (k + 0.5f) / m, t.oy + ay + dy * (k + 0.5f) / m) < 0f) { flush(); continue }
                    if (run.isEmpty()) { run.add(ax + dx * k / m); run.add(ay + dy * k / m) }
                    run.add(ax + dx * (k + 1) / m); run.add(ay + dy * (k + 1) / m)
                }
            }
            flush()
        }
        // and new ones stand along the banks, wherever the bank was land before
        for (p in hit) {
            val o = outline(p); var run = ArrayList<Float>()
            fun flush() { if (run.size >= 4) walls.add(run.toFloatArray()); run = ArrayList() }
            for (i in 0 until o.size / 2 - 1) {
                val ax = o[i * 2] - t.ox; val ay = o[i * 2 + 1] - t.oy; val dx = o[i * 2 + 2] - o[i * 2]; val dy = o[i * 2 + 3] - o[i * 2 + 1]
                val l = hypot(dx, dy); if (l < 1e-3f) continue
                val m = max(1, ceil(l).toInt())
                for (k in 0 until m) {
                    val mx = ax + dx * (k + 0.5f) / m; val my = ay + dy * (k + 0.5f) / m
                    val here = mx >= 0f && my >= 0f && mx < TILE_SIZE && my < TILE_SIZE
                    // outward is left of the way it runs
                    if (!here || t.solidAt(mx, my) <= 0.5f || t.solidAt(mx - dy / l * 0.5f, my + dx / l * 0.5f) <= 0.5f ||
                        edge(t.ox + mx - dy / l * 0.4f, t.oy + my + dx / l * 0.4f) < 0.1f) { flush(); continue }
                    if (run.isEmpty()) { run.add(ax + dx * k / m); run.add(ay + dy * k / m) }
                    run.add(ax + dx * (k + 1) / m); run.add(ay + dy * (k + 1) / m)
                }
            }
            flush()
        }
        // sheds and canopies standing in the water, and lamps and trees
        fun shed(b: BuildingData): Boolean { if (b.kind != 5) return false
            var sx = 0f; var sy = 0f; val n = b.ringSizes[0]; for (i in 0 until n) { sx += b.xy[i * 2]; sy += b.xy[i * 2 + 1] }
            return edge(t.ox + sx / n, t.oy + sy / n) < 0f }
        val keepB = t.buildings.indices.filter { !shed(t.buildings[it]) }
        val keepP = t.points.indices.filter { edge(t.ox + t.points[it].x, t.oy + t.points[it].y) > 0.2f }
        val ids = arrayOf(keepB.map { t.idOf(0, it) }, keepP.map { t.idOf(1, it) }, t.bridges.indices.map { t.idOf(2, it) },
            t.piers.indices.map { t.idOf(3, it) }, t.pierPolys.indices.map { t.idOf(4, it) })
        val buildings = keepB.map { bi ->
            val b = t.buildings[bi]; var xy: FloatArray? = null
            fun has(i: Int, x: Float, y: Float) = abs(t.ox + b.xy[i * 2] - x) < 0.3f && abs(t.oy + b.xy[i * 2 + 1] - y) < 0.3f
            val n = b.xy.size / 2
            for (p in pulls) if ((0 until n).any { has(it, p.x, p.y) }) for (i in 0 until n) for (m in 0 until p.moves.size / 4) if (has(i, p.moves[m * 4], p.moves[m * 4 + 1])) {
                val q = xy ?: b.xy.copyOf().also { xy = it }; q[i * 2] = p.moves[m * 4 + 2] - t.ox; q[i * 2 + 1] = p.moves[m * 4 + 3] - t.oy }
            xy?.let { BuildingData(b.kind, b.height, b.seed, b.ringSizes, it, b.roofTris) } ?: b
        }
        return TileData(t.tx, t.ty, t.ox, t.oy, hard, t.marsh, cls, walls, buildings, keepP.map { t.points[it] }, t.bridges, t.piers, t.pierPolys).also { it.ids = ids }
    }

    // The railway viaduct at the marina is open underneath. Clip the
    // old 55 m wide map fill and its quay, leaving the adjacent yard intact.
    private val railInlet = floatArrayOf(-1811f, 1150f, -.633f, 48f, 32f)

    private fun clearBoxes(t: TileData): TileData {
        val hit = (water + workshops + listOf(railInlet)).filter { z -> val r = z[3] + z[4] + 2f
            z[0] + r > t.ox && z[0] - r < t.ox + TILE_SIZE && z[1] + r > t.oy && z[1] - r < t.oy + TILE_SIZE }
        if (hit.isEmpty()) return t
        val walls = t.walls.filter { w ->
            var sx = 0f; var sy = 0f; val n = w.size / 2; for (i in 0 until n) { sx += w[i * 2]; sy += w[i * 2 + 1] }
            n == 0 || hit.none { inside(it, t.ox + sx / n, t.oy + sy / n) }
        }
        val hard = t.hard?.copyOf()
        if (hard != null) for (j in 0 until MASK_N) for (i in 0 until MASK_N) {
            val x = t.ox + i - 0.5f; val y = t.oy + j - 0.5f
            if (hit.any { inside(it, x, y) }) hard[j * MASK_N + i] = 0
        }
        // inside a workshop box nothing but water stays: piers, pontoons, props and buildings whose middle is in it go
        val box = (workshops + listOf(railInlet)).filter { it in hit }
        if (box.isEmpty()) return TileData(t.tx, t.ty, t.ox, t.oy, hard, t.marsh, t.cls, walls, t.buildings, t.points, t.bridges, t.piers, t.pierPolys).also { it.ids = t.ids }
        fun mid(xy: FloatArray): Boolean { var sx = 0f; var sy = 0f; val n = xy.size / 2; if (n == 0) return false
            for (i in 0 until n) { sx += xy[i * 2]; sy += xy[i * 2 + 1] }; return box.any { inside(it, t.ox + sx / n, t.oy + sy / n) } }
        // the ids are per index (buildings, points, bridges, piers, pontoons): filtered alongside their lists
        val keepPts = t.points.indices.filter { i -> val p = t.points[i]; box.none { inside(it, t.ox + p.x, t.oy + p.y) } }
        val keepPi = t.piers.indices.filter { !mid(t.piers[it].xy) }
        val keepPo = t.pierPolys.indices.filter { !mid(t.pierPolys[it].xy) }
        // the quay walls: a long one whose middle is outside still crosses the hall - cut out the stretches inside. Each
        // segment is clipped against the boxes exactly (a straight quay of 100 m with both ends far away ran right across
        // the door: the strip of fondamenta in front of the shutter)
        val cut = ArrayList<FloatArray>()
        for (w in walls) {
            val n = w.size / 2; var run = ArrayList<Float>()
            fun flush() { if (run.size >= 4) cut.add(run.toFloatArray()); run = ArrayList() }
            for (i in 0 until n - 1) {
                val ax = w[i * 2]; val ay = w[i * 2 + 1]; val bx = w[i * 2 + 2]; val by = w[i * 2 + 3]
                val ins = ArrayList<FloatArray>()
                for (z in box) segIn(z, t.ox + ax, t.oy + ay, t.ox + bx, t.oy + by)?.let { ins.add(it) }
                if (ins.isEmpty()) {
                    if (run.isEmpty()) { run.add(ax); run.add(ay) }
                    run.add(bx); run.add(by); continue
                }
                ins.sortBy { it[0] }
                var u = 0f
                for (iv in ins) {
                    if (iv[0] > u + 1e-4f) {
                        if (run.isEmpty()) { run.add(ax + (bx - ax) * u); run.add(ay + (by - ay) * u) }
                        run.add(ax + (bx - ax) * iv[0]); run.add(ay + (by - ay) * iv[0])
                    }
                    flush(); u = max(u, iv[1])
                }
                if (u < 1f - 1e-4f) { run.add(ax + (bx - ax) * u); run.add(ay + (by - ay) * u); run.add(bx); run.add(by) }
            }
            flush()
        }
        // the houses: every one that reaches into the box (2 m of margin), not just those whose middle is in it - a house
        // half in the hall put its wall through the workshop
        fun overlaps(b: BuildingData): Boolean {
            val n = b.ringSizes[0]
            for (z in box) {
                val zz = floatArrayOf(z[0], z[1], z[2], z[3] + 2f, z[4] + 2f)
                for (i in 0 until n) if (inside(zz, t.ox + b.xy[i * 2], t.oy + b.xy[i * 2 + 1])) return true
                // the box's middle and corners inside the house
                val c = cos(z[2]); val sn = sin(z[2])
                for ((u, v) in listOf(0f to 0f, 1f to 1f, 1f to -1f, -1f to 1f, -1f to -1f)) {
                    val px = z[0] + u * z[3] * c - v * z[4] * sn - t.ox; val py = z[1] + u * z[3] * sn + v * z[4] * c - t.oy
                    var inPoly = false; var j = n - 1
                    for (i in 0 until n) {
                        val xi = b.xy[i * 2]; val yi = b.xy[i * 2 + 1]; val xj = b.xy[j * 2]; val yj = b.xy[j * 2 + 1]
                        if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) inPoly = !inPoly
                        j = i
                    }
                    if (inPoly) return true
                }
            }
            return false
        }
        val keepB = t.buildings.indices.filter { !overlaps(t.buildings[it]) }
        val ids = arrayOf(keepB.map { t.idOf(0, it) }, keepPts.map { t.idOf(1, it) }, t.bridges.indices.map { t.idOf(2, it) },
            keepPi.map { t.idOf(3, it) }, keepPo.map { t.idOf(4, it) })
        return TileData(t.tx, t.ty, t.ox, t.oy, hard, t.marsh, t.cls, cut, keepB.map { t.buildings[it] }, keepPts.map { t.points[it] }, t.bridges,
            keepPi.map { t.piers[it] }, keepPo.map { t.pierPolys[it] }).also { it.ids = ids }
    }
}
