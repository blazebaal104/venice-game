// The control room's work on the screen (jobs/Duty): the board with who has which desk, a word the first time, then the desk itself: the lagoon, a picture from
// an officer or from the helicopter, the archive; the question of the moment at the right with its clock, the score over it. And the report when the day is done.
package com.blazebaal.venice.ui

import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.Duty
import com.blazebaal.venice.jobs.JobStats
import com.blazebaal.venice.jobs.SceneRun
import com.blazebaal.venice.jobs.StationVisit
import com.blazebaal.venice.jobs.StationWatch
import com.blazebaal.venice.render.CityCams
import com.blazebaal.venice.render.StationScreens
import kotlin.math.*

class DutyPage(private val ink: Ink, private val gui: Gui) {
    private val dp = ink.baseDp; private val gold = Color.rgb(255, 199, 44); private val red = Color.rgb(255, 92, 80); private val green = Color.rgb(120, 230, 150); private val blue = Color.rgb(96, 176, 255)
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, a: Paint.Align = Paint.Align.LEFT) { var z = size; while (z > size * 0.62f && ink.width(t, z, face) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, a, face); ink.text.textScaleX = 1f }
    private fun wrap(t: String, w: Float, z: Float, face: Typeface = Theme.condensed): List<String> { val o = ArrayList<String>(); var l = ""; for (q in t.split(' ')) { val n = if (l.isEmpty()) q else "$l $q"; if (ink.width(n, z, face) > w && l.isNotEmpty()) { o.add(l); l = q } else l = n }; if (l.isNotEmpty()) o.add(l); return o }
    private fun plate(c: Canvas, r: RectF, col: Int, rad: Float = 14f) { ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = col; c.drawRoundRect(r, rad * dp, rad * dp, ink.fill) }
    private fun key(c: Canvas, r: RectF, t: String, sub: String = "", col: Int = blue, on: Boolean = true): Boolean { plate(c, r, Color.argb(234, 16, 36, 64), 12f); ink.stroke.color = if (on) col else Color.argb(70, 255, 255, 255); ink.stroke.strokeWidth = 1.4f * dp; c.drawRoundRect(r, 12 * dp, 12 * dp, ink.stroke); fit(t, r.left + 13 * dp, r.top + (if (sub.isEmpty()) r.height() / 2 + 5 * dp else r.height() * 0.44f), r.width() - 26 * dp, 14.5f, if (on) Theme.TEXT else Theme.TEXT_DIM); if (sub.isNotEmpty()) fit(sub, r.left + 13 * dp, r.top + r.height() * 0.80f, r.width() - 26 * dp, 11.5f, Theme.TEXT_DIM, Theme.condensed); return on && gui.tapped(r) }
    private fun small(c: Canvas, r: RectF, t: String): Boolean { plate(c, r, Color.argb(190, 10, 20, 34), 17f); fit(t, r.centerX(), r.centerY() + 4.4f * dp, r.width() - 12 * dp, 12f, Theme.TEXT, Theme.condensedBold, Paint.Align.CENTER); return gui.tapped(r) }

    /** false: closed */
    fun draw(c: Canvas, W: Float, H: Float) { val d = Duty.desk; if (d == null) board(c, W, H) else if (Duty.guide) guide(c, W, H, d) else desk(c, W, H, d) }
    private fun shut() { Audio.ui(true); StationVisit.card = StationVisit.Card.NONE }

    private var report = false
    private fun board(c: Canvas, W: Float, H: Float) {
        if (CityCams.pick == 6) CityCams.pick = -1; if (report) { sum(c, W, H); return }; plate(c, RectF(0f, 0f, W, H), Color.argb(150, 0, 0, 0), 0f); val b = RectF(W * 0.09f, H * 0.05f, W * 0.91f, H * 0.95f); plate(c, b, Color.argb(244, 12, 26, 46), 16f); val x = b.left + 20 * dp; ink.label("SALA OPERATIVA  ·  CHI FA COSA", x, b.top + 30 * dp, 17f)
        val list = Desk.values(); val top = b.top + 46 * dp; val rh = (b.bottom - 56 * dp - top) / list.size; val pw = b.width() * 0.68f
        for ((i, q) in list.withIndex()) { val r = RectF(x, top + i * rh, x + pw - 24 * dp, top + (i + 1) * rh - 6 * dp); val h = Duty.holder(q); plate(c, r, Color.rgb(20, 46, 78), 11f); val bw = 104 * dp; fit(q.title, r.left + 14 * dp, r.top + r.height() * 0.42f, r.width() * 0.34f, 15.5f, Theme.TEXT); fit(if (h != null) "Al suo posto: $h" else "Ora c'è ${q.colleague}", r.left + 14 * dp + r.width() * 0.36f, r.top + r.height() * 0.42f, r.width() * 0.64f - bw - 30 * dp, 12f, if (h != null) gold else Theme.TEXT_DIM, Theme.condensed); fit(q.short, r.left + 14 * dp, r.top + r.height() * 0.80f, r.width() - bw - 34 * dp, 11.8f, Theme.TEXT_DIM, Theme.condensed)
            val k = RectF(r.right - bw - 8 * dp, r.centerY() - 17 * dp, r.right - 8 * dp, r.centerY() + 17 * dp); if (h == null && small(c, k, "PRENDI IL POSTO")) { Audio.ui(); Duty.take(q); return } }
        // who is out there
        val lx = x + pw - 8 * dp; val lw = b.right - 16 * dp - lx; ink.label("IN SERVIZIO", lx, top + 12 * dp, 10f, gold, face = Theme.black); var y = top + 32 * dp; val l = StationWatch.dots.filter { it.what != StationWatch.What.PATROL }; for (q in l.take(8)) { ink.fill.style = Paint.Style.FILL; ink.fill.color = StationScreens.tint(q); c.drawCircle(lx + 5 * dp, y - 4 * dp, 4 * dp, ink.fill); fit(q.label + "  ·  " + (if (q.what == StationWatch.What.HELI) "in volo" else q.doing.label), lx + 16 * dp, y, lw - 16 * dp, 12.5f, Theme.TEXT, Theme.condensed); y += 20 * dp }
        val st = SceneRun.told; if (st.isNotEmpty()) { y += 8 * dp; ink.label("CASI APERTI", lx, y, 10f, gold, face = Theme.black); y += 18 * dp; for (g in Saga.ALL) { val n = st[g.id] ?: continue; if (n == 0) continue; fit("${g.title}  ${if (n >= g.chapters.size) "· chiuso" else "$n/${g.chapters.size}"}", lx, y, lw, 12f, if (n >= g.chapters.size) green else Theme.TEXT, Theme.condensed); y += 18 * dp } }
        val k = RectF(b.right - 108 * dp, b.bottom - 44 * dp, b.right - 14 * dp, b.bottom - 12 * dp); if (small(c, RectF(k.left - 170 * dp, k.top, k.left - 10 * dp, k.bottom), "RAPPORTO DI OGGI")) { Audio.ui(); report = true; return }; if (small(c, k, "CHIUDI")) shut(); fit("Un posto vuoto lo copre un collega: la città non resta mai sola.", x, b.bottom - 22 * dp, pw - 40 * dp, 11.5f, Theme.TEXT_DIM, Theme.condensed)
    }
    private fun guide(c: Canvas, W: Float, H: Float, d: Desk) {
        plate(c, RectF(0f, 0f, W, H), Color.argb(150, 0, 0, 0), 0f); val w = min(W * 0.72f, 560 * dp); val r = RectF(W / 2 - w / 2, H * 0.14f, W / 2 + w / 2, H * 0.86f); plate(c, r, Color.argb(246, 12, 26, 46), 18f); val x = r.left + 26 * dp; ink.label("LA TUA PRIMA VOLTA QUI", x, r.top + 30 * dp, 10f, gold, face = Theme.black, spacing = 0.1f); ink.label(d.title, x, r.top + 58 * dp, 24f); var y = r.top + 92 * dp
        for ((i, t) in d.guide.withIndex()) { ink.fill.style = Paint.Style.FILL; ink.fill.color = gold; c.drawCircle(x + 11 * dp, y - 5 * dp, 11 * dp, ink.fill); ink.label("${i + 1}", x + 11 * dp, y, 14f, Color.rgb(20, 18, 8), Paint.Align.CENTER, Theme.black); for (l in wrap(t, w - 90 * dp, 15f)) { ink.label(l, x + 34 * dp, y, 15f, Theme.TEXT, face = Theme.condensed); y += 20 * dp }; y += 12 * dp }
        val k = RectF(r.right - 170 * dp, r.bottom - 58 * dp, r.right - 22 * dp, r.bottom - 16 * dp); plate(c, k, gold, 21f); ink.label("HO CAPITO", k.centerX(), k.centerY() + 5.5f * dp, 15f, Color.rgb(20, 18, 8), Paint.Align.CENTER); if (gui.tapped(k)) { Audio.ui(); Duty.tap = "guide" }
    }

    // ---- the helicopter's stick, under the left thumb
    private var sid = -1; private var sx = 0f; private var sy = 0f; private var hold = 0; private var hid = -1; private val hk = Array(4) { RectF() }
    fun touch(e: MotionEvent, W: Float, H: Float): Boolean {
        if (Duty.desk != Desk.FALCO || Duty.guide) { if (sid >= 0) { sid = -1; Duty.stick = FloatArray(4) }; return false }; val i = e.actionIndex; val x = e.getX(i); val y = e.getY(i); val id = e.getPointerId(i); val st = Duty.stick.copyOf()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val k = hk.indexOfFirst { it.contains(x, y) }; if (k >= 0) { hid = id; hold = k + 1 } else if (x < W * 0.30f && y > H * 0.40f && sid < 0) { sid = id; sx = x; sy = y } else return false }
            MotionEvent.ACTION_MOVE -> { if (sid < 0 && hid < 0) return false; val k = e.findPointerIndex(sid); if (k >= 0) { val r = 58 * dp; st[0] = ((e.getX(k) - sx) / r).coerceIn(-1f, 1f); st[1] = (-(e.getY(k) - sy) / r).coerceIn(-1f, 1f) } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> { if (id == sid || e.actionMasked == MotionEvent.ACTION_CANCEL) { sid = -1; st[0] = 0f; st[1] = 0f } else if (id == hid) { } else return false; if (id == hid || e.actionMasked == MotionEvent.ACTION_CANCEL) { hid = -1; hold = 0 } }
        }
        st[2] = if (hold == 1) 1f else if (hold == 2) -1f else 0f; st[3] = if (hold == 3) 1f else if (hold == 4) -1f else 0f; Duty.stick = st; return true
    }

    private fun desk(c: Canvas, W: Float, H: Float, d: Desk) {
        val s = Duty.shift ?: return; val m = 14 * dp; val eye = d == Desk.FALCO || d == Desk.BODYCAM; val a = 1024f / 576f; val pw = min(W, H * a); val pic = RectF((W - pw) / 2, (H - pw / a) / 2, (W + pw) / 2, (H + pw / a) / 2); val rw = min(W * 0.35f, 292 * dp); val px = W - m - rw
        if (eye) { if (CityCams.pick != 6) CityCams.pick = 6; if (CityCams.fly == null) ink.label("Nessuna pattuglia in acqua", W / 2, H / 2, 15f, Theme.TEXT_DIM, Paint.Align.CENTER) } else { if (CityCams.pick == 6) CityCams.pick = -1; plate(c, RectF(0f, 0f, W, H), Color.argb(if (d == Desk.CAMERAS) 236 else 246, 8, 16, 30), 0f) }
        // ---- over it all: the desk, the score
        val head = RectF(m, m, px - 12 * dp, m + 38 * dp); plate(c, head, Color.argb(206, 10, 22, 40), 12f); fit(d.title.uppercase(), head.left + 14 * dp, head.centerY() + 5 * dp, head.width() * 0.3f, 15f, Theme.TEXT, Theme.black); fit("${s.score} punti", head.left + head.width() * 0.36f, head.centerY() + 5 * dp, head.width() * 0.2f, 15f, gold, Theme.black); fit("${s.right} giuste · ${s.wrong + s.missed} no" + (if (s.streak > 2) "  ·  serie di ${s.streak}" else ""), head.left + head.width() * 0.57f, head.centerY() + 4.5f * dp, head.width() * 0.40f, 12f, Theme.TEXT_DIM, Theme.condensed)
        // ---- what one works on
        when (d) {
            Desk.DISPATCH -> StationScreens.map?.let { b -> val w = px - 12 * dp - m; val h = w / a; val y0 = head.bottom + 8 * dp; val hh = min(h, H - m - y0); val ww = hh * a; c.drawBitmap(b, Rect(0, 0, b.width, b.height), RectF(m + (w - ww) / 2, y0, m + (w + ww) / 2, y0 + hh), ink.bmp) }
            Desk.CAMERAS -> { val r = RectF(m, head.bottom + 40 * dp, px - 24 * dp, head.bottom + 104 * dp); if (key(c, r, "APRI LE TELECAMERE", "girale con un dito, avvicina con due, tocca la barca giusta", gold)) { Audio.ui(); StationVisit.wall = 1; StationVisit.card = StationVisit.Card.SCREEN; return }; ink.label("La domanda resta in alto mentre guardi.", m, r.bottom + 26 * dp, 12.5f, Theme.TEXT_DIM, face = Theme.condensed) }
            Desk.RECORDS -> { ink.label("ARCHIVIO", m, head.bottom + 30 * dp, 10f, gold, face = Theme.black, spacing = 0.1f); var y = head.bottom + 56 * dp; for (q in SceneRun.all.filter { !it.e.ended }.take(6)) { fit("${q.e.title}  ·  ${q.e.place}", m, y, px - 40 * dp, 14f, Theme.TEXT); fit(if (q.e.arrived) "pattuglia sul posto · ${q.e.log.count { it.startsWith("talk") }} sentiti, ${q.e.log.count { it.startsWith("search") }} perquisiti" else "in attesa della pattuglia", m, y + 16 * dp, px - 40 * dp, 11.5f, Theme.TEXT_DIM, Theme.condensed); y += 42 * dp }; if (SceneRun.all.isEmpty()) ink.label("Nessun intervento aperto: restano le pratiche d'archivio.", m, y, 13f, Theme.TEXT_DIM, face = Theme.condensed) }
            else -> { fit(CityCams.flyName, m + 4 * dp, head.bottom + 22 * dp, px - m - 20 * dp, 13f, Theme.TEXT, Theme.condensed)
                if (d == Desk.FALCO) { val q = 46 * dp; val gy = H - m - q; val tx = px - 12 * dp; for ((i, t) in listOf("⟲", "⟳", "SU", "GIÙ").withIndex()) { val r = RectF(tx - (4 - i) * (q + 7 * dp), gy, tx - (4 - i) * (q + 7 * dp) + q, gy + q); hk[i].set(r); plate(c, r, if (hold == i + 1) gold else Color.argb(190, 10, 20, 34), 12f); ink.label(t, r.centerX(), r.centerY() + 5 * dp, if (i < 2) 19f else 13f, if (hold == i + 1) Color.BLACK else Theme.TEXT, Paint.Align.CENTER) }
                    if (small(c, RectF(tx - 214 * dp, gy - 46 * dp, tx - 111 * dp, gy - 10 * dp), if (CityCams.thermal) "VISTA NORMALE" else "VISORE TERMICO")) { Audio.ui(); Duty.tap = "heat" }; if (small(c, RectF(tx - 104 * dp, gy - 46 * dp, tx - 7 * dp, gy - 10 * dp), if (CityCams.lamp) "FARO ACCESO" else "FARO SPENTO")) { Audio.ui(); Duty.tap = "lamp" }
                    ink.stroke.color = Color.argb(110, 255, 255, 255); ink.stroke.strokeWidth = 1.6f * dp; val cx = if (sid >= 0) sx else W * 0.12f; val cy = if (sid >= 0) sy else H - 84 * dp; c.drawCircle(cx, cy, 58 * dp, ink.stroke); ink.fill.color = Color.argb(150, 255, 255, 255); val k = Duty.stick; c.drawCircle(cx + k[0] * 58 * dp, cy - k[1] * 58 * dp, 20 * dp, ink.fill)
                    // whoever shows warm can be tapped
                    for ((id, _, b) in CityCams.inView) if (id >= 2000000 && CityCams.thermal) { val r = RectF(pic.left + b[0] * pic.width() - 26 * dp, pic.bottom - b[3] * pic.height() - 26 * dp, pic.left + b[2] * pic.width() + 26 * dp, pic.bottom - b[1] * pic.height() + 26 * dp); if (gui.tapped(r)) { Audio.ui(); Duty.found(); return } } }
                else if (small(c, RectF(m, H - m - 38 * dp, m + 150 * dp, H - m), "ALTRO AGENTE")) { Audio.ui(); Duty.tap = "next" } }
        }
        // ---- the question, at the right
        val t = s.task; val said = s.said; val top = m; var y = top + 22 * dp
        if (t != null) { val ls = wrap(t.text, rw - 28 * dp, 14f, Theme.condensedBold); val more = t.lines.flatMap { wrap(it, rw - 28 * dp, 12.5f) }; val oh = if (t.options.size > 3) 45 * dp else 50 * dp; val ops = if (d == Desk.CAMERAS || d == Desk.FALCO) t.options.take(1) else t.options; val hh = 40 * dp + ls.size * 18 * dp + more.size * 16 * dp + 12 * dp + ops.size * (oh + 6 * dp) + 6 * dp; val r = RectF(px, top, px + rw, min(H - m - 46 * dp, top + hh)); plate(c, r, Color.argb(238, 12, 26, 46), 14f); val k = t.left / t.secs; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(RectF(px + 14 * dp, top + 30 * dp, px + rw - 14 * dp, top + 34 * dp), 2 * dp, 2 * dp, ink.fill); ink.fill.color = if (k < 0.25f) red else gold; c.drawRoundRect(RectF(px + 14 * dp, top + 30 * dp, px + 14 * dp + (rw - 28 * dp) * k, top + 34 * dp), 2 * dp, 2 * dp, ink.fill)
            ink.label(t.title, px + 14 * dp, y, 11f, gold, face = Theme.black); ink.label("${ceil(t.left).toInt()} s", px + rw - 14 * dp, y, 13f, if (k < 0.25f) red else Theme.TEXT, Paint.Align.RIGHT, Theme.black); y = top + 54 * dp; for (l in ls) { ink.label(l, px + 14 * dp, y, 14f); y += 18 * dp }; for (l in more) { ink.label(l, px + 14 * dp, y, 12.5f, Theme.TEXT_DIM, face = Theme.condensed); y += 16 * dp }; y += 2 * dp
            for ((i, o) in ops.withIndex()) { val q = RectF(px + 10 * dp, y, px + rw - 10 * dp, y + oh); if (key(c, q, o.label, o.sub)) { Audio.ui(); Duty.tap = "a$i"; return }; y += oh + 6 * dp } }
        else { val txt = said?.text ?: "In ascolto..."; val ls = wrap(txt, rw - 28 * dp, 13.5f); val r = RectF(px, top, px + rw, top + (36 + ls.size * 18) * dp); plate(c, r, Color.argb(232, 12, 26, 46), 14f); ink.label(if (said == null) "TUTTO TRANQUILLO" else if (said.good == 2) "BEN FATTO" else if (said.good == 1) "PUÒ ANDARE" else "NO", px + 14 * dp, y, 11f, if (said == null) blue else if (said.good > 0) green else red, face = Theme.black); y += 20 * dp; for (l in ls) { ink.label(l, px + 14 * dp, y, 13.5f, Theme.TEXT, face = Theme.condensed); y += 18 * dp } }
        val k = RectF(W - m - 118 * dp, H - m - 38 * dp, W - m, H - m); if (small(c, k, "LASCIA IL POSTO")) { Audio.ui(true); Duty.tap = "leave" }; if (small(c, RectF(k.left - 96 * dp, k.top, k.left - 8 * dp, k.bottom), "RIDUCI")) shut()
    }
    /** over the cameras' page: what is looked for */
    fun strip(c: Canvas, W: Float, H: Float) { val t = Duty.shift?.task; val s = Duty.shift ?: return; if (Duty.desk != Desk.CAMERAS) return; val txt = t?.let { "${it.text}  ·  ${ceil(it.left).toInt()} s" } ?: s.said?.text ?: "In attesa della prossima segnalazione"; val w = min(W * 0.62f, ink.width(txt, 14f) + 150 * dp); val r = RectF(W / 2 - w / 2, 8 * dp, W / 2 + w / 2, 42 * dp); plate(c, r, Color.argb(236, 12, 26, 46), 14f); fit(txt, r.left + 14 * dp, r.centerY() + 5 * dp, w - 128 * dp, 14f, if (t != null) gold else Theme.TEXT); val k = RectF(r.right - 108 * dp, r.top + 3 * dp, r.right - 4 * dp, r.bottom - 3 * dp); if (t != null) { if (small(c, k, "NON SI VEDE")) { Audio.ui(); Duty.tap = "a0" } } else if (small(c, k, "AL TAVOLO")) { Audio.ui(true); CityCams.pick = -1; StationVisit.card = StationVisit.Card.DUTY } }

    /** what everybody did today */
    private fun sum(c: Canvas, W: Float, H: Float) {
        plate(c, RectF(0f, 0f, W, H), Color.argb(150, 0, 0, 0), 0f); val b = RectF(W * 0.09f, H * 0.05f, W * 0.91f, H * 0.95f); plate(c, b, Color.argb(244, 12, 26, 46), 16f); val x = b.left + 20 * dp; ink.label("RAPPORTO DI OGGI", x, b.top + 30 * dp, 17f); val l = SceneRun.today; val e = Duty.today; val w = b.width() - 40 * dp; var y = b.top + 58 * dp
        fit("Interventi: ${l.size}  ·  Turni in sala: ${e.size}  ·  Guadagnati: € ${JobStats.euro(l.sumOf { it.eur.toDouble() }.toFloat() + e.sumOf { it.eur.toDouble() }.toFloat())}", x, y, w, 13.5f, gold); y += 24 * dp
        for (q in l.takeLast(6).reversed()) { fit("${"★".repeat(q.stars)}${"☆".repeat(5 - q.stars)}  ${q.title}, ${q.place}", x, y, w * 0.55f, 13f, Theme.TEXT); fit(q.truth, x + w * 0.57f, y, w * 0.43f, 12f, Theme.TEXT_DIM, Theme.condensed); if (q.who.size > 1) fit("con " + q.who.filter { it != Others.me }.joinToString { StationWatch.names[it] ?: "un collega" }, x + 74 * dp, y + 14 * dp, w * 0.5f, 11f, blue, Theme.condensed); y += 32 * dp }
        for (q in e.takeLast(4).reversed()) { fit("${q.desk.title}: ${q.right} su ${q.all}, ${q.score} punti", x, y, w * 0.6f, 13f, Theme.TEXT); fit("€ ${JobStats.euro(q.eur)}", x + w, y, w * 0.2f, 13f, green, Theme.condensedBold, Paint.Align.RIGHT); y += 22 * dp }
        if (l.isEmpty() && e.isEmpty()) ink.label("Ancora niente: la giornata è lunga.", x, y, 14f, Theme.TEXT_DIM, face = Theme.condensed); val k = RectF(b.right - 108 * dp, b.bottom - 44 * dp, b.right - 14 * dp, b.bottom - 12 * dp); if (small(c, k, "INDIETRO")) { Audio.ui(true); report = false }
    }
}
