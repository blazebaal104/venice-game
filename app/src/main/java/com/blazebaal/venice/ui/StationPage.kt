// Inside a police station: the left thumb walks, the right one looks, one button does what is in front of you (jobs/StationVisit says what). Nothing else is
// on the picture but the way out, the map of the rooms, and the words of whoever is talking. Everything keeps clear of the camera's hole.
package com.blazebaal.venice.ui

import com.blazebaal.venice.render.CityCams
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.StationPlan
import com.blazebaal.venice.jobs.StationVisit
import kotlin.math.*

class StationPage(private val ctx: Context, private val ink: Ink, private val gui: Gui, private val host: android.view.View) {
    private val dp = ink.baseDp; private val exit = RectF(); private val map = RectF(); private val doIt = RectF(); private var w = 0f; private var h = 0f
    private val duty = DutyPage(ink, gui); private val signs = RectF(); @Volatile private var signsOpen = false; private val signKeys = java.util.concurrent.CopyOnWriteArrayList<Pair<RectF, com.blazebaal.venice.core.StationMates.Sign>>()
    private var walkId = -1; private var wx = 0f; private var wy = 0f; private var kx = 0f; private var ky = 0f; private var lookId = -1; private var lx = 0f; private var ly = 0f; private var dx0 = 0f; private var dy0 = 0f; private var t0 = 0L; private var moved = false
    private var press = 0; private var cuts: List<FloatArray> = emptyList(); private var prints: Bitmap? = null; private var sheets: Map<String, FloatArray> = emptyMap(); private var shown = 0f; private var lastNs = 0L
    fun opened() { drop(); shown = 0f; cuts = try { host.rootWindowInsets?.displayCutout?.boundingRects?.map { floatArrayOf(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) } ?: emptyList() } catch (e: Throwable) { emptyList() } }
    private fun drop() { walkId = -1; lookId = -1; press = 0; StationVisit.ahead = 0f; StationVisit.left = 0f }
    fun back() { if (StationVisit.card == StationVisit.Card.SCREEN && CityCams.pick >= 0) { CityCams.pick = -1; Audio.ui(true) } else if (StationVisit.card == StationVisit.Card.SCREEN && com.blazebaal.venice.jobs.Duty.on) { StationVisit.card = StationVisit.Card.DUTY; Audio.ui(true) } else if (StationVisit.card != StationVisit.Card.NONE) { StationVisit.card = StationVisit.Card.NONE; Audio.ui(true) } else StationVisit.tapExit = true }

