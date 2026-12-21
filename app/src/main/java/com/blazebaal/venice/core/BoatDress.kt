// What the workshops' work looks like on the boat (core/WorkshopCatalog.BoatMods): the repaint (the hull's own modelled
// materials swapped by role: topsides, antifouling, deck, accent stripe, seats; the finish sets the gloss), the
// accessories (built here as small meshes fitted to the hull: bimini, flag, fenders, spot bar, nav lights, trim tabs,
// guard strip, winch, courtesy LEDs) and the decals (stripes, racing number, the name on the transom, a graphic) laid on
// the hull's own sides, sampled from its vertices. Pure Kotlin, in the hull's model units (the renderer draws all of it
// with the hull's matrix), the same game vertex format (pos, normal, uv, code + rgb):
//   code -1 - gloss       flat colour (lit like the hull)
//   code 250 .. 260       a decal: uv into the boat's decal sheet (render/BoatLook draws it with Canvas), alpha-tested
//   code -0.5             a light (emissive): nav lights, LEDs (any code between -0.99 and -0.01)
package com.blazebaal.venice.core

import kotlin.math.*

object BoatDress {
    class Role(val role: String, val code: Float, val rgb: FloatArray)
    private val roles = HashMap<String, ArrayList<Role>>()
    fun loadRoles(text: String) {
        roles.clear()
        for (raw in text.lines()) {
            val l = raw.substringBefore('#').trim(); if (l.isEmpty()) continue
            val p = l.split('|').map { it.trim() }
            roles.getOrPut(p[0]) { ArrayList() }.add(Role(p[1], p[2].toFloat(), p[3].split(',').map { it.trim().toFloat() }.toFloatArray()))
        }
    }
    fun rolesOf(boat: String): List<Role> = roles[boat] ?: emptyList()

    /** the recolour table for the shader: up to 6 (from, to) pairs, each a vec4 (code, r, g, b) */
    class Recolor(val from: FloatArray = FloatArray(24), val to: FloatArray = FloatArray(24)) { var n = 0 }
    fun recolor(boat: String, mods: BoatMods, out: Recolor = Recolor()): Recolor {
        out.n = 0; out.from.fill(0f); out.to.fill(0f)
        val c = WorkshopCatalog
        val fin = c.finishes.getOrNull(mods.finish)
        fun add(r: Role, code: Float, rgb: FloatArray) {
            if (out.n >= 6) return
            val i = out.n * 4
            out.from[i] = r.code; out.from[i + 1] = r.rgb[0]; out.from[i + 2] = r.rgb[1]; out.from[i + 3] = r.rgb[2]
            out.to[i] = code; out.to[i + 1] = rgb[0]; out.to[i + 2] = rgb[1]; out.to[i + 3] = rgb[2]; out.n++
        }
        for (r in rolesOf(boat)) when (r.role) {
            "hull" -> c.colors.getOrNull(mods.hullColor)?.let { add(r, -1f - (fin?.gloss ?: 0.8f).coerceIn(0f, 0.95f), it.rgb) }
                ?: if (mods.finish > 0 && fin != null) add(r, -1f - fin.gloss, r.rgb) else Unit
            "bottom" -> c.colors.getOrNull(mods.antifouling)?.let { add(r, -1.35f, it.rgb) }
            "deck" -> when {
                mods.level("teak") > 0 -> add(r, -1.35f, floatArrayOf(0.62f, 0.40f, 0.20f))
                else -> c.colors.getOrNull(mods.deckColor)?.let { add(r, r.code, it.rgb) }
            }
            "stripe" -> when {
                mods.level("carbon") > 0 -> add(r, -1.85f, floatArrayOf(0.07f, 0.07f, 0.08f))
                else -> c.colors.getOrNull(mods.stripeColor)?.let { add(r, r.code, it.rgb) }
            }
            "seats" -> seatColor(mods)?.let { add(r, -1.45f, it) }
        }
        return out
    }
    fun seatColor(mods: BoatMods): FloatArray? {
        val id = mods.inGroup("seats") ?: return null
        return parseRgb(WorkshopCatalog.option(id)?.visual?.substringAfter(':'))
    }
    fun parseRgb(s: String?): FloatArray? = try { s?.split(',')?.map { it.trim().toFloat() }?.toFloatArray()?.takeIf { it.size == 3 } } catch (e: Exception) { null }
    /** the outboards' cowls: the brand's colour (stock: as modelled) */
    fun cowl(mods: BoatMods): FloatArray? = if (mods.engine == "stock") null else WorkshopCatalog.engine(mods.engine)?.cowl

