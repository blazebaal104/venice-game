// Water bus stops (and their canopies on the fondamenta) built from a few properties, in code - so the map editor can
// change them or put up new ones, and the game draws exactly the same thing. Pure Kotlin.
//
// Local frame as the baked pontoons (tools/blender/build_pontoon.py): +X along the stop, +Y towards land (the gangway
// side), z = 0 the mean water. Materials are the city's texture layers (MeshBuilder.mat) and plain colours, drawn by
// the generic shader like any city detail; the name plates use the stop's slot on the shared sign sheet (m = 300).
//
// The properties (map edits: the props of an ACTV stop st:i, or of a new structure ss:<id>):
//   build    cabin | canopy | deck     cabin: closed waiting room with a glazed band + open boarding area;
//                                      canopy: open roof on posts (Rialto, the long covered landings); deck: no roof
//   floating 1 | 0                     a pontoon on the water (hull, fenders, bitts) or a structure on the quay
//   len, width                         metres (default 16 x 4.8 floating, 20 x 4 on land)
//   height                             clear height under the roof (default 2.55)
//   roof, fascia, cabin, posts         colours #rrggbb (fascia: the deep band round the roof, ACTV yellow by default)
//   deck     wood | steel | stone
//   booth    1 | 0                     a small plank ticket booth at the land side
//   railing  1 | 0                     tube railings along the land side
//   open     metres                    (cabin) open boarding area at the +X end
//   signs    1 | 0                     the stop's name on the fascia (ACTV stops only: they have a sign slot)
package com.blazebaal.venice.core

import kotlin.math.*

object StopBuilder {
    class Spec(
        val build: String, val floating: Boolean, val len: Float, val width: Float, val height: Float,
        val roof: FloatArray, val fascia: FloatArray, val cabin: FloatArray, val posts: FloatArray,
        val deck: String, val booth: Boolean, val railing: Boolean, val open: Float, val signs: Boolean,
    )

    val YELLOW = floatArrayOf(0.95f, 0.76f, 0.0f)

    /** the props that make a stop built here instead of the baked model */
    fun isBuilt(props: Map<String, String>) = props["build"] != null

    fun spec(p: Map<String, String>): Spec {
        val floating = p["floating"]?.let { it != "0" } ?: true
        val build = p["build"]?.takeIf { it in setOf("cabin", "canopy", "deck") } ?: "cabin"
        return Spec(
            build, floating,
            (p["len"]?.toFloatOrNull() ?: if (floating) 16f else 20f).coerceIn(3f, 120f),
            (p["width"]?.toFloatOrNull() ?: if (floating) 4.8f else 4f).coerceIn(1.5f, 20f),
            (p["height"]?.toFloatOrNull() ?: 2.55f).coerceIn(2f, 8f),
            colour(p["roof"], floatArrayOf(0.36f, 0.37f, 0.38f)), colour(p["fascia"], YELLOW),
            colour(p["cabin"], floatArrayOf(0.90f, 0.90f, 0.87f)), colour(p["posts"], floatArrayOf(0.55f, 0.57f, 0.58f)),
            p["deck"]?.takeIf { it in setOf("wood", "steel", "stone") } ?: if (floating) "steel" else "wood",
            p["booth"] == "1", p["railing"]?.let { it == "1" } ?: (build != "canopy"),
            (p["open"]?.toFloatOrNull() ?: 5f).coerceIn(0f, 60f), p["signs"]?.let { it == "1" } ?: true,
        )
    }

    fun colour(s: String?, def: FloatArray): FloatArray {
        val h = s?.removePrefix("#")?.takeIf { it.length == 6 } ?: return def
        return try { floatArrayOf(h.substring(0, 2).toInt(16) / 255f, h.substring(2, 4).toInt(16) / 255f, h.substring(4, 6).toInt(16) / 255f) } catch (e: NumberFormatException) { def }
    }
    fun hex(c: FloatArray) = "#%02x%02x%02x".format((c[0] * 255).roundToInt().coerceIn(0, 255), (c[1] * 255).roundToInt().coerceIn(0, 255), (c[2] * 255).roundToInt().coerceIn(0, 255))