    fun touch(e: MotionEvent): Boolean {
        if (StationVisit.card != StationVisit.Card.NONE) { if (walkId >= 0 || lookId >= 0) drop(); if (camTouch(e)) return true; if (StationVisit.card == StationVisit.Card.DUTY && duty.touch(e, w, h)) return true; gui.touch(e); return true }
        val i = e.actionIndex; val r = 62 * dp
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val x = e.getX(i); val y = e.getY(i); val id = e.getPointerId(i)
                if (hit(exit, x, y)) { Audio.ui(true); StationVisit.tapExit = true } else if (hit(map, x, y)) { Audio.ui(); StationVisit.card = StationVisit.Card.MAP; drop() }
                else if (hit(signs, x, y)) { Audio.ui(); signsOpen = !signsOpen } else if (signsOpen && signKeys.any { it.first.contains(x, y) }) { Audio.ui(); StationVisit.wantSign = signKeys.first { it.first.contains(x, y) }.second; signsOpen = false }
                else if (StationVisit.aim != null && hit(doIt, x, y)) { Audio.ui(); StationVisit.tapDo = true }
                else if (x < w * 0.44f && walkId < 0) { walkId = id; wx = x; wy = y; kx = x; ky = y }
                else if (lookId < 0) { lookId = id; lx = x; ly = y; dx0 = x; dy0 = y; t0 = e.eventTime; moved = false } }
            MotionEvent.ACTION_MOVE -> { for (k in 0 until e.pointerCount) { val x = e.getX(k); val y = e.getY(k)
                if (e.getPointerId(k) == walkId) { val dx = x - wx; val dy = y - wy; val d = hypot(dx, dy); val m = if (d > r) r / d else 1f; kx = wx + dx * m; ky = wy + dy * m; if (d > r * 1.35f) { wx = x - dx / d * r * 1.35f; wy = y - dy / d * r * 1.35f }
                    val a = (hypot(kx - wx, ky - wy) / r - 0.10f).coerceIn(0f, 0.9f) / 0.9f; val q = max(1f, hypot(kx - wx, ky - wy)); StationVisit.ahead = -(ky - wy) / q * a; StationVisit.left = -(kx - wx) / q * a }
                if (e.getPointerId(k) == lookId) { val s = 2.7f / h * (0.4f + Settings.cameraSensitivity * 0.6f); StationVisit.turn(-(x - lx) * s, -(y - ly) * s * 0.8f); lx = x; ly = y; if (hypot(x - dx0, y - dy0) > 9 * dp) moved = true } } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> { val id = e.getPointerId(i); if (id == walkId) { walkId = -1; StationVisit.ahead = 0f; StationVisit.left = 0f }; if (id == lookId) { if (!moved && e.eventTime - t0 < 260 && StationVisit.aim != null) StationVisit.tapDo = true; lookId = -1 } }
            MotionEvent.ACTION_CANCEL -> drop()
        }
        return true
    }
    // ---- a camera alone on the screen: a finger turns it, two bring it nearer
    private var camX = 0f; private var camY = 0f; private var camGap = 0f; private var camMoved = false
    private fun camTouch(e: MotionEvent): Boolean {
        val k = CityCams.pick; if (StationVisit.card != StationVisit.Card.SCREEN || StationVisit.wall != 1 || k !in 0..5) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { camX = e.x; camY = e.y; camMoved = false; camGap = 0f }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount >= 2) { camGap = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); camMoved = true }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount >= 2 && camGap > 0f) { val g = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); if (g > 10f) { CityCams.zoom(k, g / camGap); camGap = g } }
                else if (camGap == 0f) { if (!camMoved && hypot(e.x - camX, e.y - camY) > 12 * dp) { camMoved = true; camX = e.x; camY = e.y }; if (camMoved) { CityCams.turn(k, (e.x - camX) / h * 0.9f, (e.y - camY) / h * 0.9f); camX = e.x; camY = e.y } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (camMoved) { camMoved = false; camGap = 0f; val c = MotionEvent.obtain(e); c.action = MotionEvent.ACTION_CANCEL; gui.touch(c); c.recycle(); return true }
        }
        return camMoved
    }
    private fun hit(q: RectF, x: Float, y: Float) = x > q.left - 8 * dp && x < q.right + 8 * dp && y > q.top - 8 * dp && y < q.bottom + 8 * dp

    fun draw(c: Canvas, W: Float, H: Float) {
        w = W; h = H; ink.dp = dp; val now = System.nanoTime(); val dt = ((now - lastNs) / 1e9f).coerceIn(0f, 0.1f); lastNs = now; val m = 16 * dp; shown += ((if (StationVisit.inside && StationVisit.black() < 0.5f) 1f else 0f) - shown) * (1f - exp(-dt * 8f)); if (shown < 0.02f) return
        val a = (shown * 255).toInt(); val s = c.saveLayerAlpha(0f, 0f, W, H, a)
        // the two small keys in the corner on the left, past the hole of the camera
        if (StationVisit.card == StationVisit.Card.SCREEN && StationVisit.wall == 1 || StationVisit.card == StationVisit.Card.DUTY) { exit.setEmpty(); map.setEmpty() }
        else { exit.set(m, m, m + 74 * dp, m + 34 * dp); shift(exit); key(c, exit, "ESCI"); map.set(exit.right + 8 * dp, m, exit.right + 90 * dp, m + 34 * dp); shift(map); key(c, map, "MAPPA") }
        if (StationVisit.card == StationVisit.Card.NONE) {
            // the walking thumb: only a faint ring where it rests, when it isn't there
            val r = 62 * dp; val on = walkId >= 0; val x = if (on) wx else m + r + 26 * dp; val y = if (on) wy else H - m - r - 6 * dp
            ink.stroke.color = Color.argb(if (on) 120 else 60, 255, 255, 255); ink.stroke.strokeWidth = 1.6f * dp; c.drawCircle(x, y, r, ink.stroke); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(if (on) 150 else 70, 255, 255, 255); c.drawCircle(if (on) kx else x, if (on) ky else y, 22 * dp, ink.fill)
            StationVisit.aim?.let { q -> val tw = max(112 * dp, ink.width(q.label, 15f) + 40 * dp); doIt.set(W - m - tw, H * 0.60f, W - m, H * 0.60f + 50 * dp); shift(doIt); ink.fill.color = Color.argb(232, 255, 199, 44); c.drawRoundRect(doIt, 25 * dp, 25 * dp, ink.fill); ink.label(q.label, doIt.centerX(), doIt.centerY() + 5.4f * dp, 15f, Color.rgb(28, 24, 12), Paint.Align.CENTER)
                ink.fill.color = Color.argb(150, 255, 255, 255); c.drawCircle(W / 2f, H / 2f, 2.4f * dp, ink.fill) }
        }
        // the other players: a name over each head, and what they say with their hands
        if (StationVisit.card == StationVisit.Card.NONE) for (q in StationVisit.heads) { val t = q.name; val tw = ink.width(t, 12f) + 18 * dp; val x = (q.x * W).coerceIn(tw / 2, W - tw / 2); val y = (q.y * H).coerceIn(44 * dp, H - 30 * dp); ink.glass(RectF(x - tw / 2, y - 20 * dp, x + tw / 2, y), 9 * dp, Color.argb(150, 10, 14, 20)); ink.label(t, x, y - 6 * dp, 12f, Theme.TEXT, Paint.Align.CENTER)
            if (q.word.isNotEmpty()) { val ww = ink.width(q.word, 14f) + 22 * dp; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(235, 246, 248, 252); c.drawRoundRect(RectF(x - ww / 2, y - 52 * dp, x + ww / 2, y - 25 * dp), 12 * dp, 12 * dp, ink.fill); ink.label(q.word, x, y - 33 * dp, 14f, Color.rgb(20, 30, 46), Paint.Align.CENTER) } }
        // gestures: a small key opens them
        if (StationVisit.card == StationVisit.Card.NONE) { signs.set(map.right + 8 * dp, map.top, map.right + 82 * dp, map.bottom); shift(signs); key(c, signs, "GESTI"); signKeys.clear(); if (signsOpen) for ((i, g) in com.blazebaal.venice.core.StationMates.Sign.values().withIndex()) { val r = RectF(m + (i % 4) * 104 * dp, m + 44 * dp + (i / 4) * 42 * dp, m + (i % 4) * 104 * dp + 98 * dp, m + 80 * dp + (i / 4) * 42 * dp); shift(r); key(c, r, g.label); signKeys.add(r to g) } } else { signs.setEmpty(); signsOpen = false }
        // words: who speaks, or a note; low in the middle, over neither thumb
        val l = StationVisit.line; val note = StationVisit.noteNow; val text = l?.text ?: note
        if (text.isNotEmpty() && StationVisit.card != StationVisit.Card.MAP && StationVisit.card != StationVisit.Card.BOARD && StationVisit.card != StationVisit.Card.SCREEN && StationVisit.card != StationVisit.Card.DUTY && StationVisit.card != StationVisit.Card.FILE) { val lines = wrap(text, W * 0.42f, 14.5f); val bw = lines.maxOf { ink.width(it, 14.5f, Theme.condensed) } + 28 * dp; val top = if (l != null) 16 * dp else 0f; val bh = lines.size * 19 * dp + top + 14 * dp; val y1 = if (StationVisit.card == StationVisit.Card.TALK) { val k = StationVisit.choices.size; H - m - (if (k > 4) (k + 1) / 2 else k) * 55 * dp - 6 * dp } else H - m; val b = RectF(W / 2f - bw / 2f, y1 - bh, W / 2f + bw / 2f, y1); shift(b)
            ink.fill.color = Color.argb(168, 8, 14, 24); c.drawRoundRect(b, 9 * dp, 9 * dp, ink.fill); if (l != null) ink.label(l.who.uppercase(), b.centerX(), b.top + 17 * dp, 10.5f, Theme.YELLOW, Paint.Align.CENTER, spacing = 0.1f); for ((i, t) in lines.withIndex()) ink.label(t, b.centerX(), b.top + top + (21 + i * 19) * dp, 14.5f, Theme.TEXT, Paint.Align.CENTER, face = Theme.condensed) }
        when (StationVisit.card) { StationVisit.Card.MAP -> plan(c, W, H, m); StationVisit.Card.BOARD -> board(c, W, H, m); StationVisit.Card.SCREEN -> { screen(c, W, H); if (StationVisit.wall == 1) duty.strip(c, W, H) }; StationVisit.Card.DUTY -> duty.draw(c, W, H); StationVisit.Card.FILE -> file(c, W, H); StationVisit.Card.TALK -> talk(c, W, H, m); else -> {} }
        c.restoreToCount(s)
    }
    private fun shift(q: RectF) { val d = HudSafe.shiftX(q.left, q.top, q.right, q.bottom, cuts, w, 6 * dp); q.offset(d, 0f) }
    private fun key(c: Canvas, q: RectF, t: String) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 10, 20, 34); c.drawRoundRect(q, 17 * dp, 17 * dp, ink.fill); ink.label(t, q.centerX(), q.centerY() + 4.2f * dp, 12f, Theme.TEXT, Paint.Align.CENTER) }
    private fun wrap(t: String, mw: Float, size: Float): List<String> { val o = ArrayList<String>(); var l = ""; for (q in t.split(' ')) { val n = if (l.isEmpty()) q else "$l $q"; if (ink.width(n, size, Theme.condensed) > mw && l.isNotEmpty()) { o.add(l); l = q } else l = n }; if (l.isNotEmpty()) o.add(l); return o }
    private fun close(c: Canvas, b: RectF): Boolean { val q = RectF(b.right - 84 * dp, b.top + 10 * dp, b.right - 12 * dp, b.top + 42 * dp); key(c, q, "CHIUDI"); if (gui.tapped(q) || (gui.tappedAnywhere()?.let { !b.contains(it.x, it.y) } == true)) { Audio.ui(true); StationVisit.card = StationVisit.Card.NONE; return true }; return false }
    private fun sheetOf(c: Canvas, b: RectF) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(120, 0, 0, 0); c.drawRect(0f, 0f, w, h, ink.fill); ink.fill.color = Color.argb(238, 12, 26, 46); c.drawRoundRect(b, 16 * dp, 16 * dp, ink.fill) }

    // ---- what to say
    private fun talk(c: Canvas, W: Float, H: Float, m: Float) {
        val l = StationVisit.choices; if (l.isEmpty()) return; val two = l.size > 4; val cw = if (two) W * 0.36f else W * 0.40f; val rh = 48 * dp; val rows = if (two) (l.size + 1) / 2 else l.size; val th = rows * (rh + 7 * dp); val y0 = H - m - th
        for ((i, q) in l.withIndex()) { val col = if (two) i % 2 else 0; val row = if (two) i / 2 else i; val x = if (two) W / 2f - cw - 4 * dp + col * (cw + 8 * dp) else W / 2f - cw / 2f; val r = RectF(x, y0 + row * (rh + 7 * dp), x + cw, y0 + row * (rh + 7 * dp) + rh)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(224, 14, 32, 58); c.drawRoundRect(r, 12 * dp, 12 * dp, ink.fill); ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = dp; c.drawRoundRect(r, 12 * dp, 12 * dp, ink.stroke)
            var z = 15f; while (z > 11f && ink.width(q.label, z) > cw - 28 * dp) z -= 0.5f; ink.label(q.label, r.left + 14 * dp, r.top + (if (q.sub.isEmpty()) 29 else 21) * dp, z); if (q.sub.isNotEmpty()) { var u = 11.5f; while (u > 8.5f && ink.width(q.sub, u, Theme.condensed) > cw - 28 * dp) u -= 0.5f; ink.label(q.sub, r.left + 14 * dp, r.top + 38 * dp, u, Theme.TEXT_DIM, face = Theme.condensed) }
            if (gui.tapped(r)) { Audio.ui(); q.act(); return } }
    }
    // ---- the rooms, and straight to one of them
    private fun plan(c: Canvas, W: Float, H: Float, m: Float) {
        val p = StationVisit.plan ?: return; val b = RectF(W * 0.12f, H * 0.10f, W * 0.88f, H * 0.90f); shift(b); sheetOf(c, b); if (close(c, b)) return; ink.label(StationVisit.site?.name ?: "", b.left + 20 * dp, b.top + 32 * dp, 17f)
        val x0 = p.rooms.minOf { it.x0 }; val x1 = p.rooms.maxOf { it.x1 }; val y0 = p.rooms.minOf { it.y0 }; val y1 = p.rooms.maxOf { it.y1 }; val k = min((b.width() - 44 * dp) / (x1 - x0), (b.height() - 92 * dp) / (y1 - y0)); val ox = b.centerX() - (x0 + x1) / 2f * k; val oy = b.top + 56 * dp + (b.height() - 86 * dp) / 2f + (y0 + y1) / 2f * k
        for (r in p.rooms) { val q = RectF(ox + r.x0 * k, oy - r.y1 * k, ox + r.x1 * k, oy - r.y0 * k); ink.fill.style = Paint.Style.FILL; val here = StationVisit.you.room === r; ink.fill.color = if (here) Color.rgb(40, 92, 140) else Color.rgb(28, 56, 90); c.drawRect(q, ink.fill); ink.stroke.color = Color.argb(190, 210, 226, 244); ink.stroke.strokeWidth = 1.6f * dp; c.drawRect(q, ink.stroke); val n = nameOf(r.name); var z = 13f; while (z > 8f && ink.width(n, z) > q.width() - 8 * dp) z -= 0.5f; ink.label(n, q.centerX(), q.centerY() + 4 * dp, z, Theme.TEXT, Paint.Align.CENTER)
            val t = RectF(q.left, min(q.top, q.centerY() - 22 * dp), q.right, max(q.bottom, q.centerY() + 22 * dp)); if (gui.tapped(t)) { Audio.ui(); StationVisit.goRoom = r.name; return } }
        for (d in p.doors) { ink.fill.color = if (d.locked) Theme.RED else Theme.YELLOW; c.drawCircle(ox + d.mx * k, oy - d.my * k, 3 * dp, ink.fill); if (d.locked) ink.label(nameOf(d.to), ox + d.mx * k, oy - d.my * k + (if (d.my > (p.rooms.last().cy)) -9 else 17) * dp, 10f, Theme.TEXT_DIM, Paint.Align.CENTER, face = Theme.condensed) }
        val y = StationVisit.you; val px = ox + y.x * k; val py = oy - y.y * k; val ph = ink.path; ph.reset(); val ca = cos(y.yaw); val sa = -sin(y.yaw); ph.moveTo(px + ca * 10 * dp, py + sa * 10 * dp); ph.lineTo(px - ca * 6 * dp - sa * 6 * dp, py - sa * 6 * dp + ca * 6 * dp); ph.lineTo(px - ca * 6 * dp + sa * 6 * dp, py - sa * 6 * dp - ca * 6 * dp); ph.close(); ink.fill.color = Color.WHITE; c.drawPath(ph, ink.fill)
        ink.label("Tocca una stanza per andarci. In rosso: chiusa a chiave.", b.centerX(), b.bottom - 14 * dp, 11.5f, Theme.TEXT_DIM, Paint.Align.CENTER, face = Theme.condensed)
    }
    // ---- your own file: the service and the cases closed, or the honours
    private var from = 0
    private fun file(c: Canvas, W: Float, H: Float) {
        val b = RectF(W * 0.10f, H * 0.06f, W * 0.90f, H * 0.94f); shift(b); sheetOf(c, b); val x = b.left + 20 * dp; val book = com.blazebaal.venice.jobs.Cases.book.cases.reversed(); val q = com.blazebaal.venice.jobs.Cases.record(); val hon = com.blazebaal.venice.core.Honours.ALL
        for ((i, t) in listOf("FASCICOLO", "ONORIFICENZE").withIndex()) { val k = RectF(x + i * 150 * dp, b.top + 12 * dp, x + i * 150 * dp + 142 * dp, b.top + 44 * dp); ink.fill.style = Paint.Style.FILL; ink.fill.color = if (StationVisit.file == i) Theme.ACCENT_DK else Color.argb(150, 10, 20, 34); c.drawRoundRect(k, 16 * dp, 16 * dp, ink.fill); ink.label(t, k.centerX(), k.centerY() + 4.4f * dp, 12.5f, Theme.TEXT, Paint.Align.CENTER); if (StationVisit.file != i && gui.tapped(k)) { Audio.ui(); StationVisit.file = i; return } }
        val top = b.top + 60 * dp; val bot = b.bottom - 14 * dp
        if (StationVisit.file == 0) {
            val cw = b.width() * 0.30f; val rows = listOf("Turni" to "${q.shifts}", "Interventi" to "${q.tasks}", "Guadagnati" to "€ ${com.blazebaal.venice.jobs.JobStats.euro(q.earned)}", "Reputazione" to String.format(java.util.Locale.ITALY, "%.1f su 5", q.standing), "Portati in stazione" to "${q.cases}", "Hanno confessato" to "${q.told}"); val rh = min(38 * dp, (bot - top) / rows.size)
            for ((i, z) in rows.withIndex()) { val y = top + i * rh; ink.label(z.first, x, y + 13 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed); ink.label(z.second, x, y + 31 * dp, 17f) }
            val lx = x + cw; val right = b.right - 16 * dp; val h = 42 * dp; val n = max(1, ((bot - top) / h).toInt()); if (from >= book.size) from = 0
            if (book.isEmpty()) ink.label("Ancora nessun caso. Porta qualcuno in stazione e lo trovi qui.", lx, top + 24 * dp, 13f, Theme.TEXT_DIM, face = Theme.condensed)
            for (i in 0 until min(n, book.size - from)) { val k = book[from + i]; val y = top + i * h; val g = RectF(lx, y, right, y + h - 5 * dp); ink.fill.color = Color.rgb(20, 46, 78); c.drawRoundRect(g, 9 * dp, 9 * dp, ink.fill); ink.label("${k.n}", g.left + 12 * dp, g.centerY() + 5 * dp, 14f, Theme.YELLOW); ink.label("${k.title}  ·  ${k.name}", g.left + 44 * dp, g.top + 16 * dp, 13f)
                ink.label(listOfNotNull(java.text.SimpleDateFormat("d MMM", java.util.Locale.ITALY).format(java.util.Date(k.at)), if (k.cuffed) "arrestato" else "denunciato", k.goods?.let { it.label.lowercase() + if (k.back) " (restituito)" else "" }, when (k.told) { 2 -> "ha confessato"; 1 -> "ha parlato in parte"; 0 -> "non parla"; else -> null }).joinToString("  ·  "), g.left + 44 * dp, g.top + 31 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed) }
            if (book.size > n) { val k = RectF(b.right - 196 * dp, b.top + 10 * dp, b.right - 92 * dp, b.top + 42 * dp); key(c, k, "ALTRI ${from + 1}-${min(book.size, from + n)}/${book.size}"); if (gui.tapped(k)) { Audio.ui(); from = if (from + n >= book.size) 0 else from + n; return } }
        } else { val cols = 3; val rh = (bot - top) / 3f; val cw = (b.width() - 40 * dp) / cols
            for ((i, z) in hon.withIndex()) { val g = RectF(x + i % cols * cw, top + i / cols * rh, x + (i % cols + 1) * cw - 8 * dp, top + (i / cols + 1) * rh - 8 * dp); val on = z.has(q); ink.fill.color = if (on) Color.rgb(60, 52, 24) else Color.rgb(16, 34, 58); c.drawRoundRect(g, 10 * dp, 10 * dp, ink.fill); ink.fill.color = if (on) Theme.YELLOW else Color.rgb(50, 66, 88); c.drawCircle(g.left + 22 * dp, g.centerY(), 11 * dp, ink.fill)
                var u = 13f; while (u > 9f && ink.width(z.name, u) > g.width() - 50 * dp) u -= 0.5f; ink.label(z.name, g.left + 42 * dp, g.centerY() - 2 * dp, u, if (on) Theme.TEXT else Theme.TEXT_DIM); ink.label(if (on) "ottenuta" else z.how, g.left + 42 * dp, g.centerY() + 15 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed) } }
        close(c, b)
    }
    // ---- the control room's wall, large: the lagoon, or the cameras (a tap: the next one)
    private fun screen(c: Canvas, W: Float, H: Float) {
        if (StationVisit.wall == 1) { cams(c, W, H); return }; val b = com.blazebaal.venice.render.StationScreens.map; val h = H * 0.86f; val bw = min(W * 0.80f, h * 1024f / 576f); val r = RectF(W / 2f - bw / 2f, H / 2f - bw * 288f / 1024f, W / 2f + bw / 2f, H / 2f + bw * 288f / 1024f); shift(r)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(190, 0, 0, 0); c.drawRect(0f, 0f, W, H, ink.fill); if (b != null) c.drawBitmap(b, Rect(0, 0, b.width, b.height), r, ink.bmp)
        val q = RectF(r.right + 8 * dp, r.top, r.right + 84 * dp, r.top + 34 * dp); if (q.right > W - 6 * dp) q.offset(W - 6 * dp - q.right, 0f); key(c, q, "CHIUDI")
        if (gui.tapped(q)) { Audio.ui(true); StationVisit.card = StationVisit.Card.NONE; return }
        // what you tapped, in words, under the lagoon's own head
        val sel = StationVisit.picked; if (sel.isNotEmpty()) { val W0 = com.blazebaal.venice.jobs.StationWatch; val S0 = com.blazebaal.venice.render.StationScreens
            val t = W0.dots.firstOrNull { S0.key(it) == sel }?.more ?: W0.calls.firstOrNull { S0.key(it) == sel }?.let { k -> "${k.label} · ${k.place} · " + listOf("nessuno ci sta andando", "${k.by} in arrivo", "${k.by} sul posto", "è tua")[k.state] + " · da ${if (k.secs < 60f) "meno di un minuto" else "${(k.secs / 60f).toInt()} min"}" }
            if (t == null) StationVisit.picked = "" else { val tw = min(r.width() - 24 * dp, ink.width(t, 14f) + 28 * dp); val q = RectF(r.centerX() - tw / 2f, r.top + 40 * dp, r.centerX() + tw / 2f, r.top + 70 * dp); ink.fill.color = Color.argb(236, 8, 18, 34); c.drawRoundRect(q, 15 * dp, 15 * dp, ink.fill); ink.label(t, q.centerX(), q.centerY() + 5 * dp, 14f, Theme.TEXT, Paint.Align.CENTER) } }
        gui.tappedAnywhere()?.let { if (!r.contains(it.x, it.y)) { Audio.ui(true); StationVisit.picked = ""; StationVisit.card = StationVisit.Card.NONE } else { val k = com.blazebaal.venice.render.StationScreens.hit((it.x - r.left) / r.width() * 1024f, (it.y - r.top) / r.height() * 576f); if (k != StationVisit.picked) Audio.ui(); StationVisit.picked = k } }
    }
    /** the cameras: the pictures are the renderer's (render/CityCams.full), here is what is written over them and where you tap */
    private fun cams(c: Canvas, W: Float, H: Float) {
        val a = 1024f / 576f; val w = min(W, H * a); val h = w / a; val r = RectF((W - w) / 2f, (H - h) / 2f, (W + w) / 2f, (H + h) / 2f); val k = CityCams.pick
        fun out() { Audio.ui(true); CityCams.follow = -1; CityCams.pick = -1; StationVisit.card = StationVisit.Card.NONE }
        val x = RectF(W - 92 * dp, H - 46 * dp, W - 10 * dp, H - 10 * dp)
        if (k < 0) {
            key(c, x, "CHIUDI"); if (gui.tapped(x)) { out(); return }
            ink.label("Tocca una telecamera per ingrandirla", W / 2f, H - 12 * dp, 11.5f, Theme.TEXT_DIM, Paint.Align.CENTER, face = Theme.condensed)
            gui.tappedAnywhere()?.let { t -> for (i in 0..5) { val q = CityCams.cell(i, CityCams.big); if (RectF(r.left + q[0] / 1024f * w, r.top + q[1] / 576f * h, r.left + q[2] / 1024f * w, r.top + q[3] / 576f * h).contains(t.x, t.y)) { Audio.ui(); CityCams.pick = i } } }; return
        }
        val hr = com.blazebaal.venice.render.DayCycle.hour; val now = System.currentTimeMillis(); val m = 22 * dp
        ink.label("CAM ${k + 1}  ${CityCams.ALL[k].name}", r.left + m, r.top + 30 * dp, 17f, face = Theme.condensed); ink.label("%02d:%02d:%02d".format(hr.toInt() % 24, ((hr % 1f) * 60f).toInt(), now / 1000L % 60L), r.right - m, r.top + 30 * dp, 17f, align = Paint.Align.RIGHT, face = Theme.condensed)
        if (now / 600L % 2L == 0L) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(240, 50, 44); c.drawCircle(r.left + m + 5 * dp, r.top + 45 * dp, 5 * dp, ink.fill) }; ink.label("REC", r.left + m + 15 * dp, r.top + 50 * dp, 13f, face = Theme.condensed)
        val all = RectF(x.left - 92 * dp, x.top, x.left - 10 * dp, x.bottom); val nx = RectF(all.left - 60 * dp, x.top, all.left - 10 * dp, x.bottom); val pv = RectF(nx.left - 60 * dp, x.top, nx.left - 10 * dp, x.bottom)
        key(c, x, "CHIUDI"); key(c, all, "TUTTE"); key(c, nx, ">"); key(c, pv, "<")
        // nearer and further, as it hung; whoever is in the picture can be followed with a tap
        val zp = RectF(r.right - m - 44 * dp, r.top + 54 * dp, r.right - m, r.top + 94 * dp); val zm = RectF(zp.left, zp.bottom + 8 * dp, zp.right, zp.bottom + 48 * dp); val zr = RectF(zp.left, zm.bottom + 8 * dp, zp.right, zm.bottom + 48 * dp); key(c, zp, "+"); key(c, zm, "−"); key(c, zr, "RESET")
        ink.label("%.1f×".format(CityCams.aim[k][2]), zp.left - 10 * dp, zp.centerY() + 5 * dp, 13f, Theme.TEXT, Paint.Align.RIGHT, face = Theme.condensed)
        val fol = CityCams.follow; val tg = CityCams.inView; ink.label(if (fol >= 0) "Segue ${tg.firstOrNull { it.first == fol }?.second ?: "il bersaglio"}: le pattuglie lo vedono sulla mappa" else if (tg.isEmpty()) "Trascina per girare, due dita per avvicinare" else "Tocca un riquadro per seguirlo e segnalarlo", r.left + m, r.bottom - 16 * dp, 12f, Theme.TEXT, face = Theme.condensed)
        if (gui.tapped(zp)) { Audio.ui(); CityCams.zoom(k, 1.4f); return }; if (gui.tapped(zm)) { Audio.ui(); CityCams.zoom(k, 1f / 1.4f); return }; if (gui.tapped(zr)) { Audio.ui(); CityCams.follow = -1; CityCams.aim[k].let { it[0] = 0f; it[1] = 0f; it[2] = 1f }; return }
        for ((id, _, b) in tg) { val q = RectF(r.left + b[0] * w - 14 * dp, r.bottom - b[3] * h - 26 * dp, r.left + b[2] * w + 14 * dp, r.bottom - b[1] * h + 14 * dp); if (gui.tapped(q)) { Audio.ui(); if (id >= CityCams.NPC) com.blazebaal.venice.jobs.Duty.spotted(id - CityCams.NPC, CityCams.ALL[k].x + cos(CityCams.ALL[k].yaw) * 60f, CityCams.ALL[k].y + sin(CityCams.ALL[k].yaw) * 60f) else CityCams.follow = if (fol == id) -1 else id; return } }
        if (gui.tapped(x)) out() else if (gui.tapped(all)) { Audio.ui(true); CityCams.pick = -1 } else if (gui.tapped(nx)) { Audio.ui(); CityCams.follow = -1; CityCams.pick = (k + 1) % 6 } else if (gui.tapped(pv)) { Audio.ui(); CityCams.follow = -1; CityCams.pick = (k + 5) % 6 }
    }
    // ---- the notice board, sheet by sheet
    private var at = 0
    private fun board(c: Canvas, W: Float, H: Float, m: Float) {
        val of = StationVisit.sheets ?: SHEETS
        if (prints == null) try { prints = ctx.assets.open("jobs/station/prints.jpg").use { BitmapFactory.decodeStream(it) }; sheets = ctx.assets.open("jobs/station/prints.txt").bufferedReader().readLines().mapNotNull { l -> val p = l.split(' '); if (p.size < 5) null else p[0] to FloatArray(4) { p[1 + it].toFloat() } }.toMap() } catch (e: Throwable) { android.util.Log.e("Venice", "prints", e) }
        val b = RectF(W * 0.08f, H * 0.06f, W * 0.92f, H * 0.94f); shift(b); sheetOf(c, b); ink.label("BACHECA", b.left + 20 * dp, b.top + 32 * dp, 17f); val pic = prints; val n = of.size; val hh = b.height() - 78 * dp; val gap = 14 * dp
        if (pic != null) for (k in if (n > 1) -1..1 else 0..0) { val q = sheets[of[Math.floorMod(at + k, n)]] ?: continue; val z = if (k == 0) 1f else 0.72f; val sh = hh * z; val sw = sh * (q[2] - q[0]) * pic.width / ((q[3] - q[1]) * pic.height); val cx = b.centerX() + k * (hh * 0.62f + gap); val r = RectF(cx - sw / 2f, b.top + 52 * dp + (hh - sh) / 2f, cx + sw / 2f, b.top + 52 * dp + (hh + sh) / 2f); ink.bmp.alpha = if (k == 0) 255 else 120; c.drawBitmap(pic, Rect((q[0] * pic.width).toInt(), (q[1] * pic.height).toInt(), (q[2] * pic.width).toInt(), (q[3] * pic.height).toInt()), r, ink.bmp); ink.bmp.alpha = 255; if (k != 0 && gui.tapped(r)) { Audio.ui(); at += k; return } }
        ink.label("${Math.floorMod(at, n) + 1} / $n", b.centerX(), b.bottom - 10 * dp, 11f, Theme.TEXT_DIM, Paint.Align.CENTER, face = Theme.condensed); close(c, b)
    }
    fun drop(all: Boolean) { if (all) { prints?.recycle(); prints = null } }
    private fun nameOf(n: String) = (if (n == "hall" && StationVisit.id != "hq") NAMES["corte"] else NAMES[n]) ?: n
    companion object { private val SHEETS = listOf("n_gatto", "n_limiti", "n_orari", "n_ordin", "n_oggetti", "n_marea", "n_turni", "giornale", "poster_piano", "poster_nodi")
        val NAMES = mapOf("lobby" to "Ingresso", "hall" to "Ufficio", "corte" to "Corte", "scala" to "Scala", "reperti" to "Reperti", "operativa" to "Centrale", "spogliatoio" to "Spogliatoio", "celle" to "Celle", "interrogatori" to "Colloqui", "comandante" to "Comandante", "armeria" to "Armeria") }
}
