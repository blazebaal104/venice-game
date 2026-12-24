// An event on the quay on the screen (jobs/SceneRun): the button to step in, and once you have, whoever is there with a name over their head, what you know about
// the one you look at, what you can do. Nothing else of the HUD is shown meanwhile. At the end the card that says what was behind it.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.Hand
import com.blazebaal.venice.jobs.JobStats
import com.blazebaal.venice.jobs.SceneRun
import kotlin.math.*

class SceneHud(private val ink: Ink) {
    private val gold = Color.rgb(255, 199, 44); private val red = Color.rgb(255, 92, 80); private val green = Color.rgb(120, 230, 150); private val blue = Color.rgb(96, 176, 255); private var s = 1f
    private class Key(val r: RectF, val act: String); private val keys = ArrayList<Key>(); private var enter = RectF(); private var drop = RectF(); private var card = RectF(); private var sure = ""; private var sureT = 0L
    val full get() = SceneRun.open
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT) { var z = size; while (z > size * 0.68f && ink.width(t, z, face) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, align, face); ink.text.textScaleX = 1f }
    private fun wrap(t: String, w: Float, z: Float, face: Typeface = Theme.condensed): List<String> { val o = ArrayList<String>(); var l = ""; for (q in t.split(" ")) { val n = if (l.isEmpty()) q else "$l $q"; if (ink.width(n, z, face) > w && l.isNotEmpty()) { o.add(l); l = q } else l = n }; if (l.isNotEmpty()) o.add(l); return o }
    private fun key(r: RectF, t: String, act: String, col: Int, on: Boolean = true) { val c = ink.c; val q = 12 * s; val ask = sure == act && System.currentTimeMillis() - sureT < 2600L; ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = if (ask) col else Color.argb(226, 14, 30, 54); c.drawRoundRect(r, q, q, ink.fill); ink.stroke.color = if (on) col else Color.argb(80, 255, 255, 255); ink.stroke.strokeWidth = 1.6f * s; c.drawRoundRect(r, q, q, ink.stroke)
        fit(if (ask) "SICURO?" else t, r.centerX(), r.centerY() + 4.6f * s, r.width() - 14 * s, 13f, if (ask) Color.rgb(10, 16, 28) else if (on) Theme.TEXT else Theme.TEXT_DIM, Theme.black, Paint.Align.CENTER); if (on) keys.add(Key(r, act)) }

    /** outside the talk: the way there, the button when you are there, the card at the end */
    fun draw(lay: HudSafe.Layout, top: Float) {
        s = lay.s; keys.clear(); enter.setEmpty(); drop.setEmpty(); card.setEmpty(); val c = ink.c; result(lay)?.let { return }; val q = SceneRun.mine ?: return; val e = q.e; if (com.blazebaal.venice.jobs.PoliceRun.run != null || e.ended) return
        val b = PoliceBoxes(lay).radio(top); val busy = com.blazebaal.venice.jobs.PoliceRun.line != null && System.currentTimeMillis() - com.blazebaal.venice.jobs.PoliceRun.line!!.at < 9000L; val y = b[1]; val r = RectF(b[0], y, b[2], y + 44 * s)
        if (!busy) {
        ink.panel(r, 14 * s, if (e.kind.urgency == 2) red else gold); ink.badge(r.left + 21 * s, r.centerY(), 12 * s, if (e.kind.urgency == 2) red else gold, "person"); drop = RectF(r.right - 34 * s, r.top + 6 * s, r.right - 6 * s, r.bottom - 6 * s); ink.label(if (sure == "drop") "?" else "×", drop.centerX(), drop.centerY() + 6 * s, 17f, if (sure == "drop") red else Theme.TEXT_DIM, Paint.Align.CENTER, Theme.black)
        fit(e.title.uppercase() + (if (e.saga != null) "  ·  CAPITOLO ${e.chapter + 1}" else "") + "  ·  " + e.place, r.left + 40 * s, r.top + 17 * s, drop.left - r.left - 46 * s, 11f, gold, Theme.black); fit(if (SceneRun.offer) "Sei arrivato: accosta e intervieni" else (e.saga?.chapters?.get(e.chapter)?.intro ?: e.text.replaceFirstChar { it.uppercase() }), r.left + 40 * s, r.top + 34 * s, drop.left - r.left - 46 * s, 12.5f, Theme.TEXT, Theme.condensed)
        }
        if (SceneRun.offer) { val m = PoliceBoxes(lay).main; enter = RectF(m[0] - 30 * s, m[1] - 4 * s, m[2], m[3]); val pk = 0.5f + 0.5f * sin((System.currentTimeMillis() % 100000L) / 230f); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = gold; c.drawRoundRect(enter, 16 * s, 16 * s, ink.fill); ink.stroke.color = Color.argb((90 + 150 * pk).toInt(), 255, 255, 255); ink.stroke.strokeWidth = 2 * s; c.drawRoundRect(enter, 16 * s, 16 * s, ink.stroke); fit("INTERVIENI", enter.centerX(), enter.centerY() + 5.5f * s, enter.width() - 16 * s, 16f, Color.rgb(22, 18, 6), Theme.black, Paint.Align.CENTER) }
    }
    private fun result(lay: HudSafe.Layout): Boolean? {
        val d = SceneRun.done ?: return null; val age = System.currentTimeMillis() - d.at; if (age > 14000L) { SceneRun.done = null; return null }; val c = ink.c; val k = 1f - (1f - (age / 320f).coerceIn(0f, 1f)).pow(3); val w = min(lay.w - 2 * lay.margin, 470 * s)
        val l = d.r.good.map { it to green } + d.r.bad.map { it to red }; val h = (118 + 17 * min(5, l.size)) * s; val r = RectF(lay.w / 2 - w / 2, lay.h / 2 - h / 2 + (1f - k) * 40 * s, lay.w / 2 + w / 2, lay.h / 2 + h / 2 + (1f - k) * 40 * s); card = r; ink.panel(r, 18 * s, if (d.r.stars >= 4) green else if (d.r.stars >= 2) gold else red)
        val x = r.left + 20 * s; val right = r.right - 20 * s; ink.label("INTERVENTO CHIUSO  ·  ${d.e.title.uppercase()}, ${d.e.place}".let { t -> var q = t; while (q.length > 12 && ink.width(q, 9.5f, Theme.black) > w - 160 * s) q = q.dropLast(2); if (q == t) q else "$q…" }, x, r.top + 22 * s, 9.5f, Theme.TEXT_DIM, face = Theme.black)
        for (i in 0..4) { ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = if (i < d.r.stars) gold else Color.argb(70, 255, 255, 255); star(c, right - (4 - i) * 21 * s - 9 * s, r.top + 18 * s, 9 * s) }
        fit(d.r.line, x, r.top + 46 * s, w - 40 * s, 17f, Theme.TEXT, Theme.black); fit(d.r.truth, x, r.top + 65 * s, w - 40 * s, 12.5f, Theme.TEXT_DIM, Theme.condensed); var y = r.top + 87 * s
        for ((t, col) in l.take(5)) { ink.fill.color = col; c.drawCircle(x + 4 * s, y - 4 * s, 3 * s, ink.fill); fit(t, x + 14 * s, y, w - 56 * s, 12.5f, Theme.TEXT, Theme.condensed); y += 17 * s }
        fit(if (d.eur > 0f) "€ ${JobStats.euro(d.eur)}" else "Nessun compenso", x, r.bottom - 14 * s, w * 0.5f, 17f, if (d.eur > 0f) green else Theme.TEXT_DIM, Theme.black); ink.label("tocca per chiudere", right, r.bottom - 14 * s, 10.5f, Theme.TEXT_DIM, Paint.Align.RIGHT, Theme.condensed); return true
    }
    private val path = Path()
    private fun star(c: Canvas, x: Float, y: Float, r: Float) { path.reset(); for (i in 0..9) { val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5; val q = if (i % 2 == 0) r else r * 0.45f; if (i == 0) path.moveTo(x + cos(a) * q, y + sin(a) * q) else path.lineTo(x + cos(a) * q, y + sin(a) * q) }; path.close(); c.drawPath(path, ink.fill) }

    /** face to face: the whole screen is this */
    fun talk(lay: HudSafe.Layout) {
        s = lay.s; keys.clear(); enter.setEmpty(); drop.setEmpty(); card.setEmpty(); val q = SceneRun.mine ?: return; val e = q.e; val c = ink.c; val m = lay.margin; val now = System.currentTimeMillis(); if (now - sureT > 2600L) sure = ""
        // ---- who is there: over their heads
        val put = ArrayList<RectF>()
        for (h in SceneRun.heads.sortedBy { if (it[2].toInt() == SceneRun.pick) -1f else 1f - it[1] }) { val p = e.people.getOrNull(h[2].toInt()) ?: continue; val on = p.n == SceneRun.pick; val hand = e.hand(p); val col = if (hand == Hand.ARREST) red else if (e.ill(p)) red else if (on) gold else Theme.TEXT; val t = (if (e.did("scan:${p.n}")) p.name else p.looks.replaceFirstChar { it.uppercase() }) + (if (hand != null) " · ${hand.of(p.woman)}" else if (e.ill(p)) " · sta male" else "")
            val w = ink.width(t, 11.5f) + 20 * s; val x0 = m + min(236 * s, lay.w * 0.31f) + 6 * s + w / 2; val x1 = lay.w - m - min(150 * s, lay.w * 0.2f) - 6 * s - w / 2; val x = (h[0] * lay.w).coerceIn(x0, max(x0, x1)); val y = (h[1] * lay.h).coerceIn(m + 30 * s, lay.h * 0.72f); val r = RectF(x - w / 2, y - 22 * s, x + w / 2, y); for (k in 0 until 6) { val o = put.firstOrNull { RectF.intersects(it, r) } ?: break; r.offset(0f, o.top - 3 * s - r.bottom) }; put.add(RectF(r)); val ly = r.bottom - 7 * s; ink.glass(r, 11 * s, Color.argb(if (on) 220 else 160, 10, 18, 32)); if (on) { ink.stroke.color = gold; ink.stroke.strokeWidth = 1.5f * s; c.drawRoundRect(r, 11 * s, 11 * s, ink.stroke) }; ink.label(t, x, ly, 11.5f, col, Paint.Align.CENTER); keys.add(Key(RectF(r.left - 10 * s, r.top - 3 * s, r.right + 10 * s, y + 60 * s), "pick:${p.n}")) }
        // ---- on the left: the event, and what you have written down
        val lw = min(236 * s, lay.w * 0.31f); val a = RectF(m, m, m + lw, m + 48 * s); val dx = HudSafe.shiftX(a.left, a.top, a.right, a.bottom, lay.cuts, lay.w, 6 * s); a.offset(dx, 0f); ink.panel(a, 13 * s, gold); fit(e.title.uppercase(), a.left + 13 * s, a.top + 20 * s, lw - 26 * s, 14f, Theme.TEXT, Theme.black); fit(e.place, a.left + 13 * s, a.top + 37 * s, lw - 26 * s, 11.5f, Theme.TEXT_DIM, Theme.condensed)
        val p = e.people.getOrNull(SceneRun.pick); val notes = ArrayList<Pair<String, Int>>()
        if (p != null) { if (e.did("scan:${p.n}")) notes.add("${p.name}, ${p.age} anni" to Theme.TEXT); if (e.did("scan:${p.n}")) notes.add((if (p.record.isEmpty()) "Nessun precedente" else "Precedenti: ${p.record}") to (if (p.record.isEmpty()) green else red)); if (e.did("talk:${p.n}")) notes.add("«${p.says[0]}»" to Theme.TEXT); if (e.did("ask:${p.n}")) notes.add((if (e.owns(p)) "Ha confessato" else "«${p.asked}»") to (if (e.owns(p)) red else Theme.TEXT)); if (e.did("search:${p.n}")) notes.add((if (p.has.isEmpty()) "Addosso: niente" else "Addosso: ${p.has}") to (if (p.has.isEmpty()) green else red)) }
        if (e.did("look")) notes.add("Intorno: ${e.trace}" to gold)
        val z = 11.5f; val ls = notes.flatMap { (t, col) -> wrap(t, lw - 38 * s, z).mapIndexed { i, l -> Triple(l, col, i == 0) } }.take(11); val nt = a.bottom + 7 * s; val nb = nt + 30 * s + max(1, ls.size) * 14.5f * s; val n = RectF(a.left, nt, a.right, nb); ink.glass(n, 12 * s, Color.argb(196, 10, 18, 32)); ink.label(if (p == null) "TACCUINO" else (if (e.did("scan:${p.n}")) p.name else p.looks).uppercase(), n.left + 13 * s, n.top + 17 * s, 9.5f, gold, face = Theme.black)
        var y = n.top + 34 * s; if (ls.isEmpty()) ink.label("Ancora niente: parla con tutti.", n.left + 13 * s, y, z, Theme.TEXT_DIM, face = Theme.condensed); for ((t, col, first) in ls) { if (first) { ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawCircle(n.left + 16 * s, y - 4 * s, 2.3f * s, ink.fill) }; ink.label(t, n.left + 24 * s, y, z, Theme.TEXT, face = Theme.condensed); y += 14.5f * s }
        // ---- on the right: what you can do with them
        val rw = min(150 * s, lay.w * 0.2f); val rx = lay.w - m - rw; val kh = 38 * s; var ry = m; val b = SceneRun.busy
        if (b == null && p != null) { val may = e.may(p); val sick = "help" in may; for (v in may) { val r = RectF(rx, ry, rx + rw, ry + kh); val (t, col) = when (v) { "talk" -> "PARLA" to blue; "ask" -> (if (e.did("ask:${p.n}")) "INSISTI" else "FAI DOMANDE") to blue; "scan" -> "DOCUMENTI" to blue; "search" -> "PERQUISISCI" to blue; "help" -> "CHIAMA I SOCCORSI" to red; "fine" -> "MULTA" to gold; "arrest" -> "ARRESTA" to red; else -> "LASCIA ANDARE" to green }; key(r, t, "$v:${p.n}", col); ry += kh + 6 * s }; if (may.isEmpty()) { val h = e.hand(p); val t = if (e.fled(p)) "È scappat${if (p.woman) "a" else "o"}" else h?.of(p.woman)?.replaceFirstChar { it.uppercase() } ?: ""; if (t.isNotEmpty()) ink.label(t, rx + rw, ry + 20 * s, 14f, gold, Paint.Align.RIGHT) }; if (sick) { /* the doctor first */ } }
        // ---- at the foot: the place, help, the end
        val fy = lay.h - m - 40 * s; val fw = 138 * s; val gap = 7 * s; var x = m + dx; if (b == null) { key(RectF(x, fy, x + fw, fy + 40 * s), "GUARDATI INTORNO", "look", blue, !e.did("look")); x += fw + gap; key(RectF(x, fy, x + 104 * s, fy + 40 * s), if (e.did("backup")) "IN ARRIVO" else "RINFORZI", "backup", blue, !e.did("backup")); x += 104 * s + gap
            key(RectF(x, fy, x + 92 * s, fy + 40 * s), "INDIETRO", "shut", Theme.TEXT_DIM); val done = e.settled; key(RectF(rx - 20 * s, fy, rx + rw, fy + 40 * s), "CHIUDI L'INTERVENTO", if (done) "end" else "end?", if (done) green else gold) }
        // ---- the words, in the middle over the keys; what you are busy with instead
        val cx0 = a.right + 10 * s; val cx1 = rx - 10 * s; val mid = (cx0 + cx1) / 2
        if (b != null) { val k = ((now - b.from).toFloat() / max(1L, b.until - b.from)).coerceIn(0f, 1f); val r = RectF(mid - 110 * s, fy - 6 * s, mid + 110 * s, fy + 36 * s); ink.glass(r, 14 * s, Color.argb(220, 10, 18, 32)); ink.label(b.what, mid, r.top + 18 * s, 13f, Theme.TEXT, Paint.Align.CENTER); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(RectF(r.left + 16 * s, r.bottom - 14 * s, r.right - 16 * s, r.bottom - 8 * s), 3 * s, 3 * s, ink.fill); ink.fill.color = gold; c.drawRoundRect(RectF(r.left + 16 * s, r.bottom - 14 * s, r.left + 16 * s + (r.width() - 32 * s) * k, r.bottom - 8 * s), 3 * s, 3 * s, ink.fill) }
        SceneRun.line?.let { l -> val w = cx1 - cx0; val t = wrap(l.text, w - 30 * s, 15f, Theme.condensedBold).take(3); val bw = min(w, t.maxOf { ink.width(it, 15f) } + 34 * s); val h = (26 + 19 * t.size) * s; val r = RectF(mid - bw / 2, fy - 12 * s - h, mid + bw / 2, fy - 12 * s); ink.glass(r, 13 * s, Color.argb(214, 8, 14, 26)); ink.label(l.who.uppercase(), mid, r.top + 15 * s, 9f, if (l.n < 0) blue else gold, Paint.Align.CENTER, Theme.black, 0.1f); for ((i, q0) in t.withIndex()) ink.label(q0, mid, r.top + (33 + 19 * i) * s, 15f, Theme.TEXT, Paint.Align.CENTER) }
    }
    fun down(x: Float, y: Float): Boolean {
        if (!card.isEmpty) { SceneRun.done = null; card.setEmpty(); return true }
        if (!enter.isEmpty && RectF(enter.left - 8 * s, enter.top - 8 * s, enter.right + 8 * s, enter.bottom + 8 * s).contains(x, y)) { SceneRun.tap = "open"; return true }
        if (!drop.isEmpty && drop.contains(x, y)) { if (sure == "drop" && System.currentTimeMillis() - sureT < 2600L) { SceneRun.tap = "drop"; sure = "" } else { sure = "drop"; sureT = System.currentTimeMillis() }; return true }
        val k = keys.firstOrNull { !it.act.startsWith("pick:") && it.r.contains(x, y) } ?: keys.filter { it.act.startsWith("pick:") && it.r.contains(x, y) }.minByOrNull { abs(it.r.centerX() - x) } ?: return false
        val v = k.act.substringBefore(':'); if (v == "pick") { SceneRun.pick = k.act.substringAfter(':').toInt(); return true }
        // what can't be taken back is asked twice
        if (v == "arrest" || v == "fine" || v == "end?") { val now = System.currentTimeMillis(); if (sure != k.act || now - sureT > 2600L) { sure = k.act; sureT = now; return true } }; sure = ""; SceneRun.tap = if (v == "end?") "end" else k.act; return true
    }
}