    /** the mesh (STRIDE floats per vertex), in the local frame. `named`: the stop has a slot on the sign sheet */
    fun build(s: Spec, named: Boolean): FloatArray {
        val mb = MeshBuilder(8192)
        val hl = s.len / 2; val hw = s.width / 2
        val deckZ = if (s.floating) 0.9f else Z.GROUND + 0.12f
        // ---- the base: a steel pontoon, or a low platform on the quay
        if (s.floating) {
            mb.color(0.24f, 0.25f, 0.25f, 0.15f); mb.box(0f, 0f, (deckZ - 0.5f) / 2f, hl, hw, (deckZ + 0.5f) / 2f)
            mb.color(0.20f, 0.23f, 0.12f); mb.box(0f, 0f, 0.02f, hl + 0.01f, hw + 0.01f, 0.12f)                 // slime at the waterline
            mb.color(0.05f, 0.05f, 0.05f, 0.1f)                                                                       // rubber fenders on the boat side
            var x = -hl + 0.8f
            while (x < hl - 0.5f) { mb.box(x, -hw - 0.12f, deckZ - 0.35f, 0.35f, 0.12f, 0.3f); x += 2.2f }
            mb.color(0.10f, 0.10f, 0.10f, 0.3f)                                                                       // mooring bitts
            for (bx in floatArrayOf(-hl + 1.2f, hl - 1.2f)) for (dx in floatArrayOf(-0.22f, 0.22f)) mb.frustum(bx + dx, -hw + 0.35f, deckZ, 0.09f, 0.09f, 0.45f, 8)
        } else {
            mb.mat(L.ISTRIAN, 0.95f, 0.95f, 0.93f); mb.box(0f, 0f, (Z.GROUND + deckZ) / 2f, hl, hw, (deckZ - Z.GROUND) / 2f + 0.01f)
        }
        when (s.deck) {
            "wood" -> mb.mat(L.PLANKS, 0.85f, 0.78f, 0.70f)
            "stone" -> mb.mat(L.ISTRIAN, 0.92f, 0.92f, 0.9f)
            else -> mb.color(0.42f, 0.43f, 0.43f, 0.1f)
        }
        mb.quad(Vec3(-hl, -hw, deckZ + 0.005f), Vec3(hl, -hw, deckZ + 0.005f), Vec3(hl, hw, deckZ + 0.005f), Vec3(-hl, hw, deckZ + 0.005f))
        if (s.floating) { mb.color(YELLOW); mb.box(0f, -hw + 0.08f, deckZ + 0.01f, hl, 0.08f, 0.012f) }           // yellow nosing on the boat edge

        val top = deckZ + s.height
        val roofHw = hw + if (s.build == "canopy") 0.15f else 0f
        // ---- the waiting room: closed cabin with a glazed band between two yellow bands, open area at +X
        var x1 = hl
        if (s.build == "cabin") {
            val open = min(s.open, s.len * 0.6f)
            val cx0 = -hl + 0.6f; val cx1 = hl - open
            if (cx1 - cx0 > 2f) {
                val cy0 = -hw + 1.1f; val cy1 = hw - 0.4f
                val ccx = (cx0 + cx1) / 2; val chx = (cx1 - cx0) / 2; val ccy = (cy0 + cy1) / 2; val chy = (cy1 - cy0) / 2
                val zLow = deckZ + 1.0f; val zBand = deckZ + 1.15f; val zGlass = top - 0.4f
                mb.color(s.cabin[0], s.cabin[1], s.cabin[2], 0.2f); mb.box(ccx, ccy, (deckZ + zLow) / 2, chx, chy, (zLow - deckZ) / 2)
                mb.color(s.fascia); mb.box(ccx, ccy, (zLow + zBand) / 2, chx + 0.01f, chy + 0.01f, (zBand - zLow) / 2)
                mb.color(0.30f, 0.38f, 0.42f, 0.9f); mb.box(ccx, ccy, (zBand + zGlass) / 2, chx - 0.02f, chy - 0.02f, (zGlass - zBand) / 2)    // glass
                mb.color(0.75f, 0.77f, 0.78f, 0.6f)                                                                    // aluminium mullions
                var mx = cx0
                while (mx <= cx1 + 0.01f) { for (yy in floatArrayOf(cy0, cy1)) mb.box(mx, yy, (zBand + zGlass) / 2, 0.03f, 0.04f, (zGlass - zBand) / 2); mx += 1.2f }
                mb.color(s.fascia); mb.box(ccx, ccy, (zGlass + top) / 2, chx + 0.01f, chy + 0.01f, (top - zGlass) / 2)
                x1 = cx1
            }
        }
        // ---- posts and roof (cabin: over the open area too; canopy: the whole length)
        if (s.build != "deck") {
            mb.color(s.posts[0], s.posts[1], s.posts[2], 0.5f)
            val from = if (s.build == "cabin") x1 else -hl + 0.3f
            val span = hl - 0.3f - from
            if (span > 0.5f) {
                val n = max(1, (span / 3.6f).roundToInt())
                for (k in 0..n) {
                    val px = from + span * k / n
                    for (py in floatArrayOf(-hw + 0.35f, hw - 0.35f)) mb.box(px, py, (deckZ + top) / 2, 0.06f, 0.06f, (top - deckZ) / 2)
                }
            }
            // the deep band round the roof edge (the stop's colour; its name on the long sides), the roof inside it
            val fz0 = top - 0.05f; val fz1 = top + 0.45f; val fh = (fz1 - fz0) / 2; val fm = (fz0 + fz1) / 2; val t = 0.06f
            val ox = hl + 0.12f; val oy = roofHw + 0.12f
            mb.color(s.fascia)
            mb.box(0f, -oy + t, fm, ox, t, fh); mb.box(0f, oy - t, fm, ox, t, fh)
            mb.box(-ox + t, 0f, fm, t, oy - 2 * t, fh); mb.box(ox - t, 0f, fm, t, oy - 2 * t, fh)
            mb.color(s.roof[0], s.roof[1], s.roof[2], 0.15f); mb.box(0f, 0f, fz1 - 0.1f, ox - 2 * t, oy - 2 * t, 0.06f)
            if (named && s.signs) {
                // name plates on both long faces: u 0..0.8 of the sign slot is the name, 0.86..0.99 the letter
                val pz0 = fz0 + 0.07f; val pz1 = fz1 - 0.07f
                val pw = min(s.len * 0.42f, 6f)
                for (side in intArrayOf(-1, 1)) {
                    val y = side * (roofHw + 0.125f)
                    val ny = side.toFloat()
                    val xa = if (side < 0) -pw / 2 else pw / 2; val xb = -xa
                    sign(mb, xa, y, pz0, xb, y, pz1, 0f, ny, 0.0f, 0.8f)
                    val lx = if (side < 0) hl - 0.9f else -hl + 0.9f
                    sign(mb, lx - side * 0.25f, y, pz0, lx + side * 0.25f, y, pz1, 0f, ny, 0.86f, 0.99f)
                }
            }
            mb.color(0.22f, 0.22f, 0.22f, 0.2f); mb.box(0f, 0f, top - 0.02f, hl + 0.05f, roofHw + 0.05f, 0.02f)       // the soffit, darker
        }
        // ---- tube railings on the land side (a gap for the gangway near +X) and the boat-side ends
        if (s.railing) {
            mb.color(0.70f, 0.72f, 0.73f, 0.5f)
            val gap0 = hl - min(5f, s.len * 0.3f) + 0.2f; val gap1 = gap0 + 2.4f
            fun rail(xa: Float, xb: Float, y: Float) {
                if (xb - xa < 0.3f) return
                mb.box((xa + xb) / 2, y, deckZ + 1.05f, (xb - xa) / 2, 0.025f, 0.025f)
                mb.box((xa + xb) / 2, y, deckZ + 0.55f, (xb - xa) / 2, 0.02f, 0.02f)
                var x = xa
                while (x <= xb + 0.01f) { mb.box(x, y, deckZ + 0.53f, 0.025f, 0.025f, 0.53f); x += 1.5f }
            }
            rail(-hl + 0.1f, min(gap0, hl - 0.1f), hw - 0.1f)
            if (gap1 < hl - 0.1f) rail(gap1, hl - 0.1f, hw - 0.1f)
        }
        // ---- ticket booth: grey planks, a small window, flat roof
        if (s.booth) {
            val bx = -hl + 1.4f; val by = hw - 1.0f
            mb.mat(L.PLANKS_OLD, 0.62f, 0.62f, 0.60f); mb.box(bx, by, deckZ + 1.1f, 0.8f, 0.6f, 1.1f)
            mb.color(0.25f, 0.32f, 0.36f, 0.9f); mb.box(bx, by - 0.61f, deckZ + 1.35f, 0.45f, 0.01f, 0.3f)
            mb.color(0.30f, 0.30f, 0.30f, 0.2f); mb.box(bx, by, deckZ + 2.25f, 0.9f, 0.7f, 0.05f)
        }
        return mb.floats()
    }

