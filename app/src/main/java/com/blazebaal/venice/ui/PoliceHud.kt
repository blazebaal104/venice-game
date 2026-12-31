// The police job on the screen: the dispatch card, the mark over the boat you are after with its speed and distance, how near
// it is to getting away, the buttons (order, siren, searchlight, come alongside) and the boat's papers to read and decide on.
// It shows jobs/PoliceRun and writes the taps back to it.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.Banners
import com.blazebaal.venice.jobs.JobStats
import com.blazebaal.venice.jobs.ArmedRun
import com.blazebaal.venice.jobs.PoliceRun
import com.blazebaal.venice.jobs.RaidRun
import com.blazebaal.venice.jobs.StationRun
import kotlin.math.*

class PoliceHud(private val ink: Ink, private val ctx: Context) {
    private val blue = Banners.colors.getValue("polizia"); private val red = Color.rgb(255, 82, 70)
    val patrol = PatrolHud(ink); private val big = MissionHud(ink)
    private var box: PoliceBoxes? = null; private var s = 1f; private var top = 0f
    private val pics = HashMap<String, Bitmap?>()
    private fun pic(id: String) = pics.getOrPut(id) { try { ctx.assets.open("jobs/suspects/$id.webp").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } }
    private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    /** a text made to fit: smaller, then narrower, never cut */
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT, sp: Float = 0f) {
        var z = size; while (z > size * 0.7f && ink.width(t, z, face, sp) > w) z -= 0.25f
        val k = min(1f, w / max(1f, ink.width(t, z, face, sp))); if (k < 1f) ink.text.textScaleX = k
        ink.label(t, x, y, z, col, align, face, sp); ink.text.textScaleX = 1f
    }
    /** broken into lines [w] wide; returns the last line's y */
    private fun para(t: String, x: Float, y0: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensed): Float {
        var y = y0; var line = ""
        for (q in t.split(" ")) { val n = if (line.isEmpty()) q else "$line $q"; if (ink.width(n, size, face) > w && line.isNotEmpty()) { ink.label(line, x, y, size, col, face = face); y += size * 1.25f * s; line = q } else line = n }
        ink.label(line, x, y, size, col, face = face); return y
    }
    private fun button(r: RectF, t: String, col: Int, on: Boolean = true, pulse: Float = 0f, size: Float = 13f) {
        val c = ink.c; val rr = min(r.height() / 2, 16 * s); val sv = c.save(); c.scale(1f + 0.03f * pulse, 1f + 0.03f * pulse, r.centerX(), r.centerY())
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(RectF(r.left, r.top + 3 * s, r.right, r.bottom + 3 * s), rr, rr, ink.fill)
        if (on) {
            ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.rgb(min(255, Color.red(col) + 34), min(255, Color.green(col) + 34), min(255, Color.blue(col) + 34)), col, Shader.TileMode.CLAMP); c.drawRoundRect(r, rr, rr, ink.fill); ink.fill.shader = null
            fit(t, r.centerX(), r.centerY() + size * 0.36f * s, r.width() - 12 * s, size, if (Color.red(col) * 0.3f + Color.green(col) * 0.59f + Color.blue(col) * 0.11f > 130f) Color.rgb(8, 16, 30) else Color.WHITE, Theme.black, Paint.Align.CENTER, 0.06f)
        } else { ink.glass(r, rr); fit(t, r.centerX(), r.centerY() + size * 0.36f * s, r.width() - 12 * s, size, Theme.TEXT_DIM, Theme.black, Paint.Align.CENTER, 0.06f) }
        c.restoreToCount(sv)
    }

    val armed = ArmedHud(ink)
    private var gunKey: RectF? = null
    private val raid = RaidHud(ink, armed); val crew = CrewHud(ink)
    fun draw(lay: HudSafe.Layout, bannerBottom: Float) {
        if (!PoliceRun.on) { if (pics.isNotEmpty()) pics.clear(); if (StationRun.button.isNotEmpty()) { s = lay.s; if (box?.lay !== lay) box = PoliceBoxes(lay); Hud.at("azione") { button(rf(box!!.main), StationRun.button, blue, true, 0.5f + 0.5f * sin((System.currentTimeMillis() % 100000L) / 210f), 12f) } }; return }
        s = lay.s; top = bannerBottom; if (box?.lay !== lay) box = PoliceBoxes(lay)
        val riding = com.blazebaal.venice.jobs.CrewRun.riding; val rd = RaidRun.busy; val asked = !Telelaser.open && PoliceRun.run?.phase != Pursuit.Phase.CHECK && raid.offer(lay)
        try { crew.scope(lay); if (rd) raid.draw(lay, box!!, bannerBottom); crew.draw(lay, box!!, bannerBottom) } catch (e: Throwable) { android.util.Log.e("Venice", "raid hud", e) }; if (rd) return
        if (patrol.draw(lay, bannerBottom)) return
        // a gun in the hand with nothing to shoot at: its keys have the right thumb's place, the rest waits
        val out = RaidRun.gun?.wanted == true && ArmedRun.a == null; gunKey = null; if (out) { try { armed.draw(ink.c, s, lay.w, lay.h) } catch (e: Throwable) { android.util.Log.e("Venice", "gun hud", e) } } else if (RaidRun.may && ArmedRun.a == null && !Telelaser.open && !PoliceRun.cuffing) Hud.at("estrai") { gunKey = RectF(it); button(it, "ARMA", Color.rgb(196, 70, 60), false, size = 10f) }
        val b = box!!; val now = System.currentTimeMillis(); val pk = 0.5f + 0.5f * sin((now % 100000L) / 210f)
        val r = PoliceRun.run
        if (r != null && r.armed != null) { try { armed.draw(ink.c, s, lay.w, lay.h) } catch (e: Throwable) { android.util.Log.e("Venice", "armed hud", e) }; if (armed.takes || r.armed!!.step >= com.blazebaal.venice.core.Armed.Step.BURST) return }
        val afoot = r == null && com.blazebaal.venice.jobs.SceneRun.land != null       // on your way over the quay the boat's keys are of no use
        if (r == null && !Telelaser.open && !afoot && !riding) {
            Hud.at("azione") { val m = rf(b.main); if (StationRun.button.isNotEmpty()) button(m, StationRun.button, Color.rgb(255, 199, 44), true, pk, 14f) else if (StationRun.hint.isNotEmpty()) fit(StationRun.hint.uppercase(), m.centerX(), m.centerY() + 5 * s, m.width(), 12f, Theme.TEXT, align = Paint.Align.CENTER)
            if (StationRun.mayEnd) button(rf(b.end), "FINE TURNO", red, true, size = 11f) }
        }
        if ((r == null || Telelaser.open) && !afoot && !PoliceRun.cuffing) Hud.at("laser") { val o = Telelaser.open || riding && HandLaser.open; button(rf(b.scan), if (o) "CHIUDI" else "LASER", Color.rgb(90, 200, 255), o, size = 10f) }
        else if (riding && r != null && r.call.kind == PoliceCall.Kind.SPEED && r.phase == Pursuit.Phase.SPOT && r.measured == 0f) Hud.at("laser") { button(rf(b.scan), if (HandLaser.open) "CHIUDI" else "LASER", Color.rgb(90, 200, 255), HandLaser.open, size = 10f) }
        if (riding && HandLaser.up > 0.3f) ring(lay)
        if (r == null) {
            val m = PoliceRun.mission; if (!afoot) Hud.at("sirena") { button(rf(b.siren), "SIRENA", blue, PoliceRun.freeSiren, size = 10f) }; if (afoot) { } else if (m != null) Hud.at("faro") { button(rf(b.lamp), "FARO", Color.rgb(255, 226, 150), PoliceRun.search, size = 10f) } else Hud.at("faro") { button(rf(b.lamp), "RADIO", Color.rgb(120, 230, 150), PoliceRun.radioOn, size = 10f) }
            if (asked) return; if (big.draw(lay, b, top)) return
            PoliceRun.line?.let { l -> val age = now - l.at; if (l.open && age < 26000L || age < 7000L + l.text.length * 40L) { radio(lay, l, age); return } }
            PoliceRun.result?.let { if (now - it.at < 5200L) result(rf(b.offer(top)), it, now) }; return }
        val c = ink.c
        if (r.phase <= Pursuit.Phase.STOPPED && !(r.call.npc >= 0 && r.phase == Pursuit.Phase.SPOT)) mark(lay, r, pk)       // (the one you picked in the scanner: no mark on it, you follow it with your eyes)
        if (r.phase == Pursuit.Phase.FLEE) {
            // how near it is to getting away: a second, thinner bar under the banner
            val e = rf(b.escape(top)); ink.glass(e, e.height() / 2, Color.argb(170, 10, 16, 26)); val bar = RectF(e.left + 74 * s, e.centerY() - 3 * s, e.right - 10 * s, e.centerY() + 3 * s)
            val hot = r.escape > 0.45f; ink.label("DISTACCO", e.left + 10 * s, e.centerY() + 3.2f * s, 9f, if (hot && pk > 0.4f) red else Theme.TEXT_DIM, spacing = 0.08f)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(bar, 3 * s, 3 * s, ink.fill)
            if (r.escape > 0.01f) { ink.fill.color = if (hot) red else Color.rgb(255, 176, 60); c.drawRoundRect(RectF(bar.left, bar.top, bar.left + max(6 * s, bar.width() * r.escape), bar.bottom), 3 * s, 3 * s, ink.fill) }
        }
        if (r.phase <= Pursuit.Phase.FLEE && !(r.call.kind.help && r.phase == Pursuit.Phase.STOPPED)) { Hud.at("sirena") { button(rf(b.siren), "SIRENA", blue, r.siren, size = 10f) }; Hud.at("faro") { button(rf(b.lamp), "FARO", Color.rgb(255, 226, 150), r.lamp, size = 10f) } }
        if (out) return
        if (r.canOrder) Hud.at("azione") { button(rf(b.main), "ACCOSTA!", red, true, pk, 16f) }
        if (r.phase == Pursuit.Phase.STOPPED) if (PoliceRun.canBoard) Hud.at("azione") { button(rf(b.main), "ACCOSTA", Color.rgb(255, 199, 44), true, pk, 15f) } else if (PoliceRun.hint.isNotEmpty()) { val m = rf(b.main); Hud.at("azione") { fit(PoliceRun.hint.uppercase(), m.centerX(), m.centerY() + 5 * s, m.width(), 12f, Theme.TEXT, align = Paint.Align.CENTER, sp = 0.06f) } }
        if (r.phase == Pursuit.Phase.CHECK && r.check == null) papers(rf(b.papers), r)
    }

    /** the laser at your eye: its ring in the middle, how nearly it has the boat, and what it reads */
    private fun ring(lay: HudSafe.Layout) {
        val L = HandLaser; val c = ink.c; val x = lay.w / 2; val y = lay.h / 2; val rr = 34 * s; val k = ((L.up - 0.3f) / 0.7f).coerceIn(0f, 1f); val got = L.kmh > 0f; val col = if (got) Color.rgb(120, 230, 150) else Color.rgb(255, 92, 72); val a = (255 * k).toInt(); fun al(q: Int, o: Float) = Color.argb((a * o).toInt(), Color.red(q), Color.green(q), Color.blue(q))
        ink.stroke.strokeWidth = 1.4f * s; ink.stroke.color = al(Color.WHITE, 0.55f); c.drawCircle(x, y, rr, ink.stroke); for (i in 0..3) { val u = cos(i * PI.toFloat() / 2); val v = sin(i * PI.toFloat() / 2); c.drawLine(x + u * rr, y + v * rr, x + u * (rr + 9 * s), y + v * (rr + 9 * s), ink.stroke) }
        ink.fill.style = Paint.Style.FILL; ink.fill.color = al(col, 1f); c.drawCircle(x, y, 1.8f * s, ink.fill); if (L.hold > 0f || got) { ink.stroke.color = al(col, 1f); ink.stroke.strokeWidth = 3.4f * s; val e = rr + 4 * s; c.drawArc(RectF(x - e, y - e, x + e, y + e), -90f, 360f * (if (got) 1f else L.hold), false, ink.stroke) }
        val t = if (got) "${L.kmh.roundToInt()} km/h" else if (L.id >= 0 || L.id == HandLaser.CALL) "MISURO…" else "TIENI UNA BARCA NEL CERCHIO"; val w = ink.width(t, if (got) 17f else 11f, Theme.black) + 20 * s; val p = RectF(x - w / 2, y + rr + 14 * s, x + w / 2, y + rr + (if (got) 40 else 34) * s); ink.fill.color = Color.argb((160 * k).toInt(), 6, 12, 22); c.drawRoundRect(p, 8 * s, 8 * s, ink.fill); ink.label(t, x, p.bottom - 7 * s, if (got) 17f else 11f, al(if (got) col else Color.WHITE, 1f), Paint.Align.CENTER, Theme.black)
        if (L.dist > 1f && L.id != -1) ink.label("${L.dist.roundToInt()} m", x, p.bottom + 13 * s, 10f, al(Color.WHITE, 0.8f), Paint.Align.CENTER)
    }
    /** four corners round the boat, and over it how fast it goes and how far it is */
    private fun mark(lay: HudSafe.Layout, r: Pursuit, pk: Float) {
        val x0 = PoliceRun.markX; val y0 = PoliceRun.markY
        if (x0.isNaN() || !r.seen || r.dist > 420f || x0 < 0.02f || x0 > 0.98f || y0 < 0.05f || y0 > 0.95f) return
        val c = ink.c; val x = x0 * lay.w; val y = y0 * lay.h; val laser = r.call.kind == PoliceCall.Kind.SPEED && r.phase == Pursuit.Phase.SPOT && r.measured == 0f
        val col = if (r.phase >= Pursuit.Phase.YIELD) Color.rgb(120, 230, 150) else if (laser) Color.rgb(255, 214, 90) else red
        val w = (900f / max(14f, r.dist)).coerceIn(10f, 44f) * s; val h = w * 0.62f; val q = w * 0.36f; val cy = y + h * 1.1f
        ink.stroke.color = col; ink.stroke.strokeWidth = 2 * s
        for (a in intArrayOf(-1, 1)) for (b in intArrayOf(-1, 1)) { c.drawLine(x + a * w, cy + b * h, x + a * (w - q), cy + b * h, ink.stroke); c.drawLine(x + a * w, cy + b * h, x + a * w, cy + b * (h - q), ink.stroke) }
        val t = if (laser) (if (r.laser > 0.02f) "MISURO ${(r.laser * 100).roundToInt()}%" else "TELELASER") else "${(abs(r.boat.surge) * 3.6f).roundToInt()} km/h"
        val d = "${r.dist.roundToInt()} m"; val tw = ink.width(t, 11f, Theme.black) + ink.width(d, 10f) + 22 * s; val p = RectF(x - tw / 2, cy - h - 24 * s, x + tw / 2, cy - h - 7 * s)
        if (p.top < top + 24 * s) return
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 6, 12, 22); c.drawRoundRect(p, 8 * s, 8 * s, ink.fill)
        ink.label(t, p.left + 8 * s, p.bottom - 5 * s, 11f, col, face = Theme.black); ink.label(d, p.right - 8 * s, p.bottom - 5 * s, 10f, Theme.TEXT, Paint.Align.RIGHT)
        if (laser && r.laser > 0f) { ink.stroke.color = col; ink.stroke.strokeWidth = 3 * s; c.drawArc(RectF(x - w * 1.35f, cy - w * 1.35f, x + w * 1.35f, cy + w * 1.35f), -90f, 360f * r.laser, false, ink.stroke) }
    }

    /** a voice on the air: who, what they say; and while it is still open, whether you go */
    private fun radio(lay: HudSafe.Layout, l: PoliceRun.Line, age: Long) {
        val room = l.who == com.blazebaal.venice.core.PatrolRadio.ROOM; val open = l.open; val i = l.incident
        notice.card(lay, if (room) "${PoliceRun.deskName} · centrale" else l.who, if (open && i != null) i.kind.label else if (room) "Alla radio" else "Alla radio", l.text, if (open && i != null) dist(kotlin.math.hypot(i.at.cx - GameState.x, i.at.cy - GameState.y)) else "", "sound", if (i?.asked == true && open) Color.rgb(255, 199, 44) else blue, if (open) 1f - age / 26000f else Float.NaN, age / 1000f, if (open) "RISPONDI" else "", if (open) "NO" else "")
    }
    private val notice = Notice(ink)
    private fun yes(r: RectF) = RectF(r.centerX() + 4 * s, r.bottom - 42 * s, r.right - 12 * s, r.bottom - 10 * s)
    private fun no(r: RectF) = RectF(r.left + 12 * s, r.bottom - 42 * s, r.centerX() - 4 * s, r.bottom - 10 * s)
    private fun offer(r: RectF, o: PoliceRun.Offer, now: Long) {
        val c = ink.c; val age = (now - o.since) / 1000f; val e = 1f - (1f - (age / 0.3f).coerceIn(0f, 1f)).pow(3); val sv = c.save(); c.translate(0f, (e - 1f) * 40 * s)
        val on = (now / 260L) % 2L == 0L
        ink.panel(r, 18 * s, if (on) blue else red)
        // the time left to answer, along the top edge
        ink.fill.style = Paint.Style.FILL; ink.fill.color = blue; val k = (1f - age / PoliceRun.OFFER_S).coerceIn(0f, 1f); c.drawRoundRect(RectF(r.left + 18 * s, r.top + 2 * s, r.left + 18 * s + (r.width() - 36 * s) * k, r.top + 4.5f * s), 2 * s, 2 * s, ink.fill)
        ink.badge(r.left + 27 * s, r.top + 28 * s, 14 * s, blue, o.call.kind.icon)
        val x = r.left + 48 * s; val pw = min(r.width() * 0.36f, 132 * s); val tw = r.right - pw - 14 * s - x
        ink.label("CENTRALE", x, r.top + 19 * s, 8.5f, blue, spacing = 0.14f); fit(o.call.kind.title.uppercase(), x, r.top + 36 * s, tw, 15f, Theme.TEXT, Theme.black)
        val q = RectF(r.right - pw - 8 * s, r.top + 10 * s, r.right - 8 * s, r.top + 10 * s + pw * 240f / 420f)
        pic(o.call.boat)?.let { c.drawBitmap(it, null, q, ink.bmp) }; fit(o.call.title, q.centerX(), q.bottom + 10 * s, pw, 9.5f, Theme.TEXT_DIM, align = Paint.Align.CENTER)
        val y = para(o.call.text, r.left + 14 * s, r.top + 56 * s, q.left - r.left - 20 * s, 10.5f, Theme.TEXT)
        // its paint: the outside, and a second colour
        var sx = q.left + 9 * s
        val out = PoliceCalls.outside(o.call.boat, o.call.fit)
        for (i in intArrayOf(out, listOf(o.call.fit.hullColor, o.call.fit.deckColor, o.call.fit.stripeColor).firstOrNull { it >= 0 && it != out } ?: -1)) WorkshopCatalog.colors.getOrNull(i)?.let { k ->
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb((k.rgb[0] * 255).toInt(), (k.rgb[1] * 255).toInt(), (k.rgb[2] * 255).toInt()); c.drawCircle(sx, q.top + 9 * s, 6 * s, ink.fill)
            ink.stroke.color = Color.argb(200, 255, 255, 255); ink.stroke.strokeWidth = 1.2f * s; c.drawCircle(sx, q.top + 9 * s, 6 * s, ink.stroke); sx += 16 * s }
        fit("Vista vicino a ${o.place} · ${dist(o.at[3])}", r.left + 14 * s, y + 15 * s, q.left - r.left - 20 * s, 10f, blue)
        if (o.call.kind.help) fit("Nessun pericolo · serve una cima da traino", r.left + 14 * s, y + 28 * s, q.left - r.left - 20 * s, 10f, Theme.TEXT_DIM) else fit("Pilota ${o.call.skill.label} · fino a ${Settings.speed(o.call.topKmh).roundToInt()} ${Settings.speedLabel().lowercase()}", r.left + 14 * s, y + 28 * s, q.left - r.left - 20 * s, 10f, Theme.TEXT_DIM)
        val g = yes(r); button(g, "ACCETTA · € ${JobStats.euro(o.reward.toFloat())}", blue, size = 12.5f); button(no(r), "RIFIUTA", Color.GRAY, false, size = 12f)
        c.restoreToCount(sv)
    }
    private fun dist(m: Float) = if (m < 1000f) "${(m / 10f).roundToInt() * 10} m" else String.format(java.util.Locale.ITALY, "%.1f km", m / 1000f)

    private fun result(r0: RectF, k: PoliceRun.Result, now: Long) {
        val good = k.stars > 0; notice.card(box!!.lay, if (good) "Servizio concluso" else "Finita male", if (good) "★".repeat(k.stars) + "☆".repeat(5 - k.stars) else "È SCAPPATO", k.line, if (good) "€ ${JobStats.euro(k.eur)}" else "", if (good) "star" else "target", if (good) Color.rgb(120, 230, 150) else red, Float.NaN, (now - k.at) / 1000f, "", "")
    }

    // ---------------------------------------------------------------- the papers
    private fun choice(r: RectF, i: Int): RectF { val w = (r.width() - 40 * s) / 3f; val x = r.left + 12 * s + i * (w + 8 * s); return RectF(x, r.bottom - 44 * s, x + w, r.bottom - 10 * s) }
    private fun papers(r: RectF, p: Pursuit) {
        val c = ink.c; val a = p.call.papers; val e = 1f - (1f - (p.phaseT / 0.35f).coerceIn(0f, 1f)).pow(3); val sv = c.save(); c.translate(0f, (1f - e) * 60 * s)
        ink.panel(r, 18 * s, blue)
        ink.badge(r.left + 26 * s, r.top + 25 * s, 13 * s, blue, "person"); ink.label("DOCUMENTI", r.left + 46 * s, r.top + 22 * s, 14f, Theme.TEXT, face = Theme.black, spacing = 0.06f); fit("«${a.says}»", r.left + 46 * s, r.top + 36 * s, r.width() - 60 * s, 10.5f, Theme.TEXT_DIM)
        // two cards on paper: the licence and the boat's book; the reader finds what doesn't add up
        val y0 = r.top + 46 * s; val y1 = r.bottom - 68 * s; val g = 10 * s; val w = (r.width() - 24 * s - g) / 2
        fun card(x: Float, title: String, tint: Int, rows: List<Pair<String, String>>) {
            val q = RectF(x, y0, x + w, y1); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(238, 235, 224); c.drawRoundRect(q, 8 * s, 8 * s, ink.fill)
            val sv2 = c.save(); c.clipRect(q.left, q.top, q.right, q.top + 18 * s); ink.fill.color = tint; c.drawRoundRect(q, 8 * s, 8 * s, ink.fill); c.restoreToCount(sv2)
            fit(title, q.left + 9 * s, q.top + 13 * s, w - 18 * s, 9.5f, Color.WHITE, Theme.black, sp = 0.08f)
            val step = min(26 * s, (q.height() - 22 * s) / rows.size); var y = q.top + 22 * s
            for ((k, v) in rows) { ink.label(k, q.left + 9 * s, y + step * 0.36f, 7.5f, Color.rgb(120, 116, 104)); fit(v, q.left + 9 * s, y + step * 0.82f, w - 18 * s, min(12f, step / s * 0.46f), Color.rgb(26, 30, 40), Theme.condensedBold); y += step }
        }
        val today = java.util.Calendar.getInstance(); val m = arrayOf("gen", "feb", "mar", "apr", "mag", "giu", "lug", "ago", "set", "ott", "nov", "dic")[today.get(java.util.Calendar.MONTH)]
        card(r.left + 12 * s, "PATENTE NAUTICA", Color.rgb(196, 92, 120), listOf("Nome" to a.name, "Nato nel" to "${a.born}", "Numero" to a.licence, "Valida fino a" to a.licenceTo) + (if (p.measured > 0f) listOf("Telelaser" to "${p.measured.roundToInt()} km/h, limite 20") else emptyList()) + listOfNotNull(a.extra))
        card(r.left + 12 * s + w + g, "LIBRETTO DELLA BARCA", Color.rgb(46, 92, 168), listOf("Barca" to p.call.title, "Targa sul libretto / sullo scafo" to "${a.bookPlate}  /  ${a.hullPlate}", "Assicurata fino a" to a.insuredTo, "Persone a bordo / ammesse" to "${a.aboard}  /  ${a.allowed}", "Giubbotti a bordo" to "${a.jackets}"))
        fit("Oggi: $m ${today.get(java.util.Calendar.YEAR)}  ·  ${a.radio}" + (if (p.crates.isNotEmpty()) "  ·  Casse recuperate: ${p.got} di ${p.crates.size}" else if (p.clock > 0f) "  ·  È scappato per ${p.clock.roundToInt()} s" else ""), r.centerX(), r.bottom - 53 * s, r.width() - 24 * s, 10f, Theme.TEXT, align = Paint.Align.CENTER)
        val v = Papers.Verdict.values(); button(choice(r, 0), v[0].label, Color.rgb(96, 200, 128), size = 11.5f); button(choice(r, 1), v[1].label, Color.rgb(255, 199, 44), size = 11.5f); button(choice(r, 2), v[2].label, red, size = 11.5f)
        c.restoreToCount(sv)
    }

    /** a finger down: true when it was for the police */
    fun down(x: Float, y: Float): Boolean {
        if (!PoliceRun.on) { if (StationRun.button.isNotEmpty() && box != null && Hud.hit("azione", rf(box!!.main), x, y)) { StationRun.tap = true; return true }; return false }
        val b = box ?: return false
        if (crew.down(x, y)) return true
        if (gunKey != null && Hud.hit("estrai", x, y)) { ArmedRun.tapDraw = true; return true }; if (RaidRun.gun?.wanted == true && !RaidRun.busy && ArmedRun.a == null && armed.takes && armed.down(x, y)) return true
        if ((RaidRun.busy || RaidRun.offer != null && !Telelaser.open) && raid.down(x, y, b)) return true; if (RaidRun.busy) return false
        if (PoliceRun.run?.armed != null) { if (armed.takes) return armed.down(x, y); if (PoliceRun.run!!.phase >= Pursuit.Phase.STOPPED) return false }
        if (PoliceRun.run?.let { it.phase == Pursuit.Phase.CHECK && it.check != null } == true) return patrol.down(x, y)
        PoliceRun.offer?.let { val r = rf(b.offer(top)); if (yes(r).contains(x, y)) { PoliceRun.answer = 1; return true }; if (no(r).contains(x, y)) { PoliceRun.answer = 2; return true }; return r.contains(x, y) }
        val r = PoliceRun.run
        if (r == null && !Telelaser.open && StationRun.button.isNotEmpty() && Hud.hit("azione", rf(b.main), x, y)) { StationRun.tap = true; return true }
        if (r == null && !com.blazebaal.venice.jobs.CrewRun.riding && StationRun.mayEnd && !Telelaser.open && Hud.hit("azione", rf(b.end), x, y)) { StationRun.tapEnd = true; return true }
        if ((r == null || Telelaser.open || com.blazebaal.venice.jobs.CrewRun.riding && r.call.kind == PoliceCall.Kind.SPEED && r.phase == Pursuit.Phase.SPOT && r.measured == 0f) && !PoliceRun.cuffing && Hud.hit("laser", rf(b.scan), x, y)) { PoliceRun.tapScan = true; return true }
        if (r == null) {
            if (big.down(x, y)) return true
            if (Hud.hit("sirena", rf(b.siren), x, y)) { PoliceRun.tapSiren = true; return true }; if (Hud.hit("faro", rf(b.lamp), x, y)) { if (PoliceRun.mission != null) PoliceRun.tapLamp = true else PoliceRun.tapRadio = true; return true }
            if (PoliceRun.line?.open == true) { if (notice.hit(notice.yes, x, y)) { PoliceRun.answer = 1; return true }; if (notice.hit(notice.no, x, y)) { PoliceRun.answer = 2; return true } }
            return patrol.down(x, y)
        }
        if (r.phase == Pursuit.Phase.CHECK) { val q = rf(b.papers); if (r.phaseT > 0.6f) for (i in 0..2) if (choice(q, i).contains(x, y)) PoliceRun.decided = Papers.Verdict.values()[i]; return q.contains(x, y) }
        if (r.phase <= Pursuit.Phase.FLEE) { if (Hud.hit("sirena", rf(b.siren), x, y)) { PoliceRun.tapSiren = true; return true }; if (Hud.hit("faro", rf(b.lamp), x, y)) { PoliceRun.tapLamp = true; return true } }
        if (r.canOrder && Hud.hit("azione", rf(b.main), x, y)) { PoliceRun.tapOrder = true; return true }
        if (r.phase == Pursuit.Phase.STOPPED && PoliceRun.canBoard && Hud.hit("azione", rf(b.main), x, y)) { PoliceRun.tapBoard = true; return true }
        return false
    }
}
