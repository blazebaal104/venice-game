// The free patrol on the screen: the boat you have in your sights - how fast it really goes, the limit there, how far, its plate
// when it can be read - and, alongside, the whole of a check: what is said, what you can ask, look at and measure, the papers to
// read, what you have found, and the decision. Shows jobs/PoliceRun and core/PatrolCheck, writes the taps back.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.Banners
import com.blazebaal.venice.jobs.PoliceRun
import kotlin.math.*

private const val ROW = 16.5f

class PatrolHud(private val ink: Ink) {
    private val blue = Banners.colors.getValue("polizia"); private val red = Color.rgb(255, 82, 70); private val gold = Color.rgb(255, 199, 44); private val green = Color.rgb(120, 230, 150)
    private var s = 1f; private var box: PoliceBoxes? = null; private var top = 0f
    /** 0 talk, 1 check, 2 control room, 3 papers, 4 decide */
    /** the one who covers has the check's page open */ private var peek = false
    private var tab = 0; private var of: PatrolCheck? = null; private var sure: PatrolCheck.Verdict? = null; private var sureAt = 0L
    private class Hit(val r: RectF, val of: String, val f: () -> Unit)
    private val hits = ArrayList<Hit>(); private val next = ArrayList<Hit>()
    private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT) {
        var z = size; while (z > size * 0.68f && ink.width(t, z, face) > w) z -= 0.25f
        val k = min(1f, w / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k
        ink.label(t, x, y, z, col, align, face); ink.text.textScaleX = 1f
    }
    private fun wrap(t: String, w: Float, size: Float, face: Typeface): List<String> { val o = ArrayList<String>(); var l = ""; for (q in t.split(" ")) { val n = if (l.isEmpty()) q else "$l $q"; if (ink.width(n, size, face) > w && l.isNotEmpty()) { o.add(l); l = q } else l = n }; o.add(l); return o }
    private fun chip(r: RectF, t: String, col: Int, on: Boolean, live: Boolean = true, size: Float = 11f, of: String = "", f: () -> Unit) {
        val c = ink.c; val rr = min(r.height() / 2, 11 * s); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null
        ink.fill.color = if (on) col else Color.argb(if (live) 62 else 26, 255, 255, 255); c.drawRoundRect(r, rr, rr, ink.fill)
        val lum = Color.red(col) * 0.3f + Color.green(col) * 0.59f + Color.blue(col) * 0.11f
        fit(t, r.centerX(), r.centerY() + size * 0.36f * s, r.width() - 10 * s, size, if (on) (if (lum > 130f) Color.rgb(8, 16, 30) else Color.WHITE) else if (live) Theme.TEXT else Color.argb(110, 235, 240, 245), Theme.black, Paint.Align.CENTER)
        if (live) next.add(Hit(RectF(r), of, f))
    }

    /** true: the check's panel is up, nothing else of the police's is drawn */
    fun draw(lay: HudSafe.Layout, bannerBottom: Float): Boolean {
        s = lay.s; top = bannerBottom; if (box?.lay !== lay) box = PoliceBoxes(lay); next.clear(); PoliceRun.checkOpen = false
        val r = PoliceRun.run; val k = r?.check
        if (r != null && r.phase == Pursuit.Phase.CHECK && r.overboard) { water(lay); swap(); return true }
        if (r != null && r.custody) { val q = SwimBoxes(lay).sign; val b = RectF(q[0], q[1], q[2], q[3]); ink.glass(b, 14 * s, Color.argb(180, 10, 24, 44)); fit(r.custodyText, b.centerX(), b.centerY() + 5 * s, b.width() - 24 * s, 13.5f, Theme.TEXT, Theme.black, Paint.Align.CENTER); swap(); return true }
        // the one who covers has the picture free; the check is a key away, and he can ask, look and decide in it like the other
        val covers = !PoliceRun.mineToBoard && (com.blazebaal.venice.jobs.CrewRun.riding || com.blazebaal.venice.jobs.CrewLink.sharing); if (r == null || r.phase != Pursuit.Phase.CHECK) peek = false
        if (r != null && k != null && r.phase == Pursuit.Phase.CHECK && covers && !peek) { talkR.setEmpty(); actR.setEmpty(); if (Hud.mode() == com.blazebaal.venice.core.HudMode.GUNS) Hud.at("esiti") { chip(RectF(it), "ESITI", blue, true, true, 10f, "esiti") { peek = true } } else Hud.at("azione") { val q = box!!.end; chip(RectF(q[0], q[1], q[2], q[3]), "CONTROLLO", blue, true, true, 12f, "azione") { peek = true } }; k.log.lastOrNull()?.let { l -> val z = SwimBoxes(lay).sign; val b = RectF(z[0], z[1], z[2], z[3]); ink.glass(b, 14 * s, Color.argb(150, 10, 24, 44)); fit("${l.who}: ${l.text}", b.left + 12 * s, b.centerY() + 4 * s, b.width() - 24 * s, 11.5f, Theme.TEXT) }; swap(); return false }
        if (r != null && k != null && r.phase == Pursuit.Phase.CHECK) { PoliceRun.checkOpen = true; panel(lay, r, k); if (covers) { Hud.at("estrai") { chip(RectF(it), "COPRI", blue, true, true, 10f, "estrai") { peek = false } } }; swap(); return true }
        of = null
        if (r == null) { bark(lay); sights(lay) }
        swap(); return false
    }
    // ---------------------------------------------------------------- in the canal: where the way out is, the arms, out
    private var stroke = -1; private val pull = RectF()
    fun hold(id: Int, x: Float, y: Float): Boolean { if (PoliceRun.run?.overboard != true || !PoliceRun.swim.inWater || !Hud.hit("nuota", pull, x, y)) return false; stroke = id; PoliceRun.swimOn = true; return true }
    fun up(id: Int) { if (noteId >= 0 && (id == noteId || id == -2)) { noteId = -1; roll.let() }; if (stroke >= 0 && (id == stroke || id == -2)) { stroke = -1; PoliceRun.swimOn = false } }
    private fun water(lay: HudSafe.Layout) {
        val w = PoliceRun.swim; if (w.step != com.blazebaal.venice.core.Swim.Step.WATER) return; val c = ink.c; val b = SwimBoxes(lay)
        val t = b.sign; val r = RectF(t[0], t[1], t[2], t[3]); ink.glass(r, 14 * s, Color.argb(180, 10, 24, 44)); val cx = r.left + 24 * s; val cy = r.centerY()
        c.save(); c.rotate(-Math.toDegrees(PoliceRun.ladderAt.toDouble()).toFloat(), cx, cy); tail.reset(); tail.moveTo(cx, cy - 11 * s); tail.lineTo(cx + 8 * s, cy + 8 * s); tail.lineTo(cx, cy + 3.5f * s); tail.lineTo(cx - 8 * s, cy + 8 * s); tail.close(); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = gold; c.drawPath(tail, ink.fill); c.restore()
        fit(if (w.near) "Aggrappati alla pedana" else "Torna alla pedana di poppa", r.left + 44 * s, cy - 1 * s, r.width() - 54 * s, 13f, Theme.TEXT, Theme.black)
        fit("${PoliceRun.ladderM.toInt().coerceAtLeast(1)} m · trascina per girarti, tieni premuto NUOTA", r.left + 44 * s, cy + 13 * s, r.width() - 54 * s, 9.5f, Theme.TEXT_DIM)
        Hud.at("nuota") { val p = b.pull; pull.set(p[0], p[1], p[2], p[3]); val on = PoliceRun.swimOn; ink.fill.color = if (on) blue else Color.argb(120, 18, 60, 120); c.drawCircle(pull.centerX(), pull.centerY(), pull.width() / 2, ink.fill); ink.label("NUOTA", pull.centerX(), pull.centerY() + 5 * s, 14f, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
        val o = b.out; if (w.near) Hud.at("risali") { chip(RectF(o[0], o[1], o[2], o[3]), "SALI A BORDO", gold, true, true, 13f, "risali") { PoliceRun.tapHaul = true } }
        else if (w.wet > 35f) Hud.at("risali") { chip(RectF(o[0], o[1], o[2], o[3]), "FATTI TIRARE SU", blue, true, true, 12f, "risali") { PoliceRun.tapHook = true } }
    }
    /** somebody on a boat going by says something: a balloon over them */
    private fun bark(lay: HudSafe.Layout) {
        val b = PoliceRun.bark ?: return; val t = b.on; if (!t.live || !t.seen) return
        val age = (System.currentTimeMillis() - b.at) / 1000f; val a = min((age / 0.18f).coerceIn(0f, 1f), ((4.2f - age) / 0.5f).coerceIn(0f, 1f)); if (a <= 0f) return
        val c = ink.c; val w = ink.width(b.text, 12f, Theme.condensedBold) + 22 * s; val x = (t.sx * lay.w).coerceIn(lay.margin + w / 2, lay.w - lay.margin - w / 2); val y = (t.sy * lay.h - 34 * s).coerceAtLeast(top + 30 * s); val q = RectF(x - w / 2, y - 24 * s, x + w / 2, y)
        ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.argb((235 * a).toInt(), 250, 250, 246); c.drawRoundRect(q, 11 * s, 11 * s, ink.fill); tail.reset(); tail.moveTo(x - 6 * s, y - 1f); tail.lineTo(x + 6 * s, y - 1f); tail.lineTo(x, y + 8 * s); tail.close(); c.drawPath(tail, ink.fill)
        ink.label(b.text, x, y - 8 * s, 12f, Color.argb((255 * a).toInt(), 20, 26, 36), Paint.Align.CENTER, Theme.condensedBold)
    }
    private val tail = Path()
    private fun swap() { hits.clear(); hits.addAll(next) }
    fun down(x: Float, y: Float): Boolean {
        for (i in hits.indices.reversed()) if (if (hits[i].of.isEmpty()) hits[i].r.contains(x, y) else Hud.hit(hits[i].of, hits[i].r, x, y)) { hits[i].f(); return true }
        val b = box ?: return false
        if (PoliceRun.run?.let { it.phase == Pursuit.Phase.CHECK && it.check != null } == true) return talkR.contains(x, y) || actR.contains(x, y)
        // a boat touched in the picture: that is the one
        if (PoliceRun.on && PoliceRun.run == null) return PoliceRun.touch(x / b.lay.w, y / b.lay.h, 30 * s / b.lay.w, 30 * s / b.lay.h)
        return false
    }

    // ---------------------------------------------------------------- the boat in your sights
    /** where the panel ends, for what hangs under it */
    var below = 0f; private set
    private fun sights(lay: HudSafe.Layout) {
        below = top; val c = ink.c
        for (t in PoliceRun.tracks) if (t.live && t !== PoliceRun.lock) { ink.stroke.color = Color.argb(150, 255, 255, 255); ink.stroke.strokeWidth = 1.6f * s; c.drawCircle(t.sx * lay.w, t.sy * lay.h, 7 * s, ink.stroke) }
        val t = PoliceRun.lock ?: return
        if (t.live) {
            val x = t.sx * lay.w; val y = t.sy * lay.h; val w = (900f / max(14f, t.dist)).coerceIn(11f, 44f) * s; val h = w * 0.62f; val q = w * 0.36f; val col = if (t.over > 0f) red else green
            ink.stroke.color = col; ink.stroke.strokeWidth = 2 * s
            for (a in intArrayOf(-1, 1)) for (b in intArrayOf(-1, 1)) { c.drawLine(x + a * w, y + b * h, x + a * (w - q), y + b * h, ink.stroke); c.drawLine(x + a * w, y + b * h, x + a * w, y + b * (h - q), ink.stroke) }
        }
        if (Telelaser.ready && Controls.cameraMode == 2) return
        if (com.blazebaal.venice.jobs.RaidRun.offer != null || PoliceRun.missionOffer != null || PoliceRun.line?.let { it.open || System.currentTimeMillis() - it.at < 7000L } == true) { stop(); return }
        Hud.at("avvisi") {
        val o = rf(box!!.radio(top)); val r = RectF(o.left, o.top, o.right, o.top + 82 * s)
        ink.panel(r, 14 * s, if (t.over > 0f) red else blue)
        val seen = t.seen; ink.label(if (seen) "${t.kmh.roundToInt()}" else "--", r.left + 14 * s, r.top + 37 * s, 27f, if (t.over > 0f) red else Theme.TEXT, face = Theme.black)
        ink.label("km/h", r.left + 14 * s, r.top + 52 * s, 9f, Theme.TEXT_DIM)
        // the limit, as on the signs
        val lx = r.left + 76 * s; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.WHITE; c.drawCircle(lx, r.top + 30 * s, 17 * s, ink.fill); ink.stroke.color = Color.rgb(210, 30, 30); ink.stroke.strokeWidth = 4 * s; c.drawCircle(lx, r.top + 30 * s, 15.5f * s, ink.stroke)
        ink.label("${t.limit}", lx, r.top + 35.5f * s, 14.5f, Color.BLACK, Paint.Align.CENTER, Theme.black)
        val x = r.left + 100 * s; val bw = (r.right - 8 * s - x - 5 * s) / 2; val w = r.right - 8 * s - x
        fit(t.name, x, r.top + 18 * s, w, 13f, Theme.TEXT, Theme.black); fit("${t.plate}  ·  ${t.dist.roundToInt()} m  ·  ${t.water}", x, r.top + 33 * s, w, 10f, Theme.TEXT_DIM)
        fit(if (!seen) "Coperta alla vista" else if (t.saved > 0f) "Lettura salvata: ${t.saved.roundToInt()} km/h" else if (t.over > 0f) "Oltre il limite di ${t.over.roundToInt()} km/h" else "Nei limiti", x, r.top + 46 * s, w, 10f, if (t.saved > 0f) gold else if (t.over > 0f) red else green)
        chip(RectF(x, r.bottom - 29 * s, x + bw, r.bottom - 6 * s), if (t.saved > 0f) "SALVATA" else "SALVA", gold, t.saved > 0f, seen && t.saved == 0f, 10f, "avvisi") { PoliceRun.tapSave = true }
        chip(RectF(x + bw + 5 * s, r.bottom - 29 * s, r.right - 8 * s, r.bottom - 6 * s), "LASCIA", Color.GRAY, false, true, 10f, "avvisi") { PoliceRun.unlock() } }
        stop()
    }
    /** the big key */
    private fun stop() {
        val c = ink.c; if (PoliceRun.canStop) Hud.at("azione") { val m = rf(box!!.main); val pk = 0.5f + 0.5f * sin((System.currentTimeMillis() % 100000L) / 230f); ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(RectF(m.left, m.top + 3 * s, m.right, m.bottom + 3 * s), 16 * s, 16 * s, ink.fill); chip(RectF(m.left - pk * 2 * s, m.top - pk * s, m.right + pk * 2 * s, m.bottom + pk * s), "ALT, POLIZIA!", red, true, true, 14f, "azione") { PoliceRun.tapStop = true } }
    }

    // ---------------------------------------------------------------- alongside
    private fun panel(lay: HudSafe.Layout, r: Pursuit, k: PatrolCheck) {
        if (of !== k) { of = k; tab = 0; sure = null; seenAt.clear(); roll.clear(); noteId = -1 }; noteR.setEmpty()
        val c = ink.c; val now = System.currentTimeMillis(); val b0 = StopBoxes(lay); val p = RectF(b0.talk[0], b0.talk[1], b0.act[2], b0.act[3]); val w = p.width(); val h = p.height()
        // the person stays in the picture: what is said on the left, what you can do on the right
        talkR.set(b0.talk[0], b0.talk[1], b0.talk[2], b0.talk[3]); actR.set(b0.act[0], b0.act[1], b0.act[2], b0.act[3]); ink.glass(talkR, 16 * s, Color.argb(168, 10, 22, 40)); ink.glass(actR, 16 * s, Color.argb(206, 10, 24, 44))
        val known = PatrolCheck.Act.DOCUMENTS in k.done; val cz = k.c
        ink.badge(p.left + 26 * s, p.top + 25 * s, 13 * s, blue, "person"); fit(if (known) cz.fullName else "Conducente", p.left + 46 * s, p.top + 22 * s, talkR.width() - 58 * s, 14f, Theme.TEXT, Theme.black)
        val md = when (cz.mood) { Citizen.Mood.CALM -> "calmo"; Citizen.Mood.FRIENDLY -> "cordiale"; Citizen.Mood.NERVOUS -> "agitato"; Citizen.Mood.ANNOYED -> "seccato"; Citizen.Mood.TIRED -> "stanco"; Citizen.Mood.CHEERFUL -> "allegro" }.let { if (cz.woman) it.removeSuffix("o").let { q -> if (q.endsWith("cordiale")) q else q + (if (it.endsWith("o")) "a" else "") } else it }
        fit("${r.call.title} · ${if (cz.aboard == 1) "da ${if (cz.woman) "sola" else "solo"}" else "in ${cz.aboard}"}${if (k.patience < 0.25f) " · sta perdendo la pazienza" else ""}", p.left + 46 * s, p.top + 36 * s, talkR.width() - 58 * s, 10f, if (k.patience < 0.25f) gold else Theme.TEXT_DIM)
        // ---- the talk, the last of it at the foot
        val split = actR.left + 8 * s; val l = RectF(talkR.left + 6 * s, p.top + 46 * s, talkR.right - 6 * s, p.bottom - 8 * s); ink.fill.style = Paint.Style.FILL; gut = PoliceRun.gut
        var y = l.bottom - 9 * s; val sv = c.save(); c.clipRect(l); val z = 10.5f; val bw = l.width() * 0.84f
        for (i in k.log.indices.reversed()) {
            val m = k.log[i]; if (m.who == Instinct.WHO) { y -= thought(l, y, m, i, now) + 5 * s; if (y < l.top) break; continue }
            val rows = wrap(m.text, bw - 16 * s, z, Theme.condensed); val bh = rows.size * 13f * s + 19 * s; val left = !m.you; val wide = max(rows.maxOf { ink.width(it, z, Theme.condensed) }, ink.width(m.who, 8f, Theme.black)) + 16 * s
            val b = if (left) RectF(l.left + 6 * s, y - bh, l.left + 6 * s + wide, y) else RectF(l.right - 6 * s - wide, y - bh, l.right - 6 * s, y); ink.fill.color = if (m.you) Color.argb(200, 32, 84, 170) else if (m.who == "Centrale") Color.argb(200, 60, 66, 40) else Color.argb(200, 46, 54, 66); c.drawRoundRect(b, 9 * s, 9 * s, ink.fill)
            ink.label(m.who.uppercase(), b.left + 8 * s, b.top + 11 * s, 7.5f, Color.argb(190, 255, 255, 255), face = Theme.black); for ((q, t) in rows.withIndex()) ink.label(t, b.left + 8 * s, b.top + (23 + q * 13f) * s, z, Theme.TEXT, face = Theme.condensed)
            y -= bh + 5 * s; if (y < l.top) break
        }
        c.restoreToCount(sv)
        // ---- the tabs
        val x0 = split + 4 * s; val x1 = p.right - 12 * s; val names = listOf("PARLA", "CONTROLLA", "CENTRALE", "CARTE", "DECIDI"); val tw = (x1 - x0 - 4 * 5 * s) / 5
        for ((i, n) in names.withIndex()) chip(RectF(x0 + i * (tw + 5 * s), p.top + 12 * s, x0 + i * (tw + 5 * s) + tw, p.top + 40 * s), n, if (i == 4) gold else blue, tab == i, true, 9.5f) { tab = i; sure = null }
        val a = RectF(x0, p.top + 48 * s, x1, p.bottom - 74 * s)
        val q0 = k.ask
        if (q0 != null) question(a, q0) else when (tab) { 3 -> papers(a, k); 4 -> decide(a, k, now); else -> acts(a, k, tab) }
        // ---- what you have
        val f = RectF(x0, p.bottom - 68 * s, x1, p.bottom - 12 * s); ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(f, 11 * s, 11 * s, ink.fill)
        val d = k.doing
        if (d != null) { ink.label(d.label.uppercase(), f.left + 10 * s, f.top + 20 * s, 10.5f, Theme.TEXT, face = Theme.black); val b = RectF(f.left + 10 * s, f.top + 30 * s, f.right - 10 * s, f.top + 37 * s); ink.fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(b, 4 * s, 4 * s, ink.fill); ink.fill.color = blue; c.drawRoundRect(RectF(b.left, b.top, b.left + max(8 * s, b.width() * (k.doingT / d.takes).coerceIn(0f, 1f)), b.bottom), 4 * s, 4 * s, ink.fill) }
        else notes(f, k.findings)
    }
    /** all that has been found, in the order it came: three in sight, the finger drags the rest up and down, a new one brings the list down to itself */
    private val roll = NoteRoll(); private val noteR = RectF(); private var noteId = -1; private var noteY = 0f; private var noteT = 0L; private var rollT = 0L
    private fun notes(f: RectF, g: List<PatrolCheck.Finding>) {
        val c = ink.c; val now = System.nanoTime(); roll.tick(g.size, ((now - rollT) / 1e9f).coerceIn(0f, 0.1f)); rollT = now; noteR.set(f); com.blazebaal.venice.SelfTest.spot("note", f)
        if (g.isEmpty()) { fit("Quello che scopri compare qui", f.left + 10 * s, f.centerY() + 4 * s, f.width() - 20 * s, 10.5f, Theme.TEXT_DIM); return }
        val rh = ROW * s; val sv = c.save(); c.clipRect(f.left, f.top + 3 * s, f.right, f.bottom - 3 * s); val w = f.width() - (if (roll.scrolls) 40 * s else 30 * s)
        for ((i, q) in g.withIndex()) { val yy = f.top + 15 * s + (i - roll.at) * rh; if (yy < f.top - rh || yy > f.bottom + rh) continue
            ink.fill.style = Paint.Style.FILL; ink.fill.color = if (q.trouble != null) red else if (q.proof) green else if (q.cleared) Color.GRAY else gold; c.drawCircle(f.left + 13 * s, yy - 3.5f * s, 3.4f * s, ink.fill); fit(if (q.cleared) "${q.text} (spiegato)" else q.text, f.left + 22 * s, yy, w, 10.5f, if (q.cleared) Theme.TEXT_DIM else Theme.TEXT) }
        c.restoreToCount(sv)
        if (roll.scrolls) { val x = f.right - 8 * s; val y0 = f.top + 7 * s; val h = f.height() - 14 * s; ink.fill.color = Color.argb(45, 255, 255, 255); c.drawRoundRect(RectF(x, y0, x + 3 * s, y0 + h), 2 * s, 2 * s, ink.fill); ink.fill.color = Color.argb(if (noteId >= 0) 230 else 150, 255, 255, 255); c.drawRoundRect(RectF(x, y0 + h * roll.barTop, x + 3 * s, y0 + h * (roll.barTop + roll.barLong)), 2 * s, 2 * s, ink.fill) }
    }
    /** a finger on the notes is theirs until it leaves: neither the picture nor the helm hears of it */
    fun noteDown(id: Int, x: Float, y: Float): Boolean { if (!PoliceRun.checkOpen || noteId >= 0 || !noteR.contains(x, y)) return false; noteId = id; noteY = y; noteT = System.nanoTime(); roll.grab(); return true }
    fun noteMove(id: Int, y: Float): Boolean { if (id != noteId || id < 0) return false; val now = System.nanoTime(); roll.drag((noteY - y) / (ROW * s), (now - noteT) / 1e9f); noteY = y; noteT = now; return true }
    // ---- your own voice in the talk: gold, broken edge, an eye that opens; what it would do, and letting it go
    private val talkR = RectF(); private val actR = RectF(); private var gut: Instinct? = null; private val seenAt = HashMap<Int, Long>(); private val dash = DashPathEffect(floatArrayOf(9f, 6f), 0f)
    private fun thought(l: RectF, y: Float, m: PatrolCheck.Said, i: Int, now: Long): Float {
        val c = ink.c; val t = gut?.thoughts?.firstOrNull { it.index == i }; if (i == 0 || seenAt.size > 40) seenAt.clear(); val age = (now - seenAt.getOrPut(i) { now }) / 1000f; val e = 1f - (1f - (age / 0.45f).coerceIn(0f, 1f)).pow(3); val live = t != null && t.state == 0 && t.act != null
        val w = l.width() - 20 * s; val rows = wrap(m.text, w - 44 * s, 11f, ital); val h = rows.size * 14f * s + 22 * s + (if (live) 34 * s else 0f); val r = RectF(l.left + 10 * s, y - h * e, l.right - 10 * s, y - h * e + h); val k = (if (live) 1f else 0.62f) * e; val pk = if (live) 0.5f + 0.5f * sin((now % 100000L) / 260f) else 0f
        fun g(q: Int, f: Float) = Color.argb((q * f * k).toInt().coerceIn(0, 255), 255, 199, 44)
        ink.fill.shader = null; ink.fill.color = Color.argb((225 * e).toInt(), 44, 34, 10); c.drawRoundRect(r, 12 * s, 12 * s, ink.fill); ink.fill.color = g(40, 0.5f + pk); c.drawRoundRect(r, 12 * s, 12 * s, ink.fill)
        ink.stroke.color = g(230, 0.7f + 0.3f * pk); ink.stroke.strokeWidth = 1.5f * s; ink.stroke.pathEffect = dash; c.drawRoundRect(r, 12 * s, 12 * s, ink.stroke); ink.stroke.pathEffect = null
        // the eye
        val ex = r.left + 19 * s; val ey = r.top + 19 * s; val open = (age / 0.7f).coerceIn(0.05f, 1f) * (if (live && (now / 90L) % 43L == 0L) 0.15f else 1f); ink.stroke.color = g(255, 1f); ink.stroke.strokeWidth = 1.7f * s; ink.path.reset(); ink.path.moveTo(ex - 10 * s, ey); ink.path.quadTo(ex, ey - 11 * s * open, ex + 10 * s, ey); ink.path.quadTo(ex, ey + 11 * s * open, ex - 10 * s, ey); ink.path.close(); c.drawPath(ink.path, ink.stroke); ink.fill.color = g(255, 1f); c.drawCircle(ex, ey, 3.2f * s * open, ink.fill)
        ink.label("IL TUO ISTINTO", r.left + 36 * s, r.top + 12 * s, 7.5f, g(255, 0.9f), face = Theme.black, spacing = 0.1f); val sure = t?.sure ?: 1; for (q in 0..2) { ink.fill.color = g(255, if (q < sure) 1f else 0.25f); c.drawCircle(r.right - (12 + (2 - q) * 8) * s, r.top + 9.5f * s, 2.4f * s, ink.fill) }
        var n = ((age - 0.25f) * 42f).toInt(); for ((q, x) in rows.withIndex()) { if (n <= 0) break; ink.label(x.take(n), r.left + 36 * s, r.top + (26 + q * 14f) * s, 11f, Color.argb((255 * k).toInt(), 255, 240, 205), face = ital); n -= x.length }
        if (live && age > 0.4f) { val by = r.bottom - 32 * s; val mid = r.left + 10 * s + (r.width() - 20 * s) * 0.64f; val busy = PoliceRun.run?.check?.can(t!!.act!!) != true
            chip(RectF(r.left + 10 * s, by, mid - 4 * s, r.bottom - 6 * s), t.act!!.label, gold, !busy, !busy, 10.5f) { PoliceRun.tapGut = 1; tab = t.act!!.group }; chip(RectF(mid, by, r.right - 10 * s, r.bottom - 6 * s), "Lascia stare", Color.GRAY, false, true, 9.5f) { PoliceRun.tapGut = 2 } }
        return h * e
    }
    private val ital = Typeface.create("sans-serif-condensed", Typeface.ITALIC)
    /** something they do or ask, that wants an answer before you go on */
    private fun question(a: RectF, q: PatrolCheck.Ask) {
        val pk = 0.5f + 0.5f * sin((System.currentTimeMillis() % 100000L) / 240f); val c = ink.c; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((40 + 35 * pk).toInt(), 255, 199, 44); c.drawRoundRect(a, 12 * s, 12 * s, ink.fill)
        var y = a.top + 20 * s; for (l in wrap(q.text, a.width() - 24 * s, 12.5f, Theme.condensedBold)) { ink.label(l, a.left + 12 * s, y, 12.5f, Theme.TEXT, face = Theme.condensedBold); y += 16 * s }
        val n = q.options.size; val g = 6 * s; val h = min(36 * s, (a.bottom - y - g * n) / n); for ((i, o) in q.options.withIndex()) chip(RectF(a.left + 10 * s, a.bottom - (n - i) * (h + g), a.right - 10 * s, a.bottom - (n - i) * (h + g) + h), o, if (i == 0) blue else Color.GRAY, i == 0, true, 12f) { PoliceRun.tapAnswer = i }
    }
    /** how you talk to them */
    private fun tones(a: RectF, k: PatrolCheck) { val l = PatrolCheck.Tone.values(); val g = 5 * s; val lw = 40 * s; ink.label("TONO", a.left + 2 * s, a.centerY() + 3.5f * s, 9f, Theme.TEXT_DIM, face = Theme.black); val w = (a.width() - lw - g * 2) / 3
        for ((i, t) in l.withIndex()) { val x = a.left + lw + i * (w + g); chip(RectF(x, a.top, x + w, a.bottom), t.label, if (i == 0) green else if (i == 1) blue else red, k.tone == t, true, 10f) { PoliceRun.tapTone = t } } }
    private fun acts(a0: RectF, k: PatrolCheck, group: Int) {
        val a = if (group == 0) RectF(a0.left, a0.top, a0.right, a0.bottom - 32 * s) else a0; if (group == 0) tones(RectF(a0.left, a0.bottom - 25 * s, a0.right, a0.bottom), k)
        val l = PatrolCheck.Act.values().filter { it.group == group }; val g = 6 * s; val rows = (l.size + 1) / 2; val h = min(38 * s, (a.height() - g * (rows - 1)) / rows); val w = (a.width() - g) / 2
        for ((i, q) in l.withIndex()) { val r = RectF(a.left + (i % 2) * (w + g), a.top + (i / 2) * (h + g), a.left + (i % 2) * (w + g) + w, a.top + (i / 2) * (h + g) + h); val was = q in k.done; chip(r, if (q == PatrolCheck.Act.PRESS) q.label else if (was) "${q.label} ✓" else q.label, if (q == PatrolCheck.Act.PRESS) gold else blue, q == PatrolCheck.Act.PRESS && k.can(q), k.can(q), 11f) { PoliceRun.tapAct = q } }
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