    // ---------------------------------------------------------------- the hull's shape, from its vertices
    class Shape(data: FloatArray, val unit: Float) {
        val x0: Float; val x1: Float; val z0: Float; val z1: Float
        val nx = 64; val nz = 28
        val half = FloatArray(nx * nz)
        /** the gunwale height at each station */
        val sheer = FloatArray(nx)
        val beam: Float
        val transomZ: Float
        init {
            var a = Float.MAX_VALUE; var b = -Float.MAX_VALUE; var c = Float.MAX_VALUE; var d = -Float.MAX_VALUE
            var i = 0
            while (i + 12 <= data.size) { a = min(a, data[i]); b = max(b, data[i]); c = min(c, data[i + 2]); d = max(d, data[i + 2]); i += 12 }
            x0 = a; x1 = b; z0 = max(c, -0.2f * unit); z1 = d
            i = 0; var bm = 0f
            while (i + 12 <= data.size) {
                val xi = ((data[i] - x0) / (x1 - x0) * (nx - 1)).roundToInt().coerceIn(0, nx - 1)
                val zi = ((data[i + 2] - z0) / (z1 - z0) * (nz - 1)).roundToInt()
                if (zi in 0 until nz) { val y = abs(data[i + 1]); if (y > half[xi * nz + zi]) half[xi * nz + zi] = y; bm = max(bm, y) }
                i += 12
            }
            beam = bm * 2f
            // fill the holes from the nearest filled cell in the same station
            for (xi in 0 until nx) for (zi in 0 until nz) if (half[xi * nz + zi] == 0f) {
                for (r in 1 until nz) {
                    val lo = zi - r; val hi = zi + r
                    val v = max(if (lo >= 0) half[xi * nz + lo] else 0f, if (hi < nz) half[xi * nz + hi] else 0f)
                    if (v > 0f) { half[xi * nz + zi] = v; break }
                }
            }
            // the sheer: where the topsides are widest (outward-facing hull skin only: rails, seats and windscreens
            // inboard of it don't count), the highest such height of the station
            val side = FloatArray(nx * nz)
            i = 0
            while (i + 12 <= data.size) {
                val y = data[i + 1]; val ny = data[i + 4]
                if (abs(ny) > 0.55f && ny * y > 0f) {
                    val xi = ((data[i] - x0) / (x1 - x0) * (nx - 1)).roundToInt().coerceIn(0, nx - 1)
                    val zi = ((data[i + 2] - z0) / (z1 - z0) * (nz - 1)).roundToInt()
                    if (zi in 0 until nz && abs(y) > side[xi * nz + zi]) side[xi * nz + zi] = abs(y)
                }
                i += 12
            }
            for (xi in 0 until nx) {
                var w = 0f; for (zi in 0 until nz) w = max(w, side[xi * nz + zi])
                var s = -1f
                if (w > 0f) for (zi in 0 until nz) if (side[xi * nz + zi] > 0.97f * w) s = z0 + (z1 - z0) * zi / (nz - 1)
                sheer[xi] = if (s < 0f) z0 + (z1 - z0) * 0.45f else min(s, z0 + (z1 - z0) * 0.7f)
            }
            // smooth along the boat (a station with a cleat or a fender bracket must not spike)
            val tmp = sheer.copyOf()
            for (xi in 0 until nx) { var a2 = 0f; var n2 = 0; for (d in -2..2) { val j = xi + d; if (j in 0 until nx) { a2 += tmp[j]; n2++ } }; sheer[xi] = a2 / n2 }
            transomZ = sheerAt(x0 + 0.02f * (x1 - x0))
        }
        val length get() = x1 - x0
        fun halfAt(x: Float, z: Float): Float {
            val fx = ((x - x0) / (x1 - x0) * (nx - 1)).coerceIn(0f, nx - 1f); val fz = ((z - z0) / (z1 - z0) * (nz - 1)).coerceIn(0f, nz - 1f)
            val ix = fx.toInt().coerceAtMost(nx - 2); val iz = fz.toInt().coerceAtMost(nz - 2); val tx = fx - ix; val tz = fz - iz
            fun h(a: Int, b: Int) = half[a * nz + b]
            return (h(ix, iz) * (1 - tx) + h(ix + 1, iz) * tx) * (1 - tz) + (h(ix, iz + 1) * (1 - tx) + h(ix + 1, iz + 1) * tx) * tz
        }
        fun sheerAt(x: Float): Float {
            val fx = ((x - x0) / (x1 - x0) * (nx - 1)).coerceIn(0f, nx - 1f); val ix = fx.toInt().coerceAtMost(nx - 2); val t = fx - ix
            return sheer[ix] * (1 - t) + sheer[ix + 1] * t
        }
    }