    /** a sign quad (vertical, facing (nx, ny)) showing u0..u1 of the stop's sign slot */
    private fun sign(mb: MeshBuilder, ax: Float, ay: Float, z0: Float, bx: Float, by: Float, z1: Float, nx: Float, ny: Float, u0: Float, u1: Float) {
        val m = 300f
        mb.v(ax, ay, z0, nx, ny, 0f, u0, 1f, m, 1f, 1f, 1f); mb.v(bx, by, z0, nx, ny, 0f, u1, 1f, m, 1f, 1f, 1f); mb.v(bx, by, z1, nx, ny, 0f, u1, 0f, m, 1f, 1f, 1f)
        mb.v(ax, ay, z0, nx, ny, 0f, u0, 1f, m, 1f, 1f, 1f); mb.v(bx, by, z1, nx, ny, 0f, u1, 0f, m, 1f, 1f, 1f); mb.v(ax, ay, z1, nx, ny, 0f, u0, 0f, m, 1f, 1f, 1f)
    }

    /** the collision box of a built structure placed at (x, y, rot): x, y, rot, half length, half width */
    fun box(s: Spec, x: Float, y: Float, rot: Float) = floatArrayOf(x, y, rot, s.len / 2 + 0.35f, s.width / 2 + 0.35f)
}
