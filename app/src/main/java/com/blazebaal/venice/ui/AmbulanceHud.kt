// The water ambulance's own HUD: the call's card (code, symptoms, address, time), the heart monitor while there is a patient
// aboard, the siren's switch, the mooring button, the hurry button during a scene, the marks at the end. Where to go and
// what to do is the banner's business (ui/JobBannerView).
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.blazebaal.venice.core.Ambulance
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.PatientState
import com.blazebaal.venice.core.WordFit
import com.blazebaal.venice.jobs.AmbulanceRun
import kotlin.math.*

class AmbulanceHud(private val ink: Ink) {
    private var s = 1f; private var w = 0f; private var h = 0f; private var top = 0f; private var hurryId = -1
    private val moor = RectF(); private val card = RectF(); private val go = RectF(); private val monitor = RectF(); private val siren = RectF(); private val fast = RectF(); private val r1 = RectF(); private val kits = Array(3) { RectF() }
    private val path = android.graphics.Path()

    private fun fit(t: String, x: Float, y: Float, wide: Float, size: Float, least: Float, col: Int, face: android.graphics.Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT) {
        var z = size; while (z > least && ink.width(t, z, face) > wide) z -= 0.25f
        val k = min(1f, wide / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k
        ink.label(t, x, y, z, col, align, face); ink.text.textScaleX = 1f
    }
    private fun clock(v: Float) = String.format(java.util.Locale.ROOT, "%d:%02d", (max(0f, v) / 60).toInt(), (max(0f, v) % 60).toInt())
    private fun button(c: Canvas, r: RectF, t: String, hi: Int, lo: Int, col: Int, pulse: Boolean) {
        val pk = if (pulse) 0.5f + 0.5f * sin((System.nanoTime() / 1e6 % 1e7).toFloat() / 220f) else 0f; val sv = c.save(); c.scale(1f + 0.04f * pk, 1f + 0.04f * pk, r.centerX(), r.centerY())
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, hi, lo, Shader.TileMode.CLAMP); c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink.fill); ink.fill.shader = null
        fit(t, r.centerX(), r.centerY() + 4 * s, r.width() - 14 * s, 12f, 8f, col, Theme.black, Paint.Align.CENTER); c.restoreToCount(sv)
    }

    /** [bannerBottom]: where the banner ends, the cards hang under it */
    fun draw(c: Canvas, lay: HudSafe.Layout, bannerBottom: Float) {
        val r = AmbulanceRun.run; if (r == null || !AmbulanceRun.on) { hurryId = -1; for (q in kits) q.setEmpty(); card.setEmpty(); go.setEmpty(); moor.setEmpty(); siren.setEmpty(); fast.setEmpty(); return }
        s = lay.s; w = lay.w; h = lay.h; top = max(bannerBottom, lay.margin) + 8 * s
        card.setEmpty(); go.setEmpty(); moor.setEmpty(); siren.setEmpty(); fast.setEmpty(); for (q in kits) q.setEmpty()
        when (r.phase) {
            Ambulance.Phase.CALL -> call(c, r, lay)
            Ambulance.Phase.RESULT -> result(c, r, lay)
            Ambulance.Phase.RESCUE, Ambulance.Phase.HANDOVER -> {
                fast.set(w / 2f - 70 * s, h - lay.margin - 48 * s, w / 2f + 70 * s, h - lay.margin - 12 * s); Hud.at("lavoro") {
                val on = AmbulanceRun.hurry; button(c, fast, if (on) "VELOCE" else "TIENI PER ACCELERARE", if (on) Color.rgb(255, 190, 150) else Color.rgb(70, 84, 104), if (on) Color.rgb(232, 96, 54) else Color.rgb(36, 46, 62), if (on) Color.rgb(50, 14, 4) else Theme.TEXT, false)
                if (r.choosing) r.call?.let { k ->
                    // between the wheel and the right column, never under either
                    val la = HudSafe.lane(lay); val mid = (la[0] + la[1]) / 2f; val bw = min(126 * s, (la[1] - la[0] - 16 * s) / 3f); val y = h - lay.margin - 104 * s
                    fit("COSA PRENDI? ${k.symptoms}", mid, y - 8 * s, la[1] - la[0], 11.5f, 7f, Theme.TEXT, Theme.black, Paint.Align.CENTER)
                    for (i in 0..2) { val x = mid + (i - 1) * (bw + 8 * s); kits[i].set(x - bw / 2, y, x + bw / 2, y + 40 * s); button(c, kits[i], k.kits[i].title, Color.rgb(255, 176, 130), Color.rgb(236, 88, 46), Color.rgb(46, 12, 2), false) }
                } }
            }
            else -> {}
        }
        if (r.driving) {
            if (r.canMoor) Hud.at("lavoro") { moor.set(w / 2f - 60 * s, h - lay.margin - 54 * s, w / 2f + 60 * s, h - lay.margin - 14 * s); button(c, moor, "ORMEGGIA", Color.rgb(255, 222, 100), Color.rgb(240, 168, 18), Color.rgb(30, 22, 4), true) }
            else if (r.hint.isNotEmpty() && r.hint != "Avvicinati al punto") Hud.at("lavoro") { ink.label(r.hint.uppercase(), w / 2f, h - lay.margin - 30 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f) }
            Hud.at("lampeggianti") { sirenKey(c, lay, r) }
        }
        if (r.loaded || r.phase == Ambulance.Phase.HANDOVER && r.t < 14f) r.state?.let { Hud.at("paziente") { _ -> vitals(c, lay, it) } }
    }

    // ------------------------------------------------------------------ the call
    private fun slot(lay: HudSafe.Layout) = HudSafe.corner(lay, Settings.damage)
    /** slides in from the right into its corner; the way ahead stays free */
    private fun open(c: Canvas, lay: HudSafe.Layout, t: Float, high: Float): Int {
        val q = slot(lay); val k = 1f - (1f - (t / 0.4f).coerceIn(0f, 1f)).pow(3); val dx = (1f - k) * 90 * s
        card.set(q[0] + dx, q[1], q[2] + dx, min(q[3], q[1] + high)); return c.saveLayerAlpha(card.left - 6 * s, card.top - 6 * s, card.right + 6 * s, card.bottom + 8 * s, (255 * k).toInt())
    }
    private fun call(c: Canvas, r: Ambulance, lay: HudSafe.Layout) {
        val k = r.call ?: return; val col = k.code.color; val sv = open(c, lay, r.t, 118 * s); val u = card.height() / 118f
        ink.panel(card, 12 * s, rim = Color.argb(190, Color.red(col), Color.green(col), Color.blue(col)))
        val band = r1; band.set(card.left, card.top, card.right, card.top + 21 * u); val clip = c.save(); path.reset(); path.addRoundRect(card, 12 * s, 12 * s, android.graphics.Path.Direction.CW); c.clipPath(path)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawRect(band, ink.fill); c.restoreToCount(clip)
        val dark = Color.rgb(28, 22, 20); val x = card.left + 10 * s; val rr = card.right - 10 * s; val by = band.centerY() + 3.8f * s
        ink.label(k.code.title, x, by, 10.5f, dark, face = Theme.black, spacing = 0.05f); ink.label(clock(r.left), rr, by, 10.5f, dark, Paint.Align.RIGHT, Theme.black)
        val f = WordFit.fit(k.symptoms, (rr - x) / s, 28 * u / s, 11.5f, 7.5f) { t, z -> ink.width(t, z, Theme.black) / s }
        var y = card.top + 35 * u; for (l in f.lines) { ink.label(l, x, y, f.size, Theme.TEXT, face = Theme.black); y += f.size * WordFit.LEAD * s }
        go.set(rr - 78 * s, card.bottom - 33 * u, rr, card.bottom - 8 * u); val left = go.left - 8 * s - x
        fit(k.patient, x, card.top + 73 * u, left, 9.5f, 7f, Theme.TEXT_DIM); fit(k.address, x, card.bottom - 21 * u, left, 10.5f, 7f, Theme.TEXT, Theme.black)
        fit((if (k.trip.special) "Speciale · " else "") + String.format(java.util.Locale.ITALY, "%.1f km", k.trip.toA / 1000f), x, card.bottom - 9 * u, left, 9f, 7f, if (k.trip.special) Theme.YELLOW else Theme.TEXT_DIM)
        button(c, go, "PARTI ${ceil(Ambulance.CALL_S - r.t).toInt().coerceAtLeast(0)}", Color.rgb(255, 176, 130), Color.rgb(236, 88, 46), Color.rgb(46, 12, 2), true)
        c.restoreToCount(sv)
    }

    // ------------------------------------------------------------------ the monitor: trace, pulse, oxygen, condition
    private fun vitals(c: Canvas, lay: HudSafe.Layout, p: PatientState) {
        val b = box(lay); monitor.set(b[0], b[1], b[2], b[3]); val bad = p.condition <= 40f; val hot = p.stress > 0.3f
        ink.glass(monitor, 10 * s, Color.argb(214, 6, 20, 20))
        if (hot || bad) { ink.stroke.color = Color.argb((90 + 150 * max(p.stress, if (bad) 0.4f else 0f)).toInt().coerceAtMost(255), 255, 80, 60); ink.stroke.strokeWidth = 1.6f * s; c.drawRoundRect(monitor, 10 * s, 10 * s, ink.stroke) }
        val green = Color.rgb(74, 240, 140); val blue = Color.rgb(108, 200, 255); val nx = monitor.right - 45 * s; val l = monitor.left + 8 * s; val rr = nx - 5 * s; val mid = monitor.top + 25 * s; val amp = 17 * s
        // the trace sweeps like a real monitor: written at the head, the oldest part ahead of it blanked
        val span = 3.0f; val beats = p.beats; val per = p.heart / 60f; val head = ((beats / per) % span) / span; val n = 90
        ink.stroke.strokeWidth = 1.7f * s; ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.color = if (bad) Color.rgb(255, 150, 90) else green; path.reset(); var pen = false
        for (i in 0..n) {
            val u = i / n.toFloat(); var age = head - u; if (age < 0f) age += 1f
            if (age > 0.93f) { pen = false; continue }
            val ph = beats - age * span * per; val q = ph - floor(ph); val e = PatientState.ecg(q) + p.stress * 0.10f * sin(ph * 61f) * sin(ph * 17f)
            val x = l + (rr - l) * u; val y = mid - e * amp; if (pen) path.lineTo(x, y) else { path.moveTo(x, y); pen = true }
        }
        c.drawPath(path, ink.stroke)
        val beat = beats - floor(beats); val lift = if (beat in 0.26f..0.44f) 1f else 0.6f
        ink.label("${p.heart.roundToInt()}", monitor.right - 7 * s, monitor.top + 19 * s, 16f, Color.argb((255 * lift).toInt(), 74, 240, 140), Paint.Align.RIGHT, Theme.black); ink.label("BPM", monitor.right - 7 * s, monitor.top + 27 * s, 6f, Theme.TEXT_DIM, Paint.Align.RIGHT)
        ink.label("${p.oxygen.roundToInt()}%", monitor.right - 7 * s, monitor.top + 42 * s, 12f, blue, Paint.Align.RIGHT, Theme.black); ink.label("O₂", nx + 1 * s, monitor.top + 42 * s, 7f, Theme.TEXT_DIM)
        // the condition, and what shakes them right now
        r1.set(l, monitor.bottom - 12 * s, monitor.right - 8 * s, monitor.bottom - 6 * s); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(r1, 3 * s, 3 * s, ink.fill)
        ink.fill.color = if (p.condition > 70f) green else if (p.condition > 40f) Theme.YELLOW else Theme.RED; r1.right = r1.left + max(r1.height(), r1.width() * p.condition / 100f); c.drawRoundRect(r1, 3 * s, 3 * s, ink.fill)
        ink.label(if (hot) "PIÙ DOLCE!" else "PAZIENTE ${p.word.uppercase()}", l, monitor.bottom - 16 * s, 7.5f, if (hot) Color.rgb(255, 140, 110) else Theme.TEXT_DIM, face = Theme.black, spacing = 0.05f)
    }

    private fun sirenKey(c: Canvas, lay: HudSafe.Layout, r: Ambulance) {
        val q = key(lay); siren.set(q[0], q[1], q[2], q[3]); val on = r.beacons; val t = (System.nanoTime() / 1e6 % 1e7).toFloat(); val cx = siren.centerX(); val cy = siren.centerY(); val rad = siren.width() / 2
        ink.glassCircle(cx, cy, rad, if (on) Color.argb(230, 20, 60 + (50 * (0.5f + 0.5f * sin(t / 90f))).toInt(), 200) else Theme.GLASS)
        // a lamp with its rays
        val col = if (on) Color.WHITE else Theme.TEXT_DIM; ink.stroke.color = col; ink.stroke.strokeWidth = 1.6f * s; path.reset(); path.moveTo(cx - 6 * s, cy + 4 * s); path.lineTo(cx - 6 * s, cy); path.arcTo(RectF(cx - 6 * s, cy - 6 * s, cx + 6 * s, cy + 6 * s), 180f, 180f); path.lineTo(cx + 6 * s, cy + 4 * s); path.close(); c.drawPath(path, ink.stroke); c.drawLine(cx - 8 * s, cy + 7 * s, cx + 8 * s, cy + 7 * s, ink.stroke)
        if (on) for (a in intArrayOf(-140, -90, -40)) { val e = a * PI.toFloat() / 180f; c.drawLine(cx + cos(e) * 8.5f * s, cy + sin(e) * 8.5f * s, cx + cos(e) * 11.5f * s, cy + sin(e) * 11.5f * s, ink.stroke) }
        ink.label(if (r.siren) "SIRENA" else if (on) "LUCI" else "SPENTI", cx, cy + 12.5f * s, 5.5f, col, Paint.Align.CENTER, Theme.black)
    }

    // ------------------------------------------------------------------ the marks
    private fun result(c: Canvas, r: Ambulance, lay: HudSafe.Layout) {
        val q = r.result ?: return; val sv = open(c, lay, r.t, 118 * s); val u = card.height() / 118f; val x = card.left + 10 * s; val rr = card.right - 10 * s
        ink.panel(card, 12 * s, rim = Color.argb(150, 255, 122, 92)); fit("Paziente affidato ai medici", x, card.top + 16 * u, rr - x, 11.5f, 8f, Theme.TEXT, Theme.black)
        val n = ((r.t - 0.3f) / 0.18f).toInt(); for (i in 0 until 5) star(c, x + 7 * s + i * 17 * s, card.top + 31 * u, 7.5f * s * min(1f, u + 0.1f), i < q.stars && i < n)
        fit("€ " + String.format(java.util.Locale.ITALY, "%.2f", q.eur), rr, card.top + 36 * u, 90 * s, 14.5f, 9f, Theme.YELLOW, Theme.black, Paint.Align.RIGHT)
        val good = Color.rgb(120, 235, 160); val bad = Color.rgb(255, 170, 110)
        val rows = arrayOf(Triple("Condizioni", "${q.condition.roundToInt()}% (era ${q.before.roundToInt()}%)", q.condition > q.before * 0.8f), Triple("Guida dolce", "${(q.smooth * 100).roundToInt()}%" + (if (q.knocks > 0) " · " + com.blazebaal.venice.core.Italian.count(q.knocks, "urto", "urti") else ""), q.smooth > 0.8f && q.knocks == 0), Triple("Tempo", "${clock(q.seconds)} su ${clock(q.allowed)}", q.seconds <= q.allowed))
        for ((i, t) in rows.withIndex()) { val y = card.top + (53 + 13 * i) * u; ink.label(t.first, x, y, 9f, Theme.TEXT_DIM); fit(t.second, rr, y, (rr - x) * 0.62f, 9.5f, 7f, if (t.third) good else bad, Theme.black, Paint.Align.RIGHT) }
        fun e(v: Float) = String.format(java.util.Locale.ITALY, "%.0f", v)
        fit("Chiamata €${e(q.base)} · Cura €${e(q.forCare)} · Guida €${e(q.forRide)} · Orario €${e(q.forTime)}", card.centerX(), card.top + 95 * u, rr - x, 8f, 5.5f, Theme.TEXT_DIM, align = Paint.Align.CENTER)
        fit(if (q.kitRight) "Kit giusto  ·  tocca per chiudere" else "tocca per chiudere", card.centerX(), card.top + 109 * u, rr - x, 7.5f, 5.5f, Theme.TEXT_DIM, align = Paint.Align.CENTER)
        c.restoreToCount(sv)
    }
    private fun star(c: Canvas, cx: Float, cy: Float, r: Float, on: Boolean) {
        path.reset(); for (i in 0 until 10) { val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5; val q = if (i % 2 == 0) r else r * 0.44f; if (i == 0) path.moveTo(cx + cos(a) * q, cy + sin(a) * q) else path.lineTo(cx + cos(a) * q, cy + sin(a) * q) }; path.close()
        ink.fill.style = Paint.Style.FILL; ink.fill.color = if (on) Theme.YELLOW else Color.argb(60, 255, 255, 255); c.drawPath(path, ink.fill)
    }

    // ------------------------------------------------------------------ touches
    fun down(id: Int, x: Float, y: Float): Boolean {
        val r = AmbulanceRun.run; if (r == null || !AmbulanceRun.on) return false
        if (!moor.isEmpty && Hud.hit("lavoro", moor, x, y)) { AmbulanceRun.moorTap = true; return true }
        if (!siren.isEmpty && Hud.near("lampeggianti", x, y, 3 * s)) { AmbulanceRun.sirenTap = true; return true }
        for (i in kits.indices) if (!kits[i].isEmpty && Hud.hit("lavoro", kits[i], x, y)) { AmbulanceRun.kitTap = i; return true }
        if (!fast.isEmpty && Hud.hit("lavoro", fast, x, y)) { hurryId = id; AmbulanceRun.hurry = true; return true }
        if (!card.isEmpty && card.contains(x, y)) { if (r.phase == Ambulance.Phase.CALL) AmbulanceRun.acceptTap = true else AmbulanceRun.closeTap = true; return true }
        return false
    }
    /** a finger up ([id] -2: all of them) */
    fun up(id: Int) { if (id == hurryId || id == -2) { hurryId = -1; AmbulanceRun.hurry = false } }

    companion object {
        /** the monitor: right of the damage card, under the minimap; the siren's key beside it (tried on every screen by the logic tests) */
        fun box(l: HudSafe.Layout) = HudSafe.vitals(l, Settings.damage)
        fun key(l: HudSafe.Layout) = HudSafe.siren(l)
    }
}