    // ---------------------------------------------------------------- building
    class Out { var v = FloatArray(4096); var n = 0
        fun put(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, w: Float, code: Float, r: Float, g: Float, b: Float) {
            if (n + 12 > v.size) v = v.copyOf(v.size * 2)
            v[n++] = x; v[n++] = y; v[n++] = z; v[n++] = nx; v[n++] = ny; v[n++] = nz; v[n++] = u; v[n++] = w; v[n++] = code; v[n++] = r; v[n++] = g; v[n++] = b
        }
        fun result() = v.copyOf(n)
    }
    fun quad(o: Out, p: Array<FloatArray>, n: FloatArray, uv: FloatArray?, code: Float, rgb: FloatArray) {
        val idx = intArrayOf(0, 1, 2, 0, 2, 3)
        for (k in idx) o.put(p[k][0], p[k][1], p[k][2], n[0], n[1], n[2], uv?.get(k * 2) ?: 0f, uv?.get(k * 2 + 1) ?: 0f, code, rgb[0], rgb[1], rgb[2])
    }
    fun box(o: Out, cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, code: Float, rgb: FloatArray) {
        val faces = arrayOf(
            floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, -1f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f))
        for (f in faces) {
            // two axes across the face
            val a = if (f[0] != 0f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
            val b = floatArrayOf(f[1] * a[2] - f[2] * a[1], f[2] * a[0] - f[0] * a[2], f[0] * a[1] - f[1] * a[0])
            fun pt(sa: Float, sb: Float) = floatArrayOf(cx + (f[0] + a[0] * sa + b[0] * sb) * hx, cy + (f[1] + a[1] * sa + b[1] * sb) * hy, cz + (f[2] + a[2] * sa + b[2] * sb) * hz)
            quad(o, arrayOf(pt(-1f, -1f), pt(1f, -1f), pt(1f, 1f), pt(-1f, 1f)), f, null, code, rgb)
        }
    }
    fun rod(o: Out, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, r: Float, code: Float, rgb: FloatArray, seg: Int = 6) {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az; val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-5f) return
        val tx = dx / l; val ty = dy / l; val tz = dz / l
        var rx = 0f; var ry = 0f; var rz = 1f; if (abs(tz) > 0.9f) { rx = 1f; rz = 0f }
        var nx = ty * rz - tz * ry; var ny = tz * rx - tx * rz; var nz = tx * ry - ty * rx; val nl = sqrt(nx * nx + ny * ny + nz * nz); nx /= nl; ny /= nl; nz /= nl
        val bx2 = ty * nz - tz * ny; val by2 = tz * nx - tx * nz; val bz2 = tx * ny - ty * nx
        for (k in 0 until seg) {
            val a0 = 2 * PI.toFloat() * k / seg; val a1 = 2 * PI.toFloat() * (k + 1) / seg
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            val n0 = floatArrayOf(nx * c0 + bx2 * s0, ny * c0 + by2 * s0, nz * c0 + bz2 * s0); val n1 = floatArrayOf(nx * c1 + bx2 * s1, ny * c1 + by2 * s1, nz * c1 + bz2 * s1)
            val p = arrayOf(floatArrayOf(ax + n0[0] * r, ay + n0[1] * r, az + n0[2] * r), floatArrayOf(ax + n1[0] * r, ay + n1[1] * r, az + n1[2] * r),
                floatArrayOf(bx + n1[0] * r, by + n1[1] * r, bz + n1[2] * r), floatArrayOf(bx + n0[0] * r, by + n0[1] * r, bz + n0[2] * r))
            quad(o, p, floatArrayOf((n0[0] + n1[0]) / 2, (n0[1] + n1[1]) / 2, (n0[2] + n1[2]) / 2), null, code, rgb)
        }
    }

    /** a strip laid on the hull's side between stations [xa]..[xb], from [zLo] to [zHi] (functions of x), offset out by
     *  [off]; uv over [u0..u1] x [v0..v1] of the decal sheet (or flat colour when [code] < 0) */
    fun sideStrip(o: Out, s: Shape, side: Float, xa: Float, xb: Float, zLo: (Float) -> Float, zHi: (Float) -> Float, off: Float,
                  code: Float, rgb: FloatArray, u0: Float = 0f, u1: Float = 1f, v0: Float = 0f, v1: Float = 1f, steps: Int = 18, rows: Int = 3,
                  readable: Boolean = false) {
        for (i in 0 until steps) {
            val t0 = i / steps.toFloat(); val t1 = (i + 1) / steps.toFloat()
            val x0 = xa + (xb - xa) * t0; val x1 = xa + (xb - xa) * t1
            for (j in 0 until rows) {
                val r0 = j / rows.toFloat(); val r1 = (j + 1) / rows.toFloat()
                fun p(x: Float, r: Float): FloatArray { val z = zLo(x) + (zHi(x) - zLo(x)) * r; return floatArrayOf(x, side * (s.halfAt(x, z) + off), z) }
                val pts = arrayOf(p(x0, r0), p(x1, r0), p(x1, r1), p(x0, r1))
                // side: flip the winding for the port side so the faces point out
                val ordered = if (side > 0) pts else arrayOf(pts[1], pts[0], pts[3], pts[2])
                // the sheet's u runs bow-wards on both sides so the text reads from the stern to the bow on starboard,
                // mirrored on port as real boats do (a graphic, not text)
                // +y is port (the hulls' red light is there): seen from port the bow is on the left, so text (the name,
                // the number) runs the other way there to read left to right; a graphic stays mirrored like a real one
                val flip = readable && side > 0
                val ua = if (flip) u1 - (u1 - u0) * t0 else u0 + (u1 - u0) * t0; val ub = if (flip) u1 - (u1 - u0) * t1 else u0 + (u1 - u0) * t1
                val va = v1 - (v1 - v0) * r0; val vb = v1 - (v1 - v0) * r1
                val uv = if (side > 0) floatArrayOf(ua, va, ub, va, ub, vb, ua, vb) else floatArrayOf(ub, va, ua, va, ua, vb, ub, vb)
                quad(o, ordered, floatArrayOf(0f, side, 0f), uv, code, rgb)
            }
        }
    }

    /** the name's strip: the sheet row is 1024 x 128 px; the name is drawn there [NAME_PX_CHAR] px a character plus a
     *  margin, 0.16 m tall on the hull - so the strip is that long, and its u covers just the drawn part */
    const val NAME_PX_CHAR = 52f; const val NAME_PX_PAD = 36f
    fun namePx(name: String) = min(1024f, name.length * NAME_PX_CHAR + NAME_PX_PAD)
    fun nameLenM(name: String) = namePx(name) / 128f * 0.16f
    /** the u the strip reaches: all of the drawn part if the strip had its full length, else the part that fits (the sheet
     *  squeezes the text into the same px then, see render/BoatLook) */
    fun nameU(name: String, lenM: Float) = namePx(name) / 1024f
    /** the decal sheet's layout (render/BoatLook paints it): 4 rows of 1024 x 128 on a 1024 x 512 canvas */
    const val ROW_NAME = 0; const val ROW_NUMBER = 1; const val ROW_GRAPHIC = 2; const val ROW_FLAG = 3
    fun rowV(row: Int) = floatArrayOf(row / 4f + 0.004f, (row + 1) / 4f - 0.004f)

    /** everything the mods add to the hull, in its units. [unit] = metres per model unit (1 for the catalogue hulls). */
    fun build(s: Shape, mods: BoatMods, unit: Float, hasDecals: Boolean, lightsOn: Boolean = true): FloatArray {
        val o = Out(); val m = 1f / unit         // metres -> model units
        val L = s.length; val xs = s.x0; val xb = s.x1
        val c = WorkshopCatalog
        val steel = floatArrayOf(0.78f, 0.80f, 0.82f); val black = floatArrayOf(0.05f, 0.05f, 0.06f)
        // ---- the stripes: 1 a single band, 2 a double, 3 two-tone (the lower topsides)
        val sc = c.colors.getOrNull(mods.stripeColor)?.rgb ?: floatArrayOf(0.62f, 0.07f, 0.06f)
        val gl = -1.75f
        for (side in floatArrayOf(1f, -1f)) {
            val a = xs + 0.06f * L; val b = xb - 0.12f * L
            when (mods.stripe) {
                1 -> sideStrip(o, s, side, a, b, { s.sheerAt(it) - 0.20f * m }, { s.sheerAt(it) - 0.13f * m }, 0.006f * m, gl, sc)
                2 -> { sideStrip(o, s, side, a, b, { s.sheerAt(it) - 0.22f * m }, { s.sheerAt(it) - 0.17f * m }, 0.006f * m, gl, sc)
                       sideStrip(o, s, side, a, b, { s.sheerAt(it) - 0.13f * m }, { s.sheerAt(it) - 0.10f * m }, 0.006f * m, gl, sc) }
                3 -> sideStrip(o, s, side, xs + 0.02f * L, xb - 0.05f * L, { 0.06f * m }, { (s.sheerAt(it) + 0.06f * m) * 0.5f }, 0.005f * m, gl, sc, steps = 24)
            }
            // the guard strip of the reinforced hull
            if (mods.level("hull_reinforce") > 0) sideStrip(o, s, side, xs + 0.03f * L, xb - 0.08f * L, { s.sheerAt(it) - 0.06f * m }, { s.sheerAt(it) - 0.02f * m }, 0.012f * m, -1.6f, steel, rows = 1)
            if (hasDecals) {
                // the racing number on both bows
                if (mods.number >= 0) {
                    val v = rowV(ROW_NUMBER); val cx = xb - 0.3f * L; val hw = 0.34f * m
                    sideStrip(o, s, side, cx - hw, cx + hw, { s.sheerAt(it) - 0.48f * m }, { s.sheerAt(it) - 0.12f * m }, 0.008f * m, 250f, sc, 0f, 0.25f, v[0], v[1], steps = 8, rows = 4, readable = true)
                }
                // the graphic along the topsides
                if (mods.inGroup("decal") != null) {
                    val v = rowV(ROW_GRAPHIC)
                    sideStrip(o, s, side, xs + 0.25f * L, xb - 0.14f * L, { max(0.04f * m, s.sheerAt(it) - 0.55f * m) }, { s.sheerAt(it) - 0.05f * m }, 0.007f * m, 250f, sc, 0f, 1f, v[0], v[1], steps = 20, rows = 3)
                }
                // the name on both quarters, aft, under the sheer: as long as the name needs (the sheet draws it in
                // the same proportion, render/BoatLook), never past a third of the hull nor off its side
                if (mods.name.isNotBlank() && NameFilter.ok(mods.name)) {
                    val v = rowV(ROW_NAME); val hgt = 0.16f * m
                    val len = min(nameLenM(mods.name) * m, 0.34f * L)
                    val xa = xs + 0.07f * L
                    sideStrip(o, s, side, xa, xa + len, { s.sheerAt(it) - 0.1f * m - hgt }, { s.sheerAt(it) - 0.1f * m }, 0.008f * m, 250f, sc,
                        0f, nameU(mods.name, len / m), v[0], v[1], steps = 10, rows = 2, readable = true)
                }

            }
        }
        // ---- accessories
        val midSheer = s.sheerAt(xs + 0.5f * L)
        if (mods.level("bimini") > 0) {
            val xa = xs + 0.36f * L; val xc = xs + 0.62f * L; val top = midSheer + 1.05f * m; val hw = s.halfAt((xa + xc) / 2, midSheer) * 0.92f
            for (x in floatArrayOf(xa, xc)) for (side in floatArrayOf(1f, -1f)) rod(o, x, side * hw, s.sheerAt(x), x + 0.05f * m, side * hw * 0.92f, top, 0.018f * m, -1.85f, steel)
            for (x in floatArrayOf(xa, xc)) rod(o, x + 0.05f * m, hw * 0.92f, top, x + 0.05f * m, -hw * 0.92f, top, 0.018f * m, -1.85f, steel)
            box(o, (xa + xc) / 2 + 0.05f * m, 0f, top + 0.03f * m, (xc - xa) / 2 + 0.1f * m, hw * 0.98f, 0.025f * m, -1.1f, floatArrayOf(0.08f, 0.12f, 0.25f))
        }
        mods.inGroup("flag")?.let {
            val x = xs + 0.04f * L; val y = -s.halfAt(x, s.transomZ) * 0.6f; val z0 = s.transomZ
            rod(o, x, y, z0, x - 0.08f * m, y, z0 + 1.3f * m, 0.015f * m, -1.85f, steel)
            val v = rowV(ROW_FLAG)
            val fx = x - 0.08f * m; val fz = z0 + 1.3f * m
            val flag = arrayOf(floatArrayOf(fx, y, fz - 0.32f * m), floatArrayOf(fx - 0.6f * m, y + 0.03f * m, fz - 0.3f * m), floatArrayOf(fx - 0.6f * m, y + 0.03f * m, fz + 0.02f * m), floatArrayOf(fx, y, fz))
            quad(o, flag, floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, v[1], 0.25f, v[1], 0.25f, v[0], 0f, v[0]), 250f, sc)
            quad(o, arrayOf(flag[1], flag[0], flag[3], flag[2]), floatArrayOf(0f, -1f, 0f), floatArrayOf(0.25f, v[1], 0f, v[1], 0f, v[0], 0.25f, v[0]), 250f, sc)
        }
        mods.inGroup("fenders")?.let { id ->
            val col = parseRgb(c.option(id)?.visual?.substringAfter(':')) ?: floatArrayOf(0.9f, 0.9f, 0.9f)
            for (side in floatArrayOf(1f, -1f)) for (k in 0 until 3) {
                val x = xs + (0.3f + k * 0.18f) * L; val sz = s.sheerAt(x); val y = side * (s.halfAt(x, sz - 0.3f * m) + 0.11f * m)
                rod(o, x, y, sz - 0.62f * m, x, y, sz - 0.18f * m, 0.09f * m, -1.4f, col, 10)
                rod(o, x, side * s.halfAt(x, sz), sz, x, y, sz - 0.18f * m, 0.006f * m, -1.2f, floatArrayOf(0.9f, 0.9f, 0.85f), 4)
            }
        }
        // the lights: lit (emissive) when the HUD's switch is on, dark lenses when off
        val lamp = if (lightsOn) -0.5f else -1.3f
        fun lens(c: FloatArray) = if (lightsOn) c else floatArrayOf(c[0] * 0.35f + 0.08f, c[1] * 0.35f + 0.08f, c[2] * 0.35f + 0.08f)
        if (mods.level("spot_bar") > 0) {
            // two LED pods on short posts on the foredeck, either side of the middle: in front of everything, clear of
            // the bow rail (which runs round the edge) and of the windscreen
            val x = xb - 0.11f * L; val z0 = s.sheerAt(x); val hw = s.halfAt(x, z0)
            for (side in floatArrayOf(1f, -1f)) {
                val y = side * min(0.22f * m, hw * 0.4f)
                rod(o, x, y, z0, x, y, z0 + 0.12f * m, 0.012f * m, -1.85f, steel)
                box(o, x, y, z0 + 0.12f * m, 0.05f * m, 0.07f * m, 0.06f * m, -1.5f, black)
                box(o, x + 0.052f * m, y, z0 + 0.15f * m, 0.004f * m, 0.06f * m, 0.025f * m, lamp, lens(floatArrayOf(1f, 0.97f, 0.9f)))
            }
        }
        if (mods.level("nav_lights") > 0) {
            // the sidelights flush on the topsides near the bow, just under the gunwale (red to port, green to
            // starboard), in a small black housing; the white stern light on a short pole at the port quarter (not in the
            // middle, where the outboard is)
            val x = xb - 0.16f * L; val z = s.sheerAt(x) - 0.08f * m
            for (side in floatArrayOf(1f, -1f)) {
                val y = side * (s.halfAt(x, z) + 0.012f * m)
                box(o, x, y, z, 0.06f * m, 0.012f * m, 0.03f * m, -1.5f, black)
                box(o, x + 0.01f * m, y + side * 0.014f * m, z, 0.04f * m, 0.003f * m, 0.02f * m, lamp, lens(if (side > 0) floatArrayOf(1f, 0.1f, 0.08f) else floatArrayOf(0.1f, 1f, 0.3f)))
            }
            val px = xs + 0.05f * L; val py = s.halfAt(px, s.sheerAt(px)) * 0.72f; val pz = s.sheerAt(px)
            rod(o, px, py, pz, px, py, pz + 0.75f * m, 0.012f * m, -1.85f, steel)
            box(o, px, py, pz + 0.75f * m, 0.025f * m, 0.025f * m, 0.035f * m, lamp, lens(floatArrayOf(1f, 1f, 0.95f)))
        }
        if (mods.level("ambient") > 0) for (side in floatArrayOf(1f, -1f))
            sideStrip(o, s, side, xs + 0.15f * L, xb - 0.2f * L, { s.sheerAt(it) - 0.045f * m }, { s.sheerAt(it) - 0.03f * m }, -0.03f * m, lamp, lens(floatArrayOf(1f, 0.75f, 0.4f)), rows = 1, steps = 10)
        if (mods.level("trim_tabs") > 0) for (side in floatArrayOf(1f, -1f))
            box(o, xs - 0.12f * m, side * s.beam * 0.28f, 0.05f * m, 0.12f * m, 0.16f * m, 0.012f * m, -1.6f, steel)
        if (mods.level("anchor_winch") > 0) { val x = xb - 0.1f * L; box(o, x, 0f, s.sheerAt(x) + 0.05f * m, 0.08f * m, 0.06f * m, 0.05f * m, -1.85f, steel) }
        if (mods.level("stereo") > 1) for (side in floatArrayOf(1f, -1f)) rod(o, xs + 0.2f * L, side * s.beam * 0.3f, s.transomZ + 0.05f * m, xs + 0.2f * L, side * s.beam * 0.3f, s.transomZ + 0.22f * m, 0.06f * m, -1.6f, black, 10)
        return o.result()
    }
}
