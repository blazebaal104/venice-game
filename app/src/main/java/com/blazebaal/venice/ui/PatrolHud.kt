// The free patrol on the screen: the boat you have in your sights - how fast it really goes, the limit there, how far, its plate
// when it can be read - and, alongside, the whole of a check: what is said, what you can ask, look at and measure, the papers to
// read, what you have found, and the decision. Shows jobs/PoliceRun and core/PatrolCheck, writes the taps back.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.Banners
import com.blazebaal.venice.jobs.PoliceRun
import kotlin.math.*

class PatrolHud(private val ink: Ink) {
    private val blue = Banners.colors.getValue("polizia"); private val red = Color.rgb(255, 82, 70); private val gold = Color.rgb(255, 199, 44); private val green = Color.rgb(120, 230, 150)
    private var s = 1f; private var box: PoliceBoxes? = null; private var top = 0f
    /** 0 talk, 1 check, 2 control room, 3 papers, 4 decide */
    private var tab = 0; private var of: PatrolCheck? = null; private var sure: PatrolCheck.Verdict? = null; private var sureAt = 0L
    private class Hit(val r: RectF, val f: () -> Unit)
    private val hits = ArrayList<Hit>(); private val next = ArrayList<Hit>()
    private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT) {
        var z = size; while (z > size * 0.68f && ink.width(t, z, face) > w) z -= 0.25f
        val k = min(1f, w / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k
        ink.label(t, x, y, z, col, align, face); ink.text.textScaleX = 1f
    }
    private fun wrap(t: String, w: Float, size: Float, face: Typeface): List<String> { val o = ArrayList<String>(); var l = ""; for (q in t.split(" ")) { val n = if (l.isEmpty()) q else "$l $q"; if (ink.width(n, size, face) > w && l.isNotEmpty()) { o.add(l); l = q } else l = n }; o.add(l); return o }
    private fun chip(r: RectF, t: String, col: Int, on: Boolean, live: Boolean = true, size: Float = 11f, f: () -> Unit) {
        val c = ink.c; val rr = min(r.height() / 2, 11 * s); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null
        ink.fill.color = if (on) col else Color.argb(if (live) 62 else 26, 255, 255, 255); c.drawRoundRect(r, rr, rr, ink.fill)
        val lum = Color.red(col) * 0.3f + Color.green(col) * 0.59f + Color.blue(col) * 0.11f
        fit(t, r.centerX(), r.centerY() + size * 0.36f * s, r.width() - 10 * s, size, if (on) (if (lum > 130f) Color.rgb(8, 16, 30) else Color.WHITE) else if (live) Theme.TEXT else Color.argb(110, 235, 240, 245), Theme.black, Paint.Align.CENTER)
        if (live) next.add(Hit(RectF(r), f))
    }

    /** true: the check's panel is up, nothing else of the police's is drawn */
    fun draw(lay: HudSafe.Layout, bannerBottom: Float): Boolean {
        s = lay.s; top = bannerBottom; if (box?.lay !== lay) box = PoliceBoxes(lay); next.clear()
        val r = PoliceRun.run; val k = r?.check
        if (r != null && k != null && r.phase == Pursuit.Phase.CHECK) { panel(lay, r, k); swap(); return true }
        of = null
        if (r == null) sights(lay)
        swap(); return false
    }
    private fun swap() { hits.clear(); hits.addAll(next) }
    fun down(x: Float, y: Float): Boolean {
        for (i in hits.indices.reversed()) if (hits[i].r.contains(x, y)) { hits[i].f(); return true }
        val b = box ?: return false
        if (PoliceRun.run?.let { it.phase == Pursuit.Phase.CHECK && it.check != null } == true) return true
        // a boat touched in the picture: that is the one
        if (PoliceRun.on && PoliceRun.run == null) return PoliceRun.touch(x / b.lay.w, y / b.lay.h, 30 * s / b.lay.w, 30 * s / b.lay.h)
        return false
    }

    // ---------------------------------------------------------------- the boat in your sights
    /** where the panel ends, for what hangs under it */
    var below = 0f; private set
    private fun sights(lay: HudSafe.Layout) {
        if (PoliceRun.canScope && !PoliceRun.scope) { val q = rf(box!!.main); if (!PoliceRun.canStop) chip(q, "TELELASER", gold, false, true, 14f) { PoliceRun.tapScope = true } else chip(RectF(q.right + 6 * s, q.top + 6 * s, q.right + 66 * s, q.bottom - 6 * s), "LASER", gold, false, true, 10f) { PoliceRun.tapScope = true } }
        below = top; val c = ink.c
        for (t in PoliceRun.tracks) if (t.live && t !== PoliceRun.lock) { ink.stroke.color = Color.argb(150, 255, 255, 255); ink.stroke.strokeWidth = 1.6f * s; c.drawCircle(t.sx * lay.w, t.sy * lay.h, 7 * s, ink.stroke) }
        val t = PoliceRun.lock ?: return
        if (t.live) box(lay, t)
        val o = rf(box!!.radio(top)); val r = RectF(o.left, o.top, o.right, o.top + 62 * s); below = r.bottom - 2 * s
        ink.panel(r, 14 * s, if (t.over > 0f) red else blue)
        val seen = t.seen; ink.label(if (seen) "${t.kmh.roundToInt()}" else "--", r.left + 14 * s, r.top + 37 * s, 27f, if (t.over > 0f) red else Theme.TEXT, face = Theme.black)
        ink.label("km/h", r.left + 14 * s, r.top + 52 * s, 9f, Theme.TEXT_DIM)
        // the limit, as on the signs
        val lx = r.left + 92 * s; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.WHITE; c.drawCircle(lx, r.top + 30 * s, 17 * s, ink.fill); ink.stroke.color = Color.rgb(210, 30, 30); ink.stroke.strokeWidth = 4 * s; c.drawCircle(lx, r.top + 30 * s, 15.5f * s, ink.stroke)
        ink.label("${t.limit}", lx, r.top + 35.5f * s, 14.5f, Color.BLACK, Paint.Align.CENTER, Theme.black)
        val x = r.left + 120 * s; val bw = 74 * s; val w = r.right - bw - 14 * s - x
        fit(t.name, x, r.top + 18 * s, w, 13f, Theme.TEXT, Theme.black); fit("${t.plate}  ·  ${t.dist.roundToInt()} m  ·  ${t.water}", x, r.top + 33 * s, w, 10f, Theme.TEXT_DIM)
        fit(if (!seen) "Coperta alla vista" else if (t.saved > 0f) "Lettura salvata: ${t.saved.roundToInt()} km/h" else if (t.over > 0f) "Oltre il limite di ${t.over.roundToInt()} km/h" else "Nei limiti", x, r.top + 48 * s, w, 10.5f, if (t.saved > 0f) gold else if (t.over > 0f) red else green)
        chip(RectF(r.right - bw - 8 * s, r.top + 8 * s, r.right - 8 * s, r.top + 32 * s), if (t.saved > 0f) "SALVATA" else "SALVA", gold, t.saved > 0f, seen && t.saved == 0f, 10f) { PoliceRun.tapSave = true }
        chip(RectF(r.right - bw - 8 * s, r.top + 35 * s, r.right - 8 * s, r.bottom - 6 * s), "LASCIA", Color.GRAY, false, true, 10f) { PoliceRun.unlock() }
        if (PoliceRun.canStop) { val m = rf(box!!.main); val pk = 0.5f + 0.5f * sin((System.currentTimeMillis() % 100000L) / 230f); ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(RectF(m.left, m.top + 3 * s, m.right, m.bottom + 3 * s), 16 * s, 16 * s, ink.fill); chip(RectF(m.left - pk * 2 * s, m.top - pk * s, m.right + pk * 2 * s, m.bottom + pk * s), "ALT, POLIZIA!", red, true, true, 14f) { PoliceRun.tapStop = true } }
    }

    /** the tracking box: it closes on the boat from outside, turning, then holds it; a sweep reads it, a tag says what it does */
    private var bx = 0f; private var by = 0f; private var bw = 0f; private var boxOf: PoliceRun.Track? = null; private var boxAt = 0L
    private fun box(lay: HudSafe.Layout, t: PoliceRun.Track) {
        val c = ink.c; val now = System.currentTimeMillis(); val age = ((now - PoliceRun.lockAt) / 1000f).coerceAtLeast(0f); val e = 1f - (1f - (age / 0.42f).coerceIn(0f, 1f)).pow(3); val col = if (!t.seen) Color.rgb(170, 178, 190) else if (t.over > 0f) red else green
        val tx = t.sx * lay.w; val ty = t.sy * lay.h; val tw = (1150f / max(11f, t.dist)).coerceIn(13f, 74f) * s
        // it follows with a little weight, as a tracker does
        if (boxOf !== t) { boxOf = t; bx = tx; by = ty; bw = tw } else { val k = 1f - exp(-((now - boxAt).coerceIn(0L, 100L) / 1000f) * 16f); bx += (tx - bx) * k; by += (ty - by) * k; bw += (tw - bw) * k }; boxAt = now
        val w = bw * (1f + 2.4f * (1f - e)); val h = w * 0.66f; val q = w * 0.34f; val sv = c.save(); c.rotate(38f * (1f - e), bx, by)
        for (pass in 0..1) { ink.stroke.color = if (pass == 0) Color.argb((90 * e).toInt(), Color.red(col), Color.green(col), Color.blue(col)) else Color.argb((255 * (0.25f + 0.75f * e)).toInt(), Color.red(col), Color.green(col), Color.blue(col)); ink.stroke.strokeWidth = (if (pass == 0) 6f else 2.2f) * s
            for (a in intArrayOf(-1, 1)) for (b in intArrayOf(-1, 1)) { c.drawLine(bx + a * w, by + b * h, bx + a * (w - q), by + b * h, ink.stroke); c.drawLine(bx + a * w, by + b * h, bx + a * w, by + b * (h - q), ink.stroke) } }
        if (e >= 1f) {
            // ticks on the sides, breathing; the sweep once as it closes, then every few seconds
            val p = 2.5f * s * (0.5f + 0.5f * sin(now % 100000L / 260f)); ink.stroke.strokeWidth = 1.4f * s; for (a in intArrayOf(-1, 1)) { c.drawLine(bx + a * (w + p + 2 * s), by, bx + a * (w + p + 8 * s), by, ink.stroke); c.drawLine(bx, by + a * (h + p + 2 * s), bx, by + a * (h + p + 7 * s), ink.stroke) }
            val z = (age - 0.42f) % 3.2f; if (z < 0.6f) { val yy = by - h + 2 * h * (z / 0.6f); ink.stroke.color = Color.argb((190 * (1f - z / 0.6f)).toInt(), Color.red(col), Color.green(col), Color.blue(col)); ink.stroke.strokeWidth = 1.6f * s; c.drawLine(bx - w + 2 * s, yy, bx + w - 2 * s, yy, ink.stroke) }
        }
        c.restoreToCount(sv)
        // the tag, on the side with room
        val right = bx + w + 104 * s < lay.w - lay.margin - 120 * s; val lx = if (right) bx + w + 10 * s else bx - w - 10 * s - 84 * s; val a = (255 * ((age - 0.25f) / 0.25f).coerceIn(0f, 1f)).toInt(); if (a <= 0) return
        ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.argb(a * 170 / 255, 6, 12, 22); val g = RectF(lx, by - h, lx + 84 * s, by - h + 31 * s); c.drawRoundRect(g, 5 * s, 5 * s, ink.fill); ink.fill.color = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col)); c.drawRect(if (right) g.left else g.right - 2.5f * s, g.top + 3 * s, if (right) g.left + 2.5f * s else g.right, g.bottom - 3 * s, ink.fill)
        ink.label(if (t.seen) "${t.kmh.roundToInt()} km/h" else "NON VISIBILE", g.left + 8 * s, g.top + 14 * s, if (t.seen) 12.5f else 9.5f, Color.argb(a, Color.red(col), Color.green(col), Color.blue(col)), face = Theme.black)
        ink.label("${t.dist.roundToInt()} m · max ${t.limit}", g.left + 8 * s, g.top + 25 * s, 9f, Color.argb(a, 214, 222, 232))
    }

    // ---------------------------------------------------------------- through the speed gun
    private val scopeHits = ArrayList<Hit>(); private val hole = Path(); private var glass: RadialGradient? = null; private var glassR = 0f
    fun scopeDown(x: Float, y: Float): Boolean { for (h in scopeHits) if (h.r.contains(x, y)) { h.f(); return true }; return false }
    /** seven bars a figure, the dead ones just visible */
    private fun seg(t: String, x0: Float, y: Float, h: Float, on: Int, off: Int) {
        val c = ink.c; val w = h * 0.54f; val k = h * 0.105f; var x = x0; val m = arrayOf("1110111", "0010010", "1011101", "1011011", "0111010", "1101011", "1101111", "1010010", "1111111", "1111011"); ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.strokeWidth = k
        for (ch in t) { val d = if (ch in '0'..'9') m[ch - '0'] else "0000000"; val a = k * 0.9f
            fun l(i: Int, x1: Float, y1: Float, x2: Float, y2: Float) { ink.stroke.color = if (d[i] == '1') on else off; c.drawLine(x + x1, y + y1, x + x2, y + y2, ink.stroke) }
            for (dead in 0..1) for (i in 0 until 7) if ((d[i] == '1') == (dead == 1)) when (i) { 0 -> l(0, a, 0f, w - a, 0f); 1 -> l(1, 0f, a, 0f, h / 2 - a); 2 -> l(2, w, a, w, h / 2 - a); 3 -> l(3, a, h / 2, w - a, h / 2); 4 -> l(4, 0f, h / 2 + a, 0f, h - a); 5 -> l(5, w, h / 2 + a, w, h - a); else -> l(6, a, h, w - a, h) }
            x += w + h * 0.26f }
        ink.stroke.strokeCap = Paint.Cap.BUTT
    }
    /** drawn last, over the whole screen */
    fun scope(lay: HudSafe.Layout) {
        scopeHits.clear(); if (!PoliceRun.scope) return
        s = lay.s; val c = ink.c; val g = PoliceRun.gun; val now = System.currentTimeMillis(); val night = com.blazebaal.venice.render.DayCycle.night; val up = 1f - (1f - ((now - PoliceRun.gunAt) / 380f).coerceIn(0f, 1f)).pow(3)
        val cx = lay.w / 2; val cy = lay.h * 0.47f; val r = lay.h * 0.425f * (0.55f + 0.45f * up)
        // the housing: all black but the lens, with the edge of the glass
        hole.reset(); hole.fillType = Path.FillType.EVEN_ODD; hole.addRect(0f, 0f, lay.w, lay.h, Path.Direction.CW); hole.addCircle(cx, cy, r, Path.Direction.CW); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.rgb(7, 8, 10); c.drawPath(hole, ink.fill)
        if (glass == null || abs(glassR - r) > 0.5f) { glassR = r; glass = RadialGradient(cx, cy, r, intArrayOf(0, 0, Color.argb(60, 0, 0, 0), Color.argb(215, 0, 0, 0)), floatArrayOf(0f, 0.72f, 0.88f, 1f), Shader.TileMode.CLAMP) }
        ink.fill.shader = glass; ink.fill.alpha = 255; c.drawCircle(cx, cy, r, ink.fill); ink.fill.shader = null
        ink.stroke.color = Color.rgb(34, 37, 42); ink.stroke.strokeWidth = 9 * s; c.drawCircle(cx, cy, r + 4 * s, ink.stroke); ink.stroke.color = Color.argb(120, 120, 130, 145); ink.stroke.strokeWidth = 1.2f * s; c.drawArc(RectF(cx - r - 8 * s, cy - r - 8 * s, cx + r + 8 * s, cy + r + 8 * s), 200f, 95f, false, ink.stroke)
        // a breath of reflection on the coated glass
        ink.stroke.color = Color.argb(16, 150, 90, 220); ink.stroke.strokeWidth = r * 0.10f; c.drawArc(RectF(cx - r * 0.86f, cy - r * 0.86f, cx + r * 0.86f, cy + r * 0.86f), 205f, 60f, false, ink.stroke)
        // ---- the reticle: hairs open at the middle, mil marks, the ring of the beam; red after dark
        val lock = g.lock; val col = if (night > 0.5f) Color.rgb(235, 60, 48) else if (lock >= 1f) Color.rgb(70, 235, 120) else Color.rgb(18, 22, 26); val back = Color.argb(if (night > 0.5f) 0 else 90, 255, 255, 255)
        for (p in 0..1) { ink.stroke.color = if (p == 0) back else col; ink.stroke.strokeWidth = (if (p == 0) 2.8f else 1.3f) * s; val o = 20 * s
            c.drawLine(cx - r * 0.9f, cy, cx - o, cy, ink.stroke); c.drawLine(cx + o, cy, cx + r * 0.9f, cy, ink.stroke); c.drawLine(cx, cy + o, cx, cy + r * 0.9f, ink.stroke); c.drawLine(cx, cy - r * 0.55f, cx, cy - o, ink.stroke)
            for (i in 1..9) { val d = o + i * r * 0.082f; val z = (if (i % 5 == 0) 7f else 3.6f) * s; if (d < r * 0.9f) { c.drawLine(cx - d, cy - z, cx - d, cy + z, ink.stroke); c.drawLine(cx + d, cy - z, cx + d, cy + z, ink.stroke); c.drawLine(cx - z, cy + d, cx + z, cy + d, ink.stroke) } } }
        ink.stroke.color = col; ink.stroke.strokeWidth = 1.5f * s; val k = 14 * s * (1f + 0.9f * (1f - lock)); val a0 = (now % 3600L) / 10f * (1f - lock); for (i in 0..3) c.drawArc(RectF(cx - k, cy - k, cx + k, cy + k), a0 + i * 90f + 14f, 62f, false, ink.stroke)
        val dot = 0.75f + 0.25f * sin(now % 100000L / 70f); ink.fill.color = Color.argb((90 * dot).toInt(), 255, 40, 30); c.drawCircle(cx, cy, 5.5f * s, ink.fill); ink.fill.color = Color.argb((235 * dot).toInt(), 255, 60, 45); c.drawCircle(cx, cy, 1.9f * s, ink.fill)
        // the other boats it could measure: small ticks at the rim, where to turn
        // ---- the display, a strip of its own under the lens
        val t = PoliceRun.tracks.firstOrNull { it.id == (if (g.on >= 0) g.on else g.heldId) }; val w = 330 * s; val d = RectF(cx - w / 2, lay.h - lay.margin - 62 * s, cx + w / 2, lay.h - lay.margin * 0.6f); val lit = night > 0.5f
        ink.fill.color = Color.rgb(28, 30, 34); c.drawRoundRect(RectF(d.left - 5 * s, d.top - 5 * s, d.right + 5 * s, d.bottom + 5 * s), 9 * s, 9 * s, ink.fill); ink.fill.color = if (lit) Color.rgb(30, 7, 6) else Color.rgb(150, 166, 138); c.drawRoundRect(d, 5 * s, 5 * s, ink.fill)
        val on = if (lit) Color.rgb(255, 74, 52) else Color.rgb(20, 26, 20); val off = if (lit) Color.argb(26, 255, 74, 52) else Color.argb(26, 20, 26, 20); val show = if (g.on >= 0) g.kmh else g.held; val m = if (g.on >= 0) g.dist else g.heldDist
        val flick = g.on >= 0 && lock < 1f && (now / 60) % 3 == 0L; seg(if (show <= 0f || flick) "   " else "%3d".format(show.roundToInt()), d.left + 14 * s, d.top + 13 * s, 36 * s, on, off); ink.label("km/h", d.left + 100 * s, d.top + 48 * s, 9.5f, on, face = Theme.black)
        seg(if (m <= 0f) "   " else "%3d".format(m.roundToInt()), d.left + 142 * s, d.top + 28 * s, 20 * s, on, off); ink.label("m", d.left + 190 * s, d.top + 48 * s, 9.5f, on, face = Theme.black); ink.label("DIST", d.left + 142 * s, d.top + 17 * s, 7.5f, on, face = Theme.black)
        val st = if (g.on < 0) (if (g.held > 0f) "MEMORIA" else "PUNTA UNA BARCA") else if (lock < 1f) "MISURO..." else "AGGANCIATO"; ink.label(st, d.right - 12 * s, d.top + 17 * s, 9.5f, on, Paint.Align.RIGHT, Theme.black); ink.label("LIM ${t?.limit ?: "--"}", d.right - 12 * s, d.top + 33 * s, 11f, on, Paint.Align.RIGHT, Theme.black)
        for (i in 0 until 5) { val h = (4 + i * 3) * s; ink.fill.color = if (i < g.bars) on else off; c.drawRect(d.right - (52 - i * 8) * s, d.bottom - 7 * s - h, d.right - (47 - i * 8) * s, d.bottom - 7 * s, ink.fill) }
        ink.label("×${if (g.zoom == 0) 3 else if (g.zoom == 1) 6 else 12}", d.left + 142 * s + 62 * s, d.top + 17 * s, 9.5f, on, face = Theme.black)
        if (t != null && lock >= 1f) { val ov = Waterways.over(g.kmh, t.limit); val msg = "${t.name}  ·  ${if (ov > 0f) "+${ov.roundToInt()} km/h oltre il limite" else "nei limiti"}"; val mw = ink.width(msg, 12f, Theme.black) + 24 * s; val q = RectF(cx - mw / 2, cy - r * 0.80f, cx + mw / 2, cy - r * 0.80f + 24 * s); ink.fill.color = Color.argb(185, 6, 10, 16); c.drawRoundRect(q, 12 * s, 12 * s, ink.fill); ink.label(msg, cx, q.top + 16.5f * s, 12f, if (ov > 0f) red else green, Paint.Align.CENTER, Theme.black) }
        // ---- the hands: trigger right, zoom and down left
        fun key(q: RectF, l: String, cl: Int, f: () -> Unit) { ink.fill.color = Color.rgb(30, 33, 38); c.drawRoundRect(q, 16 * s, 16 * s, ink.fill); ink.stroke.color = cl; ink.stroke.strokeWidth = 2 * s; c.drawRoundRect(q, 16 * s, 16 * s, ink.stroke); fit(l, q.centerX(), q.centerY() + 5 * s, q.width() - 12 * s, 14f, cl, Theme.black, Paint.Align.CENTER); scopeHits.add(Hit(RectF(q), f)) }
        val L = lay.margin + 8 * s; val R = lay.w - lay.margin - 8 * s; key(RectF(R - 122 * s, cy - 14 * s, R, cy + 60 * s), "MISURA", if (lock >= 1f) green else Color.rgb(150, 156, 166)) { PoliceRun.tapTrigger = true }
        key(RectF(L, cy - 36 * s, L + 104 * s, cy + 8 * s), "ZOOM", Color.rgb(200, 206, 216)) { PoliceRun.tapZoom = true }; key(RectF(L, cy + 18 * s, L + 104 * s, cy + 62 * s), "ABBASSA", Color.rgb(200, 206, 216)) { PoliceRun.tapScope = true }
        for ((i, q) in PoliceRun.readings.take(4).withIndex()) { val y = lay.margin + (16 + i * 17) * s; ink.label("${q.hour}  ${q.kmh.roundToInt()} km/h  (max ${q.limit})  ${q.name}", R, y, 10f, if (Waterways.over(q.kmh, q.limit) > 0f) red else Theme.TEXT_DIM, Paint.Align.RIGHT) }
    }

    // ---------------------------------------------------------------- alongside
    private fun panel(lay: HudSafe.Layout, r: Pursuit, k: PatrolCheck) {
        if (of !== k) { of = k; tab = 0; sure = null }
        val c = ink.c; val now = System.currentTimeMillis(); val w = min(lay.w - 2 * lay.margin, 690 * s); val h = min(lay.h - 2 * lay.margin, 340 * s); val p = RectF(lay.w / 2 - w / 2, lay.h / 2 - h / 2, lay.w / 2 + w / 2, lay.h / 2 + h / 2)
        ink.panel(p, 18 * s, blue)
        val known = PatrolCheck.Act.DOCUMENTS in k.done; val cz = k.c
        ink.badge(p.left + 26 * s, p.top + 25 * s, 13 * s, blue, "person"); fit(if (known) cz.fullName else "Conducente", p.left + 46 * s, p.top + 22 * s, w * 0.4f, 14f, Theme.TEXT, Theme.black)
        val md = when (cz.mood) { Citizen.Mood.CALM -> "calmo"; Citizen.Mood.FRIENDLY -> "cordiale"; Citizen.Mood.NERVOUS -> "agitato"; Citizen.Mood.ANNOYED -> "seccato"; Citizen.Mood.TIRED -> "stanco"; Citizen.Mood.CHEERFUL -> "allegro" }.let { if (cz.woman) it.removeSuffix("o").let { q -> if (q.endsWith("cordiale")) q else q + (if (it.endsWith("o")) "a" else "") } else it }
        fit("${r.call.title} · ${if (cz.aboard == 1) "da ${if (cz.woman) "sola" else "solo"}" else "in ${cz.aboard}"} · $md${if (k.patience < 0.25f) " · sta perdendo la pazienza" else ""}", p.left + 46 * s, p.top + 36 * s, w * 0.5f, 10f, if (k.patience < 0.25f) gold else Theme.TEXT_DIM)
        // ---- the talk, the last of it at the foot
        val split = p.left + w * 0.45f; val l = RectF(p.left + 12 * s, p.top + 46 * s, split - 6 * s, p.bottom - 12 * s); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(l, 11 * s, 11 * s, ink.fill)
        var y = l.bottom - 9 * s; val sv = c.save(); c.clipRect(l); val z = 10.5f; val bw = l.width() * 0.84f
        for (i in k.log.indices.reversed()) {
            val m = k.log[i]; val rows = wrap(m.text, bw - 16 * s, z, Theme.condensed); val bh = rows.size * 13f * s + 19 * s; val left = !m.you; val wide = max(rows.maxOf { ink.width(it, z, Theme.condensed) }, ink.width(m.who, 8f, Theme.black)) + 16 * s
            val b = if (left) RectF(l.left + 6 * s, y - bh, l.left + 6 * s + wide, y) else RectF(l.right - 6 * s - wide, y - bh, l.right - 6 * s, y); ink.fill.color = if (m.you) Color.argb(200, 32, 84, 170) else if (m.who == "Centrale") Color.argb(200, 60, 66, 40) else Color.argb(200, 46, 54, 66); c.drawRoundRect(b, 9 * s, 9 * s, ink.fill)
            ink.label(m.who.uppercase(), b.left + 8 * s, b.top + 11 * s, 7.5f, Color.argb(190, 255, 255, 255), face = Theme.black); for ((q, t) in rows.withIndex()) ink.label(t, b.left + 8 * s, b.top + (23 + q * 13f) * s, z, Theme.TEXT, face = Theme.condensed)
            y -= bh + 5 * s; if (y < l.top) break
        }
        c.restoreToCount(sv)
        // ---- the tabs
        val x0 = split + 4 * s; val x1 = p.right - 12 * s; val names = listOf("PARLA", "CONTROLLA", "CENTRALE", "CARTE", "DECIDI"); val tw = (x1 - x0 - 4 * 5 * s) / 5
        for ((i, n) in names.withIndex()) chip(RectF(x0 + i * (tw + 5 * s), p.top + 12 * s, x0 + i * (tw + 5 * s) + tw, p.top + 40 * s), n, if (i == 4) gold else blue, tab == i, true, 9.5f) { tab = i; sure = null }
        val a = RectF(x0, p.top + 48 * s, x1, p.bottom - 74 * s)
        when (tab) { 3 -> papers(a, k); 4 -> decide(a, k, now); else -> acts(a, k, tab) }
        // ---- what you have
        val f = RectF(x0, p.bottom - 68 * s, x1, p.bottom - 12 * s); ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(f, 11 * s, 11 * s, ink.fill)
        val d = k.doing
        if (d != null) { ink.label(d.label.uppercase(), f.left + 10 * s, f.top + 20 * s, 10.5f, Theme.TEXT, face = Theme.black); val b = RectF(f.left + 10 * s, f.top + 30 * s, f.right - 10 * s, f.top + 37 * s); ink.fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(b, 4 * s, 4 * s, ink.fill); ink.fill.color = blue; c.drawRoundRect(RectF(b.left, b.top, b.left + max(8 * s, b.width() * (k.doingT / d.takes).coerceIn(0f, 1f)), b.bottom), 4 * s, 4 * s, ink.fill) }
        else { val g = k.findings.sortedByDescending { (it.trouble?.weight ?: 0) * 10 + (if (it.proof) 0 else 5) }.take(3); if (g.isEmpty()) fit("Quello che scopri compare qui", f.left + 10 * s, f.centerY() + 4 * s, f.width() - 20 * s, 10.5f, Theme.TEXT_DIM)
            for ((i, q) in g.withIndex()) { val yy = f.top + (15 + i * 16.5f) * s; ink.fill.color = if (q.trouble != null) red else if (q.proof) green else gold; c.drawCircle(f.left + 13 * s, yy - 3.5f * s, 3.4f * s, ink.fill); fit(q.text, f.left + 22 * s, yy, f.width() - 30 * s, 10.5f, Theme.TEXT) } }
    }
    private fun acts(a: RectF, k: PatrolCheck, group: Int) {
        val l = PatrolCheck.Act.values().filter { it.group == group }; val g = 6 * s; val rows = (l.size + 1) / 2; val h = min(38 * s, (a.height() - g * (rows - 1)) / rows); val w = (a.width() - g) / 2
        for ((i, q) in l.withIndex()) { val r = RectF(a.left + (i % 2) * (w + g), a.top + (i / 2) * (h + g), a.left + (i % 2) * (w + g) + w, a.top + (i / 2) * (h + g) + h); val was = q in k.done; chip(r, if (was) "${q.label} ✓" else q.label, blue, false, k.can(q), 11f) { PoliceRun.tapAct = q } }
        if (group == 2 && PatrolCheck.Act.DOCUMENTS !in k.done) fit("Per cercare la persona servono prima i documenti", a.left, a.bottom - 4 * s, a.width(), 10f, Theme.TEXT_DIM)
    }
    private fun papers(a: RectF, k: PatrolCheck) {
        if (k.papers.isEmpty()) { fit(if (PatrolCheck.Act.DOCUMENTS in k.done) "Non ha documenti con sé" else "Chiedi prima i documenti (CONTROLLA)", a.left, a.top + 22 * s, a.width(), 11f, Theme.TEXT_DIM); return }
        val c = ink.c; val g = 6 * s; val w = (a.width() - g) / 2; val h = (a.height() - g) / 2; val tint = intArrayOf(Color.rgb(170, 120, 60), Color.rgb(196, 92, 120), Color.rgb(70, 130, 90), Color.rgb(46, 92, 168))
        for ((i, p) in k.papers.withIndex()) { val q = RectF(a.left + (i % 2) * (w + g), a.top + (i / 2) * (h + g), a.left + (i % 2) * (w + g) + w, a.top + (i / 2) * (h + g) + h); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(238, 235, 224); c.drawRoundRect(q, 6 * s, 6 * s, ink.fill)
            val sv = c.save(); c.clipRect(q.left, q.top, q.right, q.top + 14 * s); ink.fill.color = tint[i % 4]; c.drawRoundRect(q, 6 * s, 6 * s, ink.fill); c.restoreToCount(sv); fit(p.title, q.left + 7 * s, q.top + 10.5f * s, w - 14 * s, 8f, Color.WHITE, Theme.black)
            val st = min(17 * s, (q.height() - 17 * s) / p.rows.size); for ((j, r) in p.rows.withIndex()) { val y = q.top + 17 * s + st * j + st * 0.72f; val lw = ink.width(r.first, 7.5f) + 8 * s; ink.label(r.first, q.left + 7 * s, y, 7.5f, Color.rgb(120, 116, 104)); fit(r.second, q.right - 7 * s, y, w - 14 * s - lw, 10f, Color.rgb(26, 30, 40), Theme.condensedBold, Paint.Align.RIGHT) } }
    }
    private fun decide(a: RectF, k: PatrolCheck, now: Long) {
        val l = PatrolCheck.Verdict.values(); val g = 6 * s; val h = min(38 * s, (a.height() - g * 2 - 18 * s) / 3); val w = (a.width() - g) / 2; if (sure != null && now - sureAt > 3500L) sure = null
        for ((i, v) in l.withIndex()) { val r = RectF(a.left + (i % 2) * (w + g), a.top + (i / 2) * (h + g), a.left + (i % 2) * (w + g) + w, a.top + (i / 2) * (h + g) + h); val ok = k.allowed(v); val col = when (v) { PatrolCheck.Verdict.RELEASE -> green; PatrolCheck.Verdict.WARN, PatrolCheck.Verdict.FINE -> gold; else -> red }
            chip(r, if (sure == v) "SEI SICURO?" else v.label, col, sure == v || ok && v == PatrolCheck.Verdict.RELEASE, k.doing == null, 11f) { if (sure == v || v.ordinal <= 2 && ok) { PoliceRun.tapVerdict = v; sure = null } else { sure = v; sureAt = now } } }
        val p = k.proofs; fit(if (p.isEmpty()) (if (k.overBy > 0f) "In mano hai solo la velocità misurata" else "Non hai prove di niente: si lascia andare") else "Prove: " + p.joinToString { it.label.lowercase() }, a.left, a.bottom - 3 * s, a.width(), 10f, Theme.TEXT_DIM)
    }
}
